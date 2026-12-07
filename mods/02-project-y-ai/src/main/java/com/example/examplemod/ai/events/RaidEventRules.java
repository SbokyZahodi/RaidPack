package com.example.examplemod.ai.events;

import java.util.Optional;
import java.util.UUID;
import java.util.function.IntSupplier;

/** Frequency and participation rules, independent of Minecraft for deterministic checks. */
public final class RaidEventRules {
    public static final long MINUTE = 20L * 60;
    public static final long GRACE = 3 * MINUTE;
    public static final long COOLDOWN = 15 * MINUTE;
    public static final long COMBAT_MIN = 4 * MINUTE;
    public static final long COMBAT_MAX = 7 * MINUTE;
    public static final int AIRDROP_MIN_DISTANCE = 176, AIRDROP_MAX_DISTANCE = 240;
    /**
     * When no loaded terrain sits inside the preferred 176–240 band (short
     * render distance), the drop may land this much closer to the player
     * instead of skipping the event entirely.
     */
    public static final int AIRDROP_FALLBACK_MIN = 112;
    public static final int AIRDROP_SQUAD_SIZE = 3;
    public static boolean airdropDistance(double horizontalSquared) {
        return airdropDistance(horizontalSquared, AIRDROP_MIN_DISTANCE);
    }
    public static boolean airdropDistance(double horizontalSquared, double minDistance) {
        return Double.isFinite(horizontalSquared) && horizontalSquared >= minDistance * minDistance;
    }
    public enum Channel { COMBAT, CONTACT, AIRDROP, RIFT, UNSTABLE, HOTZONE }
    public enum Kind {
        AIRDROP(Channel.AIRDROP), ROAMER(Channel.CONTACT), LUCKY(Channel.CONTACT), ASSIST(Channel.COMBAT),
        RIFT(Channel.RIFT), UNSTABLE(Channel.UNSTABLE), HOTZONE(Channel.HOTZONE);
        public final Channel channel;
        Kind(Channel channel) { this.channel = channel; }
    }
    private RaidEventRules() {}

    public static boolean prepopulated(Channel channel) {
        return channel == Channel.RIFT || channel == Channel.UNSTABLE || channel == Channel.HOTZONE;
    }
    /** Independent 30% draws for rift, unstable and airdrop, optionally overridden by raid modifier. */
    public static Optional<Kind> roll(Channel channel, int roll) {
        return roll(channel, roll, 3000, 3000);
    }

    public static Optional<Kind> roll(Channel channel, int roll, int airdropChanceBps, int unstableChanceBps) {
        if (roll < 0 || roll >= 10_000) throw new IllegalArgumentException("Roll outside range");
        return switch (channel) {
            case COMBAT -> Optional.of(Kind.ASSIST);
            case CONTACT -> roll < 150 ? Optional.of(roll < 75 ? Kind.ROAMER : Kind.LUCKY) : Optional.empty();
            case AIRDROP -> roll < Math.max(0, Math.min(10_000, airdropChanceBps))
                    ? Optional.of(Kind.AIRDROP) : Optional.empty();
            case RIFT -> roll < 3000 ? Optional.of(Kind.RIFT) : Optional.empty();
            case UNSTABLE -> roll < Math.max(0, Math.min(10_000, unstableChanceBps))
                    ? Optional.of(Kind.UNSTABLE) : Optional.empty();
            case HOTZONE -> Optional.of(Kind.HOTZONE);
        };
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
            nextCheck = prepopulated(channel) ? Long.MAX_VALUE
                    : start + (channel == Channel.COMBAT ? combatDelay(random) : channel == Channel.AIRDROP ? MINUTE : GRACE);
        }
        public Optional<Kind> check(long now, long nextAllowed, boolean paused, IntSupplier random) {
            return check(now, nextAllowed, paused, random, 3000, 3000);
        }

        public Optional<Kind> check(long now, long nextAllowed, boolean paused, IntSupplier random,
                                    int airdropChanceBps, int unstableChanceBps) {
            if (used || now < nextCheck) return Optional.empty();
            nextCheck = now + MINUTE;
            if (paused || now < nextAllowed) return Optional.empty();
            return roll(channel, random.getAsInt(), airdropChanceBps, unstableChanceBps);
        }
        public void spawned() { used = true; }
        public void completed(long now, IntSupplier random) {
            if (!used || channel != Channel.COMBAT && channel != Channel.AIRDROP) return;
            used = false;
            nextCheck = now + (channel == Channel.AIRDROP ? MINUTE : combatDelay(random));
        }
        public boolean used() { return used; }
        public long nextCheck() { return nextCheck; }
    }
    /** Only the evidence issued for this encounter can close it, once. */
    public static final class Assistance {
        private final UUID evidenceId;
        private final long expires;
        private boolean claimed;

        public Assistance(UUID evidenceId, long expires) {
            this.evidenceId = evidenceId;
            this.expires = expires;
        }

        public UUID evidenceId() { return evidenceId; }

        public boolean claim(UUID recovered, long now) {
            if (claimed || now >= expires || !evidenceId.equals(recovered)) return false;
            claimed = true;
            return true;
        }
    }
}
