package com.raidpack.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.function.DoubleBinaryOperator;

/**
 * Restrained, non-cloudy world VFX for floating radiation pockets:
 * <ol>
 *   <li>Dry, pale-grey fallout ash specks slowly drifting and tumbling downward
 *       through the contaminated air (non-emissive {@code anomaly_ribbon} shard mode,
 *       so they dim naturally at dusk/night).</li>
 *   <li>Sparse, brief, cold blue-white air-ionization scintillation pinpricks
 *       (emissive {@code anomaly_energy} orb mode) matching the gamma flecks in
 *       {@code hud_contamination.fsh}.</li>
 * </ol>
 *
 * <p>No green fog, no large cloud billboards, and no scene-depth haze pass. Any
 * sample whose {@code groundOffset} returns {@code NaN} (roofs, structures,
 * water) is skipped so particles never perch on architecture.</p>
 */
final class AnomalyRadiationMesh {
    private static final double GOLDEN_ANGLE = 2.399963229728653D;
    /** Periods that evenly divide the 24000-tick day clock so midnight wrap never pops. */
    private static final double[] ASH_PERIODS = {200.0D, 240.0D, 300.0D, 400.0D};
    private static final double[] ION_PERIODS = {80.0D, 100.0D, 120.0D, 150.0D, 160.0D, 200.0D};

    private AnomalyRadiationMesh() {
    }

    /**
     * Emits slow-falling dry ash specks across the radiation pocket footprint.
     * Drawn in the non-emissive {@code ribbon} batch so night brightness dims them naturally.
     */
    static void emitAsh(VertexConsumer ribbon, Matrix4f pose, double time,
                        long seed, float fade, float radius, boolean strong,
                        DoubleBinaryOperator groundOffset) {
        if (fade <= 0.005F || radius <= 0.0F) {
            return;
        }
        double phase = Math.floorMod(seed, 997L) * (Math.PI * 2.0D / 997.0D);
        double windSlow = time * (Math.PI * 2.0D / 400.0D);
        double windMed = time * (Math.PI * 2.0D / 240.0D);
        double rotSlow = time * (Math.PI * 2.0D / 300.0D);
        double rotMed = time * (Math.PI * 2.0D / 200.0D);
        double seedFrac = Math.floorMod(seed, 53L) / 53.0D;

        int count = strong ? 78 : 52;
        for (int i = 0; i < count; i++) {
            double period = ASH_PERIODS[i & 3];
            double cycleVal = time / period + i * 0.1731D + seedFrac;
            double cycle = cycleVal - Math.floor(cycleVal);
            double life = Math.sin(Math.PI * cycle);
            if (life <= 0.015D) {
                continue;
            }

            double frac = (i + 0.5D) / count;
            double radial = Math.sqrt(frac);
            double angle = phase + i * GOLDEN_ANGLE;
            double baseDist = (0.05D + 0.91D * radial) * radius;
            double sway = windMed + angle + cycle * Math.PI * 2.0D;
            double driftAmp = 0.45D + (i % 4) * 0.16D;
            double x = Math.cos(angle) * baseDist
                    + Math.sin(sway) * driftAmp
                    + Math.cos(windSlow + i * 0.7D) * 0.32D;
            double z = Math.sin(angle) * baseDist
                    + Math.cos(sway * 0.9D + 0.6D) * driftAmp
                    - Math.sin(windSlow + i * 0.5D) * 0.32D;
            if (x * x + z * z > (double) radius * radius) {
                continue;
            }

            double ground = groundOffset.applyAsDouble(x, z);
            if (!Double.isFinite(ground)) {
                continue;
            }

            double fall = 1.0D - cycle;
            double maxHeight = (strong ? 3.5D : 2.8D) + (i % 3) * 0.42D;
            double y = ground + 0.14D + fall * maxHeight + Math.sin(windMed + i * 1.9D) * 0.07D;
            double edgeSoft = 1.0D - smoothstep(0.76D, 1.0D, radial) * 0.35D;
            int baseAlpha = strong ? (96 + (i % 3) * 20) : (74 + (i % 3) * 16);
            int alpha = Math.min(148, (int) Math.round(fade * life * edgeSoft * baseAlpha));
            if (alpha <= 1) {
                continue;
            }

            float size = (0.019F + (i % 4) * 0.007F) * (strong ? 1.08F : 1.0F);
            float yaw = (float) (rotSlow * (1 + (i % 3)) + angle);
            float pitch = (float) (rotMed * (1 + ((i + 1) % 2)) + i * 0.85D);
            float roll = (float) (-rotSlow * (1 + (i % 2)) + i * 1.37D);

            int r, g, b;
            switch (i % 3) {
                case 0 -> { r = 132; g = 134; b = 130; }
                case 1 -> { r = 168; g = 170; b = 165; }
                default -> { r = 200; g = 202; b = 197; }
            }
            AnomalyBoltMesh.drawDebrisShard(ribbon, pose,
                    (float) x, (float) y, (float) z,
                    size, yaw, pitch, roll, r, g, b, alpha);
        }
    }

