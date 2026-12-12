package com.raidpack.ai.tactics;

/** Shared movement/fire timing in server ticks; reloads remain independent of firing permission. */
public final class NpcCombatCycle {
    public enum Phase { SETTLING, FIRING, RELOCATING, HIDDEN }
    private Phase phase = Phase.SETTLING;
    private long since, deadline;
    private int bursts;

    public void arrive(long now, boolean hidden, int salt) {
        arrive(now, hidden, salt, 6);
    }

    public void arrive(long now, boolean hidden, int salt, int settlingTicks) {
        phase = hidden ? Phase.HIDDEN : Phase.SETTLING;
        since = now;
        deadline = now + (hidden ? 24 + Math.floorMod(salt, 17) : Math.max(1, settlingTicks));
        bursts = 0;
    }

    /** Extends hiding behind cover when suppressed by incoming fire. */
    public void extendHide(long now, int extraTicks) {
        if (phase == Phase.HIDDEN && extraTicks > 0) {
            deadline = Math.max(deadline, now + extraTicks);
        }
    }

    /** Immediately breaks out of a blind approach into a brief settle-and-fire window. */
    public void interruptToFire(long now, int settlingTicks) {
        phase = Phase.SETTLING;
        since = now;
        deadline = now + Math.max(1, settlingTicks);
        bursts = 0;
    }

    /** Holds the current firing lane longer while covering a bounding squadmate. */
    public void holdOverwatch(long now, int minRemainingTicks) {
        if (phase == Phase.FIRING) {
            deadline = Math.max(deadline, now + Math.max(1, minRemainingTicks));
        }
    }

    public void move() { phase = Phase.RELOCATING; }
    public void tick(long now) {
        if (phase == Phase.SETTLING && now >= deadline) {
            phase = Phase.FIRING;
            since = now;
            deadline = now + 60;
        }
    }
    public void burst(long now) {
        if (phase == Phase.FIRING && ++bursts >= 2) deadline = Math.min(deadline, Math.max(now, since + 20));
    }
    public boolean decide(long now) { return now >= deadline && phase != Phase.SETTLING && phase != Phase.RELOCATING; }
    public boolean canFire() { return phase == Phase.FIRING; }
    public Phase phase() { return phase; }
}
