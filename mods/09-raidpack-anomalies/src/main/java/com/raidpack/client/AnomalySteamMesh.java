package com.raidpack.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import java.util.function.DoubleBinaryOperator;

/** Overlapping condensation wisps, shaded continuously instead of using smoke sprites. */
final class AnomalySteamMesh {
    private AnomalySteamMesh() { }

    static void idle(VertexConsumer mesh, Matrix4f pose, Vec3 camera,
                     double time, long seed, float fade, DoubleBinaryOperator terrain) {
        idle(mesh, pose, camera, time, seed, fade, terrain, 40);
    }

    static void idle(VertexConsumer mesh, Matrix4f pose, Vec3 camera,
                     double time, long seed, float fade, DoubleBinaryOperator terrain, int steps) {
        if (fade <= 0.0F) {
            return;
        }
        double phase = Math.floorMod(seed, 997) * Math.PI * 2 / 997;
        int veilCount = AnomalyRenderBudget.steamVeilCount(steps);
        int ventCount = AnomalyRenderBudget.steamVentCount(steps);
        int wispsPerVent = AnomalyRenderBudget.steamWispsPerVent(steps);
        double sizeBoost = steps >= 40 ? 1.0 : steps >= 24 ? 1.15 : steps >= 16 ? 1.28 : 1.42;
        double alphaBoost = steps >= 40 ? 1.0 : steps >= 24 ? 1.12 : steps >= 16 ? 1.22 : 1.32;
        int veilAlpha = Math.min(60, (int) (fade * 34 * alphaBoost));
        // A low connected veil links the rising vents across the dangerous footprint.
        for (int i = 0; i < veilCount; i++) {
            double a = phase + i * 2.399963;
            double r = i == 0 ? 0 : 0.46 + 0.10 * Math.sin(i * 3.7);
            double x = Math.cos(a) * r, z = Math.sin(a) * r;
            cloud(mesh, pose, camera.x, camera.y, camera.z, x, 0.09 + terrain.applyAsDouble(x, z), z,
                    0.37 * sizeBoost, 0.15 * sizeBoost, veilAlpha, i, 194, 206, 208);
        }
        // Each vent contains overlapping wisps along one continuous rising path.
        double ventAngleStep = Math.PI * 2 / ventCount;
        double t120 = time * Math.PI / 120;
        double t160 = time * Math.PI / 160;
        for (int vent = 0; vent < ventCount; vent++) {
            double angle = phase + vent * ventAngleStep;
            double radius = vent == 0 ? 0 : 0.36;
            double bx = Math.cos(angle) * radius, bz = Math.sin(angle) * radius;
            double ground = terrain.applyAsDouble(bx, bz);
            for (int wisp = 0; wisp < wispsPerVent; wisp++) {
                double rise = cycle(time, vent, wisp, wispsPerVent);
                double drift = Math.sin(t120 + angle + rise * 4);
                double x = bx + drift * rise * 0.13;
                double z = bz + Math.cos(t160 + angle + rise * 3) * rise * 0.10;
                double life = Math.sin(Math.PI * rise);
                int wispAlpha = Math.min(65, (int) (fade * life * 58 * alphaBoost));
                cloud(mesh, pose, camera.x, camera.y, camera.z, x, ground + 0.04 + rise * 0.65, z,
                        (0.12 + rise * 0.19) * sizeBoost, (0.11 + rise * 0.12) * sizeBoost,
                        wispAlpha, 10 + vent * 9 + wisp, 194, 206, 208);
            }
        }
    }

    static double cycle(double time, int vent, int wisp) {
        return cycle(time, vent, wisp, 9);
    }

    private static double cycle(double time, int vent, int wisp, int wispsPerVent) {
        double value = time / 120 + vent * 0.173 + wisp / (double) wispsPerVent;
        return value - Math.floor(value);
    }

    /** Low acid vapor, composited after shader packs without touching scene depth. */
    static void kissel(VertexConsumer mesh, Matrix4f pose, Vec3 camera,
                       double time, long seed, float fade, DoubleBinaryOperator terrain) {
        if (fade <= 0) return;
        double phase = Math.floorMod(seed, 997) * Math.PI * 2 / 997;
        for (int vent = 0; vent < 6; vent++) {
            double angle = phase + vent * 2.399963;
            double radius = 0.22 + (vent % 3) * 0.19;
            double bx = Math.cos(angle) * radius, bz = Math.sin(angle) * radius;
            for (int wisp = 0; wisp < 3; wisp++) {
                double rise = cycle(time, vent, wisp * 3);
                double sway = time * Math.PI / 120 + angle;
                double x = bx + Math.sin(sway + rise * 3) * rise * 0.08;
                double z = bz + Math.cos(sway + rise * 3) * rise * 0.08;
                double life = Math.pow(Math.sin(Math.PI * rise), 2);
                cloud(mesh, pose, camera.x, camera.y, camera.z, x, terrain.applyAsDouble(x, z) + 0.07 + rise * 0.16, z,
                        0.11 + rise * 0.09, 0.045 + rise * 0.025,
                        (int) (fade * life * 44), vent * 3 + wisp, 126, 160, 62);
            }
        }
    }

    static void burst(VertexConsumer mesh, Matrix4f pose, Vec3 camera, float age, long seed) {
        float envelope = (float) Math.sin(Math.PI * Math.max(0, Math.min(1, age)));
        double phase = Math.floorMod(seed, 997) * Math.PI * 2 / 997;
        for (int vent = 0; vent < 7; vent++) {
            double a = phase + vent * 2.399963;
            double radius = 0.14 + age * 0.4;
            for (int layer = 0; layer < 5; layer++) {
                double y = 0.06 + layer * 0.18 + age * (0.3 + layer * 0.12);
                cloud(mesh, pose, camera.x, camera.y, camera.z, Math.cos(a) * radius, y, Math.sin(a) * radius,
                        0.18 + age * 0.24, 0.22 + age * 0.18,
                        (int) (envelope * (65 - layer * 7)), vent * 5 + layer, 194, 206, 208);
            }
        }
    }

