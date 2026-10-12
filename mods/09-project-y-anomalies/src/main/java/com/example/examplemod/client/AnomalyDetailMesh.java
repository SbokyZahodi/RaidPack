package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyType;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Small, irregular volumes and debris give the large flow paths depth and scale. */
final class AnomalyDetailMesh {
    private AnomalyDetailMesh() { }

    static void idle(VertexConsumer mesh, Matrix4f pose, Vec3 camera, AnomalyType type,
                     double time, long seed, float fade, boolean distant) {
        if (type == AnomalyType.ELECTRA || type == AnomalyType.TRAMPOLINE
                || type == AnomalyType.LIGHTER || type == AnomalyType.STEAM) return;
        RandomSource random = RandomSource.create(seed);
        int count = distant ? 8 : 22;
        for (int i = 0; i < count; i++) {
            double phase = random.nextDouble();
            // Integer periods divide 24000: no discontinuity at the render clock wrap.
            double cycle = time / (i % 2 == 0 ? 120.0 : 160.0) + phase;
            cycle -= Math.floor(cycle);
            double a = random.nextDouble() * Math.PI * 2;
            double r = 0.25 + random.nextDouble() * 0.65;
            float life = (float) Math.sin(cycle * Math.PI);
            int rgb = AnomalyPresentation.profile(type).color();
            Vec3 p, velocity;
            float width;
            int alpha;
            switch (type) {
                case CAROUSEL, FUNNEL -> {
                    double spin = a + cycle * Math.PI * 5;
                    double radius = r * (1 - cycle * 0.7);
                    double y = type == AnomalyType.FUNNEL ? cycle * 0.8 : cycle * 0.38;
                    p = new Vec3(Math.cos(spin) * radius, 0.04 + y, Math.sin(spin) * radius);
                    velocity = new Vec3(-Math.sin(spin) * 0.045, 0.025, Math.cos(spin) * 0.045);
                    width = i % 3 == 0 ? 0.07F : 0.018F;
                    alpha = i % 3 == 0 ? 85 : 180;
                    rgb = i % 2 == 0 ? 0x5A5145 : 0xC0B39A;
                }
                case BLACKHOLE -> {
                    double spin = a - cycle * Math.PI * 6;
                    double radius = r * (1 - cycle * 0.8);
                    p = new Vec3(Math.cos(spin) * radius, 0.46 + Math.sin(spin) * radius * 0.25,
                            Math.sin(spin) * radius);
                    velocity = new Vec3(Math.sin(spin) * 0.05, 0.01, -Math.cos(spin) * 0.05);
                    width = 0.017F;
                    alpha = 170;
                    rgb = i % 3 == 0 ? 0xD1B9DD : 0x52445E;
                }
                case KISSEL -> {
                    p = new Vec3(Math.cos(a) * r, 0.04 + cycle * 0.22, Math.sin(a) * r);
                    velocity = new Vec3(0.018 * Math.sin(a + time * Math.PI / 60), 0.025, 0.01);
                    width = 0.028F + life * 0.022F;
                    alpha = 155;
                    rgb = i % 3 == 0 ? 0xD5D950 : 0x4E7D18;
                }
                // These traps stay elusive at rest; their established haze/arcs carry them.
                default -> { continue; }
            }
            segment(mesh, pose, camera, p, p.add(velocity), width, rgb, (int) (alpha * fade * life));
        }
        if (type == AnomalyType.BLACKHOLE) darkCore(mesh, pose, time, fade, distant);
    }

    /** A broken, dark gravitational knot rather than a luminous spherical shell. */
    private static void darkCore(VertexConsumer mesh, Matrix4f pose, double time, float fade, boolean distant) {
        int slices = distant ? 8 : 16, stacks = 6;
        double breathe = 0.17 + 0.012 * Math.sin(time * Math.PI / 40);
        for (int row = 0; row < stacks; row++) {
            for (int lane = 0; lane < slices; lane++) {
                for (int corner = 0; corner < 4; corner++) {
                    double a = (lane + (corner == 1 || corner == 2 ? 1 : 0)) * Math.PI * 2 / slices;
                    double b = (row + (corner >= 2 ? 1 : 0)) * Math.PI / stacks;
                    double r = breathe * (1 + 0.12 * Math.sin(a * 3 + b * 4 + time * Math.PI / 60));
                    double x = Math.cos(a) * Math.sin(b) * r;
                    double y = 0.46 + Math.cos(b) * r * 0.75;
                    double z = Math.sin(a) * Math.sin(b) * r;
                    AnomalyBoltMesh.vertex(mesh, pose, (float) x, (float) y, (float) z,
                            15, 10, 22, (int) (205 * fade), (float) lane / slices, (float) row / stacks);
                }
            }
        }
    }

    static void burst(VertexConsumer mesh, Matrix4f pose, Vec3 camera, AnomalyType type,
                      float age, long seed, boolean distant) {
        RandomSource random = RandomSource.create(seed);
        int count = distant ? 12 : 32;
        float life = (1 - age) * (1 - age);
        for (int i = 0; i < count; i++) {
            double a = random.nextDouble() * Math.PI * 2;
            double speed = 0.4 + random.nextDouble() * 1.4;
            double radius = 0.15 + speed * age;
            double height = age * (0.6 + random.nextDouble() * 2.0) - age * age * 0.7;
            int rgb = AnomalyPresentation.profile(type).color();
            float width = 0.02F;
            if (type == AnomalyType.FUNNEL || type == AnomalyType.BLACKHOLE) {
                radius = speed * (1 - age) + 0.07;
                a += age * 4;
                height = 0.3 + age * 0.7;
            } else if (type == AnomalyType.TRAMPOLINE) {
                radius *= 0.65;
                height *= 1.9;
                rgb = 0xB8AC91;
            } else if (type == AnomalyType.LIGHTER) {
                rgb = i % 3 == 0 ? 0xFFE7AA : 0xEF8628;
            } else if (type == AnomalyType.KISSEL) {
                rgb = i % 3 == 0 ? 0xCFED6A : 0x72952D;
                width = 0.035F;
            }
            Vec3 p = new Vec3(Math.cos(a) * radius, Math.max(0.05, height), Math.sin(a) * radius);
            Vec3 tail = p.add(-Math.cos(a) * 0.055, -0.055 - speed * 0.055, -Math.sin(a) * 0.055);
            segment(mesh, pose, camera, p, tail, width, rgb, (int) (190 * life));
        }
    }

    private static void segment(VertexConsumer mesh, Matrix4f pose, Vec3 camera, Vec3 a, Vec3 b,
                                float width, int rgb, int alpha) {
        AnomalyBoltMesh.drawSoftSegment(mesh, pose, camera, a, b, width,
                rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha);
    }
}
