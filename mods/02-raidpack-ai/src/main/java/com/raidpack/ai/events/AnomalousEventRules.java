package com.raidpack.ai.events;

import com.raidpack.anomalies.AnomalyType;
import com.raidpack.anomalies.AnomalyInstance;
import com.raidpack.content.ArtefactCatalog;
import com.raidpack.infection.InfectionTier;
import com.raidpack.region.ZoneRegion;
import com.raidpack.world.RaidLocations;
import com.raidpack.world.RaidTier;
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
    public static final int RARE_PACK_ARTEFACTS = 3;
    public static final int RARE_PACK_TIER = 2;
    public static final int RARE_PACK_MIN_BRIGHTNESS = 3;
    public static final int RARE_PACK_MAX_BRIGHTNESS = 4;
    public static final int RIFT_WAVE_COUNT = 2;
    /** The installation runs for exactly 100 seconds; the monitor gains one percent per second. */
    public static final long RIFT_STABILIZATION_TICKS = 100 * 20L;
    /** Mutant waves strike inside the run: the first after 20 seconds, the second 35 seconds later. */
    public static final long RIFT_WAVE_FIRST = 20 * 20L;
    public static final long RIFT_WAVE_SPACING = 35 * 20L;
    /** Distance beyond which the player leaves a running installation undefended. */
    public static final double RIFT_DEFEND_RADIUS = 48.0D;
    /** Grace window before mutants destroy an unattended running installation. */
    public static final long RIFT_ABANDON_TICKS = 10 * 20L;
    public static final int CARRIED_DOSE = 10;    // T1 per second before suit filtration
    public static final int CARRIED_DOSE_T2 = 20; // T2 per second before suit filtration
    public static final int FIELD_DOSE = 5;       // T1 per second close to the unstable container
    public static final int FIELD_DOSE_T2 = 10;   // T2 per second close to the unstable container
    public static final int FIELD_RADIUS = 15;    // strong dose, blocks
    public static final int BACKGROUND_DOSE = 1;    // T1 tick pulses, one unit per four seconds
    public static final int BACKGROUND_DOSE_T2 = 2; // T2 tick pulses, two units per four seconds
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
     * The rift opens any anomaly type on a ground-level field four times the
     * usual size: twelve by eight by twelve instead of three by two by three.
     */
    public static AnomalyInstance riftAnomaly(String owner, String dimension, Vec3 point, AnomalyType type) {
        BlockPos min = BlockPos.containing(point).offset(-5, 0, -5);
        ZoneRegion region = new ZoneRegion("event_" + owner + "_rift", "anomaly_" + type.id(), dimension,
                min, min.offset(11, 7, 11));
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

    /** Raw carried radiation (units/sec before suit filtration) for the container's raid tier. */
    public static int carriedDose(RaidTier raidTier) {
        return raidTier == RaidTier.MIDDLE ? CARRIED_DOSE_T2 : CARRIED_DOSE;
    }

    /** Carried unstable radiation always stays tier 4 so suits scale it linearly without neutralizing it. */
    public static InfectionTier carriedTier(RaidTier raidTier) {
        return InfectionTier.TIER_4;
    }

    /** Close-range radiation (units/sec before suit filtration) within {@link #FIELD_RADIUS}. */
    public static int fieldDose(RaidTier raidTier) {
        return raidTier == RaidTier.MIDDLE ? FIELD_DOSE_T2 : FIELD_DOSE;
    }

    /** Protection tier of the close-range field: T1 requires level 2 (60%), T2 requires level 3 (90%). */
    public static InfectionTier fieldTier(RaidTier raidTier) {
        return raidTier == RaidTier.MIDDLE ? InfectionTier.TIER_3 : InfectionTier.TIER_2;
    }

    /** Weak background radiation (units per {@link #BACKGROUND_INTERVAL} ticks) up to {@link #BACKGROUND_RADIUS}. */
    public static int backgroundDose(RaidTier raidTier) {
        return raidTier == RaidTier.MIDDLE ? BACKGROUND_DOSE_T2 : BACKGROUND_DOSE;
    }

    /** Protection tier of the wide background trace: T1 requires level 1 (30%), T2 requires level 2 (60%). */
    public static InfectionTier backgroundTier(RaidTier raidTier) {
        return raidTier == RaidTier.MIDDLE ? InfectionTier.TIER_2 : InfectionTier.TIER_1;
    }

    /** Resolves the higher of two container tiers when multiple cases are carried together. */
    public static RaidTier strongerTier(RaidTier a, RaidTier b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.number() >= b.number() ? a : b;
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

    /** Barter rare pack rolls high brightness: grade 3 (75%) or grade 4 (25%). */
    public static int rarePackBrightness(int roll) {
        return ScientistScanRules.rollHighBrightness(roll);
    }

    /**
     * Rift stabilization is a pure device run timer: the installation works for
     * a fixed 100 seconds and the mutant waves are hazards inside that window,
     * not gates. Progress is derived from the start time, so it can neither
     * stall on an empty wave nor jump, and completion fires exactly once.
     */
    public static final class Rift {
        private boolean started, ready, claimed, destroyed;
        private int waves;
        private long startedAt;
        private long leftAt = -1L;
        public boolean start(long now, boolean guardsDead) {
            if (started || destroyed || !guardsDead) return false;
            started = true;
            startedAt = now;
            leftAt = -1L;
            return true;
        }
        public boolean started() { return started; }
        public boolean ready() { return ready; }
        public boolean destroyed() { return destroyed; }
        public boolean abandoned() { return started && !ready && !destroyed && leftAt >= 0L; }
        public int waves() { return waves; }
        /**
         * Tracks whether the player has left the running installation undefended.
         * Returns {@code true} once when mutants destroy the device after the grace window.
         */
        public boolean abandonTick(long now, boolean playerNear) {
            if (!started || ready || destroyed) { leftAt = -1L; return false; }
            if (playerNear) { leftAt = -1L; return false; }
            if (leftAt < 0L) { leftAt = now; return false; }
            if (now - leftAt >= RIFT_ABANDON_TICKS) {
                destroyed = true;
                leftAt = -1L;
                return true;
            }
            return false;
        }
        /** A wave is due at its fixed slot once the previous wave is confirmed cleared. */
        public boolean waveDue(long now, boolean previousCleared) {
            return started && !ready && !destroyed && waves < RIFT_WAVE_COUNT && previousCleared
                    && now >= startedAt + RIFT_WAVE_FIRST + waves * RIFT_WAVE_SPACING;
        }
        public void waveSpawned() {
            if (!started || destroyed || waves >= RIFT_WAVE_COUNT) throw new IllegalStateException("No rift wave is due");
            waves++;
        }
        /** Stabilization ends with the run time, even if a late wave is still alive. */
        public boolean complete(long now) {
            if (!started || ready || destroyed || now - startedAt < RIFT_STABILIZATION_TICKS) return false;
            ready = true;
            leftAt = -1L;
            return true;
        }
        public boolean claim() {
            if (!ready || claimed || destroyed) return false;
            claimed = true;
            return true;
        }
        /** One percent per second of run time; never negative and never over the finish. */
        public int progress(long now) {
            if (destroyed) return 0;
            if (ready) return 100;
            if (!started) return 0;
            long elapsed = Math.max(0, now - startedAt);
            return (int) Math.min(99, elapsed * 100 / RIFT_STABILIZATION_TICKS);
        }
    }
}