    /** Thin rising idle smoke thread for Burner, composited after shader packs without depth writes. */
    static void zharkaIdle(VertexConsumer mesh, Matrix4f pose, Vec3 camera,
                           double time, long seed, float fade, DoubleBinaryOperator terrain) {
        zharkaIdle(mesh, pose, camera, time, seed, fade, terrain, 40);
    }

    static void zharkaIdle(VertexConsumer mesh, Matrix4f pose, Vec3 camera,
                           double time, long seed, float fade, DoubleBinaryOperator terrain, int steps) {
        if (fade <= 0 || steps < 16) return;
        double phase = Math.floorMod(seed, 997) * Math.PI * 2 / 997;
        double t120 = time * Math.PI / 120;
        int wisps = steps >= 24 ? 6 : 3;
        for (int wisp = 0; wisp < wisps; wisp++) {
            double rise = cycle(time, wisp % 2, (wisp / 2) * 3 + (wisp % 2));
            double sway = t120 + phase + wisp * 1.9;
            double x = Math.sin(sway + rise * 3.4) * (0.03 + rise * 0.10);
            double z = Math.cos(sway + 1.1 + rise * 2.8) * (0.03 + rise * 0.09);
            double life = Math.sin(Math.PI * rise);
            cloud(mesh, pose, camera.x, camera.y, camera.z, x, terrain.applyAsDouble(x, z) + 0.08 + rise * 0.68, z,
                    0.065 + rise * 0.085, 0.065 + rise * 0.075,
                    (int) (fade * life * life * 28), 35 + wisp, 84, 78, 72);
        }
    }

    /** Rising smoke cap above Burner eruption flame, composited after shader packs without depth writes. */
    static void zharkaBurst(VertexConsumer mesh, Matrix4f pose, Vec3 camera, float age, long seed) {
        float clamped = Math.max(0.0F, Math.min(1.0F, age));
        float envelope = (float) Math.sin(Math.PI * clamped);
        if (envelope <= 0.005F) return;
        double phase = Math.floorMod(seed, 997) * Math.PI * 2 / 997;
        for (int i = 0; i < 10; i++) {
            int layer = i / 5;
            double a = phase + i * 2.399963;
            double spread = (0.10 + (i % 5) * 0.07) + clamped * (0.28 + layer * 0.14);
            double y = 0.95 + layer * 0.34 + clamped * (0.85 + layer * 0.25);
            cloud(mesh, pose, camera.x, camera.y, camera.z, Math.cos(a) * spread, y, Math.sin(a) * spread,
                    0.16 + clamped * 0.22 + layer * 0.04, 0.15 + clamped * 0.18 + layer * 0.03,
                    (int) (envelope * (54 - layer * 10)), 20 + i, 78, 72, 68);
        }
    }

    private static void cloud(VertexConsumer mesh, Matrix4f pose,
                              double camX, double camY, double camZ,
                              double x, double y, double z, double width, double height,
                              int alpha, int variant, int red, int green, int blue) {
        if (alpha <= 0) return;
        double tx = camX - x;
        double ty = camY - y;
        double tz = camZ - z;
        double rLenSq = tz * tz + tx * tx;
        double rx, rz;
        if (rLenSq < 1e-8) {
            rx = 1.0;
            rz = 0.0;
        } else {
            double invR = 1.0 / Math.sqrt(rLenSq);
            rx = tz * invR;
            rz = -tx * invR;
        }
        double tLenSq = tx * tx + ty * ty + tz * tz;
        double ux, uy, uz;
        if (tLenSq < 1e-8) {
            ux = 0.0;
            uy = 1.0;
            uz = 0.0;
        } else {
            double invT = 1.0 / Math.sqrt(tLenSq);
            double ntx = tx * invT, nty = ty * invT, ntz = tz * invT;
            double cx = nty * rz;
            double cy = ntz * rx - ntx * rz;
            double cz = -nty * rx;
            double cLenSq = cx * cx + cy * cy + cz * cz;
            if (cLenSq < 1e-8) {
                ux = 0.0;
                uy = 1.0;
                uz = 0.0;
            } else {
                double invC = 1.0 / Math.sqrt(cLenSq);
                ux = cx * invC;
                uy = cy * invC;
                uz = cz * invC;
            }
        }
        double rwx = rx * width, rwz = rz * width;
        double uhx = ux * height, uhy = uy * height, uhz = uz * height;
        float u0 = variant * 2.0F;
        float u1 = u0 + 1.0F;
        AnomalyBoltMesh.vertex(mesh, pose,
                (float) (x - rwx - uhx), (float) (y - uhy), (float) (z - rwz - uhz),
                red, green, blue, alpha, u0, 0.0F);
        AnomalyBoltMesh.vertex(mesh, pose,
                (float) (x + rwx - uhx), (float) (y - uhy), (float) (z + rwz - uhz),
                red, green, blue, alpha, u1, 0.0F);
        AnomalyBoltMesh.vertex(mesh, pose,
                (float) (x + rwx + uhx), (float) (y + uhy), (float) (z + rwz + uhz),
                red, green, blue, alpha, u1, 1.0F);
        AnomalyBoltMesh.vertex(mesh, pose,
                (float) (x - rwx + uhx), (float) (y + uhy), (float) (z - rwz + uhz),
                red, green, blue, alpha, u0, 1.0F);
    }
}
