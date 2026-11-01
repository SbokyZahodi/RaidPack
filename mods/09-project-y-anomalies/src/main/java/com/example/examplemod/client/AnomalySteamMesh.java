package com.example.examplemod.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import java.util.function.DoubleBinaryOperator;

/** Overlapping condensation wisps, shaded continuously instead of using smoke sprites. */
final class AnomalySteamMesh {
    private AnomalySteamMesh() { }

    static void idle(VertexConsumer mesh, Matrix4f pose, Vec3 camera,
                     double time, long seed, float fade, DoubleBinaryOperator terrain) {
        double phase = Math.floorMod(seed, 997) * Math.PI * 2 / 997;
        // A low connected veil links the rising vents across the dangerous footprint.
        for (int i = 0; i < 9; i++) {
            double a = phase + i * 2.399963;
            double r = i == 0 ? 0 : 0.46 + 0.10 * Math.sin(i * 3.7);
            double x = Math.cos(a) * r, z = Math.sin(a) * r;
            cloud(mesh, pose, camera, x, 0.09 + terrain.applyAsDouble(x, z), z,
                    0.37, 0.15, (int) (fade * 34), i);
        }
        // Each vent contains overlapping wisps along one continuous rising path.
        for (int vent = 0; vent < 5; vent++) {
            double angle = phase + vent * Math.PI * 2 / 5;
            double radius = vent == 0 ? 0 : 0.36;
            double bx = Math.cos(angle) * radius, bz = Math.sin(angle) * radius;
            double ground = terrain.applyAsDouble(bx, bz);
            for (int wisp = 0; wisp < 9; wisp++) {
                double rise = cycle(time, vent, wisp);
                double drift = Math.sin(time * Math.PI / 120 + angle + rise * 4);
                double x = bx + drift * rise * 0.13;
                double z = bz + Math.cos(time * Math.PI / 160 + angle + rise * 3) * rise * 0.10;
                double life = Math.sin(Math.PI * rise);
                cloud(mesh, pose, camera, x, ground + 0.04 + rise * 0.65, z,
                        0.12 + rise * 0.19, 0.11 + rise * 0.12,
                        (int) (fade * life * 58), 10 + vent * 9 + wisp);
            }
        }
    }

    static double cycle(double time, int vent, int wisp) {
        double value = time / 120 + vent * 0.173 + wisp / 9.0;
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
                cloud(mesh, pose, camera, x, terrain.applyAsDouble(x, z) + 0.07 + rise * 0.16, z,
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
                cloud(mesh, pose, camera, Math.cos(a) * radius, y, Math.sin(a) * radius,
                        0.18 + age * 0.24, 0.22 + age * 0.18,
                        (int) (envelope * (65 - layer * 7)), vent * 5 + layer);
            }
        }
    }

    private static void cloud(VertexConsumer mesh, Matrix4f pose, Vec3 camera,
                              double x, double y, double z, double width, double height,
                              int alpha, int variant) {
        cloud(mesh, pose, camera, x, y, z, width, height, alpha, variant, 194, 206, 208);
    }

    private static void cloud(VertexConsumer mesh, Matrix4f pose, Vec3 camera,
                              double x, double y, double z, double width, double height,
                              int alpha, int variant, int red, int green, int blue) {
        if (alpha <= 0) return;
        Vec3 toCamera = camera.subtract(x, y, z);
        Vec3 right = new Vec3(toCamera.z, 0, -toCamera.x);
        right = right.lengthSqr() < 1e-8 ? new Vec3(1, 0, 0) : right.normalize();
        Vec3 up = toCamera.lengthSqr() < 1e-8 ? new Vec3(0, 1, 0)
                : toCamera.normalize().cross(right).normalize();
        for (int corner = 0; corner < 4; corner++) {
            float u = corner == 1 || corner == 2 ? 1 : 0;
            float v = corner >= 2 ? 1 : 0;
            double across = (u * 2 - 1) * width, vertical = (v * 2 - 1) * height;
            AnomalyBoltMesh.vertex(mesh, pose, (float) (x + right.x * across + up.x * vertical),
                    (float) (y + right.y * across + up.y * vertical),
                    (float) (z + right.z * across + up.z * vertical),
                    red, green, blue, alpha, variant * 2 + u, v);
        }
    }
}
