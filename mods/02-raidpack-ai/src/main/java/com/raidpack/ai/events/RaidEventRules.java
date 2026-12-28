package com.raidpack.ai.events;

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
    /** Runner: the meeting anchor and the hidden stash both live in the 96–160 band. */
    public static final int RUNNER_MIN_DISTANCE = 96, RUNNER_MAX_DISTANCE = 160;
    /** Chance per eligible minute for the independent runner channel (5% / min, ~30% in 10 min, ~58% in 20 min). */
    public static final int RUNNER_SPAWN_CHANCE_BPS = 500;
    /** Runner payment: 20 000–30 000 roubles in steps of 500. */
    public static final int RUNNER_REWARD_MIN = 20_000, RUNNER_REWARD_STEP = 500;
    public static final int RUNNER_REWARD_STEPS = (30_000 - RUNNER_REWARD_MIN) / RUNNER_REWARD_STEP;
    public static int runnerReward(int step) {
        if (step < 0 || step > RUNNER_REWARD_STEPS) throw new IllegalArgumentException("Runner reward step outside range");
        return RUNNER_REWARD_MIN + step * RUNNER_REWARD_STEP;
    }
    public static boolean airdropDistance(double horizontalSquared) {
        return airdropDistance(horizontalSquared, AIRDROP_MIN_DISTANCE);
    }
    public static boolean airdropDistance(double horizontalSquared, double minDistance) {
        return Double.isFinite(horizontalSquared) && horizontalSquared >= minDistance * minDistance;
    }
    public enum Channel { COMBAT, CONTACT, AIRDROP, RIFT, UNSTABLE, HOTZONE, CONVOY, RUNNER, SCIENTISTS, AMBUSH, HIT }
    public enum Kind {
        AIRDROP(Channel.AIRDROP), ROAMER(Channel.CONTACT), LUCKY(Channel.CONTACT), ASSIST(Channel.COMBAT),
        RIFT(Channel.RIFT), UNSTABLE(Channel.UNSTABLE), HOTZONE(Channel.HOTZONE),
        CONVOY(Channel.CONVOY), RUNNER(Channel.RUNNER), SCIENTISTS(Channel.SCIENTISTS),
        AMBUSH(Channel.AMBUSH), HIT(Channel.HIT);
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
            case CONVOY -> roll < ConvoyEventRules.SPAWN_CHANCE_BPS
                    ? Optional.of(Kind.CONVOY) : Optional.empty();
            case RUNNER -> roll < RUNNER_SPAWN_CHANCE_BPS
                    ? Optional.of(Kind.RUNNER) : Optional.empty();
            case SCIENTISTS -> roll < ScientistScanRules.SPAWN_CHANCE_BPS
                    ? Optional.of(Kind.SCIENTISTS) : Optional.empty();
            case AMBUSH -> BanditAmbushRules.rollTrap(roll)
                    ? Optional.of(Kind.AMBUSH) : Optional.empty();
            case HIT -> HitSquadRules.roll(roll)
                    ? Optional.of(Kind.HIT) : Optional.empty();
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
                    : start + (channel == Channel.COMBAT ? combatDelay(random)
                            : channel == Channel.AIRDROP ? MINUTE
                            : channel == Channel.CONVOY ? ConvoyEventRules.FIRST_CHECK_DELAY : GRACE);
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
        public void shift(long deltaTicks) {
            if (deltaTicks > 0L && nextCheck < Long.MAX_VALUE / 2) {
                nextCheck += deltaTicks;
            }
        }
    }
    /** Only the evidence issued for this encounter can close it, once. */
    public static final class Assistance {
        private final UUID evidenceId;
        private long expires;
        private boolean claimed;

        public Assistance(UUID evidenceId, long expires) {
            this.evidenceId = evidenceId;
            this.expires = expires;
        }

        public UUID evidenceId() { return evidenceId; }

        public void shift(long deltaTicks) {
            if (deltaTicks > 0L && expires < Long.MAX_VALUE / 2) {
                expires += deltaTicks;
            }
        }

        public boolean claim(UUID recovered, long now) {
            if (claimed || now >= expires || !evidenceId.equals(recovered)) return false;
            claimed = true;
            return true;
        }
    }
}
