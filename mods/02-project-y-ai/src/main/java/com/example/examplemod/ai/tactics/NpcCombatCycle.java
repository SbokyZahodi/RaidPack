package com.example.examplemod.ai.tactics;

/** Shared movement/fire timing in server ticks; reloads remain independent of firing permission. */
public final class NpcCombatCycle {
    public enum Phase { SETTLING, FIRING, RELOCATING, HIDDEN }
    private Phase phase = Phase.SETTLING;
    private long since, deadline;
    private int bursts;

    public void arrive(long now, boolean hidden, int salt) {
        phase = hidden ? Phase.HIDDEN : Phase.SETTLING;
        since = now;
        deadline = now + (hidden ? 24 + Math.floorMod(salt, 17) : 6);
        bursts = 0;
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
