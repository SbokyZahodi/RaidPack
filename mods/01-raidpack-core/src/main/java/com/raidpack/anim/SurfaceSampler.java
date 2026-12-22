package com.raidpack.anim;

import com.raidpack.anim.AnimMath.Vec3d;

/**
 * Pure terrain query contract decoupling the animation core from Minecraft {@code Level}.
 * Offline unit tests provide analytical ramps/stairs/walls; the game client queries
 * real block collision {@code VoxelShape} heights around each foot.
 */
@FunctionalInterface
public interface SurfaceSampler {
    SurfaceSampler FLAT = (x, z, refY) -> new SurfaceSample(0.0, Vec3d.UP);

    record SurfaceSample(double height, Vec3d normal) {
    }

    SurfaceSample sample(double x, double z, double refY);

    default double heightAt(double x, double z, double refY) {
        return sample(x, z, refY).height();
    }

    default double maxHeightAlongSegment(double x0, double z0, double x1, double z1, double refY, int steps) {
        double maxH = Double.NEGATIVE_INFINITY;
        int n = Math.max(1, steps);
        for (int i = 0; i <= n; i++) {
            double t = (double) i / n;
            double h = heightAt(x0 + (x1 - x0) * t, z0 + (z1 - z0) * t, refY);
            if (h > maxH) {
                maxH = h;
            }
        }
        return maxH;
    }
}
