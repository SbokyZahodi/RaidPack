package com.example.examplemod.compat.zcraft;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Runtime helpers injected into ZCraft's {@code ModelShapeCache} to eliminate
 * {@code ConcurrentHashMap} bin-lock contention and quadratic shape unions.
 */
public final class ZcraftShapePerf {
    private ZcraftShapePerf() {
    }

    /**
     * Unifies already-optimized boxes via a balanced divide-and-conquer binary
     * tree instead of sequential left-fold {@code Shapes.joinUnoptimized} calls.
     */
    public static VoxelShape unionOptimizedBoxes(List<AABB> optimized) {
        if (optimized == null || optimized.isEmpty()) {
            return Shapes.empty();
        }
        int count = optimized.size();
        if (count == 1) {
            return Shapes.create(optimized.get(0));
        }
        return unionRange(optimized, 0, count).optimize();
    }

    private static VoxelShape unionRange(List<AABB> boxes, int start, int end) {
        int count = end - start;
        if (count == 1) {
            return Shapes.create(boxes.get(start));
        }
        if (count == 2) {
            return Shapes.joinUnoptimized(
                    Shapes.create(boxes.get(start)),
                    Shapes.create(boxes.get(start + 1)),
                    BooleanOp.OR);
        }
        int mid = (start + end) >>> 1;
        return Shapes.joinUnoptimized(
                unionRange(boxes, start, mid),
                unionRange(boxes, mid, end),
                BooleanOp.OR);
    }

    /**
     * Lock-free replacement for heavy {@code ConcurrentHashMap.computeIfAbsent}
     * calls so worker threads never hold bin locks across shape builds or table
     * resizes.
     */
    public static <K, V> V getOrComputeLockFree(Map<K, V> cache, K key, Function<? super K, ? extends V> builder) {
        V existing = cache.get(key);
        if (existing != null) {
            return existing;
        }
        V built = builder.apply(key);
        if (built == null) {
            return null;
        }
        V raced = cache.putIfAbsent(key, built);
        return raced != null ? raced : built;
    }
}
