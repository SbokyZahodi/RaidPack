package com.example.examplemod.ai.awareness;

/** Finite pursuit memory; later sight scans must not shorten a confirmed attack report. */
public final class ThreatMemory {
    private static final int SIGHT_TICKS = 200;
    private static final int ATTACK_TICKS = 600;
    private int duration, remaining;

    public void notice(ThreatSelectionRules.Signal signal, boolean sameTarget) {
        int ticks = signal == ThreatSelectionRules.Signal.ALLY_HIT
                || signal == ThreatSelectionRules.Signal.DIRECT_HIT ? ATTACK_TICKS : SIGHT_TICKS;
        duration = sameTarget ? Math.max(duration, ticks) : ticks;
        remaining = duration;
    }

    public void tick(boolean visible) {
        remaining = visible ? duration : Math.max(0, remaining - 1);
    }

    public boolean active() { return remaining > 0; }
    public void clear() { duration = remaining = 0; }
}
