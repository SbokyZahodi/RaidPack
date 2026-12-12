package com.raidpack.ai.tactics;

import com.raidpack.ai.SquadRank;

/**
 * Pure-Java cover-healing state machine for wounded human NPCs.
 *
 * <p>When a fighter drops below their rank's wound threshold and carries a
 * medkit, they retreat behind cover and bandage for ~3-3.5 seconds without
 * shooting. Taking damage or being rushed cancels the bandage without
 * consuming the medkit.</p>
 */
public final class NpcFieldHealing {
    public static final long HEAL_COOLDOWN_TICKS = 500L;
    public static final double RUSH_INTERRUPT_RANGE = 8.0;

    public enum HealKind {
        NONE(0.0, 0),
        MEDKIT(0.40, 72),
        ARMY_MEDKIT(0.55, 64),
        SCI_MEDKIT(0.70, 56);

        private final double healFraction;
        private final int durationTicks;

        HealKind(double healFraction, int durationTicks) {
            this.healFraction = healFraction;
            this.durationTicks = durationTicks;
        }

        public double healFraction() { return healFraction; }
        public int durationTicks() { return durationTicks; }
    }

    public enum TickResult { IDLE, IN_PROGRESS, CANCELLED, COMPLETED }

    private HealKind activeKind = HealKind.NONE;
    private long finishTick;
    private long nextAllowedTick;

    public boolean active() { return activeKind != HealKind.NONE; }
    public HealKind activeKind() { return activeKind; }

    public boolean wantsToHeal(double healthRatio, SquadRank rank, boolean zombified,
                               boolean hasMedkit, long now) {
        if (zombified || !hasMedkit || active() || now < nextAllowedTick) return false;
        double threshold = switch (rank == null ? SquadRank.SKILLED : rank) {
            case NOVICE -> 0.40;
            case SKILLED -> 0.45;
            case VETERAN, MASTER -> 0.50;
        };
        return healthRatio > 0.0 && healthRatio <= threshold;
    }

    public boolean begin(long now, HealKind kind) {
        if (kind == null || kind == HealKind.NONE || active()) return false;
        activeKind = kind;
        finishTick = now + kind.durationTicks();
        return true;
    }

    public TickResult tick(long now, boolean exposedToEnemy, boolean hurtNow, double enemyDistance) {
        if (!active()) return TickResult.IDLE;
        if (hurtNow || (exposedToEnemy && enemyDistance <= RUSH_INTERRUPT_RANGE)) {
            activeKind = HealKind.NONE;
            nextAllowedTick = now + 80L; // Brief cooldown before retrying cover heal.
            return TickResult.CANCELLED;
        }
        if (now >= finishTick) {
            activeKind = HealKind.NONE;
            nextAllowedTick = now + HEAL_COOLDOWN_TICKS;
            return TickResult.COMPLETED;
        }
        return TickResult.IN_PROGRESS;
    }

    public void reset() {
        activeKind = HealKind.NONE;
        finishTick = 0L;
    }
}
