package com.example.examplemod.compat.zcraft;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Verifies balanced VoxelShape union equivalence and nested/concurrent lock-free caching. */
public final class ZcraftShapePerfTest {
    public static void main(String[] args) throws Exception {
        List<AABB> boxes = new ArrayList<>();
        for (int x = 0; x < 16; x += 2) {
            for (int y = 0; y < 16; y += 2) {
                for (int z = 0; z < 16; z += 4) {
                    boxes.add(new AABB(x / 16.0, y / 16.0, z / 16.0,
                            (x + 1) / 16.0, (y + 1) / 16.0, (z + 2) / 16.0));
                }
            }
        }

        VoxelShape linear = Shapes.empty();
        for (AABB box : boxes) {
            linear = Shapes.joinUnoptimized(linear, Shapes.create(box), BooleanOp.OR);
        }
        linear = linear.optimize();

        VoxelShape binary = ZcraftShapePerf.unionOptimizedBoxes(boxes);
        if (Shapes.joinIsNotEmpty(linear, binary, BooleanOp.NOT_SAME)) {
            throw new AssertionError("Balanced union differs geometrically from sequential union");
        }
        if (!ZcraftShapePerf.unionOptimizedBoxes(List.of()).isEmpty()) {
            throw new AssertionError("Empty box list must produce empty VoxelShape");
        }

        Map<String, String> outer = new ConcurrentHashMap<>();
        Map<String, String> inner = new ConcurrentHashMap<>();
        String recursive = ZcraftShapePerf.getOrComputeLockFree(outer, "parent", key -> {
            String nested = ZcraftShapePerf.getOrComputeLockFree(outer, "sibling", k -> "leaf");
            String other = ZcraftShapePerf.getOrComputeLockFree(inner, "child", k -> nested + ":inner");
            return key + "=" + other;
        });
        if (!"parent=leaf:inner".equals(recursive)) {
            throw new AssertionError("Unexpected nested lock-free value: " + recursive);
        }

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        Map<Integer, String> shared = new ConcurrentHashMap<>();
        for (int t = 0; t < 4; t++) {
            final int worker = t;
            futures.add(pool.submit(() -> {
                gate.await();
                for (int i = 0; i < 200; i++) {
                    int key = (worker * 17 + i) % 64;
                    String value = ZcraftShapePerf.getOrComputeLockFree(shared, key, k -> "v" + k);
                    if (!("v" + key).equals(value)) {
                        throw new AssertionError("Mismatched concurrent value for " + key + ": " + value);
                    }
                }
                return null;
            }));
        }
        gate.countDown();
        for (Future<?> future : futures) {
            future.get(10, TimeUnit.SECONDS);
        }
        pool.shutdownNow();
        System.out.println("ZCraft shape perf helper tests passed.");
    }
}
