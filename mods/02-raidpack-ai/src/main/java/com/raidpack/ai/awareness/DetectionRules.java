package com.raidpack.ai.awareness;

import com.raidpack.ai.SquadRank;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Pure-Java human perception math: field of view, distance, posture, movement,
 * darkness/weather and gradual recognition so emerging over a ridge never triggers
 * an instantaneous 360-degree lock.
 */
public final class DetectionRules {
    public static final double DIRECT_FOV_HALF_DEG = 62.0;
    public static final double ALERT_DIRECT_FOV_HALF_DEG = 78.0;
    public static final double PERIPHERAL_FOV_HALF_DEG = 115.0;
    public static final double ALERT_PERIPHERAL_FOV_HALF_DEG = 130.0;
    public static final double BASE_CLEAR_DAY_RANGE = 104.0;
    public static final double SUSPICION_THRESHOLD = 0.35;
    public static final double DETECTED_THRESHOLD = 1.0;

    public enum Posture { STANDING, CROUCHING, PRONE }

    public record Environment(double daylight, int blockLight, boolean raining, boolean thundering) {
        public static final Environment CLEAR_DAY = new Environment(1.0, 0, false, false);

        public Environment {
            daylight = clamp(daylight, 0.0, 1.0);
            blockLight = Math.max(0, Math.min(15, blockLight));
        }

        /** Combined lighting & weather visibility multiplier in [0.42, 1.0]. */
        public double visibilityFactor() {
            double lightFromBlock = blockLight / 15.0;
            // Dusk/overcast stays fairly visible; only true dark night sharply cuts visibility.
            double light = Math.max(daylight, lightFromBlock * 0.92);
            double lightFactor = 0.56 + 0.44 * Math.pow(light, 0.75);
            double weatherFactor = thundering ? 0.76 : raining ? 0.88 : 1.0;
            return clamp(lightFactor * weatherFactor, 0.42, 1.0);
        }
    }

    public record Sample(
            double distance,
            double angleDegrees,
            boolean fullBodyVisible,
            Posture posture,
            boolean sprinting,
            boolean moving,
            boolean recentGunshot,
            boolean alert,
            SquadRank rank,
            boolean zombified,
            double maxRange,
            Environment environment
    ) {
        public Sample {
            distance = Math.max(0.0, distance);
            angleDegrees = Math.abs(angleDegrees);
            posture = posture == null ? Posture.STANDING : posture;
            rank = rank == null ? SquadRank.SKILLED : rank;
            environment = environment == null ? Environment.CLEAR_DAY : environment;
            maxRange = Math.max(1.0, maxRange);
        }
    }

    private DetectionRules() {}

    /** Signed-free horizontal angle in [0, 180] between observer head yaw and target direction. */
    public static double horizontalAngleDegrees(float headYawDegrees, double dx, double dz) {
        if (dx * dx + dz * dz < 1.0e-6) return 0.0;
        double targetYaw = Math.toDegrees(Math.atan2(dz, dx)) - 90.0;
        double diff = (targetYaw - headYawDegrees) % 360.0;
        if (diff > 180.0) diff -= 360.0;
        if (diff < -180.0) diff += 360.0;
        return Math.abs(diff);
    }

    /** Effective visual detection range given lighting, weather, posture and alert state. */
    public static double effectiveRange(Environment env, Posture posture, boolean sprinting,
                                        boolean recentGunshot, boolean alert, boolean zombified, double maxRange) {
        Environment safeEnv = env == null ? Environment.CLEAR_DAY : env;
        double base = Math.min(maxRange, zombified ? 24.0 : BASE_CLEAR_DAY_RANGE);
        double envScale = safeEnv.visibilityFactor();
        double postureScale = switch (posture == null ? Posture.STANDING : posture) {
            case STANDING -> sprinting ? 1.15 : 1.0;
            case CROUCHING -> 0.74;
            case PRONE -> 0.55;
        };
        double alertScale = alert ? 1.15 : 1.0;
        double shotFloor = recentGunshot ? Math.min(maxRange, 80.0) : 0.0;
        return Math.max(shotFloor, Math.min(maxRange, base * envScale * postureScale * alertScale));
    }

