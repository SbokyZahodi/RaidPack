package com.raidpack.hideout;

/**
 * Pure, deterministic broadcast schedule for the shelter radio station.
 *
 * <p>The station broadcasts continuously from an unbounded game-tick clock:
 * each full cycle plays all ten tracks once in a deterministic shuffled order,
 * separated by short radio-air interludes, and never repeats the same track
 * across a cycle boundary. Both server and client evaluate the same function
 * from {@code (seed, broadcastTick)} with O(1) cost for any elapsed time.
 */
public final class RadioSchedule {
    /**
     * Exact decoded OGG lengths in ticks (20 TPS), matching the ffprobe measurements:
     * 269.009 s, 275.513 s, 251.101 s, 266.440 s, 303.027 s, 344.112 s, 237.307 s, 296.356 s,
     * 244.056 s, 202.861 s.
     */
    public static final long[] TRACK_DURATION_TICKS = {
            5380L, 5510L, 5022L, 5329L, 6061L, 6882L, 4746L, 5927L, 4881L, 4057L
    };
    public static final int TRACK_COUNT = TRACK_DURATION_TICKS.length;
    /** Soft radio-static interlude between consecutive tracks (~3.2 s). */
    public static final long INTERLUDE_TICKS = 64L;
    /** Total ticks of one full shuffled cycle (all tracks plus their interludes). */
    public static final long CYCLE_TICKS = computeCycleTicks();

    public enum Phase {
        TRACK,
        INTERLUDE
    }

    /** Snapshot of the broadcast at a single instant. */
    public record BroadcastSample(
            long cycle,
            int slot,
            int track,
            Phase phase,
            long phaseOffsetTicks,
            long phaseDurationTicks,
            long remainingSlotTicks) {
        /** Monotonic identifier of the current track slot across all cycles. */
        public long slotId() {
            return cycle * TRACK_COUNT + slot;
        }
    }

    private RadioSchedule() { }

    private static long computeCycleTicks() {
        long total = 0L;
        for (long len : TRACK_DURATION_TICKS) {
            total += len + INTERLUDE_TICKS;
        }
        return total;
    }

    /**
     * Evaluates the station schedule at {@code broadcastTick}. Negative values
     * clamp to tick 0 so corrupted or migrated timestamps stay valid.
     */
    public static BroadcastSample sample(long seed, long broadcastTick) {
        long tick = Math.max(0L, broadcastTick);
        long cycle = tick / CYCLE_TICKS;
        long cursor = tick % CYCLE_TICKS;
        int[] order = cycleOrder(seed, cycle);
        for (int slot = 0; slot < TRACK_COUNT; slot++) {
            int track = order[slot];
            long trackLen = TRACK_DURATION_TICKS[track];
            long slotLen = trackLen + INTERLUDE_TICKS;
            if (cursor < slotLen) {
                long remaining = slotLen - cursor;
                if (cursor < trackLen) {
                    return new BroadcastSample(cycle, slot, track, Phase.TRACK, cursor, trackLen, remaining);
                }
                return new BroadcastSample(cycle, slot, track, Phase.INTERLUDE,
                        cursor - trackLen, INTERLUDE_TICKS, remaining);
            }
            cursor -= slotLen;
        }
        // Unreachable while CYCLE_TICKS equals the sum of slots; safe fallback.
        int fallback = order[0];
        long len = TRACK_DURATION_TICKS[fallback];
        return new BroadcastSample(cycle, 0, fallback, Phase.TRACK, 0L, len, len + INTERLUDE_TICKS);
    }

    /** Ticks to add to the station clock offset to jump cleanly to the next track's start. */
    public static long skipAdvanceTicks(long seed, long broadcastTick) {
        return sample(seed, broadcastTick).remainingSlotTicks();
    }

    /** Track that follows {@code (cycle, slot)} in the schedule. */
    public static int nextTrack(long seed, long cycle, int slot) {
        if (slot + 1 < TRACK_COUNT) {
            return cycleOrder(seed, cycle)[slot + 1];
        }
        return cycleOrder(seed, cycle + 1L)[0];
    }

    /**
     * Deterministic permutation of {@code 0..TRACK_COUNT-1} for {@code cycle}.
     * Guarantees {@code order[0]} never equals the previous cycle's last track
     * while leaving {@code order[TRACK_COUNT - 1]} untouched, keeping lookup O(1).
     */
    public static int[] cycleOrder(long seed, long cycle) {
        int[] order = rawOrder(seed, cycle);
        if (cycle > 0L && TRACK_COUNT > 2) {
            int prevLast = rawOrder(seed, cycle - 1L)[TRACK_COUNT - 1];
            if (order[0] == prevLast) {
                long mix = splitMix64(seed ^ (cycle * 0xBF58476D1CE4E5B9L) ^ 0x94D049BB133111EBL);
                // Swap with an interior index (1..TRACK_COUNT-2) so order[TRACK_COUNT-1] stays invariant.
                int swapIdx = 1 + (int) Long.remainderUnsigned(mix, TRACK_COUNT - 2);
                int tmp = order[0];
                order[0] = order[swapIdx];
                order[swapIdx] = tmp;
            }
        }
        return order;
    }

    private static int[] rawOrder(long seed, long cycle) {
        int[] order = new int[TRACK_COUNT];
        for (int i = 0; i < TRACK_COUNT; i++) {
            order[i] = i;
        }
        long state = seed ^ (cycle * 0x9E3779B97F4A7C15L) ^ 0x517CC1B727220A95L;
        for (int i = TRACK_COUNT - 1; i > 0; i--) {
            state = splitMix64(state + 0x9E3779B97F4A7C15L);
            int j = (int) Long.remainderUnsigned(state, i + 1);
            int tmp = order[i];
            order[i] = order[j];
            order[j] = tmp;
        }
        return order;
    }

    private static long splitMix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
