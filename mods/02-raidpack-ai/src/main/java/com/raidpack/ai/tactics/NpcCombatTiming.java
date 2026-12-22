package com.raidpack.ai.tactics;

import com.raidpack.ai.SquadRank;

/** Combat decisions independent of navigation and TaCZ weapon cooldowns. */
public final class NpcCombatTiming {
    private NpcCombatTiming() { }

    public static int reactionTicks(int jitter) {
        return 2 + Math.floorMod(jitter, 3);
    }

    /**
     * Human reaction delay before the first shot on a target, scaled by rank,
     * whether the contact was unexpected, and engagement distance.
     */
    public static int initialReactionTicks(SquadRank rank, boolean surprised, double distance, int jitter) {
        int base;
        int span;
        switch (rank == null ? SquadRank.SKILLED : rank) {
            case NOVICE -> { base = surprised ? 12 : 6; span = surprised ? 6 : 3; }
            case SKILLED -> { base = surprised ? 9 : 5; span = surprised ? 5 : 3; }
            case VETERAN -> { base = surprised ? 7 : 4; span = surprised ? 4 : 2; }
            case MASTER -> { base = surprised ? 5 : 3; span = surprised ? 3 : 2; }
            default -> { base = surprised ? 9 : 5; span = surprised ? 5 : 3; }
        }
        int rangeExtra = distance > 35.0 ? (int) Math.min(4, Math.round((distance - 35.0) / 12.0)) : 0;
        return base + rangeExtra + Math.floorMod(jitter, span);
    }

    public static int burstPauseTicks(int weaponCooldown, int jitter) {
        return Math.max(2, Math.min(6, weaponCooldown)) + Math.floorMod(jitter, 3);
    }

    /** Burst cadence adjusted for weapon class, rank and suppressive vs aimed fire. */
    public static int burstPauseTicks(int weaponCooldown, WeaponClass weapon, SquadRank rank,
                                      boolean suppressing, int jitter) {
        int base = burstPauseTicks(weaponCooldown, jitter);
        double weaponScale = weapon == null ? 1.0 : weapon.burstPauseScale();
        double rankScale = switch (rank == null ? SquadRank.SKILLED : rank) {
            case NOVICE -> 1.30;
            case SKILLED -> 1.05;
            case VETERAN -> 0.90;
            case MASTER -> 0.80;
        };
        double modeScale = suppressing ? 1.15 : 1.0;
        return Math.max(3, (int) Math.round(base * weaponScale * rankScale * modeScale));
    }

    /** Burst cadence with operator doctrine: suppressive machine gunners keep near-continuous fire. */
    public static int burstPauseTicks(int weaponCooldown, WeaponClass weapon, SquadRank rank,
                                      boolean suppressing, NpcCombatStyle style, int jitter) {
        if (style != null && style.suppressive()) {
            return 1 + Math.floorMod(jitter, 2);
        }
        return burstPauseTicks(weaponCooldown, weapon, rank, suppressing, jitter);
    }

    /** Number of shots in one burst for aimed, moving or suppressive fire. */
    public static int burstShots(int baseBurst, boolean movingFire, boolean suppressiveFire,
                                 NpcCombatStyle style, int jitter) {
        int safeBase = Math.max(1, baseBurst);
        if (style != null && style.suppressive()) {
            if (movingFire) {
                return 5 + Math.floorMod(jitter, 4);
            }
            if (suppressiveFire) {
                return 12 + Math.floorMod(jitter, 7);
            }
            return 10 + Math.floorMod(jitter, 7);
        }
        if (movingFire) {
            return Math.max(1, Math.min(2, safeBase));
        }
        if (suppressiveFire) {
            return Math.max(3, Math.min(5, safeBase + 1));
        }
        return safeBase;
    }

    /** Healthy fighters push to medium range; wounded fighters keep more space. */
    public static double preferredRange(double healthRatio, int salt) {
        return (healthRatio < 0.4 ? 16.0 : 9.0) + Math.floorMod(salt, 4);
    }

    /** Weapon-aware engagement distance: shotguns/SMGs close in, rifles hold mid, DMRs hold long. */
    public static double preferredRange(double healthRatio, WeaponClass weapon, int salt) {
        if (weapon == null) return preferredRange(healthRatio, salt);
        return weapon.preferredRange(healthRatio, salt);
    }

    public static float forward(double distance, double preferredRange) {
        if (distance > preferredRange + 2) return 0.8F;
        if (distance < 4) return -0.45F;
        return 0.0F;
    }

    public static float forward(double distance, double preferredRange, WeaponClass weapon) {
        if (weapon == null) return forward(distance, preferredRange);
        if (distance > Math.max(preferredRange + 4.0, weapon.maxComfortRange())) return 0.8F;
        if (distance < weapon.minComfortRange()) return -0.55F;
        return 0.0F;
    }
}
