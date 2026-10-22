package com.example.examplemod.ai.awareness;

import net.minecraft.world.phys.Vec3;
import java.util.function.Predicate;

/** Foliage conceals after a short stretch; it never changes projectile collision. */
final class VegetationOcclusion {
    private static final double SAMPLE_SPACING = .2;
    private static final double CONCEALMENT_DEPTH = .75;

    private VegetationOcclusion() {}

    static boolean clear(Vec3 from, Vec3 to, Predicate<Vec3> vegetation) {
        double length = from.distanceTo(to);
        int samples = Math.max(1, (int) Math.ceil(length / SAMPLE_SPACING));
        double step = length / samples;
        double covered = 0;
        for (int i = 0; i < samples; i++) {
            // Midpoints include cover around either participant without sampling past them.
            if (vegetation.test(from.lerp(to, (i + .5) / samples))) {
                covered += step;
                if (covered >= CONCEALMENT_DEPTH) return false;
            }
        }
        return true;
    }
}
