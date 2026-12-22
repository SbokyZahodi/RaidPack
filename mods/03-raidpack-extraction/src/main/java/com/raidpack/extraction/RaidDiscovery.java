package com.raidpack.extraction;

import com.raidpack.ExampleMod;
import com.raidpack.content.discovery.DiscoveryStashLoot;
import com.raidpack.content.discovery.RaidIntelData;
import com.raidpack.decor.DecorCrateStorage;
import com.raidpack.decor.RaidCrateLoot;
import com.raidpack.discovery.RaidIntelRules;
import com.raidpack.discovery.api.RaidIntelEvent;
import com.raidpack.inventory.ProjectYInventoryMenu;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.ProjectYNotifications;
import com.raidpack.network.SyncRaidIntelPacket;
import com.raidpack.pda.QuestLocation;
import com.raidpack.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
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

    public static String activeSession(ServerPlayer player) {
        if (player == null || !AgropromRaid.isActive(player)) return "";
        return state(player).getString("Session");
    }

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
                        || com.raidpack.ai.events.RaidEventDirector.isHotZoneStash(level, pos)
                        || com.raidpack.content.structures.VaultRoomBounds.contains(pos)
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
                var block = level.getBlockState(pos).getBlock();
                if (!RaidCrateLoot.isLootCrate(block) || RaidCrateLoot.isVaultSafe(block)) continue;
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
            case NEW -> {
                BlockPos origin = npc ? RaidIntelData.source(stack) : BlockPos.of(state.getLong("Entry"));
                cache = prepareTrapCache(player, origin, sourceId);
                if (cache.isEmpty()) cache = prepareCache(player, origin, sourceId);
            }
            default -> cache = new CompoundTag();
        }
        if (cache.isEmpty()) cache = RaidStashState.leastHinted(state);
        if (!cache.isEmpty()) {
            RaidIntelData.bind(stack, state.getString("Session"), cache.getString("Id"));
            RaidStashState.addHint(cache);
            RaidStashState.bindSource(state, sourceId, cache.getString("Id"));
        }
    }

    private static CompoundTag prepareTrapCache(ServerPlayer player, BlockPos origin, String sourceId) {
        if (!com.raidpack.ai.events.BanditAmbushDirector.canStageFromDiscovery(player)
                || !com.raidpack.ai.events.BanditAmbushRules.rollTrap(player.serverLevel().random.nextInt(10_000))) {
            return new CompoundTag();
        }
        var staged = com.raidpack.ai.events.BanditAmbushDirector.stageFromDiscovery(player, origin);
        if (staged == null) return new CompoundTag();
        return addTrapCache(player, staged.cacheId(), sourceId, staged.anchor(), staged.areaX(), staged.areaZ());
    }

    private static CompoundTag addTrapCache(ServerPlayer player, String cacheId, String sourceId,
                                            BlockPos anchor, int areaX, int areaZ) {
        CompoundTag state = state(player);
        if (state.getString("Session").isBlank() || !RaidStashState.canAdd(state)) return new CompoundTag();
        QuestLocation location = QuestLocation.fromId(AgropromRaid.location(player).id());
        CompoundTag cache = new CompoundTag();
        cache.putString("Id", cacheId);
        cache.putString("SourceId", sourceId);
        cache.putLong("Cache", anchor.asLong());
        cache.putInt("AreaX", areaX);
        cache.putInt("AreaZ", areaZ);
        cache.putInt("Level", location.level());
        cache.putBoolean("Trap", true);
        cache.putBoolean("Triggered", false);
        RaidStashState.caches(state).add(cache);
        sync(player);
        return cache;
    }

    /** Registers a command-spawned bandit ambush as an indistinguishable stash lead. */
    public static boolean registerTrapCache(ServerPlayer player, String cacheId,
                                            BlockPos anchor, int areaX, int areaZ) {
        if (!AgropromRaid.isActive(player)) return false;
        return !addTrapCache(player, cacheId, "", anchor, areaX, areaZ).isEmpty();
    }

    /** Builds a loot PDA bound to an existing ambush trap cache. */
    public static ItemStack createTrapPda(ServerPlayer player, String cacheId) {
        if (!AgropromRaid.isActive(player)) return ItemStack.EMPTY;
        CompoundTag state = state(player);
        CompoundTag cache = RaidStashState.find(state, cacheId);
        if (cache.isEmpty() || !cache.getBoolean("Trap")) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(ExampleMod.LOOT_PDA.get());
        RaidIntelData.recordLootSession(stack, state.getString("Session"));
        RaidIntelData.bind(stack, state.getString("Session"), cacheId);
        RaidStashState.addHint(cache);
        return stack;
    }

    /** Hides the fake stash search circle once the bandits spring or lose the ambush. */
    public static void markTrapTriggered(ServerPlayer player, String cacheId) {
        if (player == null || cacheId == null || cacheId.isBlank()) return;
        CompoundTag state = state(player);
        CompoundTag cache = RaidStashState.find(state, cacheId);
        if (cache.isEmpty() || !cache.getBoolean("Trap") || cache.getBoolean("Triggered")) return;
        cache.putBoolean("Triggered", true);
        sync(player);
    }

    @SubscribeEvent
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !AgropromRaid.isActive(player)
                || !(event.getContainer() instanceof ProjectYInventoryMenu menu)
                || !menu.hasLootContainer()) return;
        tick(player);
        com.raidpack.ai.events.RaidEventDirector.onLootContainerOpened(player);
        // Exploration can register unknown crates; retry only the existing, unbound PDAs.
        for (int index = 0; index < menu.slots.size(); index++) {
            var slot = menu.getSlot(index);
            if (slot.getItem().is(ExampleMod.LOOT_PDA.get())) {
                if (RaidIntelData.isHotZone(slot.getItem())) {
                    com.raidpack.ai.events.RaidEventDirector.syncHotZonePdaState(player, slot.getItem());
                } else {
                    bind(player, slot.getItem());
                }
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
        if (RaidIntelData.isHotZone(stack)) {
            com.raidpack.ai.events.RaidEventDirector.readHotZoneIntel(player, stack);
            return;
        }
        CompoundTag state = state(player);
        CompoundTag cache = RaidStashState.find(state, RaidIntelData.cacheId(stack));
        RaidIntelRules.Status status = RaidIntelRules.status(RaidIntelData.session(stack),
                AgropromRaid.isActive(player) ? state.getString("Session") : "",
                RaidIntelData.isRead(stack), cache.getBoolean("Found"));
        if (status == RaidIntelRules.Status.EXPIRED || cache.isEmpty()
                || !state.getString("Dimension").equals(player.serverLevel().dimension().location().toString())) {
            ProjectYNotifications.event(player, com.raidpack.network.ShowNotificationPacket.Kind.MAP, Component.translatable("raid.raidpack.intel_expired"));
            return;
        }
        tick(player);
        if (cache.getBoolean("Found")) {
            ProjectYNotifications.event(player, com.raidpack.network.ShowNotificationPacket.Kind.STASH, Component.translatable("raid.raidpack.stash_already_looted"));
            return;
        }
        if (cache.getBoolean("Trap") && cache.getBoolean("Triggered")) {
            RaidIntelData.markRead(stack);
            return;
        }
        boolean alreadyKnown = cache.getBoolean("Revealed");
        cache.putBoolean("Revealed", true);
        RaidIntelData.markRead(stack);
        sync(player);
        if (!alreadyKnown) {
            ProjectYNotifications.event(player, com.raidpack.network.ShowNotificationPacket.Kind.STASH,
                    Component.translatable("raid.raidpack.intel_received"));
        }
        if (cache.getBoolean("Trap")) {
            com.raidpack.ai.events.BanditAmbushDirector.onTrapRevealed(player, cache.getString("Id"));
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
            if (cache.getBoolean("Found") || cache.getBoolean("Trap")) continue;
            BlockPos pos = BlockPos.of(cache.getLong("Cache"));
            boolean destroyed = level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
                    && !RaidCrateLoot.isLootCrate(level.getBlockState(pos).getBlock());
            if (storage.hasHistory(pos) || destroyed || storage.isEmptyAt(pos)) {
                cache.putBoolean("Found", true);
                changed = true;
                if (cache.getBoolean("Revealed") && !destroyed) {
                    com.raidpack.achievement.ProjectYAchievements.onTipStashOpened(player);
                }
                if (cache.getBoolean("Revealed") && destroyed) {
                    ProjectYNotifications.event(player, com.raidpack.network.ShowNotificationPacket.Kind.STASH,
                            Component.translatable("raid.raidpack.stash_gone"));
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
                CompoundTag cache = caches.getCompound(i);
                if (cache.getBoolean("Trap")) continue;
                DiscoveryStashLoot.removeRemaining(DecorCrateStorage.get(level)
                        .getIfExists(BlockPos.of(cache.getLong("Cache"))), state.getString("Session"));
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
            boolean visible = cache.getBoolean("Revealed") && !cache.getBoolean("Found") && !cache.getBoolean("Triggered");
            views.add(new SyncRaidIntelPacket.CacheView(cache.getString("Id"),
                    visible ? cache.getInt("AreaX") : 0, visible ? cache.getInt("AreaZ") : 0,
                    visible ? RaidIntelRules.SEARCH_RADIUS : 0, cache.getBoolean("Found"), cache.getInt("Level")));
        }
        ModNetworking.sendToPlayer(player, new SyncRaidIntelPacket(state.getString("Session"),
                state.getString("Dimension"), views));
    }

    public static Component diagnostic(ServerPlayer player) {
        if (!AgropromRaid.isActive(player)) {
            return Component.translatable("command.raidpack.no_active_raid");
        }
        ListTag caches = RaidStashState.caches(state(player));
        if (caches.isEmpty()) {
            return Component.translatable("raid.raidpack.intel_no_caches");
        }
        net.minecraft.network.chat.MutableComponent result = Component.empty();
        for (int i = 0; i < caches.size(); i++) {
            CompoundTag cache = caches.getCompound(i);
            if (i > 0) result.append("; ");
            result.append(Component.translatable("raid.raidpack.intel_cache_line",
                    i + 1, BlockPos.of(cache.getLong("Cache")).toShortString(),
                    cache.getInt("Level"), RaidStashState.hints(cache),
                    cache.getBoolean("Revealed"), cache.getBoolean("Found")));
        }
        return result;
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
