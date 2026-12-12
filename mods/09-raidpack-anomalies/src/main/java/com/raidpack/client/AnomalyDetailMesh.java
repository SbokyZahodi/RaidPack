package com.raidpack.client;

import com.raidpack.anomalies.AnomalyType;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.function.DoubleBinaryOperator;

/**
 * Secondary volumetric detail per anomaly: plasma nodes, rising acid bubbles,
 * 3D tumbling debris shards, levitating grit, and the Blackhole singularity + accretion disk.
 */
final class AnomalyDetailMesh {
    private static final int MAX_CORE_VERTS = 21 * 12;
    private static final float[] CORE_X = new float[MAX_CORE_VERTS];
    private static final float[] CORE_Y = new float[MAX_CORE_VERTS];
    private static final float[] CORE_Z = new float[MAX_CORE_VERTS];
    private static final float[] CORE_U = new float[MAX_CORE_VERTS];
    private static final float[] CORE_V = new float[MAX_CORE_VERTS];

    private AnomalyDetailMesh() {
    }

    static void idle(MultiBufferSource.BufferSource buffers, Matrix4f pose, Vec3 camera, AnomalyType type,
                     double time, long seed, float fade, boolean distant,
                     DoubleBinaryOperator terrainOffset) {
        idle(buffers, pose, camera, type, time, seed, fade, distant ? 16 : 40, terrainOffset, null);
    }

    static void idle(MultiBufferSource.BufferSource buffers, Matrix4f pose, Vec3 camera, AnomalyType type,
                     double time, long seed, float fade, boolean distant,
                     DoubleBinaryOperator terrainOffset, Vec3 scale) {
        idle(buffers, pose, camera, type, time, seed, fade, distant ? 16 : 40, terrainOffset, scale);
    }

    static void idle(MultiBufferSource.BufferSource buffers, Matrix4f pose, Vec3 camera, AnomalyType type,
                     double time, long seed, float fade, int steps,
                     DoubleBinaryOperator terrainOffset, Vec3 scale) {
        if (fade <= 0.0F || type == AnomalyType.LIGHTER || type == AnomalyType.STEAM) {
            return;
        }
        if (type == AnomalyType.BLACKHOLE) {
            VertexConsumer singularity = buffers.getBuffer(AnomalyRenderTypes.singularity());
            drawBlackholeCore(singularity, pose, camera, time, fade, steps, scale);
            if (steps >= 16) {
                RandomSource random = RandomSource.create(seed);
                VertexConsumer ribbon = buffers.getBuffer(AnomalyRenderTypes.ribbon());
                drawBlackholeTendrils(ribbon, pose, camera, time, random, fade, steps);
            }
            return;
        }
        if (steps < 16) {
            return;
        }
        RandomSource random = RandomSource.create(seed);
        switch (type) {
            case ELECTRA -> drawElectraNodes(buffers.getBuffer(AnomalyRenderTypes.energy()),
                    pose, camera, time, random, fade, steps, terrainOffset);
            case KISSEL -> drawKisselBubbles(buffers.getBuffer(AnomalyRenderTypes.energy()),
                    pose, camera, time, random, fade, steps, terrainOffset);
            case CAROUSEL -> drawCarouselDebris(buffers.getBuffer(AnomalyRenderTypes.ribbon()),
                    pose, time, random, fade, steps);
            case TRAMPOLINE -> drawTrampolineGrit(buffers.getBuffer(AnomalyRenderTypes.ribbon()),
                    pose, time, random, fade, steps, terrainOffset);
            default -> {
            }
        }
    }

