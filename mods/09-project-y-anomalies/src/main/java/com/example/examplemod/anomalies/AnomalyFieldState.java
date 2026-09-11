package com.example.examplemod.anomalies;

/**
 * Server-side discharge state of a single anomaly field.
 *
 * <p>Traps ({@code IDLE -> WINDUP -> DISCHARGE -> COOLDOWN}) arm when a victim
 * enters the inner zone: WINDUP is the visible/audible warning the reference
 * client gives before the strike, so escape stays possible. Auras reuse the
 * same record with {@code IDLE} counting down to the next periodic discharge
 * while the field stays occupied.</p>
 */
public final class AnomalyFieldState {
    public enum Phase {
        IDLE,
        WINDUP,
        COOLDOWN
    }

    private Phase phase = Phase.IDLE;
    private int timerTicks;

    public Phase phase() {
        return phase;
    }

    public int timerTicks() {
        return timerTicks;
    }

    public void arm(int windupTicks) {
        this.phase = Phase.WINDUP;
        this.timerTicks = Math.max(1, windupTicks);
    }

    public void coolDown(int cooldownTicks) {
        this.phase = Phase.COOLDOWN;
        this.timerTicks = Math.max(1, cooldownTicks);
    }

    public void settle(int idleTicks) {
        this.phase = Phase.IDLE;
        this.timerTicks = Math.max(0, idleTicks);
    }

    public void disarm() {
        this.phase = Phase.IDLE;
        this.timerTicks = 0;
    }

    /** Counts one scan step down; returns true on expiry. */
    public boolean tickDown(int stepTicks) {
        if (timerTicks <= 0) {
            return phase != Phase.IDLE;
        }
        timerTicks -= stepTicks;
        return timerTicks <= 0;
    }
}
