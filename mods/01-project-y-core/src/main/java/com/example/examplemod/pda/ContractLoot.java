package com.example.examplemod.pda;

import com.example.examplemod.world.RaidLocations;
import com.example.examplemod.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** Provenance for Svalka orders. Player storage and ordinary pickups cannot mint it. */
public final class ContractLoot {
    private static final String SVALKA_LOOT = "project_y_svalka_loot";
    private static final int FOUND = 1;
    private static final int EXTRACTED = 2;

    private ContractLoot() { }

    public static boolean insideSvalka(ServerLevel level, BlockPos position) {
        String dimension = level.dimension().location().toString();
        return ZoneRegionStore.get(level).find(RaidLocations.SVALKA.boundaryId())
                .filter(zone -> zone.containsHorizontal(dimension, position)).isPresent();
    }

    public static void markFound(ItemStack stack) {
        if (!stack.isEmpty() && !sourcedOnSvalka(stack)) stack.getOrCreateTag().putInt(SVALKA_LOOT, FOUND);
    }

    /** Called only for the marked haul of a successful Svalka evacuation. */
    public static void markExtracted(ItemStack stack) {
        if (sourcedOnSvalka(stack)) stack.getOrCreateTag().putInt(SVALKA_LOOT, EXTRACTED);
    }

    public static boolean sourcedOnSvalka(ItemStack stack) {
        if (!stack.hasTag()) return false;
        int state = stack.getTag().getInt(SVALKA_LOOT);
        return state == FOUND || state == EXTRACTED;
    }

    public static boolean canSubmit(ItemStack stack, int tier) {
        return tier < 2 || stack.hasTag() && stack.getTag().getInt(SVALKA_LOOT) == EXTRACTED;
    }
}
