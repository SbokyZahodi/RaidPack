package com.example.examplemod.ai.events;

import com.example.examplemod.anomalies.AnomalyType;
import com.example.examplemod.anomalies.AnomalyInstance;
import com.example.examplemod.content.ArtefactCatalog;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.world.RaidLocations;
import com.example.examplemod.world.RaidTier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Server encounter transitions, independent of entities and rendering. */
public final class AnomalousEventRules {
    public static final int CASE_SLOTS = 6;
    public static final int RIFT_ARTEFACTS = 3;
    public static final int UNSTABLE_ARTEFACTS = 3;
    public static final int RIFT_WAVE_COUNT = 2;
    /** The installation runs for exactly 100 seconds; the monitor gains one percent per second. */
    public static final long RIFT_STABILIZATION_TICKS = 100 * 20L;
    /** Mutant waves strike inside the run: the first after 20 seconds, the second 35 seconds later. */
    public static final long RIFT_WAVE_FIRST = 20 * 20L;
    public static final long RIFT_WAVE_SPACING = 35 * 20L;
    public static final int CARRIED_DOSE = 10; // per second before suit filtration
    public static final int FIELD_DOSE = 5;    // per second close to the unstable container
    public static final int FIELD_RADIUS = 15; // strong dose, blocks
    public static final int BACKGROUND_DOSE = 1; // tick pulses, about one unit per four seconds
    public static final int BACKGROUND_INTERVAL = 80;
    public static final int BACKGROUND_RADIUS = 48;
    /** Dense temporary field around the unstable case: much thicker than the old four-anomaly ring. */
    public static final int ANOMALY_FIELD_COUNT = 21;
    public static final int ANOMALY_FIELD_RADIUS = 18;
    public static final int ANOMALY_CLEARING_RADIUS = 6;
    public static final int ANOMALY_MAX_HEIGHT_DELTA = 6;
    public static final double ANOMALY_MIN_SEPARATION = 5.0D;
    /** A difficult slope or an authored anomaly zone may swallow a few spots, not the whole field. */
    public static final int ANOMALY_MIN_PLACED = 12;
    /**
     * Field types that can be crossed on foot. Black holes are left out of
     * the dense cluster: a captured player can be thrown between packed
     * fields and never reach the case.
     */
    private static final AnomalyType[] ANOMALY_FIELD_TYPES = {
            AnomalyType.ELECTRA, AnomalyType.TRAMPOLINE, AnomalyType.CAROUSEL,
            AnomalyType.LIGHTER, AnomalyType.STEAM, AnomalyType.KISSEL
    };
    /** One planned field offset from the case; world placement may reject it. */
    public record AnomalySpot(double x, double z, AnomalyType type) { }

    /**
     * The rift opens any anomaly type on a ground-level field twice the usual
     * size: six by four by six instead of three by two by three.
     */
    public static AnomalyInstance riftAnomaly(String owner, String dimension, Vec3 point, AnomalyType type) {
        BlockPos min = BlockPos.containing(point).offset(-2, 0, -2);
        ZoneRegion region = new ZoneRegion("event_" + owner + "_rift", "anomaly_" + type.id(), dimension,
                min, min.offset(5, 3, 5));
        return new AnomalyInstance(region, type);
    }
    /**
     * Deterministic dense scatter for the unstable container. Spots keep the
     * center clearing free, stay inside the outer radius and never crowd each
     * other, so the whole cluster reads as one anomaly field. The cycle of
     * types starts at a random offset and repeats evenly.
     */
    public static List<AnomalySpot> anomalyField(long seed) {
        Random random = new Random(seed);
        List<AnomalySpot> spots = new ArrayList<>(ANOMALY_FIELD_COUNT);
        int typeOffset = random.nextInt(ANOMALY_FIELD_TYPES.length);
        double inner = ANOMALY_CLEARING_RADIUS;
        double outer = ANOMALY_FIELD_RADIUS;
        double separation = ANOMALY_MIN_SEPARATION * ANOMALY_MIN_SEPARATION;
        int attempts = ANOMALY_FIELD_COUNT * 40;
        while (spots.size() < ANOMALY_FIELD_COUNT && attempts-- > 0) {
            double angle = random.nextDouble() * Math.PI * 2;
            double radius = Math.sqrt(inner * inner
                    + random.nextDouble() * (outer * outer - inner * inner));
            double x = Math.cos(angle) * radius;
            double z = Math.sin(angle) * radius;
            boolean crowded = false;
            for (AnomalySpot spot : spots) {
                double dx = spot.x() - x, dz = spot.z() - z;
                if (dx * dx + dz * dz < separation) { crowded = true; break; }
            }
            if (crowded) continue;
            AnomalyType type = ANOMALY_FIELD_TYPES[(typeOffset + spots.size()) % ANOMALY_FIELD_TYPES.length];
            spots.add(new AnomalySpot(x, z, type));
        }
        return List.copyOf(spots);
    }
    private AnomalousEventRules() { }