    /**
     * Emits brief, sparse, cold blue-white ionization scintillation flashes.
     * Drawn in the emissive {@code energy} batch so faint gamma pinpricks stay
     * legible at dusk and night without lighting up the terrain.
     */
    static void emitIonization(VertexConsumer energy, Matrix4f pose, Vec3 camera,
                               double time, long seed, float fade, float radius,
                               boolean strong, DoubleBinaryOperator groundOffset) {
        if (fade <= 0.005F || radius <= 0.0F) {
            return;
        }
        int slots = strong ? 44 : 28;
        double duty = strong ? 0.145D : 0.115D;
        int peakAlpha = strong ? 190 : 148;
        double heightSpan = strong ? 3.2D : 2.5D;

        for (int i = 0; i < slots; i++) {
            double period = ION_PERIODS[i % ION_PERIODS.length];
            long cyclesPerDay = Math.round(24000.0D / period);
            long slotSalt = seed ^ ((long) (i + 1) * 0x9E3779B97F4A7C15L);
            double offset = unitFromBits(mix64(slotSalt));
            double clock = time / period + offset;
            double floorClock = Math.floor(clock);
            double phase = clock - floorClock;
            if (phase >= duty) {
                continue;
            }

            double pulse = phase / duty;
            double rise = smoothstep(0.0D, 0.18D, pulse);
            double tail = 1.0D - pulse;
            double envelope = Math.min(1.0D, rise * tail * tail * 1.48D);
            if (envelope <= 0.02D) {
                continue;
            }

            long cycleIndex = Math.floorMod((long) floorClock, cyclesPerDay);
            long h = mix64(slotSalt ^ (cycleIndex * 0xBF58476D1CE4E5B9L));
            double angle = unitFromBits(h) * Math.PI * 2.0D;
            double rFrac = 0.06D + 0.90D * Math.sqrt(unitFromBits(mix64(h ^ 0x94D049BB133111EBL)));
            double hFrac = unitFromBits(mix64(h ^ 0x2545F4914F6CDD1DL));
            double sizeFrac = unitFromBits(mix64(h ^ 0xD1B54A32D192ED03L));

            double dist = rFrac * radius;
            double x = Math.cos(angle) * dist;
            double z = Math.sin(angle) * dist;
            double ground = groundOffset.applyAsDouble(x, z);
            if (!Double.isFinite(ground)) {
                continue;
            }

            double y = ground + 0.28D + hFrac * heightSpan;
            int alpha = Math.min(210, (int) Math.round(fade * envelope * peakAlpha));
            if (alpha <= 2) {
                continue;
            }

            float size = (float) ((0.044D + sizeFrac * 0.036D)
                    * (strong ? 1.15D : 1.0D)
                    * (0.62D + 0.38D * envelope));
            int r, g, b;
            if ((h & 3L) == 0L) {
                r = 216;
                g = 232;
                b = 248;
            } else {
                r = 168;
                g = 212;
                b = 255;
            }
            AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera.x, camera.y, camera.z,
                    x, y, z, size, r, g, b, alpha);
        }
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static double unitFromBits(long bits) {
        return ((bits >>> 11) & 0x1FFFFFFFFFFFFFL) * (1.0D / (1L << 53));
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        double t = Math.max(0.0D, Math.min(1.0D, (x - edge0) / (edge1 - edge0)));
        return t * t * (3.0D - 2.0D * t);
    }
}
