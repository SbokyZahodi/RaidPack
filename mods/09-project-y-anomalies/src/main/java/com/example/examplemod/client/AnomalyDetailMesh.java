package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyType;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.function.DoubleBinaryOperator;

/**
 * Secondary volumetric detail per anomaly: plasma nodes, rising acid bubbles,
 * 3D tumbling debris shards, levitating grit, and the Blackhole singularity + accretion disk.
 */
final class AnomalyDetailMesh {
    private AnomalyDetailMesh() {
    }

    static void idle(MultiBufferSource.BufferSource buffers, Matrix4f pose, Vec3 camera, AnomalyType type,
                     double time, long seed, float fade, boolean distant,
                     DoubleBinaryOperator terrainOffset) {
        if (fade <= 0.0F || type == AnomalyType.LIGHTER) {
            return;
        }
        RandomSource random = RandomSource.create(seed);
        VertexConsumer ribbon = buffers.getBuffer(AnomalyRenderTypes.ribbon());
        VertexConsumer energy = buffers.getBuffer(AnomalyRenderTypes.energy());
        switch (type) {
            case ELECTRA -> drawElectraNodes(energy, pose, camera, time, random, fade, distant, terrainOffset);
            case KISSEL -> drawKisselBubbles(energy, pose, camera, time, random, fade, distant, terrainOffset);
            case CAROUSEL -> drawCarouselDebris(ribbon, pose, time, random, fade, distant);
            case TRAMPOLINE -> drawTrampolineGrit(ribbon, pose, time, random, fade, distant, terrainOffset);
            case BLACKHOLE -> {
                VertexConsumer singularity = buffers.getBuffer(AnomalyRenderTypes.singularity());
                drawBlackholeCore(singularity, pose, camera, time, fade, distant);
                drawAccretionDisk(singularity, pose, time, fade, distant);
                drawBlackholeTendrils(ribbon, energy, pose, camera, time, random, fade, distant);
            }
            default -> {
            }
        }
    }

