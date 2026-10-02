package com.example.examplemod.anomalies;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

/** Durable ownership of temporary lights, including cleanup in unloaded chunks. */
public final class AnomalyLightStore extends SavedData {
    private final Set<BlockPos> positions = new HashSet<>();

    public static AnomalyLightStore get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                AnomalyLightStore::load, AnomalyLightStore::new, "project_y_anomaly_lights");
    }

    public static AnomalyLightStore load(CompoundTag tag) {
        AnomalyLightStore store = new AnomalyLightStore();
        for (long pos : tag.getLongArray("positions")) {
            store.positions.add(BlockPos.of(pos));
        }
        return store;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putLongArray("positions", positions.stream().mapToLong(BlockPos::asLong).toArray());
        return tag;
    }

    public boolean owns(BlockPos pos) {
        return positions.contains(pos);
    }

    public void remember(BlockPos pos) {
        if (positions.add(pos.immutable())) {
            setDirty();
        }
    }

    /** Never load a chunk just to clean it; retain its coordinates until it returns. */
    public void cleanup(ServerLevel level, Set<BlockPos> active) {
        cleanup(active, level::isLoaded, pos -> {
            var state = level.getBlockState(pos);
            if (!state.is(Blocks.LIGHT)) {
                return true;
            }
            var replacement = state.getValue(LightBlock.WATERLOGGED)
                    ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
            return level.setBlock(pos, replacement, 3);
        });
    }

    /** Cleanup policy can be verified without starting a game or loading chunks. */
    void cleanup(Set<BlockPos> active, Predicate<BlockPos> loaded, Predicate<BlockPos> clear) {
        var iterator = positions.iterator();
        while (iterator.hasNext()) {
            BlockPos pos = iterator.next();
            if (active.contains(pos) || !loaded.test(pos)) {
                continue;
            }
            if (!clear.test(pos)) {
                continue;
            }
            iterator.remove();
            setDirty();
        }
    }
}
