package com.example.examplemod.decor;

import com.example.examplemod.Config;
import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.TradeLootContent;
import com.example.examplemod.item.CashRoublesItem;
import com.example.examplemod.medical.MedicalContent;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import com.mojang.logging.LogUtils;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;

/**
 * Random raid loot for Zcraft decorative crates.
 *
 * <p>Domain: raid rules live in {@code 03-project-y-extraction}
 * ({@code AgropromRaid}), this class is a shared storage primitive
 * (hence Core, next to {@link DecorCrateStorage}).
 * Zone id strings are duplicated so Core does not depend on the
 * extraction module: canonical constants are
 * {@code AgropromRaid.RAID_BOUNDARY_ID} and {@code AgropromRaid.SAFE_ZONE_ID}.</p>
 *
 * <p>Rules:</p>
 * <ul>
 *   <li>only decor crates from {@code Config.decorCrateBlocks} are filled;</li>
 *   <li>only inside {@code raid_boundary} (horizontal check, like the raid border);</li>
 *   <li>crates inside {@code safe_zone} are never touched;</li>
 *   <li>every raid start fully refills the crates (leftovers are overwritten).</li>
 * </ul>
 */
public final class RaidCrateLoot {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** Keep in sync with AgropromRaid.RAID_BOUNDARY_ID. */
    public static final String RAID_BOUNDARY_ID = "raid_boundary";
    /** Keep in sync with AgropromRaid.SAFE_ZONE_ID. */
    public static final String SAFE_ZONE_ID = "safe_zone";

    /** Cash roll chance per crate, 500-3000 roubles face value. */
    private static final double CASH_CHANCE = 0.45D;
    private static final int CASH_MIN = 500;
    private static final int CASH_MAX = 3_000;

    /** Medicine chance: bandage 60%, medkit 25%, army 12%, sci 3%. */
    private static final double MEDS_CHANCE = 0.40D;
    private static final double MEDS_BANDAGE = 0.60D;
    private static final double MEDS_MEDKIT = 0.85D;
    private static final double MEDS_ARMY = 0.97D;

    /** Random TaCZ ammo chance (10-36 rounds). */
    private static final double AMMO_CHANCE = 0.30D;
    private static final int AMMO_MIN = 10;
    private static final int AMMO_MAX = 36;

    /** Valuable loot-PDA chance. */
    private static final double PDA_CHANCE = 0.06D;

    /** Fence junk: always 1-2 stacks, 35% for a third one. */
    private static final double EXTRA_TRADE_LOOT_CHANCE = 0.35D;

    /**
     * Common calibres for crates: no gun context like in
     * {@code NpcLootTable}. Rare 40mm/RPG rounds are excluded.
     */
    private static final List<String> CRATE_AMMO_IDS = List.of(
            "tacz:9mm", "tacz:45acp", "tacz:22wmr", "tacz:12g",
            "tacz:357mag", "tacz:556x45", "tacz:762x39", "tacz:57x28",
            "tacz:58x42", "tacz:308", "tacz:792x57", "tacz:50ae");

    private RaidCrateLoot() {
    }

