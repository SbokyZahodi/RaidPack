package com.example.examplemod.extraction;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import com.example.examplemod.world.RaidLocations;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Removes dropped items from a finished raid, including in unloaded chunks. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RaidGroundLoot {
    private static final String ITEM_GENERATIONS = "project_y_ground_loot_generations";

    private RaidGroundLoot() { }

    public static void finish(ServerLevel level, RaidLocations.Location location) {
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        ZoneRegion boundary = regions.find(location.boundaryId()).orElse(null);
        if (boundary == null) return;
        ZoneRegion safe = regions.find(AgropromRaid.SAFE_ZONE_ID).orElse(null);
        Generations.get(level).advance(location.id());
        for (ItemEntity item : level.getEntities(EntityType.ITEM,
                candidate -> inField(level, candidate, boundary, safe))) {
            item.discard();
        }
    }

    @SubscribeEvent
    public static void onItemJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof ItemEntity item)) return;
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        ZoneRegion safe = regions.find(AgropromRaid.SAFE_ZONE_ID).orElse(null);
        CompoundTag stamps = item.getPersistentData().getCompound(ITEM_GENERATIONS);
        Generations generations = Generations.get(level);
        for (RaidLocations.Location location : RaidLocations.ALL) {
            ZoneRegion boundary = regions.find(location.boundaryId()).orElse(null);
            if (boundary == null || !inField(level, item, boundary, safe)) continue;
            long current = generations.current(location.id());
            // Old unmarked entities predate this feature and belong to generation zero.
            if (event.loadedFromDisk() && stamps.getLong(location.id()) < current) {
                event.setCanceled(true);
                return;
            }
            stamps.putLong(location.id(), current);
        }
        item.getPersistentData().put(ITEM_GENERATIONS, stamps);
    }

    private static boolean inField(ServerLevel level, ItemEntity item, ZoneRegion boundary, ZoneRegion safe) {
        String dimension = level.dimension().location().toString();
        return boundary.containsHorizontal(dimension, item.blockPosition())
                && (safe == null || !safe.containsHorizontal(dimension, item.blockPosition()));
    }

    public static final class Generations extends SavedData {
        private CompoundTag values = new CompoundTag();

        static Generations get(ServerLevel level) {
            return level.getServer().overworld().getDataStorage().computeIfAbsent(
                    Generations::load, Generations::new, "project_y_ground_loot_generations");
        }

        static Generations load(CompoundTag tag) {
            Generations data = new Generations();
            data.values = tag.copy();
            return data;
        }

        long current(String location) { return values.getLong(location); }

        void advance(String location) {
            values.putLong(location, current(location) + 1L);
            setDirty();
        }

        @Override public CompoundTag save(CompoundTag tag) { return values.copy(); }
    }
}