    private static void drawElectraNodes(VertexConsumer energy, Matrix4f pose, Vec3 camera,
                                         double time, RandomSource random, float fade, int steps,
                                         DoubleBinaryOperator terrainOffset) {
        double t = time * Math.PI / 120.0;
        int nodes = steps >= 40 ? 4 : steps >= 24 ? 3 : 2;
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
            AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera.x, camera.y, camera.z, x, y, z,
                    0.095F + 0.025F * pulse, 130, 210, 255, alpha);
        }
    }

    private static void drawKisselBubbles(VertexConsumer energy, Matrix4f pose, Vec3 camera,
                                          double time, RandomSource random, float fade, int steps,
                                          DoubleBinaryOperator terrainOffset) {
        int count = steps >= 40 ? 12 : steps >= 24 ? 7 : 4;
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
            AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera.x, camera.y, camera.z, x, y, z,
                    size, r, g, b, (int) (120 * fade * life));
        }
    }

    private static void drawCarouselDebris(VertexConsumer ribbon, Matrix4f pose,
                                           double time, RandomSource random, float fade, int steps) {
        int count = steps >= 40 ? 18 : steps >= 24 ? 11 : 6;
        for (int i = 0; i < count; i++) {
            double phase = random.nextDouble();
            double cycle = time / (i % 3 == 0 ? 80.0 : 120.0) + phase;
            cycle -= Math.floor(cycle);
            double baseAngle = random.nextDouble() * Math.PI * 2.0;
            double baseRadius = 0.22 + random.nextDouble() * 0.64;
            double spin = baseAngle + cycle * Math.PI * 6.0;
            double radius = baseRadius * (1.0 - cycle * 0.52);
            double y = 0.05 + cycle * 0.65 + 0.03 * Math.sin(spin * 2.0);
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
            AnomalyBoltMesh.drawDebrisShard(ribbon, pose,
                    (float) (Math.cos(spin) * radius), (float) y, (float) (Math.sin(spin) * radius),
                    size, yaw, pitch, roll,
                    rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, (int) (150 * fade * life));
        }
    }

    private static void drawTrampolineGrit(VertexConsumer ribbon, Matrix4f pose,
                                           double time, RandomSource random, float fade, int steps,
                                           DoubleBinaryOperator terrainOffset) {
        double t = time * Math.PI / 120.0;
        // Rhythmic pressure pulse every ~2.5s (48 ticks): air compresses, then rebounds.
        double beat = Math.pow(Math.max(0.0, Math.sin(t * 2.5)), 6.0);
        int count = steps >= 40 ? 20 : steps >= 24 ? 12 : 6;
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = 0.12 + Math.sqrt(random.nextDouble()) * 0.74;
            double x = Math.cos(angle) * radius + Math.sin(t * 2.0 + i) * 0.03;
            double z = Math.sin(angle) * radius + Math.cos(t * 1.7 + i) * 0.03;
            double ground = terrainOffset.applyAsDouble(x, z);
            double baseH = 0.14 + random.nextDouble() * 0.36;
            double bob = 0.035 * Math.sin(t * 4.0 + i * 1.7) - beat * 0.07;
            float size = 0.020F + (i % 3) * 0.007F;
            int shade = i % 2 == 0 ? 118 : 154;
            AnomalyBoltMesh.drawDebrisShard(ribbon, pose,
                    (float) x, (float) (ground + Math.max(0.05, baseH + bob)), (float) z, size,
                    (float) (angle + t), (float) (t * 0.8 + i), (float) (i * 0.7),
                    shade, shade - 4, shade - 10, (int) (180 * fade));
        }
    }

    /** Pitch-black event horizon sphere with view-dependent relativistic photon ring. */
    private static void drawBlackholeCore(VertexConsumer singularity, Matrix4f pose, Vec3 camera,
                                          double time, float fade, int steps, Vec3 scale) {
        int slices = steps >= 40 ? 20 : steps >= 24 ? 14 : steps >= 16 ? 10 : 8;
        int stacks = steps >= 40 ? 11 : steps >= 24 ? 8 : steps >= 16 ? 6 : 5;
        double cy = 0.46;
        double baseR = 0.17 + 0.006 * Math.sin(time * Math.PI / 40.0);
        double stretchX = 1.0;
        double stretchY = 1.0;
        double stretchZ = 1.0;
        if (scale != null && scale.x > 0.0 && scale.y > 0.0 && scale.z > 0.0) {
            double horizontal = Math.max(scale.x, scale.z);
            stretchX = horizontal / scale.x;
            stretchZ = horizontal / scale.z;
            stretchY = horizontal / scale.y;
        }
        double vx = camera.x, vy = camera.y - cy, vz = camera.z;
        double vLenSq = vx * vx + vy * vy + vz * vz;
        if (vLenSq < 1.0E-8) {
            vx = 0.0;
            vy = 0.0;
            vz = 1.0;
        } else {
            double inv = 1.0 / Math.sqrt(vLenSq);
            vx *= inv;
            vy *= inv;
            vz *= inv;
        }
        int alpha = (int) (235 * fade);
        int stride = slices + 1;
        double rx = baseR * stretchX, ry = baseR * stretchY, rz = baseR * stretchZ;
        for (int row = 0; row <= stacks; row++) {
            double b = row * Math.PI / stacks;
            double sinB = Math.sin(b);
            double ny = Math.cos(b);
            float py = (float) (cy + ny * ry);
            int base = row * stride;
            for (int lane = 0; lane <= slices; lane++) {
                double a = lane * Math.PI * 2.0 / slices;
                double nx = Math.cos(a) * sinB;
                double nz = Math.sin(a) * sinB;
                double dot = nx * vx + ny * vy + nz * vz;
                double fresnel = 1.0 - (dot < 0.0 ? 0.0 : Math.min(1.0, dot));
                int idx = base + lane;
                CORE_X[idx] = (float) (nx * rx);
                CORE_Y[idx] = py;
                CORE_Z[idx] = (float) (nz * rz);
                CORE_U[idx] = (float) fresnel;
                CORE_V[idx] = (float) (lane / (double) slices);
            }
        }
        for (int row = 0; row < stacks; row++) {
            int r0 = row * stride;
            int r1 = r0 + stride;
            for (int lane = 0; lane < slices; lane++) {
                int i00 = r0 + lane;
                int i10 = i00 + 1;
                int i11 = r1 + lane + 1;
                int i01 = r1 + lane;
                AnomalyBoltMesh.vertex(singularity, pose, CORE_X[i00], CORE_Y[i00], CORE_Z[i00], 12, 10, 18, alpha, CORE_U[i00], CORE_V[i00]);
                AnomalyBoltMesh.vertex(singularity, pose, CORE_X[i10], CORE_Y[i10], CORE_Z[i10], 12, 10, 18, alpha, CORE_U[i10], CORE_V[i10]);
                AnomalyBoltMesh.vertex(singularity, pose, CORE_X[i11], CORE_Y[i11], CORE_Z[i11], 12, 10, 18, alpha, CORE_U[i11], CORE_V[i11]);
                AnomalyBoltMesh.vertex(singularity, pose, CORE_X[i01], CORE_Y[i01], CORE_Z[i01], 12, 10, 18, alpha, CORE_U[i01], CORE_V[i01]);
            }
        }
    }

    private static void drawBlackholeTendrils(VertexConsumer ribbon, Matrix4f pose,
                                              Vec3 camera, double time, RandomSource random, float fade, int steps) {
        int count = steps >= 40 ? 18 : steps >= 24 ? 10 : 6;
        for (int i = 0; i < count; i++) {
            double phase = random.nextDouble();
            double cycle = time / (i % 2 == 0 ? 80.0 : 120.0) + phase;
            cycle -= Math.floor(cycle);
            double a = random.nextDouble() * Math.PI * 2.0;
            double spin = a - cycle * Math.PI * 6.0;
            double radius = (0.30 + random.nextDouble() * 0.62) * (1.0 - cycle * 0.78);
            double tilt = (i % 3 - 1) * 0.24;
            double cosS = Math.cos(spin), sinS = Math.sin(spin);
            double px = cosS * radius;
            double py = 0.46 + sinS * radius * (0.24 + tilt);
            double pz = sinS * radius;
            float life = (float) Math.sin(cycle * Math.PI);
            if (i % 4 == 0) {
                AnomalyBoltMesh.drawDebrisShard(ribbon, pose, (float) px, (float) py, (float) pz, 0.022F,
                        (float) (spin * 1.3), (float) (cycle * 6.0), (float) (i * 0.8),
                        18, 15, 24, (int) (70 * fade * life));
            } else {
                double nRad = radius * 0.85;
                double nSpin = spin - 0.28;
                AnomalyBoltMesh.drawRibbonSegment(ribbon, pose, camera.x, camera.y, camera.z,
                        px, py, pz,
                        Math.cos(nSpin) * nRad, 0.46 + Math.sin(nSpin) * nRad * (0.24 + tilt), Math.sin(nSpin) * nRad,
                        0.022F, 0.007F, 0.0F, 1.0F, 16, 13, 22,
                        (int) (58 * fade * life), (int) (22 * fade * life));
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
            double cosA = Math.cos(a), sinA = Math.sin(a);
            double px = cosA * radius;
            double py = Math.max(0.05, height);
            double pz = sinA * radius;
            double tx = px - cosA * 0.08;
            double ty = py - 0.07 - speed * 0.07;
            double tz = pz - sinA * 0.08;
            int alpha = (int) (205 * life);
            if (type == AnomalyType.LIGHTER || type == AnomalyType.ELECTRA || type == AnomalyType.KISSEL) {
                AnomalyBoltMesh.drawRibbonSegment(energy, pose, camera.x, camera.y, camera.z,
                        px, py, pz, tx, ty, tz,
                        0.026F, 0.010F, 0.0F, 1.0F,
                        rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha, alpha / 3);
            } else if ((type == AnomalyType.CAROUSEL || type == AnomalyType.TRAMPOLINE) && i % 2 == 0) {
                AnomalyBoltMesh.drawDebrisShard(ribbon, pose, (float) px, (float) py, (float) pz, 0.032F,
                        (float) (a + age * 6.0), (float) (age * 9.0 + i), (float) (i * 0.7),
                        rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha);
            } else {
                AnomalyBoltMesh.drawRibbonSegment(ribbon, pose, camera.x, camera.y, camera.z,
                        px, py, pz, tx, ty, tz,
                        0.032F, 0.012F, 0.0F, 1.0F,
                        rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha, alpha / 3);
            }
        }
    }
}
