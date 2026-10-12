package com.example.examplemod.blowout;

import java.util.Random;

/**
 * Framework-free blowout tuning: phase schedule, damage escalation and
 * calm-interval rolls. Deliberately free of Minecraft types so it is covered
 * by plain {@code main()}-style tests without starting the game.
 */
public final class BlowoutBalance {
    /** Damage is applied on this cadence during the strike. */
    public static final long DAMAGE_HIT_INTERVAL_TICKS = 40L;
    /** Shelter is re-checked on this cadence (also the sync cadence). */
    public static final long STATUS_INTERVAL_TICKS = 20L;
    /** Fake-lightning cadence during the strike. */
    public static final long LIGHTNING_INTERVAL_TICKS = 80L;
    /** Rain begins only after the damaging phase, then persists into calm for three minutes. */
    public static final int AFTERMATH_RAIN_TICKS = 180 * 20;

    /** Re-check step used while rain holds back a pending emission, ticks. */
    public static final long WEATHER_HOLD_POLL_TICKS = 100L;

    /** Schema version of {@code BlowoutSavedData}. */
    public static final int SCHEMA_VERSION = 3;

    private BlowoutBalance() {
    }

    /**
     * Calm time before the next blowout, in ticks. Bounds are clamped and
     * swapped defensively so a broken config can never schedule the past.
     */
    public static long rollCalmTicks(Random random, int minSec, int maxSec) {
        int low = Math.max(1, Math.min(minSec, maxSec));
        int high = Math.max(1, Math.max(minSec, maxSec));
        int span = high - low + 1;
        return (long) (low + random.nextInt(span)) * 20L;
    }

    /**
     * Next-emission deadline while rain delays a pending blowout. The full
     * precursor lead-in is preserved and the re-check is delayed by one poll
     * step, so a long downpour does not reschedule the event every tick.
     */
    public static long holdForRain(long nowTicks, long pressureTicks) {
        return nowTicks + Math.max(0L, pressureTicks) + WEATHER_HOLD_POLL_TICKS;
    }

    /**
     * Magic damage of one strike hit outside shelter, escalating with the
     * time already spent in the strike. A full strike on open ground is
     * unsurvivable; the warning phase is the time to hide.
     */
    public static float strikeDamage(long strikeElapsedTicks) {
        if (strikeElapsedTicks < 200L) {
            return 4.0F;
        }
        if (strikeElapsedTicks < 500L) {
            return 8.0F;
        }
        return 14.0F;
    }

    /**
     * Sky intensity per phase: the warning ramps almost all the way to the
     * strike level, so the transition into the active phase is not a visual
     * jump. The client uses the same value for the sky tint and fog.
     */
    public static float intensity(BlowoutPhase phase, long remainingTicks, long totalTicks) {
        return totalTicks <= 0L ? 0.0F
                : BlowoutPresentation.intensity(phase, BlowoutPresentation.progress(remainingTicks, totalTicks));
    }

    public static long secondsLeft(long nowTicks, long phaseEndTicks) {
        return Math.max(0L, (phaseEndTicks - nowTicks + 19L) / 20L);
    }
}