    static RaidTier unstableRaidTier(RaidLocations.Location location) {
        return RaidTier.forLocation(location.id());
    }

    static ArtefactCatalog.Tier unstableRewardTier(RaidTier raidTier, int roll) {
        if (roll < 0 || roll >= 100) throw new IllegalArgumentException("Roll outside range");
        return switch (raidTier) {
            case SOUTH -> roll < 94 ? ArtefactCatalog.Tier.COMMON
                    : roll < 99 ? ArtefactCatalog.Tier.UNCOMMON : ArtefactCatalog.Tier.RARE;
            case MIDDLE -> roll < 30 ? ArtefactCatalog.Tier.COMMON
                    : roll < 75 ? ArtefactCatalog.Tier.UNCOMMON
                    : roll < 97 ? ArtefactCatalog.Tier.RARE : ArtefactCatalog.Tier.EPIC;
        };
    }
    /** The rift case gives common artefacts on level one and uncommon ones on level two. */
    public static ArtefactCatalog.Tier riftRewardTier(int locationLevel) {
        return locationLevel >= 2 ? ArtefactCatalog.Tier.UNCOMMON : ArtefactCatalog.Tier.COMMON;
    }

    /**
     * Rift stabilization is a pure device run timer: the installation works for
     * a fixed 100 seconds and the mutant waves are hazards inside that window,
     * not gates. Progress is derived from the start time, so it can neither
     * stall on an empty wave nor jump, and completion fires exactly once.
     */
    public static final class Rift {
        private boolean started, ready, claimed;
        private int waves;
        private long startedAt;
        public boolean start(long now, boolean guardsDead) {
            if (started || !guardsDead) return false;
            started = true;
            startedAt = now;
            return true;
        }
        public boolean started() { return started; }
        public boolean ready() { return ready; }
        public int waves() { return waves; }
        /** A wave is due at its fixed slot once the previous wave is confirmed cleared. */
        public boolean waveDue(long now, boolean previousCleared) {
            return started && !ready && waves < RIFT_WAVE_COUNT && previousCleared
                    && now >= startedAt + RIFT_WAVE_FIRST + waves * RIFT_WAVE_SPACING;
        }
        public void waveSpawned() {
            if (!started || waves >= RIFT_WAVE_COUNT) throw new IllegalStateException("No rift wave is due");
            waves++;
        }
        /** Stabilization ends with the run time, even if a late wave is still alive. */
        public boolean complete(long now) {
            if (!started || ready || now - startedAt < RIFT_STABILIZATION_TICKS) return false;
            ready = true;
            return true;
        }
        public boolean claim() {
            if (!ready || claimed) return false;
            claimed = true;
            return true;
        }
        /** One percent per second of run time; never negative and never over the finish. */
        public int progress(long now) {
            if (ready) return 100;
            if (!started) return 0;
            long elapsed = Math.max(0, now - startedAt);
            return (int) Math.min(99, elapsed * 100 / RIFT_STABILIZATION_TICKS);
        }
    }
}
