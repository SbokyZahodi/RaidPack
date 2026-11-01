package com.example.examplemod.blowout;

import com.example.examplemod.infection.InfectionTier;
import java.util.Random;

/**
 * Framework-free blowout tuning: phase schedule, the radiation pressure of the
 * strike and calm-interval rolls. Deliberately free of Minecraft types so it is
 * covered by plain {@code main()}-style tests without starting the game.
 */
public final class BlowoutBalance {
    /**
     * Radiation units pushed into an unsheltered body on every tick of the
     * strike. There is no instant hit and no ramp: the warning is the time to
     * hide, and on open ground the dose climbs by this much every tick until
     * the infection system's thresholds do the rest. Applying it per tick
     * keeps the HUD climbing smoothly and stops the dose on the same tick the
     * player reaches a roof.
     */
    public static final int RADIATION_PER_TICK = 2;

    /**
     * Tier of the emission cloud. No suit reaches the 100% protection level
     * that would neutralize it, so radiation always builds on open ground and a
     * sealed suit only cuts the dose to a fraction. The infection system keeps
     * clearing about five units a second on its own, so an unprotected body
     * crosses the damage threshold after about six seconds outside.
     */
    public static final InfectionTier RADIATION_TIER = InfectionTier.TIER_4;
    /** Shelter is re-checked on this cadence (also the sync cadence). */
    public static final long STATUS_INTERVAL_TICKS = 20L;
    /** Fake-lightning cadence during the strike. */
    public static final long LIGHTNING_INTERVAL_TICKS = 80L;
    /** Rain begins only after the strike, then persists into calm for three minutes. */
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
     * Detects a saved timetable the current world can no longer reach. A copy
     * or partial restore of a save can carry deadlines computed against a much
     * larger game-time clock, so the director would silently wait for a moment
     * that play can never arrive (the observed failure: emissions stopped for
     * days while the deadline sat ~18 real days of ticks into the future).
     * Two independent markers are used: a "past" event stored beyond the
     * current clock (last retick point after a rewind), and a next-emission
     * deadline far past anything the director writes itself (its rolls never
     * exceed one calm interval; the floor leaves room for the disabled park
     * and rain holds).
     */
    public static boolean timetableUnreachable(long nowGameTime, long nextBlowoutGameTime,
                                               long lastRetickGameTime, long maxIntervalSec) {
        if (lastRetickGameTime > nowGameTime) {
            return true;
        }
        long maxCalm = Math.max(1L, maxIntervalSec) * 20L;
        long horizon = nowGameTime + Math.max(72000L, 2L * maxCalm);
        return nextBlowoutGameTime > horizon;
    }

    /**
     * Sky intensity per phase: warning opens visibly and quickly reaches the
     * strike level while the player still has time to hide. The client uses
     * the same value for the sky tint and fog.
     */
    public static float intensity(BlowoutPhase phase, long remainingTicks, long totalTicks) {
        return totalTicks <= 0L ? 0.0F
                : BlowoutPresentation.intensity(phase, BlowoutPresentation.progress(remainingTicks, totalTicks), totalTicks);
    }

    public static long secondsLeft(long nowTicks, long phaseEndTicks) {
        return Math.max(0L, (phaseEndTicks - nowTicks + 19L) / 20L);
    }
}
