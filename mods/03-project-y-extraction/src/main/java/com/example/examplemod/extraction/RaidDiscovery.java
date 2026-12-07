package com.example.examplemod.extraction;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.discovery.DiscoveryStashLoot;
import com.example.examplemod.content.discovery.RaidIntelData;
import com.example.examplemod.decor.DecorCrateStorage;
import com.example.examplemod.decor.RaidCrateLoot;
import com.example.examplemod.discovery.RaidIntelRules;
import com.example.examplemod.discovery.api.RaidIntelEvent;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.ProjectYNotifications;
import com.example.examplemod.network.SyncRaidIntelPacket;
import com.example.examplemod.pda.QuestLocation;
import com.example.examplemod.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Finite, individually identified NPC discoveries. Exact cache coordinates stay on the server. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class RaidDiscovery {
    private static final String ROOT = "project_y_raid_discovery";
    private static final int MIN_DISTANCE = 96;
    private static final int MAX_CANDIDATES = 32;
    private static final int MAX_CHUNK_LOADS = 2;
    // Filling a candidate crate can itself generate a PDA. It cannot recursively prepare another cache.
    private static final Set<UUID> PREPARING = new HashSet<>();

    private RaidDiscovery() { }

    public static void begin(ServerPlayer player, BlockPos entry) {
        finish(player);
        CompoundTag state = new CompoundTag();
        state.putString("Session", UUID.randomUUID().toString());
        state.putString("Dimension", player.serverLevel().dimension().location().toString());
        state.putLong("Entry", entry.asLong());
        state.put("Caches", new ListTag());
        player.getPersistentData().put(ROOT, state);
        ServerLevel level = player.serverLevel();
        DecorCrateStorage storage = DecorCrateStorage.get(level);
        for (BlockPos pos : storage.storedPositions()) {
            if (level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
                    && !storage.isPlayerPlaced(pos)
                    && RaidCrateLoot.isRaidLootPos(level, pos)) {
                RaidIntelEvent.annotateContents(level, storage.getIfExists(pos));
            }
        }
        sync(player);
    }

    /** Uses real, unsearched crates; loads at most two known chunks per attempt. */
    private static CompoundTag prepareCache(ServerPlayer player, BlockPos origin, String sourceId) {
        CompoundTag state = state(player);
        if (state.getString("Session").isBlank() || !RaidStashState.canAdd(state)
                || !PREPARING.add(player.getUUID())) return new CompoundTag();
        try {
            ServerLevel level = player.serverLevel();
            DecorCrateStorage storage = DecorCrateStorage.get(level);
            String dimension = level.dimension().location().toString();
            BlockPos entry = BlockPos.of(state.getLong("Entry"));
            List<BlockPos> candidates = new ArrayList<>();
            for (BlockPos pos : storage.storedPositions()) {
                long dx = (long) pos.getX() - entry.getX();
                long dz = (long) pos.getZ() - entry.getZ();
                if (dx * dx + dz * dz < (long) MIN_DISTANCE * MIN_DISTANCE
                        || RaidStashState.reserved(state, pos.asLong())
                        || com.example.examplemod.ai.events.RaidEventDirector.isHotZoneStash(level, pos)
                        || storage.isPlayerPlaced(pos)
                        || storage.hasHistory(pos) || !RaidCrateLoot.isRaidLootPos(level, pos)) continue;
                boolean protectedArea = ZoneRegionStore.get(level).all().stream().anyMatch(region ->
                        (region.type().equals("extraction") || region.type().startsWith("anomaly"))
                                && region.containsHorizontal(dimension, pos));
                if (!protectedArea) candidates.add(pos);
            }
            Collections.shuffle(candidates, new Random(level.random.nextLong()));
            candidates.sort(Comparator.<BlockPos, Boolean>comparing(pos ->
                            pos.distSqr(origin) > 512.0D * 512.0D)
                    .thenComparing(pos -> !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)));
            int chunkLoads = 0;
            QuestLocation location = QuestLocation.fromId(AgropromRaid.location(player).id());
            for (BlockPos pos : candidates.subList(0, Math.min(MAX_CANDIDATES, candidates.size()))) {
                if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
                    if (chunkLoads >= MAX_CHUNK_LOADS) continue;
                    chunkLoads++;
                    level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
                }
                if (!RaidCrateLoot.isLootCrate(level.getBlockState(pos).getBlock())) continue;
                RaidCrateLoot.fillIfNeeded(level, pos);
                var contents = storage.getIfExists(pos);
                if (contents == null || !DiscoveryStashLoot.add(contents, level.random,
                        state.getString("Session"), location)) continue;
                RaidIntelRules.SearchArea area = RaidIntelRules.searchArea(pos.getX(), pos.getZ(),
                        level.random.nextDouble() * Math.PI * 2, 16 + level.random.nextInt(15));
                CompoundTag cache = new CompoundTag();
                cache.putString("Id", UUID.randomUUID().toString());
                cache.putString("SourceId", sourceId);
                cache.putLong("Cache", pos.asLong());
                cache.putInt("AreaX", area.x());
                cache.putInt("AreaZ", area.z());
                cache.putInt("Level", location.level());
                RaidStashState.caches(state).add(cache);
                sync(player);
                return cache;
            }
            return new CompoundTag();
        } finally {
            PREPARING.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLootGenerated(RaidIntelEvent.LootGenerated event) {
        for (ServerPlayer player : event.level.players()) {
            CompoundTag state = state(player);
            if (!AgropromRaid.isActive(player) || state.getString("Session").isBlank()
                    || !state.getString("Dimension").equals(event.level.dimension().location().toString())) continue;
            RaidIntelData.recordLootSession(event.stack, state.getString("Session"));
            if (event.npcOrigin != null) RaidIntelData.recordNpcSource(event.stack, event.npcOrigin, event.npcId);
            bind(player, event.stack);
            return;
        }
    }

    private static void bind(ServerPlayer player, ItemStack stack) {
        CompoundTag state = state(player);
        if (RaidIntelData.hasIntel(stack) || PREPARING.contains(player.getUUID())
                || !RaidIntelData.lootSession(stack).equals(state.getString("Session"))) return;
        boolean npc = RaidIntelData.isNpcLoot(stack);
        String sourceId = RaidIntelData.sourceId(stack);
        CompoundTag cache;
        switch (RaidStashState.claim(state, sourceId)) {
            // Every clue within the budget earns its own stash, so two or three PDAs
            // from crates never point at the same cache. Only an exhausted budget shares.
            case BODY -> cache = RaidStashState.forSource(state, sourceId);
            case NEW -> cache = prepareCache(player,
                    npc ? RaidIntelData.source(stack) : BlockPos.of(state.getLong("Entry")), sourceId);
            default -> cache = new CompoundTag();
        }
        if (cache.isEmpty()) cache = RaidStashState.leastHinted(state);
        if (!cache.isEmpty()) {
            RaidIntelData.bind(stack, state.getString("Session"), cache.getString("Id"));
            RaidStashState.addHint(cache);
            RaidStashState.bindSource(state, sourceId, cache.getString("Id"));
        }
    }

    @SubscribeEvent
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !AgropromRaid.isActive(player)
                || !(event.getContainer() instanceof ProjectYInventoryMenu menu)
                || !menu.hasLootContainer()) return;
        tick(player);
        // Exploration can register unknown crates; retry only the existing, unbound PDAs.
        for (int index = 0; index < menu.slots.size(); index++) {
            var slot = menu.getSlot(index);
            if (slot.getItem().is(ExampleMod.LOOT_PDA.get())) {
                bind(player, slot.getItem());
                slot.setChanged();
            }
        }
        menu.broadcastChanges();
    }

    @SubscribeEvent
    public static void onReadRequested(RaidIntelEvent.ReadRequested event) {
        read(event.player, event.stack);
    }

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!RaidIntelData.hasIntel(event.getItemStack())) return;
        if (event.getEntity() instanceof ServerPlayer player) read(player, event.getItemStack());
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    private static void read(ServerPlayer player, ItemStack stack) {
        if (!RaidIntelData.hasIntel(stack)) return;
        CompoundTag state = state(player);
        CompoundTag cache = RaidStashState.find(state, RaidIntelData.cacheId(stack));
        RaidIntelRules.Status status = RaidIntelRules.status(RaidIntelData.session(stack),
                AgropromRaid.isActive(player) ? state.getString("Session") : "",
                RaidIntelData.isRead(stack), cache.getBoolean("Found"));
        if (status == RaidIntelRules.Status.EXPIRED || cache.isEmpty()
                || !state.getString("Dimension").equals(player.serverLevel().dimension().location().toString())) {
            ProjectYNotifications.event(player, com.example.examplemod.network.ShowNotificationPacket.Kind.MAP, "Наводка устарела.");
            return;
        }
        tick(player);
        if (cache.getBoolean("Found")) {
            ProjectYNotifications.event(player, com.example.examplemod.network.ShowNotificationPacket.Kind.STASH, "Этот схрон уже вычищен.");
            return;
        }
        boolean alreadyKnown = cache.getBoolean("Revealed");
        cache.putBoolean("Revealed", true);
        RaidIntelData.markRead(stack);
        sync(player);
        if (!alreadyKnown) {
            ProjectYNotifications.event(player, com.example.examplemod.network.ShowNotificationPacket.Kind.STASH,
                    "Получена наводка на тайник.");
        }
    }

    public static void tick(ServerPlayer player) {
        CompoundTag state = state(player);
        if (!state.getString("Dimension").equals(player.serverLevel().dimension().location().toString())) return;
        ServerLevel level = player.serverLevel();
        DecorCrateStorage storage = DecorCrateStorage.get(level);
        ListTag caches = RaidStashState.caches(state);
        boolean changed = false;
        for (int i = 0; i < caches.size(); i++) {
            CompoundTag cache = caches.getCompound(i);
            if (cache.getBoolean("Found")) continue;
            BlockPos pos = BlockPos.of(cache.getLong("Cache"));
            boolean destroyed = level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
                    && !RaidCrateLoot.isLootCrate(level.getBlockState(pos).getBlock());
            if (storage.hasHistory(pos) || destroyed || storage.isEmptyAt(pos)) {
                cache.putBoolean("Found", true);
                changed = true;
                if (cache.getBoolean("Revealed") && destroyed) {
                    ProjectYNotifications.event(player, com.example.examplemod.network.ShowNotificationPacket.Kind.STASH,
                            "Схрон пропал. Метка снята.");
                }
            }
        }
        if (changed) sync(player);
    }

    public static void finish(ServerPlayer player) {
        CompoundTag state = state(player);
        ListTag caches = RaidStashState.caches(state);
        for (ServerLevel level : player.serverLevel().getServer().getAllLevels()) {
            if (!level.dimension().location().toString().equals(state.getString("Dimension"))) continue;
            for (int i = 0; i < caches.size(); i++) {
                DiscoveryStashLoot.removeRemaining(DecorCrateStorage.get(level)
                        .getIfExists(BlockPos.of(caches.getCompound(i).getLong("Cache"))), state.getString("Session"));
            }
        }
        player.getPersistentData().remove(ROOT);
        ModNetworking.sendToPlayer(player, SyncRaidIntelPacket.empty());
    }

    public static void sync(ServerPlayer player) {
        CompoundTag state = state(player);
        List<SyncRaidIntelPacket.CacheView> views = new ArrayList<>();
        ListTag caches = RaidStashState.caches(state);
        for (int i = 0; i < caches.size(); i++) {
            CompoundTag cache = caches.getCompound(i);
            boolean visible = cache.getBoolean("Revealed") && !cache.getBoolean("Found");
            views.add(new SyncRaidIntelPacket.CacheView(cache.getString("Id"),
                    visible ? cache.getInt("AreaX") : 0, visible ? cache.getInt("AreaZ") : 0,
                    visible ? RaidIntelRules.SEARCH_RADIUS : 0, cache.getBoolean("Found"), cache.getInt("Level")));
        }
        ModNetworking.sendToPlayer(player, new SyncRaidIntelPacket(state.getString("Session"),
                state.getString("Dimension"), views));
    }

    public static String diagnostic(ServerPlayer player) {
        if (!AgropromRaid.isActive(player)) return "Активного рейда нет.";
        ListTag caches = RaidStashState.caches(state(player));
        if (caches.isEmpty()) return "Тайников пока нет: найдите ПДА в теле НПС или в рейдовом ящике. Нужны известные необысканные ящики вне базы и аномалий, не ближе 96 м к входу.";
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < caches.size(); i++) {
            CompoundTag cache = caches.getCompound(i);
            lines.add("#" + (i + 1) + " " + BlockPos.of(cache.getLong("Cache")).toShortString()
                    + " | уровень: " + cache.getInt("Level") + " | наводок: " + RaidStashState.hints(cache)
                    + " | прочитан: " + cache.getBoolean("Revealed")
                    + " | найден: " + cache.getBoolean("Found"));
        }
        return String.join("; ", lines);
    }

    /** Administrative aid for the least hinted cache, or a fresh one when the raid has none yet. */
    public static ItemStack diagnosticPda(ServerPlayer player) {
        if (!AgropromRaid.isActive(player)) return ItemStack.EMPTY;
        tick(player);
        CompoundTag state = state(player);
        CompoundTag cache = RaidStashState.leastHinted(state);
        if (cache.isEmpty() && RaidStashState.caches(state).isEmpty()) {
            cache = prepareCache(player, BlockPos.of(state.getLong("Entry")), "");
        }
        if (cache.isEmpty()) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(ExampleMod.LOOT_PDA.get());
        RaidIntelData.recordLootSession(stack, state.getString("Session"));
        RaidIntelData.bind(stack, state.getString("Session"), cache.getString("Id"));
        RaidStashState.addHint(cache);
        return stack;
    }

    private static CompoundTag state(ServerPlayer player) {
        return player.getPersistentData().getCompound(ROOT);
    }
}