    /**
     * Awareness fill rate per second (1.0 = full recognition in 1 second).
     * Returns 0 when outside FOV or beyond effective visibility range.
     */
    public static double fillRatePerSecond(Sample s) {
        double range = effectiveRange(s.environment(), s.posture(), s.sprinting(),
                s.recentGunshot(), s.alert(), s.zombified(), s.maxRange());
        if (s.distance() > range) return 0.0;

        double directHalf = s.alert() ? ALERT_DIRECT_FOV_HALF_DEG : DIRECT_FOV_HALF_DEG;
        double peripheralHalf = s.alert() ? ALERT_PERIPHERAL_FOV_HALF_DEG : PERIPHERAL_FOV_HALF_DEG;
        double fovFactor;
        if (s.angleDegrees() <= directHalf) {
            fovFactor = 1.0;
        } else if (s.angleDegrees() <= peripheralHalf) {
            double t = (s.angleDegrees() - directHalf) / (peripheralHalf - directHalf);
            fovFactor = 0.65 - 0.25 * t;
        } else {
            // Behind the NPC: only close audible presence (never instant spotting at distance).
            if (s.recentGunshot() && s.distance() <= 20.0) {
                fovFactor = 0.65;
            } else if (s.posture() == Posture.STANDING && (s.moving() || s.sprinting()) && s.distance() <= 6.0) {
                fovFactor = 0.55;
            } else if (s.distance() <= 2.5) {
                fovFactor = 0.45;
            } else {
                return 0.0;
            }
        }

        // Distance curve: snappy up close (~0.35s), fair at mid-range (~0.7-1.1s), deliberate over ridges (~1.5-2.2s).
        double distanceRate;
        if (s.distance() <= 10.0) {
            distanceRate = 3.0;
        } else if (s.distance() <= 24.0) {
            distanceRate = 3.0 - (s.distance() - 10.0) / 14.0 * 1.45; // 3.0 -> 1.55
        } else if (s.distance() <= 50.0) {
            distanceRate = 1.55 - (s.distance() - 24.0) / 26.0 * 0.70; // 1.55 -> 0.85
        } else {
            distanceRate = Math.max(0.45, 0.85 - (s.distance() - 50.0) / 55.0 * 0.40);
        }

        double postureFactor = switch (s.posture()) {
            case STANDING -> s.sprinting() ? 1.35 : s.moving() ? 1.05 : 0.88;
            case CROUCHING -> s.moving() ? 0.68 : 0.54;
            case PRONE -> s.moving() ? 0.48 : 0.36;
        };

        // Only head peeking over a hill crest is slower to spot than a full silhouette, without making NPCs blind.
        double silhouetteFactor = s.fullBodyVisible() ? 1.0 : 0.68;
        double envFactor = 0.55 + 0.45 * s.environment().visibilityFactor();
        double alertFactor = s.alert() ? 1.55 : 1.0;
        double shotFactor = s.recentGunshot() ? 2.0 : 1.0;
        double rankFactor = s.zombified() ? 0.55 : switch (s.rank()) {
            case NOVICE -> 0.85;
            case SKILLED -> 1.00;
            case VETERAN -> 1.18;
            case MASTER -> 1.35;
        };

        return distanceRate * fovFactor * postureFactor * silhouetteFactor
                * envFactor * alertFactor * shotFactor * rankFactor;
    }

    /** Per-NPC awareness tracker for candidate threats before full combat lock. */
    public static final class DetectionMeter {
        private static final double DECAY_PER_SECOND = 0.22;
        private final Map<Object, Entry> entries = new HashMap<>();

        private static final class Entry {
            double level;
            long lastSeenTick;
        }

        /** Advances awareness for one visible candidate over {@code deltaTicks} ticks. */
        public double observe(Object candidate, Sample sample, int deltaTicks, long now) {
            return observe(candidate, sample, deltaTicks, now, 1.0);
        }

        /** Advances awareness scaled by an extra target concealment factor (e.g. optical camouflage). */
        public double observe(Object candidate, Sample sample, int deltaTicks, long now, double concealmentScale) {
            if (candidate == null || deltaTicks <= 0 || concealmentScale <= 0.0) return 0.0;
            double rate = fillRatePerSecond(sample) * clamp(concealmentScale, 0.0, 1.0);
            Entry entry = entries.computeIfAbsent(candidate, ignored -> new Entry());
            if (rate > 0.0) {
                entry.level = clamp(entry.level + rate * (deltaTicks / 20.0), 0.0, 1.0);
                entry.lastSeenTick = now;
            }
            return entry.level;
        }

        /** Boosts awareness directly (e.g. ally called out contact or nearby gunfire). */
        public void boost(Object candidate, double floor, long now) {
            if (candidate == null) return;
            Entry entry = entries.computeIfAbsent(candidate, ignored -> new Entry());
            entry.level = Math.max(entry.level, clamp(floor, 0.0, 1.0));
            entry.lastSeenTick = now;
        }

        /** Decays candidates that were not observed on this scan tick. */
        public void decayUnseen(long now, int deltaTicks) {
            if (entries.isEmpty() || deltaTicks <= 0) return;
            double drop = DECAY_PER_SECOND * (deltaTicks / 20.0);
            Iterator<Map.Entry<Object, Entry>> it = entries.entrySet().iterator();
            while (it.hasNext()) {
                Entry entry = it.next().getValue();
                if (entry.lastSeenTick < now) {
                    entry.level -= drop;
                    if (entry.level <= 0.001) it.remove();
                }
            }
        }

        public double level(Object candidate) {
            Entry entry = entries.get(candidate);
            return entry == null ? 0.0 : entry.level;
        }

        public void remove(Object candidate) {
            entries.remove(candidate);
        }

        public void clear() {
            entries.clear();
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
