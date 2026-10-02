package com.example.examplemod.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Procedural VFX meshes for anomaly fields: our own geometry instead of flat
 * reference quads where it matters. Lightning bolts are midpoint-displacement
 * polylines drawn as camera-facing ribbons (electra strikes, carousel arcs);
 * stacked cones form the funnel body and blackhole shell.
 */
public final class AnomalyBoltMesh {
    /** One bolt section in field-local coordinates. */
    public record Segment(Vec3 from, Vec3 to) {
    }

    private AnomalyBoltMesh() {
    }

    /**
     * Idle heat haze: no flame tongues, only near-transparent tall thin sheets
     * of shimmering hot air over the spot, like the Stalker Zharka at rest.
     */
    public static void drawHeatHaze(VertexConsumer consumer, Matrix4f pose, double time, float fade) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        int alpha = (int) (fade * 52);
        for (int i = 0; i < 7; i++) {
            double angle = i * 2.399963 + 0.5;
            double radius = i < 3 ? 0.0 : 0.22;
            double cx = Math.cos(angle) * radius;
            double cz = Math.sin(angle) * radius;
            double yaw = angle + (i % 2) * Math.PI / 2 + 0.2 * Math.sin(t * 1.3 + angle);
            double height = 0.55 + 0.12 * Math.sin(t * 3.1 + angle * 2.0) + (i < 3 ? 0.12 : 0.0);
            hazeSheet(consumer, pose, cx, cz, yaw, height,
                    0.16 + 0.05 * Math.sin(angle * 4.0), t, angle * 1.9, 8, alpha);
        }
    }

    /** One thin shimmer sheet: fast small sway, full-height faint coverage. */
    private static void hazeSheet(VertexConsumer consumer, Matrix4f pose,
                                  double cx, double cz, double yaw,
                                  double height, double halfW,
                                  double t, double phase, int steps, int alpha) {
        if (alpha <= 0 || height <= 0.0) {
            return;
        }
        double dx = Math.cos(yaw), dz = Math.sin(yaw);
        float[] us = {0.0F, 1.0F, 1.0F, 0.0F};
        for (int step = 0; step < steps; step++) {
            float v0 = step / (float) steps;
            float v1 = (step + 1) / (float) steps;
            float[] vs = {v0, v0, v1, v1};
            for (int corner = 0; corner < 4; corner++) {
                float v = vs[corner];
                float u = us[corner];
                double swayX = Math.sin(t * 7.1 + phase + v * 7.0) * v * 0.05;
                double swayZ = Math.cos(t * 6.3 + phase + v * 8.0) * v * 0.045;
                double across = (u * 2 - 1) * halfW;
                vertex(consumer, pose,
                        (float) (cx + swayX + dx * across),
                        (float) (0.02 + v * height),
                        (float) (cz + swayZ + dz * across),
                        255, 255, 255, alpha, u, v);
            }
        }
    }

    private static void smokeSheet(VertexConsumer consumer, Matrix4f pose,
                                   double cx, double cz, double yaw,
                                   double height, double halfW,
                                   double t, double phase, int steps, int alpha) {
        double dx = Math.cos(yaw), dz = Math.sin(yaw);
        for (int step = 0; step < steps; step++) {
            float v0 = step / (float) steps;
            float v1 = (step + 1) / (float) steps;
            for (int corner = 0; corner < 4; corner++) {
                float v = corner < 2 ? v0 : v1;
                float u = (corner == 0 || corner == 3) ? 0.0F : 1.0F;
                double widen = 0.72 + v * 0.68;
                double swayX = Math.sin(t * 1.8 + phase + v * 3.2) * v * 0.16;
                double swayZ = Math.cos(t * 1.5 + phase * 1.3 + v * 2.7) * v * 0.13;
                double across = (u * 2.0 - 1.0) * halfW * widen;
                int vertexAlpha = (int) (alpha * Math.sin(Math.PI * v));
                vertex(consumer, pose,
                        (float) (cx + swayX + dx * across),
                        (float) (0.06 + v * height),
                        (float) (cz + swayZ + dz * across),
                        112, 108, 101, vertexAlpha, u, v);
            }
        }
    }

    /**
     * Stalker Burner at rest: dull breathing coals, one ever-present pilot
     * flicker and one that wakes periodically, plus a thin smoke thread. No
     * flame column — the field must read as almost empty, only hot air.
     * Heights are field-normalized (1.0 fills the region height).
     */
    public static void drawZharkaIdleFire(VertexConsumer consumer, Matrix4f pose,
                                          double time, float fade, long seed) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        double phase = (double) (seed & 1023L) / 1023.0 * Math.PI * 2.0;
        tongue(consumer, pose, 0.03, -0.02, 0.012, phase,
                0.19 + 0.04 * Math.sin(t * 5.0 + phase), 0.075, t, phase, 6,
                (int) (fade * 105));
        double wake = 0.5 + 0.5 * Math.sin(t * 0.9 + phase * 2.0);
        if (wake > 0.45) {
            tongue(consumer, pose, -0.05, 0.04, 0.012, phase + 1.1,
                    0.22 * wake + 0.06, 0.070, t, phase + 2.0, 6,
                    (int) (fade * 140 * wake));
        }
        double pulse = 0.5 + 0.5 * Math.sin(t * 1.7 + phase * 1.4);
        if (pulse > 0.62) {
            tongue(consumer, pose, 0.11, 0.08, 0.012, phase + 2.5,
                    0.12 + 0.15 * pulse, 0.055, t, phase + 3.4, 6,
                    (int) (fade * 95 * pulse));
        }
    }

    /** Idle smoke thread: two thin sheets instead of a campfire column. */
    public static void drawZharkaIdleSmoke(VertexConsumer consumer, Matrix4f pose,
                                           double time, float fade, long seed) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        double phase = (double) (seed & 1023L) / 1023.0 * Math.PI * 2.0;
        int alpha = (int) (fade * 20);
        smokeSheet(consumer, pose, 0.02, -0.01, phase, 0.70, 0.12, t, phase, 8, alpha);
        smokeSheet(consumer, pose, -0.03, 0.03, phase + 2.1, 0.62, 0.10, t, phase + 1.0, 8, alpha);
    }

    /**
     * Build-up after the trap arms: coals brighten, low flames wake and the
     * ground starts to glow. Age runs 0 (armed) to 1 (about to erupt).
     */
    public static void drawZharkaWindupFire(VertexConsumer consumer, Matrix4f pose,
                                            double time, float age, float fade) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        int alpha = (int) (fade * (130 + age * 100));
        for (int i = 0; i < 4; i++) {
            double angle = i * 1.570796 + 0.5;
            double cx = Math.cos(angle) * 0.12;
            double cz = Math.sin(angle) * 0.12;
            double height = (0.30 + age * 0.75) * (0.92 + 0.08 * Math.sin(t * 5.0 + angle * 3.0));
            tongue(consumer, pose, cx, cz, 0.012, angle + Math.PI / 2,
                    height, 0.11, t, angle * 2.0, 10, alpha);
        }
    }

    /** Low smoke thickens during the warning without a geometric outline. */
    public static void drawZharkaWindupField(VertexConsumer consumer, Matrix4f pose,
                                             double time, float age, float fade) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        int alpha = (int) (fade * (25 + age * 40));
        for (int i = 0; i < 3; i++) {
            double angle = i * 2.094398 + 0.4;
            smokeSheet(consumer, pose, Math.cos(angle) * 0.08, Math.sin(angle) * 0.08,
                    angle + Math.PI * 0.5, 0.80, 0.14, t, angle * 1.7, 8, alpha);
        }
    }

    /**
     * Eruption: tall narrow pillar with a white-hot core. Age runs 0 (strike)
     * to 1 (burnt out); the column sinks and widens as it dies.
     */
    public static void drawZharkaEruptionFire(VertexConsumer consumer, Matrix4f pose,
                                              double time, float age, float fade) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        float power = 1.0F - age;
        int alpha = (int) (fade * (150 + 80 * power));
        for (int i = 0; i < 7; i++) {
            double angle = i * 0.897598 + 0.3;
            double cx = Math.cos(angle) * 0.15;
            double cz = Math.sin(angle) * 0.15;
            double height = (1.15 + power * 0.65) * (0.93 + 0.10 * Math.sin(angle * 3 + t * 2.4));
            tongue(consumer, pose, cx, cz, 0.012, angle + Math.PI / 2,
                    height, 0.19, t, angle * 2.3, 14, alpha);
        }
        int coreAlpha = (int) (fade * (200 + 40 * power));
        for (int i = 0; i < 4; i++) {
            double angle = i * 1.570796 + 0.7;
            double cx = Math.cos(angle) * 0.06;
            double cz = Math.sin(angle) * 0.06;
            double height = (1.35 + power * 0.65) * (0.94 + 0.09 * Math.sin(t * 6.4 + angle * 4.0));
            for (int plane = 0; plane < 2; plane++) {
                tongue(consumer, pose, cx, cz, 0.012, angle + plane * Math.PI / 2,
                        height, 0.10, t, angle * 3.1 + plane * 2.0, 14, coreAlpha);
            }
        }
        // The first moments vent sideways in uneven tongues, not a circular wave.
        float blast = Math.max(0.0F, 1.0F - age * 2.6F);
        for (int i = 0; i < 7; i++) {
            double angle = i * 2.399963 + 0.25 * Math.sin(i * 7.1);
            double spread = (0.45 + (i % 3) * 0.16) * (1.0 + age * 0.6);
            double height = (0.55 + (i % 4) * 0.18) * (0.8 + 0.2 * power);
            flameJet(consumer, pose, angle, spread, height, t, i * 1.37,
                    (int) (fade * blast * (125 + (i % 3) * 30)));
        }
    }

    /** Smoke rises from scattered vents as the flame column burns out. */
    public static void drawZharkaEruptionField(VertexConsumer consumer, Matrix4f pose,
                                               double time, float age, float fade) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        float power = 1.0F - age;
        int smokeAlpha = (int) (fade * (40 + 60 * power));
        for (int i = 0; i < 5; i++) {
            double angle = i * 1.256637 + 0.35;
            double radius = 0.06 + (i % 3) * 0.10;
            smokeSheet(consumer, pose, Math.cos(angle) * radius, Math.sin(angle) * radius,
                    angle + Math.PI * 0.5, 1.00, 0.17 + (i % 2) * 0.05,
                    t, angle * 1.7, 10, smokeAlpha);
        }
    }

    private static void flameJet(VertexConsumer consumer, Matrix4f pose,
                                 double angle, double spread, double height,
                                 double t, double phase, int alpha) {
        if (alpha <= 0) {
            return;
        }
        double dx = Math.cos(angle), dz = Math.sin(angle);
        double sideX = -dz, sideZ = dx;
        int steps = 8;
        for (int step = 0; step < steps; step++) {
            for (int corner = 0; corner < 4; corner++) {
                float v = (step + (corner >= 2 ? 1 : 0)) / (float) steps;
                float u = (corner == 0 || corner == 3) ? 0.0F : 1.0F;
                double radial = spread * Math.pow(v, 1.15);
                double sway = Math.sin(t * 5.3 + phase + v * 7.0) * 0.08 * v;
                double width = 0.15 * (1.0 - v * 0.72);
                double across = (u * 2.0 - 1.0) * width;
                vertex(consumer, pose,
                        (float) (dx * (0.08 + radial) + sideX * (across + sway)),
                        (float) (0.04 + height * v * (1.0 - 0.22 * v)),
                        (float) (dz * (0.08 + radial) + sideZ * (across + sway)),
                        255, 255, 255, alpha, u, v);
            }
        }
    }

    /** One vertical flame sheet of stacked quads, sway growing toward the tip. */
    private static void tongue(VertexConsumer consumer, Matrix4f pose,
                               double cx, double cz, double yBase, double yaw,
                               double height, double halfW,
                               double t, double phase, int steps, int alpha) {
        if (alpha <= 0 || height <= 0.0) {
            return;
        }
        double dx = Math.cos(yaw), dz = Math.sin(yaw);
        float[] us = {0.0F, 1.0F, 1.0F, 0.0F};
        for (int step = 0; step < steps; step++) {
            float v0 = step / (float) steps;
            float v1 = (step + 1) / (float) steps;
            float[] vs = {v0, v0, v1, v1};
            for (int corner = 0; corner < 4; corner++) {
                float v = vs[corner];
                float u = us[corner];
                double taper = 1.0 - v * 0.72;
                double breathe = 1.0 + 0.08 * Math.sin(t * 6.0 + phase + v * 4.0);
                double swayX = Math.sin(t * 4.2 + phase + v * 5.5) * v * 0.10
                        + Math.sin(t * 7.3 + phase * 1.7 + v * 9.0) * v * 0.035;
                double swayZ = Math.cos(t * 3.6 + phase + v * 6.2) * v * 0.09;
                double across = (u * 2 - 1) * halfW * taper;
                vertex(consumer, pose,
                        (float) (cx + swayX + dx * across),
                        (float) (yBase + v * height * breathe),
                        (float) (cz + swayZ + dz * across),
                        255, 255, 255, alpha, u, v);
            }
        }
    }

    /** Irregular scorched soil with shader-driven ember cracks and soft edges. */
    public static void drawZharkaGround(VertexConsumer consumer, Matrix4f pose,
                                        float radius, float heat, float fade, long seed) {
        if (fade <= 0.0F) {
            return;
        }
        int segments = 32;
        int bands = 4;
        int red = clamp8((int) (86 + heat * 130));
        int green = clamp8((int) (37 + heat * 40));
        int blue = clamp8((int) (24 + heat * 12));
        for (int band = 0; band < bands; band++) {
            float r0 = band / (float) bands;
            float r1 = (band + 1) / (float) bands;
            int a0 = clamp8((int) (fade * (150 + heat * 60) * (1.0F - r0 * r0)));
            int a1 = clamp8((int) (fade * (150 + heat * 60) * (1.0F - r1 * r1)));
            for (int step = 0; step < segments; step++) {
                double angle0 = step * Math.PI * 2.0 / segments;
                double angle1 = (step + 1) * Math.PI * 2.0 / segments;
                groundVertex(consumer, pose, angle0, r0, radius, seed, red, green, blue, a0);
                groundVertex(consumer, pose, angle0, r1, radius, seed, red, green, blue, a1);
                groundVertex(consumer, pose, angle1, r1, radius, seed, red, green, blue, a1);
                groundVertex(consumer, pose, angle1, r0, radius, seed, red, green, blue, a0);
            }
        }
    }

    private static void groundVertex(VertexConsumer consumer, Matrix4f pose, double angle,
                                     float radial, float radius, long seed,
                                     int red, int green, int blue, int alpha) {
        double warp = 1.0 + 0.10 * Math.sin(angle * 5.0 + seed * 0.011)
                + 0.055 * Math.sin(angle * 11.0 - seed * 0.007);
        float x = (float) (Math.cos(angle) * radial * radius * warp);
        float z = (float) (Math.sin(angle) * radial * radius * warp);
        vertex(consumer, pose, x, 0.018F, z, red, green, blue, alpha,
                0.5F + x / (radius * 2.4F), 0.5F + z / (radius * 2.4F));
    }

    /**
     * Toxic kissel pool: an acid-bright domed surface with bubbling bumps, dark
     * venom cores and a soft irregular edge. The dome reads as a boiling
     * mass instead of a flat puddle.
     */
    public static void drawLiquid(VertexConsumer consumer, Matrix4f pose,
                                  double time, float fade, int steps) {
        double t = time * Math.PI / 120;
        for (int band = 0; band < 12; band++) {
            for (int step = 0; step < steps; step++) {
                for (int corner = 0; corner < 4; corner++) {
                    double a = (step + (corner >= 2 ? 1 : 0)) * Math.PI * 2 / steps;
                    double r = (band + (corner == 1 || corner == 2 ? 1 : 0)) / 12.0;
                    double edge = 0.87 + 0.04 * Math.sin(a * 5 + t) + 0.025 * Math.cos(a * 9 - t);
                    // Domed boiling surface: center rises, plus fast bubble bumps.
                    double dome = (1 - r * r) * 0.055;
                    double bubbles = 0.010 * Math.sin(a * 7 + r * 16 - t * 3.1)
                            * Math.sin(a * 3 - r * 9 + t * 2.2);
                    double y = 0.012 + dome + bubbles
                            + 0.008 * Math.sin(a * 3 + r * 12 - t * 2);
                    double veins = 0.5 + 0.5 * Math.sin(a * 5 + Math.sin(r * 13 - t) * 2 + t);
                    double cores = 0.5 + 0.5 * Math.sin(a * 3 - r * 10 + t * 1.4)
                            * Math.sin(a * 8 + r * 6 - t * 0.9);
                    int alpha = (int) (fade * Math.min(1.0, (1.0 - r) * 5.0) * 235);
                    // Acid palette: lime body, yellow-hot veins, dark venom cores.
                    int red = (int) (110 + 110 * veins - 55 * cores);
                    int green = (int) (200 + 55 * veins - 40 * cores);
                    int blue = (int) (22 + 30 * veins - 12 * cores);
                    vertex(consumer, pose, new Vec3(Math.cos(a) * r * edge, y, Math.sin(a) * r * edge),
                            clamp8(red), clamp8(green), clamp8(blue), alpha);
                }
            }
        }
    }

    private static int clamp8(int value) {
        return value < 0 ? 0 : Math.min(255, value);
    }

    /**
     * Toxic fumes over the kissel pool: rising acid bubbles and thin vapour
     * jets. Drawn as camera-facing soft segments so they read from any angle;
     * coordinates are field-local (pool radius ~1, surface at y ~0.07).
     */
    public static void drawKisselFumes(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                       double time, float fade, long seed, int fadeAlpha) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        double seedPhase = (double) (seed & 1023L) / 1023.0 * Math.PI * 2.0;
        // Rising bubble columns: short glowing dashes spiralling upward.
        for (int lane = 0; lane < 10; lane++) {
            double phase = seedPhase + lane * 2.399963;
            double rise = (t * 0.35 + lane * 0.61803398875) % 1.0;
            double radius = 0.15 + 0.55 * ((lane * 0.37) % 1.0)
                    + 0.05 * Math.sin(phase + rise * 9.0);
            double angle = phase + rise * 5.0 + 0.4 * Math.sin(t * 1.7 + phase);
            double yBase = 0.06 + rise * 0.55;
            double length = 0.05 + 0.06 * (1.0 - rise);
            Vec3 from = new Vec3(Math.cos(angle) * radius, yBase,
                    Math.sin(angle) * radius);
            Vec3 to = new Vec3(Math.cos(angle + 0.25) * radius, yBase + length,
                    Math.sin(angle + 0.25) * radius);
            float life = (float) (Math.sin(Math.PI * Math.min(1.0, rise * 1.05)) * fade);
            int alpha = (int) (fadeAlpha * life * 0.55);
            float width = 0.020F + 0.022F * (1.0F - (float) rise);
            drawSoftSegment(consumer, pose, camera, from, to, width,
                    150, 255, 60, alpha);
            drawSoftSegment(consumer, pose, camera, from, to, width * 0.45F,
                    235, 255, 180, Math.min(255, alpha + 40));
        }
    }

    /** Irregular acid jets at discharge; no disk or expanding outline. */
    public static void drawKisselDischarge(VertexConsumer consumer, Matrix4f pose,
                                           Vec3 camera, float age, float fade) {
        if (fade <= 0.0F) {
            return;
        }
        float power = 1.0F - age;
        for (int lane = 0; lane < 18; lane++) {
            double angle = lane * 2.399963 + Math.sin(lane * 4.3) * 0.25;
            double spread = 0.20 + (lane % 5) * 0.14;
            double height = 0.24 + (lane % 4) * 0.14;
            Vec3 from = new Vec3(Math.cos(angle) * spread * 0.45, 0.07,
                    Math.sin(angle) * spread * 0.45);
            Vec3 to = new Vec3(Math.cos(angle) * spread * (0.85 + age * 0.6),
                    0.10 + height * (0.55 + age),
                    Math.sin(angle) * spread * (0.85 + age * 0.6));
            int alpha = (int) (fade * power * power * (130 + lane % 3 * 35));
            drawSoftSegment(consumer, pose, camera, from, to, 0.055F,
                    126, 220, 38, alpha);
            drawSoftSegment(consumer, pose, camera, from, to, 0.019F,
                    216, 255, 122, alpha / 2);
        }
    }

    /** A luminous center fading to transparent edges, with a stable end-on fallback. */
    public static void drawSoftSegment(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                       Vec3 from, Vec3 to, float width,
                                       int red, int green, int blue, int alpha) {
        Vec3 direction = to.subtract(from);
        if (alpha <= 0 || width <= 0 || direction.lengthSqr() < 1.0E-10) return;
        Vec3 side = direction.cross(camera.subtract(from.add(to).scale(0.5)));
        if (side.lengthSqr() < 1.0E-10) {
            side = direction.cross(Math.abs(direction.normalize().y) < 0.9
                    ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0));
        }
        side = side.normalize().scale(width * 2);
        vertex(consumer, pose, from.subtract(side), red, green, blue, 0);
        vertex(consumer, pose, to.subtract(side), red, green, blue, 0);
        vertex(consumer, pose, to, red, green, blue, alpha);
        vertex(consumer, pose, from, red, green, blue, alpha);
        vertex(consumer, pose, from, red, green, blue, alpha);
        vertex(consumer, pose, to, red, green, blue, alpha);
        vertex(consumer, pose, to.add(side), red, green, blue, 0);
        vertex(consumer, pose, from.add(side), red, green, blue, 0);
    }

    /**
     * Midpoint-displacement bolt from top to bottom. Depth 4 gives 16
     * sections; spread scales the sideways jitter relative to section length.
     */
    public static List<Segment> generateBolt(RandomSource random, Vec3 top, Vec3 bottom,
                                             int depth, double spread) {
        List<Vec3> points = new ArrayList<>();
        points.add(top);
        points.add(bottom);
        for (int level = 0; level < depth; level++) {
            List<Vec3> refined = new ArrayList<>(points.size() * 2 - 1);
            for (int i = 0; i < points.size() - 1; i++) {
                Vec3 a = points.get(i);
                Vec3 b = points.get(i + 1);
                refined.add(a);
                Vec3 dir = b.subtract(a);
                double length = dir.length();
                if (length < 1.0E-4D) {
                    continue;
                }
                Vec3 jitter = new Vec3(random.nextDouble() - 0.5D,
                        (random.nextDouble() - 0.5D) * 0.4D,
                        random.nextDouble() - 0.5D);
                // Strip the along-bolt component so the bolt keeps its length.
                Vec3 axis = dir.normalize();
                jitter = jitter.subtract(axis.scale(jitter.dot(axis)));
                refined.add(a.add(b).scale(0.5D).add(jitter.scale(length * spread)));
            }
            refined.add(points.get(points.size() - 1));
            points = refined;
        }
        List<Segment> segments = new ArrayList<>(points.size() - 1);
        for (int i = 0; i < points.size() - 1; i++) {
            segments.add(new Segment(points.get(i), points.get(i + 1)));
        }
        return segments;
    }

    /** Short side branches sprouting from random inner nodes of a bolt. */
    public static List<Segment> generateBranches(RandomSource random, List<Segment> main,
                                                 int count, double length, double spread) {
        List<Segment> branches = new ArrayList<>();
        if (main.size() < 3) {
            return branches;
        }
        for (int i = 0; i < count; i++) {
            Segment anchor = main.get(1 + random.nextInt(main.size() - 2));
            Vec3 start = anchor.from().add(anchor.to()).scale(0.5D);
            Vec3 tip = start.add(new Vec3(random.nextDouble() - 0.5D,
                    -random.nextDouble() * 0.7D, random.nextDouble() - 0.5D)
                    .normalize().scale(length * (0.5D + random.nextDouble() * 0.5D)));
            branches.addAll(generateBolt(random, start, tip, 2, spread));
        }
        return branches;
    }

    /**
     * Draws bolt sections as camera-facing ribbons. All coordinates are
     * field-local; cameraLocal is the camera position in the same space.
     */
    public static void drawRibbons(VertexConsumer consumer, Matrix4f pose, Vec3 cameraLocal,
                                   List<Segment> segments, float width,
                                   int red, int green, int blue, int alpha) {
        if (alpha <= 0 || segments.isEmpty()) {
            return;
        }
        float half = width / 2.0F;
        for (Segment segment : segments) {
            Vec3 mid = segment.from().add(segment.to()).scale(0.5D);
            Vec3 dir = segment.to().subtract(segment.from());
            if (dir.lengthSqr() < 1.0E-8D) {
                continue;
            }
            Vec3 view = cameraLocal.subtract(mid);
            if (view.lengthSqr() < 1.0E-8D) {
                view = new Vec3(0.0D, 0.0D, 1.0D);
            }
            Vec3 side = dir.normalize().cross(view.normalize());
            if (side.lengthSqr() < 1.0E-6D) {
                side = new Vec3(half, 0.0D, 0.0D);
            } else {
                side = side.normalize().scale(half);
            }
            quad(consumer, pose, segment.from().add(side), segment.from().subtract(side),
                    segment.to().subtract(side), segment.to().add(side),
                    red, green, blue, alpha);
            // Cross-plane copy so the bolt reads from every angle.
            Vec3 up = new Vec3(-side.z, side.y, side.x);
            quad(consumer, pose, segment.from().add(up), segment.from().subtract(up),
                    segment.to().subtract(up), segment.to().add(up),
                    red, green, blue, alpha / 2);
        }
    }

    /**
     * Vertical fading sheet between two points, billboarded around the Y axis
     * only (for funnel walls and blackhole veils that must stand upright).
     */
    public static void drawYSheet(VertexConsumer consumer, Matrix4f pose,
                                  float yawDegrees, float halfWidth, float height,
                                  float yBase, int red, int green, int blue, int alpha) {
        if (alpha <= 0) {
            return;
        }
        Vector3f right = new Vector3f(1.0F, 0.0F, 0.0F);
        right.rotateAxis((float) Math.toRadians(yawDegrees), 0.0F, 1.0F, 0.0F);
        Vec3 side = new Vec3(right.x() * halfWidth, 0.0D, right.z() * halfWidth);
        Vec3 base = new Vec3(0.0D, yBase, 0.0D);
        Vec3 top = new Vec3(0.0D, yBase + height, 0.0D);
        quad(consumer, pose, base.subtract(side), base.add(side),
                top.add(side), top.subtract(side), red, green, blue, alpha);
        quad(consumer, pose, base.add(side), base.subtract(side),
                top.subtract(side), top.add(side), red, green, blue, alpha);
    }

    private static void quad(VertexConsumer consumer, Matrix4f pose,
                             Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3,
                             int red, int green, int blue, int alpha) {
        vertex(consumer, pose, p0, red, green, blue, alpha);
        vertex(consumer, pose, p1, red, green, blue, alpha);
        vertex(consumer, pose, p2, red, green, blue, alpha);
        vertex(consumer, pose, p3, red, green, blue, alpha);
    }

    private static void vertex(VertexConsumer consumer, Matrix4f pose, Vec3 pos,
                               int red, int green, int blue, int alpha) {
        vertex(consumer, pose, (float) pos.x, (float) pos.y, (float) pos.z,
                red, green, blue, alpha,
                (float) (pos.x * 3 + pos.y), (float) (pos.z * 3 + pos.y * 2));
    }

    private static void vertex(VertexConsumer consumer, Matrix4f pose,
                               float x, float y, float z,
                               int red, int green, int blue, int alpha,
                               float u, float v) {
        VertexConsumer writer = consumer.vertex(pose, x, y, z)
                .color(red, green, blue, alpha);
        if (!AnomalyRenderTypes.usesShaderPackFallback()) {
            writer.uv(u, v);
        }
        writer.endVertex();
    }

    /** Yaw-only billboard rotation reused by procedural sheets. */
    public static float cameraYaw() {
        return net.minecraft.client.Minecraft.getInstance()
                .gameRenderer.getMainCamera().getYRot();
    }

    /** Helper to yaw-spin a value over time. */
    public static float spin(float time, float speed) {
        return (time * speed) % 360.0F;
    }

    static void drawVolumeEllipsoid(VertexConsumer consumer, AnomalyVolumeParams.Shape shape,
                                    int slices, int stacks, int red, int green, int blue, int alpha) {
        if (alpha <= 0 || slices < 3 || stacks < 2) {
            return;
        }
        float theta0 = 0.0F;
        float theta1 = shape.fullSphere() ? (float) Math.PI : (float) (Math.PI * 0.5);
        for (int stack = 0; stack < stacks; stack++) {
            float t0 = theta0 + (theta1 - theta0) * stack / stacks;
            float t1 = theta0 + (theta1 - theta0) * (stack + 1) / stacks;
            for (int slice = 0; slice < slices; slice++) {
                float p0 = (float) (Math.PI * 2.0 * slice / slices);
                float p1 = (float) (Math.PI * 2.0 * (slice + 1) / slices);
                volumeVertex(consumer, ellipsoidPoint(shape, t0, p0), red, green, blue, alpha);
                volumeVertex(consumer, ellipsoidPoint(shape, t1, p0), red, green, blue, alpha);
                volumeVertex(consumer, ellipsoidPoint(shape, t1, p1), red, green, blue, alpha);
                volumeVertex(consumer, ellipsoidPoint(shape, t0, p1), red, green, blue, alpha);
            }
        }
    }

    static void drawSteamIdle(VertexConsumer consumer, Matrix4f pose, double time, float fade, long seed) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        double phase = (double) (seed & 1023L) / 1023.0 * Math.PI * 2.0;
        int alpha = (int) (fade * 70);
        for (int i = 0; i < 5; i++) {
            double angle = phase + i * 1.256637;
            double radius = 0.08 + (i % 3) * 0.07;
            steamSheet(consumer, pose, Math.cos(angle) * radius, Math.sin(angle) * radius,
                    angle + Math.PI * 0.5, 0.85 + 0.12 * Math.sin(t + angle),
                    0.16 + (i % 2) * 0.04, t, angle * 1.4, 8, alpha);
        }
    }

    private static void steamSheet(VertexConsumer consumer, Matrix4f pose,
                                   double cx, double cz, double yaw,
                                   double height, double halfW,
                                   double t, double phase, int steps, int alpha) {
        double dx = Math.cos(yaw), dz = Math.sin(yaw);
        for (int step = 0; step < steps; step++) {
            float v0 = step / (float) steps;
            float v1 = (step + 1) / (float) steps;
            for (int corner = 0; corner < 4; corner++) {
                float v = corner < 2 ? v0 : v1;
                float u = (corner == 0 || corner == 3) ? 0.0F : 1.0F;
                double widen = 0.75 + v * 0.55;
                double swayX = Math.sin(t * 1.6 + phase + v * 3.4) * v * 0.14;
                double swayZ = Math.cos(t * 1.3 + phase * 1.2 + v * 2.8) * v * 0.12;
                double across = (u * 2.0 - 1.0) * halfW * widen;
                int vertexAlpha = (int) (alpha * Math.sin(Math.PI * v));
                vertex(consumer, pose,
                        (float) (cx + swayX + dx * across),
                        (float) (0.04 + v * height),
                        (float) (cz + swayZ + dz * across),
                        186, 198, 206, vertexAlpha, u, v);
            }
        }
    }

    private static Vec3 ellipsoidPoint(AnomalyVolumeParams.Shape shape, float theta, float phi) {
        double sinTheta = Math.sin(theta);
        return new Vec3(
                shape.rx() * sinTheta * Math.cos(phi),
                shape.yCenter() + shape.ry() * Math.cos(theta),
                shape.rz() * sinTheta * Math.sin(phi));
    }

    private static void volumeVertex(VertexConsumer consumer, Vec3 pos,
                                     int red, int green, int blue, int alpha) {
        consumer.vertex((float) pos.x, (float) pos.y, (float) pos.z)
                .color(red, green, blue, alpha)
                .uv((float) pos.x, (float) pos.z)
                .endVertex();
    }
}
