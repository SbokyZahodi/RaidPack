package com.example.examplemod.ai.events;

import java.util.Optional;
import java.util.function.IntSupplier;

/** Frequency and participation rules, independent of Minecraft for deterministic checks. */
public final class RaidEventRules {
    public static final long MINUTE = 20L * 60;
    public static final long GRACE = 3 * MINUTE;
    public static final long COOLDOWN = 15 * MINUTE;
    public static final long COMBAT_MIN = 4 * MINUTE;
    public static final long COMBAT_MAX = 7 * MINUTE;
    public static final double ASSIST_DAMAGE = 12;
    public enum Channel { COMBAT, CONTACT }
    public enum Kind {
        AIRDROP(Channel.COMBAT), ROAMER(Channel.CONTACT), LUCKY(Channel.CONTACT), ASSIST(Channel.COMBAT),
        RIFT(Channel.COMBAT), UNSTABLE(Channel.COMBAT);
        public final Channel channel;
        Kind(Channel channel) { this.channel = channel; }
    }
    private RaidEventRules() {}

    /** Contacts retain their original 0.75% per kind; combat chooses a kind when due. */
    public static Optional<Kind> roll(Channel channel, int roll) {
        if (roll < 0 || roll >= 10_000) throw new IllegalArgumentException("Roll outside range");
        if (channel == Channel.COMBAT) return Optional.of(switch (roll / 2500) {
            case 0 -> Kind.AIRDROP;
            case 1 -> Kind.ASSIST;
            case 2 -> Kind.RIFT;
            default -> Kind.UNSTABLE;
        });
        return roll < 150 ? Optional.of(roll < 75 ? Kind.ROAMER : Kind.LUCKY) : Optional.empty();
    }
    private static long combatDelay(IntSupplier random) {
        int roll = random.getAsInt();
        if (roll < 0 || roll >= 10_000) throw new IllegalArgumentException("Roll outside range");
        return COMBAT_MIN + (COMBAT_MAX - COMBAT_MIN) * roll / 9999;
    }
    public static final class Schedule {
        private final Channel channel;
        private long nextCheck;
        private boolean used;
        public Schedule(Channel channel, long start, IntSupplier random) {
            this.channel = channel;
            nextCheck = start + (channel == Channel.COMBAT ? combatDelay(random) : GRACE);
        }
        public Optional<Kind> check(long now, long nextAllowed, boolean paused, IntSupplier random) {
            if (used || now < nextCheck) return Optional.empty();
            nextCheck = now + MINUTE;
            if (paused || now < nextAllowed) return Optional.empty();
            return roll(channel, random.getAsInt());
        }
        public void spawned() { used = true; }
        public void completed(long now, IntSupplier random) {
            if (!used || channel != Channel.COMBAT) return;
            used = false;
            nextCheck = now + combatDelay(random);
        }
        public boolean used() { return used; }
        public long nextCheck() { return nextCheck; }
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
