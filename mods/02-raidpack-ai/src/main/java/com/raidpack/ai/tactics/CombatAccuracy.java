package com.raidpack.ai.tactics;

import com.raidpack.ai.SquadRank;

/**
 * Dynamic NPC aim accuracy model: initial sighting error on sudden contact,
 * settling over time on target, moving snap-fire penalty, suppression shock
 * and suppressive-fire spread. Pure Java.
 */
public final class CombatAccuracy {
    private CombatAccuracy() {}

    /**
     * Returns a multiplier applied to the NPC's base rank aim deviation degrees.
     *
     * @param rank NPC squad rank
     * @param lockedTicks ticks continuously tracking the visible target
     * @param surprised true on brand-new contact rather than re-peeking a watched lane
     * @param movingFire true when firing an emergency burst while relocating
     * @param suppressing true when laying suppressive fire on cover/last-known position
     * @param suppressionLevel current suppression [0, 1] inflicted on this NPC
     * @param targetLateralSpeed target lateral velocity in blocks/tick (0..0.35+)
     */
    public static double deviationMultiplier(
            SquadRank rank,
            int lockedTicks,
            boolean surprised,
            boolean movingFire,
            boolean suppressing,
            double suppressionLevel,
            double targetLateralSpeed
    ) {
        SquadRank safeRank = rank == null ? SquadRank.SKILLED : rank;
        double settling = settlingMultiplier(safeRank, Math.max(0, lockedTicks), surprised);
        double movement = movingFire ? 2.6 : 1.0;
        double suppressive = suppressing ? 1.55 : 1.0;
        double clampedSup = Math.max(0.0, Math.min(1.0, suppressionLevel));
        double shock = 1.0 + clampedSup * (safeRank == SquadRank.NOVICE ? 1.75 : safeRank == SquadRank.SKILLED ? 1.45 : 1.15);
        double strafe = 1.0 + Math.min(0.40, Math.max(0.0, targetLateralSpeed) * 1.4);
        return settling * movement * suppressive * shock * strafe;
    }

    /**
     * Doctrine-aware aim deviation: suppressive machine gunners lay a wider
     * saturation cone so four simultaneous LMGs pin the player down without
     * turning into instant cross-map lasers.
     */
    public static double deviationMultiplier(
            SquadRank rank,
            int lockedTicks,
            boolean surprised,
            boolean movingFire,
            boolean suppressing,
            double suppressionLevel,
            double targetLateralSpeed,
            NpcCombatStyle style
    ) {
        double base = deviationMultiplier(rank, lockedTicks, surprised, movingFire,
                suppressing, suppressionLevel, targetLateralSpeed);
        if (style != null && style.suppressive()) {
            return base * (suppressing ? 1.55 : 1.85);
        }
        return base;
    }

    /** First few shots after spotting an unexpected enemy are wider, then tighten as the shooter zeros in. */
    public static double settlingMultiplier(SquadRank rank, int lockedTicks, boolean surprised) {
        double peak;
        int settleDuration;
        switch (rank == null ? SquadRank.SKILLED : rank) {
            case NOVICE -> { peak = surprised ? 2.35 : 1.55; settleDuration = 45; }
            case SKILLED -> { peak = surprised ? 1.90 : 1.35; settleDuration = 35; }
            case VETERAN -> { peak = surprised ? 1.55 : 1.20; settleDuration = 26; }
            case MASTER -> { peak = surprised ? 1.35 : 1.12; settleDuration = 18; }
            default -> { peak = 1.90; settleDuration = 35; }
        }
        if (lockedTicks >= settleDuration) return 1.0;
        double progress = (double) Math.max(0, lockedTicks) / settleDuration;
        return 1.0 + (peak - 1.0) * (1.0 - progress);
    }

    /** Whether the shooter's current view yaw/pitch is aligned closely enough to fire at the aim point. */
    public static boolean aimAligned(float viewYaw, float viewPitch,
                                     double dx, double dy, double dz, double maxErrorDegrees) {
        double horiz = Math.hypot(dx, dz);
        if (horiz < 1.0e-4 && Math.abs(dy) < 1.0e-4) return true;
        double wantYaw = Math.toDegrees(Math.atan2(dz, dx)) - 90.0;
        double wantPitch = -Math.toDegrees(Math.atan2(dy, Math.max(1.0e-4, horiz)));
        double yawDiff = wrapDegrees(wantYaw - viewYaw);
        double pitchDiff = Math.abs(wantPitch - viewPitch);
        return Math.hypot(yawDiff, pitchDiff) <= maxErrorDegrees;
    }

    private static double wrapDegrees(double angle) {
        double wrapped = angle % 360.0;
        if (wrapped > 180.0) wrapped -= 360.0;
        if (wrapped < -180.0) wrapped += 360.0;
        return Math.abs(wrapped);
    }
}
