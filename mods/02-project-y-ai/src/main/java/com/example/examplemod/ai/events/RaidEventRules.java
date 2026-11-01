package com.example.examplemod.ai.events;

import java.util.Optional;
import java.util.function.IntSupplier;

/** Frequency and participation rules, independent of Minecraft for deterministic checks. */
public final class RaidEventRules {
    public static final long MINUTE = 20L * 60;
    public static final long GRACE = 3 * MINUTE;
    public static final long COOLDOWN = 15 * MINUTE;
    public static final double ASSIST_DAMAGE = 12;
    public enum Kind { AIRDROP, ROAMER, LUCKY, ASSIST }
    private RaidEventRules() {}

    /** One overall 3% roll per minute: each event occupies 0.75% of the range. */
    public static Optional<Kind> roll(int roll) {
        if (roll < 0 || roll >= 10_000) throw new IllegalArgumentException("Roll outside range");
        return roll < 300 ? Optional.of(Kind.values()[roll / 75]) : Optional.empty();
    }
    public static final class Schedule {
        private long nextCheck;
        private boolean used;
        public Schedule(long start) { nextCheck = start + GRACE; }
        public Optional<Kind> check(long now, long nextAllowed, boolean paused, IntSupplier random) {
            if (used || now < nextCheck) return Optional.empty();
            nextCheck = now + MINUTE;
            if (paused || now < nextAllowed) return Optional.empty();
            return roll(random.getAsInt());
        }
        public void spawned() { used = true; }
        public boolean used() { return used; }
    }
    /** Damage is capped by the victim's remaining health by the caller. */
    public static final class Assistance {
        private double damage;
        private int kills;
        private boolean betrayed, claimed;
        public void damage(double amount) { if (Double.isFinite(amount) && amount > 0) damage += amount; }
        public void kill() { kills++; }
        public void betray() { betrayed = true; }
        public boolean eligible(boolean enemiesDead, boolean survivor) {
            return enemiesDead && survivor && !betrayed && !claimed && (kills > 0 || damage >= ASSIST_DAMAGE);
        }
        public boolean claim(boolean enemiesDead, boolean survivor) {
            if (!eligible(enemiesDead, survivor)) return false;
            claimed = true;
            return true;
        }
        public boolean betrayed() { return betrayed; }
        public boolean claimed() { return claimed; }
    }
}
