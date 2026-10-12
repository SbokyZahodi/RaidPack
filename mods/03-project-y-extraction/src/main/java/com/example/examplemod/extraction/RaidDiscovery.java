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
import com.example.examplemod.region.ZoneRegionStore;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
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
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** One optional, finite discovery per raid. State and exact coordinates stay on the server. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class RaidDiscovery {
    private static final String ROOT = "project_y_raid_discovery";
    private static final int MIN_DISTANCE = 96;
    private static final int MAX_CANDIDATES = 32;
    private static final int MAX_CHUNK_LOADS = 2;

    private RaidDiscovery() { }

    public static void begin(ServerPlayer player, BlockPos entry) {
        finish(player);
        CompoundTag state = new CompoundTag();
        state.putString("Session", UUID.randomUUID().toString());
        state.putString("Dimension", player.serverLevel().dimension().location().toString());
        state.putLong("Entry", entry.asLong());
        player.getPersistentData().put(ROOT, state);
        prepareCache(player);
        // RaidCrateLoot rolled these stacks before raid activation. Only freshly
        // refilled, loaded raid crates are annotated; owned PDAs are never rebound.
        ServerLevel level = player.serverLevel();
        DecorCrateStorage storage = DecorCrateStorage.get(level);
        for (BlockPos pos : storage.storedPositions()) {
            if (level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
                    && RaidCrateLoot.isRaidLootPos(level, pos)
                    && (!state.getBoolean("HasCache") || pos.asLong() != state.getLong("Cache"))) {
                RaidIntelEvent.annotateContents(level, storage.getIfExists(pos));
            }
        }
        sync(player);
    }

    /** Uses known real crates and loads at most two known crate chunks per attempt. */
    private static boolean prepareCache(ServerPlayer player) {
        CompoundTag state = state(player);
        if (state.getBoolean("HasCache")) return true;
        if (state.getString("Session").isBlank()) return false;
        ServerLevel level = player.serverLevel();
        DecorCrateStorage storage = DecorCrateStorage.get(level);
        String dimension = level.dimension().location().toString();
        BlockPos entry = BlockPos.of(state.getLong("Entry"));
        List<BlockPos> candidates = new ArrayList<>();
        for (BlockPos pos : storage.storedPositions()) {
            long dx = (long) pos.getX() - entry.getX();
            long dz = (long) pos.getZ() - entry.getZ();
            if (dx * dx + dz * dz < (long) MIN_DISTANCE * MIN_DISTANCE
                    || storage.hasHistory(pos) || !RaidCrateLoot.isRaidLootPos(level, pos)) continue;
            boolean protectedArea = ZoneRegionStore.get(level).all().stream().anyMatch(region ->
                    (region.type().equals("extraction") || region.type().startsWith("anomaly"))
                            && region.containsHorizontal(dimension, pos));
            if (!protectedArea) candidates.add(pos);
        }
        Collections.shuffle(candidates, new Random(level.random.nextLong()));
        // Prefer already loaded crates; the shuffle retains variety within each tier.
        candidates.sort(Comparator.comparing(pos ->
                !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)));
        int chunkLoads = 0;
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
                    state.getString("Session"))) continue;
            RaidIntelRules.SearchArea area = RaidIntelRules.searchArea(pos.getX(), pos.getZ(),
                    level.random.nextDouble() * Math.PI * 2, 16 + level.random.nextInt(15));
            state.putBoolean("HasCache", true);
            state.putLong("Cache", pos.asLong());
            state.putInt("AreaX", area.x());
            state.putInt("AreaZ", area.z());
            LogUtils.getLogger().info("[RaidIntel] optional cache prepared for {}", player.getUUID());
            return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void onLootGenerated(RaidIntelEvent.LootGenerated event) {
        // The project has one player/raid. Nothing generated at the base or in
        // another dimension acquires a discovery, and existing intel never rerolls.
        for (ServerPlayer player : event.level.players()) {
            CompoundTag state = state(player);
            if (!AgropromRaid.isActive(player) || state.getString("Session").isBlank()) continue;
            RaidIntelData.recordLootSession(event.stack, state.getString("Session"));
            if (state.getBoolean("HasCache") && !state.getBoolean("Found")
                    && RaidIntelData.lootSession(event.stack).equals(state.getString("Session"))) {
                RaidIntelData.bind(event.stack, state.getString("Session"));
            }
            return;
        }
    }

    @SubscribeEvent
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !AgropromRaid.isActive(player)
                || !(event.getContainer() instanceof ProjectYInventoryMenu menu)
                || !menu.hasLootContainer()) return;
        // A first-ever raid may not know any distant crates yet. Retry when
        // exploration has populated the crate registry, before issuing a clue.
        if (!state(player).getBoolean("HasCache")) prepareCache(player);
        tick(player);
        CompoundTag state = state(player);
        if (!state.getBoolean("HasCache") || state.getBoolean("Found")) return;
        for (int index = menu.getLootSlotStart(); index < menu.slots.size(); index++) {
            var slot = menu.getSlot(index);
            ItemStack stack = slot.getItem();
            if (stack.is(ExampleMod.LOOT_PDA.get())
                    && RaidIntelData.lootSession(stack).equals(state.getString("Session"))) {
                RaidIntelData.bind(stack, state.getString("Session"));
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
        if (event.getEntity() instanceof ServerPlayer player) {
            read(player, event.getItemStack());
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    private static void read(ServerPlayer player, ItemStack stack) {
        if (!RaidIntelData.hasIntel(stack)) return;
        CompoundTag state = state(player);
        RaidIntelRules.Status status = RaidIntelRules.status(RaidIntelData.session(stack),
                AgropromRaid.isActive(player) ? state.getString("Session") : "",
                RaidIntelData.isRead(stack), state.getBoolean("Found"));
        if (status == RaidIntelRules.Status.EXPIRED || !state.getBoolean("HasCache")
                || !state.getString("Dimension").equals(
                        player.serverLevel().dimension().location().toString())) {
            ProjectYNotifications.notify(player, "Запись устарела. Эта наводка относилась к другому рейду.");
            return;
        }
        tick(player);
        if (state.getBoolean("Found")) {
            ProjectYNotifications.notify(player, "Тайник из этой записи уже обыскан или недоступен.");
            return;
        }
        boolean alreadyKnown = state.getBoolean("Revealed");
        state.putBoolean("Revealed", true);
        RaidIntelData.markRead(stack);
        sync(player);
        ProjectYNotifications.notify(player, alreadyKnown
                ? "Эта запись указывает на уже известный тайник. Область поиска остаётся на карте."
                : "Запись о тайнике прочитана. На карте отмечена область радиусом 40 м. Ищите лутовый ящик.");
    }

    public static void tick(ServerPlayer player) {
        CompoundTag state = state(player);
        if (!state.getBoolean("HasCache") || state.getBoolean("Found")) return;
        if (!state.getString("Dimension").equals(
                player.serverLevel().dimension().location().toString())) return;
        ServerLevel level = player.serverLevel();
        BlockPos cache = BlockPos.of(state.getLong("Cache"));
        DecorCrateStorage storage = DecorCrateStorage.get(level);
        boolean destroyed = level.hasChunk(cache.getX() >> 4, cache.getZ() >> 4)
                && !RaidCrateLoot.isLootCrate(level.getBlockState(cache).getBlock());
        if (storage.hasHistory(cache) || destroyed || storage.isEmptyAt(cache)) {
            state.putBoolean("Found", true);
            sync(player);
            if (state.getBoolean("Revealed")) {
                ProjectYNotifications.notify(player, destroyed
                        ? "Тайник больше недоступен. Область поиска снята с карты."
                        : "Тайник найден. Область поиска снята с карты — заберите нужную добычу.");
            }
        }
    }

    public static void finish(ServerPlayer player) {
        CompoundTag state = state(player);
        if (state.getBoolean("HasCache")) {
            // Storage can be cleaned even when the physical crate chunk is unloaded.
            for (ServerLevel level : player.serverLevel().getServer().getAllLevels()) {
                if (level.dimension().location().toString().equals(state.getString("Dimension"))) {
                    DiscoveryStashLoot.removeRemaining(DecorCrateStorage.get(level)
                            .getIfExists(BlockPos.of(state.getLong("Cache"))), state.getString("Session"));
                }
            }
        }
        player.getPersistentData().remove(ROOT);
        ModNetworking.sendToPlayer(player, SyncRaidIntelPacket.empty());
    }

    public static void sync(ServerPlayer player) {
        CompoundTag state = state(player);
        boolean visible = state.getBoolean("Revealed") && !state.getBoolean("Found");
        ModNetworking.sendToPlayer(player, new SyncRaidIntelPacket(state.getString("Session"),
                state.getString("Dimension"), visible ? state.getInt("AreaX") : 0,
                visible ? state.getInt("AreaZ") : 0, visible ? RaidIntelRules.SEARCH_RADIUS : 0,
                state.getBoolean("Found")));
    }

    public static String diagnostic(ServerPlayer player) {
        CompoundTag state = state(player);
        if (!AgropromRaid.isActive(player)) return "Активного рейда нет.";
        if (!state.getBoolean("HasCache")) return "Подходящий тайник не найден: нужны известные ящики вне базы и аномалий, не ближе 96 м к входу.";
        BlockPos cache = BlockPos.of(state.getLong("Cache"));
        return "Тайник: " + cache.toShortString() + " | прочитан: " + state.getBoolean("Revealed")
                + " | найден: " + state.getBoolean("Found");
    }

    /** Administrative aid: issues a PDA for the already prepared cache; creates no new reward. */
    public static ItemStack diagnosticPda(ServerPlayer player) {
        if (!AgropromRaid.isActive(player)) return ItemStack.EMPTY;
        if (!state(player).getBoolean("HasCache")) prepareCache(player);
        tick(player);
        if (!state(player).getBoolean("HasCache") || state(player).getBoolean("Found")) return ItemStack.EMPTY;
        return RaidIntelEvent.createPda(player.serverLevel());
    }

    private static CompoundTag state(ServerPlayer player) {
        return player.getPersistentData().getCompound(ROOT);
    }
}