    /**
     * Bulk fill on raid start: scans only loaded chunks inside the boundary
     * box, then checks the polygon and the safe-zone exclusion. Crates stored
     * by previous sessions in chunks that are unloaded right now are reset
     * (contents and search history) so {@link #fillIfNeeded} refills them on
     * first open; without the reset the old search history would block the
     * lazy refill forever.
     *
     * @return crates prepared for the raid (filled now + rearmed for lazy
     *         refill), or -1 when {@code raid_boundary} is missing.
     */
    public static int fillOnRaidStart(ServerLevel level) {
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        Optional<ZoneRegion> boundary = regions.find(RAID_BOUNDARY_ID);
        if (boundary.isEmpty()) {
            LOGGER.warn("[RaidLoot] no region '{}', crates left as is", RAID_BOUNDARY_ID);
            return -1;
        }
        Optional<ZoneRegion> safeZone = regions.find(SAFE_ZONE_ID);
        ZoneRegion bounds = boundary.get();
        String dimensionId = level.dimension().location().toString();

        long started = System.nanoTime();
        int filled = 0;
        int skippedSafe = 0;

        int chunkMinX = Math.floorDiv(bounds.min().getX(), 16);
        int chunkMaxX = Math.floorDiv(bounds.max().getX(), 16);
        int chunkMinZ = Math.floorDiv(bounds.min().getZ(), 16);
        int chunkMaxZ = Math.floorDiv(bounds.max().getZ(), 16);
        int yFrom = Math.max(bounds.min().getY(), level.getMinBuildHeight());
        int yTo = Math.min(bounds.max().getY(), level.getMaxBuildHeight() - 1);

        DecorCrateStorage storage = DecorCrateStorage.get(level);

        // Ящики, сохранённые прошлыми сессиями (в том числе в сейчас
        // выгруженных чанках), сбрасываем по сохранённым позициям: старая
        // история обыска и старые остатки иначе навсегда блокируют
        // fillIfNeeded(). Загруженные ящики сразу перезаполнит скан ниже,
        // выгруженные дозаполнятся при первом открытии.
        int rearmed = 0;
        for (BlockPos pos : storage.storedPositions()) {
            if (safeZone.isPresent() && safeZone.get().contains(dimensionId, pos)) {
                continue;
            }
            if (!bounds.containsHorizontal(dimensionId, pos)) {
                continue;
            }
            ItemStackHandler handler = storage.getIfExists(pos);
            if (handler != null) {
                clearHandler(handler);
            }
            storage.clearSearchHistory(pos);
            if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
                rearmed++;
            }
        }

        for (int chunkX = chunkMinX; chunkX <= chunkMaxX; chunkX++) {
            for (int chunkZ = chunkMinZ; chunkZ <= chunkMaxZ; chunkZ++) {
                if (!level.hasChunk(chunkX, chunkZ)) {
                    continue;
                }
                int xFrom = Math.max(bounds.min().getX(), chunkX << 4);
                int xTo = Math.min(bounds.max().getX(), (chunkX << 4) + 15);
                int zFrom = Math.max(bounds.min().getZ(), chunkZ << 4);
                int zTo = Math.min(bounds.max().getZ(), (chunkZ << 4) + 15);
                for (int x = xFrom; x <= xTo; x++) {
                    for (int z = zFrom; z <= zTo; z++) {
                        for (int y = yFrom; y <= yTo; y++) {
                            BlockPos pos = new BlockPos(x, y, z);
                            BlockState state = level.getBlockState(pos);
                            if (!isLootCrate(state.getBlock())) {
                                continue;
                            }
                            if (safeZone.isPresent() && safeZone.get().contains(dimensionId, pos)) {
                                skippedSafe++;
                                continue;
                            }
                            if (!bounds.containsHorizontal(dimensionId, pos)) {
                                continue;
                            }
                            ItemStackHandler handler = storage.getOrCreate(pos);
                            clearHandler(handler);
                            storage.clearSearchHistory(pos);
                            fill(handler, level.random);
                            filled++;
                        }
                    }
                }
            }
        }