    private static void drawElectraNodes(VertexConsumer energy, Matrix4f pose, Vec3 camera,
                                         double time, RandomSource random, float fade, boolean distant,
                                         DoubleBinaryOperator terrainOffset) {
        double t = time * Math.PI / 120.0;
        int nodes = distant ? 2 : 4;
        for (int i = 0; i < nodes; i++) {
            double phase = random.nextDouble() * Math.PI * 2.0;
            double ang = phase + t * (i % 2 == 0 ? 4.0 : -3.0);
            double rad = 0.22 + 0.34 * (0.5 + 0.5 * Math.sin(t * 2.0 + phase));
            double x = Math.cos(ang) * rad;
            double z = Math.sin(ang) * rad;
            double ground = terrainOffset.applyAsDouble(x, z);
            double y = ground + 0.26 + 0.22 * (0.5 + 0.5 * Math.sin(t * 5.0 + i * 1.9));
            float pulse = 0.72F + 0.28F * (float) Math.sin(t * 14.0 + i * 2.3);
            int alpha = (int) (185 * fade * pulse);
            AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera, new Vec3(x, y, z),
                    0.095F + 0.025F * pulse, 130, 210, 255, alpha);
        }
    }

    private static void drawKisselBubbles(VertexConsumer energy, Matrix4f pose, Vec3 camera,
                                          double time, RandomSource random, float fade, boolean distant,
                                          DoubleBinaryOperator terrainOffset) {
        int count = distant ? 5 : 12;
        for (int i = 0; i < count; i++) {
            double phase = random.nextDouble();
            double cycle = time / (i % 2 == 0 ? 90.0 : 130.0) + phase;
            cycle -= Math.floor(cycle);
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = Math.sqrt(random.nextDouble()) * 0.70;
            double x = Math.cos(angle) * radius + Math.sin(cycle * Math.PI * 3.0 + i) * 0.02;
            double z = Math.sin(angle) * radius + Math.cos(cycle * Math.PI * 3.0 + i) * 0.02;
            double ground = terrainOffset.applyAsDouble(x, z);
            double y = ground + 0.04 + cycle * 0.24;
            float life = (float) Math.sin(cycle * Math.PI);
            float size = (0.022F + (i % 3) * 0.008F) * (0.65F + 0.45F * (float) cycle);
            int r = i % 3 == 0 ? 180 : 120;
            int g = 225;
            int b = i % 3 == 0 ? 64 : 32;
            AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera, new Vec3(x, y, z),
                    size, r, g, b, (int) (120 * fade * life));
        }
    }

    private static void drawCarouselDebris(VertexConsumer ribbon, Matrix4f pose,
                                           double time, RandomSource random, float fade, boolean distant) {
        int count = distant ? 8 : 18;
        for (int i = 0; i < count; i++) {
            double phase = random.nextDouble();
            double cycle = time / (i % 3 == 0 ? 80.0 : 120.0) + phase;
            cycle -= Math.floor(cycle);
            double baseAngle = random.nextDouble() * Math.PI * 2.0;
            double baseRadius = 0.22 + random.nextDouble() * 0.64;
            double spin = baseAngle + cycle * Math.PI * 6.0;
            double radius = baseRadius * (1.0 - cycle * 0.52);
            double y = 0.05 + cycle * 0.65 + 0.03 * Math.sin(spin * 2.0);
            Vec3 pos = new Vec3(Math.cos(spin) * radius, y, Math.sin(spin) * radius);
            float life = (float) Math.sin(cycle * Math.PI);
            float size = 0.019F + (i % 3) * 0.006F;
            float yaw = (float) (spin * 1.7 + i);
            float pitch = (float) (time * 0.14 + i * 0.9);
            float roll = (float) (time * 0.11 - i * 1.3);
            int rgb = switch (i % 3) {
                case 0 -> 0x3A332A;
                case 1 -> 0x564B3D;
                default -> 0x6E604F;
            };
            AnomalyBoltMesh.drawDebrisShard(ribbon, pose, pos, size, yaw, pitch, roll,
                    rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, (int) (150 * fade * life));
        }
    }

    private static void drawTrampolineGrit(VertexConsumer ribbon, Matrix4f pose,
                                           double time, RandomSource random, float fade, boolean distant,
                                           DoubleBinaryOperator terrainOffset) {
        double t = time * Math.PI / 120.0;
        // Rhythmic pressure pulse every ~2.5s (48 ticks): air compresses, then rebounds.
        double beat = Math.pow(Math.max(0.0, Math.sin(t * 2.5)), 6.0);
        int count = distant ? 8 : 20;
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = 0.12 + Math.sqrt(random.nextDouble()) * 0.74;
            double x = Math.cos(angle) * radius + Math.sin(t * 2.0 + i) * 0.03;
            double z = Math.sin(angle) * radius + Math.cos(t * 1.7 + i) * 0.03;
            double ground = terrainOffset.applyAsDouble(x, z);
            double baseH = 0.14 + random.nextDouble() * 0.36;
            double bob = 0.035 * Math.sin(t * 4.0 + i * 1.7) - beat * 0.07;
            Vec3 pos = new Vec3(x, ground + Math.max(0.05, baseH + bob), z);
            float size = 0.020F + (i % 3) * 0.007F;
            int shade = i % 2 == 0 ? 118 : 154;
            AnomalyBoltMesh.drawDebrisShard(ribbon, pose, pos, size,
                    (float) (angle + t), (float) (t * 0.8 + i), (float) (i * 0.7),
                    shade, shade - 4, shade - 10, (int) (180 * fade));
        }
    }

    /** Pitch-black event horizon sphere with view-dependent relativistic photon ring. */
    private static void drawBlackholeCore(VertexConsumer singularity, Matrix4f pose, Vec3 camera,
                                          double time, float fade, boolean distant) {
        int slices = distant ? 12 : 20;
        int stacks = distant ? 7 : 11;
        double cy = 0.46;
        double baseR = 0.17 + 0.006 * Math.sin(time * Math.PI / 40.0);
        Vec3 center = new Vec3(0.0, cy, 0.0);
        Vec3 viewDir = camera.subtract(center);
        viewDir = viewDir.lengthSqr() < 1.0E-8 ? new Vec3(0.0, 0.0, 1.0) : viewDir.normalize();
        int alpha = (int) (235 * fade);

        for (int row = 0; row < stacks; row++) {
            double b0 = row * Math.PI / stacks;
            double b1 = (row + 1) * Math.PI / stacks;
            for (int lane = 0; lane < slices; lane++) {
                double a0 = lane * Math.PI * 2.0 / slices;
                double a1 = (lane + 1) * Math.PI * 2.0 / slices;
                emitHorizonVertex(singularity, pose, viewDir, cy, baseR, a0, b0, alpha);
                emitHorizonVertex(singularity, pose, viewDir, cy, baseR, a1, b0, alpha);
                emitHorizonVertex(singularity, pose, viewDir, cy, baseR, a1, b1, alpha);
                emitHorizonVertex(singularity, pose, viewDir, cy, baseR, a0, b1, alpha);
            }
        }
    }

    private static void emitHorizonVertex(VertexConsumer consumer, Matrix4f pose, Vec3 viewDir,
                                          double cy, double radius, double a, double b, int alpha) {
        double nx = Math.cos(a) * Math.sin(b);
        double ny = Math.cos(b);
        double nz = Math.sin(a) * Math.sin(b);
        double fresnel = 1.0 - Math.max(0.0, Math.min(1.0, nx * viewDir.x + ny * viewDir.y + nz * viewDir.z));
        float u = (float) fresnel;
        float v = (float) (a / (Math.PI * 2.0));
        AnomalyBoltMesh.vertex(consumer, pose,
                (float) (nx * radius), (float) (cy + ny * radius), (float) (nz * radius),
                255, 255, 255, alpha, u, v);
    }

    /** Tilted relativistic accretion disk around the Blackhole singularity. */
    private static void drawAccretionDisk(VertexConsumer singularity, Matrix4f pose,
                                          double time, float fade, boolean distant) {
        int slices = distant ? 16 : 28;
        int rings = 3;
        double rMin = 0.17;
        double rMax = 0.64;
        double tiltX = 0.28;
        double tiltZ = 0.16 * Math.sin(time * Math.PI / 240.0);
        int alpha = (int) (130 * fade);
        for (int ring = 0; ring < rings; ring++) {
            float f0 = ring / (float) rings;
            float f1 = (ring + 1) / (float) rings;
            double rad0 = Mth.lerp(f0, rMin, rMax);
            double rad1 = Mth.lerp(f1, rMin, rMax);
            for (int slice = 0; slice < slices; slice++) {
                float v0 = slice / (float) slices;
                float v1 = (slice + 1) / (float) slices;
                double a0 = v0 * Math.PI * 2.0;
                double a1 = v1 * Math.PI * 2.0;
                emitDiskVertex(singularity, pose, rad0, a0, tiltX, tiltZ, 2.0F + f0, v0, alpha);
                emitDiskVertex(singularity, pose, rad1, a0, tiltX, tiltZ, 2.0F + f1, v0, alpha);
                emitDiskVertex(singularity, pose, rad1, a1, tiltX, tiltZ, 2.0F + f1, v1, alpha);
                emitDiskVertex(singularity, pose, rad0, a1, tiltX, tiltZ, 2.0F + f0, v1, alpha);
            }
        }
    }

    private static void emitDiskVertex(VertexConsumer consumer, Matrix4f pose, double radius, double angle,
                                       double tiltX, double tiltZ, float u, float v, int alpha) {
        double x = Math.cos(angle) * radius;
        double z = Math.sin(angle) * radius;
        double y = 0.46 + x * tiltX + z * tiltZ;
        AnomalyBoltMesh.vertex(consumer, pose, (float) x, (float) y, (float) z,
                255, 255, 255, alpha, u, v);
    }

    private static void drawBlackholeTendrils(VertexConsumer ribbon, VertexConsumer energy, Matrix4f pose,
                                              Vec3 camera, double time, RandomSource random, float fade, boolean distant) {
        int count = distant ? 8 : 18;
        for (int i = 0; i < count; i++) {
            double phase = random.nextDouble();
            double cycle = time / (i % 2 == 0 ? 80.0 : 120.0) + phase;
            cycle -= Math.floor(cycle);
            double a = random.nextDouble() * Math.PI * 2.0;
            double spin = a - cycle * Math.PI * 6.0;
            double radius = (0.30 + random.nextDouble() * 0.62) * (1.0 - cycle * 0.78);
            double tilt = (i % 3 - 1) * 0.24;
            Vec3 p = new Vec3(Math.cos(spin) * radius,
                    0.46 + Math.sin(spin) * radius * (0.24 + tilt),
                    Math.sin(spin) * radius);
            Vec3 next = new Vec3(Math.cos(spin - 0.28) * (radius * 0.85),
                    0.46 + Math.sin(spin - 0.28) * (radius * 0.85) * (0.24 + tilt),
                    Math.sin(spin - 0.28) * (radius * 0.85));
            float life = (float) Math.sin(cycle * Math.PI);
            if (i % 4 == 0) {
                AnomalyBoltMesh.drawDebrisShard(ribbon, pose, p, 0.022F,
                        (float) (spin * 1.3), (float) (cycle * 6.0), (float) (i * 0.8),
                        42, 38, 48, (int) (135 * fade * life));
            } else {
                AnomalyBoltMesh.drawRibbonSegment(ribbon, pose, camera, p, next,
                        0.026F, 0.009F, 0.0F, 1.0F, 34, 28, 42,
                        (int) (115 * fade * life), (int) (45 * fade * life));
            }
        }
    }

    static void burst(MultiBufferSource.BufferSource buffers, Matrix4f pose, Vec3 camera, AnomalyType type,
                      float age, long seed, boolean distant) {
        RandomSource random = RandomSource.create(seed);
        VertexConsumer ribbon = buffers.getBuffer(AnomalyRenderTypes.ribbon());
        VertexConsumer energy = buffers.getBuffer(AnomalyRenderTypes.energy());
        int count = distant ? 14 : 34;
        float life = (1.0F - age) * (1.0F - age);
        for (int i = 0; i < count; i++) {
            double a = random.nextDouble() * Math.PI * 2.0;
            double speed = 0.45 + random.nextDouble() * 1.45;
            double radius = 0.16 + speed * age;
            double height = age * (0.6 + random.nextDouble() * 2.1) - age * age * 0.7;
            int rgb = AnomalyPresentation.profile(type).color();
            if (type == AnomalyType.BLACKHOLE) {
                radius = speed * (1.0 - age) + 0.08;
                a += age * 4.5;
                height = 0.25 + age * 0.65;
            } else if (type == AnomalyType.TRAMPOLINE) {
                radius *= 0.68;
                height *= 1.95;
                rgb = 0xBDB399;
            } else if (type == AnomalyType.LIGHTER) {
                rgb = i % 3 == 0 ? 0xFFF0BE : 0xFF8C2A;
            } else if (type == AnomalyType.KISSEL) {
                rgb = i % 3 == 0 ? 0xD8FF6A : 0x7AE824;
            }
            Vec3 p = new Vec3(Math.cos(a) * radius, Math.max(0.05, height), Math.sin(a) * radius);
            Vec3 tail = p.add(-Math.cos(a) * 0.08, -0.07 - speed * 0.07, -Math.sin(a) * 0.08);
            int alpha = (int) (205 * life);
            if (type == AnomalyType.LIGHTER || type == AnomalyType.ELECTRA || type == AnomalyType.KISSEL) {
                AnomalyBoltMesh.drawRibbonSegment(energy, pose, camera, p, tail,
                        0.026F, 0.010F, 0.0F, 1.0F,
                        rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha, alpha / 3);
            } else if ((type == AnomalyType.CAROUSEL || type == AnomalyType.TRAMPOLINE) && i % 2 == 0) {
                AnomalyBoltMesh.drawDebrisShard(ribbon, pose, p, 0.032F,
                        (float) (a + age * 6.0), (float) (age * 9.0 + i), (float) (i * 0.7),
                        rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha);
            } else {
                AnomalyBoltMesh.drawRibbonSegment(ribbon, pose, camera, p, tail,
                        0.032F, 0.012F, 0.0F, 1.0F,
                        rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha, alpha / 3);
            }
        }
    }
}          