        long millis = (System.nanoTime() - started) / 1_000_000L;
        LOGGER.info("[RaidLoot] filled {} crates in loaded chunks, rearmed {} stored crates in {} ms (skipped {} in safe zone)",
                filled, rearmed, millis, skippedSafe);
        return filled + rearmed;
    }

    /**
     * Lazy fill on open: covers crates from chunks that were unloaded at raid
     * start. Only untouched empty crates inside the raid outside the safe zone
     * are filled; player storage and already searched crates are kept as is.
     *
     * @return {@code true} when the crate was filled by this call.
     */
    public static boolean fillIfNeeded(ServerLevel level, BlockPos pos) {
        if (!isLootCrate(level.getBlockState(pos).getBlock())) {
            return false;
        }
        if (!isRaidLootPos(level, pos)) {
            return false;
        }
        DecorCrateStorage storage = DecorCrateStorage.get(level);
        if (storage.hasHistory(pos) || !storage.isEmptyAt(pos)) {
            return false;
        }
        ItemStackHandler handler = storage.getOrCreate(pos);
        fill(handler, level.random);
        return true;
    }

    /** A crate takes part in raid loot: inside the boundary, outside safe zone. */
    public static boolean isRaidLootPos(ServerLevel level, BlockPos pos) {
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        Optional<ZoneRegion> boundary = regions.find(RAID_BOUNDARY_ID);
        if (boundary.isEmpty()) {
            return false;
        }
        String dimensionId = level.dimension().location().toString();
        Optional<ZoneRegion> safeZone = regions.find(SAFE_ZONE_ID);
        if (safeZone.isPresent() && safeZone.get().contains(dimensionId, pos)) {
            return false;
        }
        return boundary.get().containsHorizontal(dimensionId, pos);
    }

    /**
     * Rolls crate contents. The handler must be empty (the caller clears it).
     * Empty slots stay empty on purpose: loot is scattered across the 27 slots
     * instead of being stacked from the first one.
     */
    public static void fill(ItemStackHandler handler, RandomSource random) {
        int tradeCount = 1 + random.nextInt(2);
        if (random.nextDouble() < EXTRA_TRADE_LOOT_CHANCE) {
            tradeCount++;
        }
        for (int i = 0; i < tradeCount; i++) {
            placeScatter(handler, TradeLootContent.randomLoot(random), random);
        }
        if (random.nextDouble() < CASH_CHANCE) {
            int value = CASH_MIN + random.nextInt(CASH_MAX - CASH_MIN + 1);
            placeScatter(handler, CashRoublesItem.create(value), random);
        }
        if (random.nextDouble() < MEDS_CHANCE) {
            placeScatter(handler, rollMeds(random), random);
        }
        if (random.nextDouble() < AMMO_CHANCE) {
            placeScatter(handler, rollAmmo(random), random);
        }
        if (random.nextDouble() < PDA_CHANCE) {
            placeScatter(handler, new ItemStack(ExampleMod.LOOT_PDA.get()), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, rollMeds(random), random);
        }
    }

    private static ItemStack rollMeds(RandomSource random) {
        double roll = random.nextDouble();
        if (roll < MEDS_BANDAGE) {
            return new ItemStack(MedicalContent.BANDAGE.get(), 1 + random.nextInt(2));
        }
        if (roll < MEDS_MEDKIT) {
            return new ItemStack(MedicalContent.MEDKIT.get());
        }
        if (roll < MEDS_ARMY) {
            return new ItemStack(MedicalContent.ARMY_MEDKIT.get());
        }
        return new ItemStack(MedicalContent.SCI_MEDKIT.get());
    }

    private static ItemStack rollAmmo(RandomSource random) {
        String ammoId = CRATE_AMMO_IDS.get(random.nextInt(CRATE_AMMO_IDS.size()));
        int count = AMMO_MIN + random.nextInt(AMMO_MAX - AMMO_MIN + 1);
        ItemStack ammo = AmmoItemBuilder.create()
                .setId(new ResourceLocation(ammoId))
                .setCount(count)
                .build();
        if (ammo == null || ammo.isEmpty()) {
            return ItemStack.EMPTY;
        }
        if (ammo.getCount() > ammo.getMaxStackSize()) {
            ammo.setCount(ammo.getMaxStackSize());
        }
        return ammo;
    }

    /** Scattered placement: random empty slot first, then first-fit. */
    private static void placeScatter(ItemStackHandler handler, ItemStack stack, RandomSource random) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        int slots = handler.getSlots();
        for (int attempt = 0; attempt < 10; attempt++) {
            int slot = random.nextInt(slots);
            if (handler.getStackInSlot(slot).isEmpty()) {
                handler.setStackInSlot(slot, stack);
                return;
            }
        }
        for (int slot = 0; slot < slots; slot++) {
            if (handler.getStackInSlot(slot).isEmpty()) {
                handler.setStackInSlot(slot, stack);
                return;
            }
        }
    }

    private static boolean isEmpty(ItemStackHandler handler) {
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            if (!handler.getStackInSlot(slot).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static void clearHandler(ItemStackHandler handler) {
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            handler.setStackInSlot(slot, ItemStack.EMPTY);
        }
    }

    static boolean isLootCrate(Block block) {
        if (Config.decorCrateBlocks == null) {
            return false;
        }
        ResourceLocation name = ForgeRegistries.BLOCKS.getKey(block);
        return name != null && Config.decorCrateBlocks.contains(name.toString());
    }
}
