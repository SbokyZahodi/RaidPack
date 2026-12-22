package com.raidpack.hideout;

/**
 * Pure, deterministic broadcast schedule for the shelter radio station.
 *
 * <p>The station broadcasts continuously from an unbounded game-tick clock:
 * each full cycle plays all currently unlocked tracks once in a deterministic
 * shuffled order, separated by short radio-air interludes, and never repeats
 * the same track across a cycle boundary when at least 3 tracks are unlocked.
 * Both server and client evaluate the same function from
 * {@code (seed, broadcastTick, unlockedMask)} with O(1) cost.</p>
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
    public static final int ALL_TRACKS_MASK = (1 << TRACK_COUNT) - 1;
    /** Starter playlist built into a level 1 radio receiver (tracks 0, 1, 2). */
    public static final int DEFAULT_UNLOCKED_MASK = 0b0000000111;
    /** Soft radio-static interlude between consecutive tracks (~3.2 s). */
    public static final long INTERLUDE_TICKS = 64L;
    /** Total ticks of one full shuffled cycle of all ten tracks. */
    public static final long CYCLE_TICKS = cycleTicks(ALL_TRACKS_MASK);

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

    /** Sanitizes any saved mask so at least the starter tracks are valid and in range. */
    public static int sanitizeMask(int mask) {
        int clean = mask & ALL_TRACKS_MASK;
        return clean == 0 ? DEFAULT_UNLOCKED_MASK : clean;
    }

    public static int[] unlockedTracks(int mask) {
        int clean = sanitizeMask(mask);
        int count = Integer.bitCount(clean);
        int[] tracks = new int[count];
        int idx = 0;
        for (int t = 0; t < TRACK_COUNT; t++) {
            if ((clean & (1 << t)) != 0) {
                tracks[idx++] = t;
            }
        }
        return tracks;
    }

    public static long cycleTicks(int mask) {
        int[] pool = unlockedTracks(mask);
        long total = 0L;
        for (int track : pool) {
            total += TRACK_DURATION_TICKS[track] + INTERLUDE_TICKS;
        }
        return Math.max(1L, total);
    }

    public static BroadcastSample sample(long seed, long broadcastTick) {
        return sample(seed, broadcastTick, ALL_TRACKS_MASK);
    }

    /**
     * Evaluates the station schedule at {@code broadcastTick} over the active
     * subset of tracks specified by {@code unlockedMask}.
     */
    public static BroadcastSample sample(long seed, long broadcastTick, int unlockedMask) {
        int cleanMask = sanitizeMask(unlockedMask);
        long cycleLength = cycleTicks(cleanMask);
        long tick = Math.max(0L, broadcastTick);
        long cycle = tick / cycleLength;
        long cursor = tick % cycleLength;
        int[] order = cycleOrder(seed, cycle, cleanMask);
        for (int slot = 0; slot < order.length; slot++) {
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
        int fallback = order[0];
        long len = TRACK_DURATION_TICKS[fallback];
        return new BroadcastSample(cycle, 0, fallback, Phase.TRACK, 0L, len, len + INTERLUDE_TICKS);
    }

    public static long skipAdvanceTicks(long seed, long broadcastTick) {
        return skipAdvanceTicks(seed, broadcastTick, ALL_TRACKS_MASK);
    }

    /** Ticks to add to the station clock offset to jump cleanly to the next track's start. */
    public static long skipAdvanceTicks(long seed, long broadcastTick, int unlockedMask) {
        return sample(seed, broadcastTick, unlockedMask).remainingSlotTicks();
    }

    /**
     * Computes a clock advance (in ticks) that lands exactly on the start of
     * {@code targetTrack} in the current or following cycle, used when a player
     * inserts a newly discovered cassette.
     */
    public static long advanceToTrackTicks(long seed, long broadcastTick, int unlockedMask, int targetTrack) {
        int cleanMask = sanitizeMask(unlockedMask);
        if ((cleanMask & (1 << targetTrack)) == 0) {
            return 0L;
        }
        long cycleLength = cycleTicks(cleanMask);
        long tick = Math.max(0L, broadcastTick);
        long baseCycle = tick / cycleLength;
        for (long deltaCycle = 0L; deltaCycle <= 1L; deltaCycle++) {
            long cycle = baseCycle + deltaCycle;
            int[] order = cycleOrder(seed, cycle, cleanMask);
            long offsetInCycle = 0L;
            for (int track : order) {
                long candidateTick = cycle * cycleLength + offsetInCycle;
                if (track == targetTrack && candidateTick >= tick) {
                    return candidateTick - tick;
                }
                offsetInCycle += TRACK_DURATION_TICKS[track] + INTERLUDE_TICKS;
            }
        }
        return skipAdvanceTicks(seed, broadcastTick, cleanMask);
    }

    public static int nextTrack(long seed, long cycle, int slot) {
        return nextTrack(seed, cycle, slot, ALL_TRACKS_MASK);
    }

    public static int nextTrack(long seed, long cycle, int slot, int unlockedMask) {
        int cleanMask = sanitizeMask(unlockedMask);
        int[] current = cycleOrder(seed, cycle, cleanMask);
        if (slot + 1 < current.length) {
            return current[slot + 1];
        }
        return cycleOrder(seed, cycle + 1L, cleanMask)[0];
    }

    public static int[] cycleOrder(long seed, long cycle) {
        return cycleOrder(seed, cycle, ALL_TRACKS_MASK);
    }

    /**
     * Deterministic permutation of unlocked tracks for {@code cycle}.
     * Guarantees {@code order[0]} never equals the previous cycle's last track
     * while leaving {@code order[n - 1]} untouched when {@code n > 2}.
     */
    public static int[] cycleOrder(long seed, long cycle, int unlockedMask) {
        int cleanMask = sanitizeMask(unlockedMask);
        int[] order = rawOrder(seed, cycle, cleanMask);
        int n = order.length;
        if (cycle > 0L && n > 2) {
            int prevLast = rawOrder(seed, cycle - 1L, cleanMask)[n - 1];
            if (order[0] == prevLast) {
                long mix = splitMix64(seed ^ (cycle * 0xBF58476D1CE4E5B9L) ^ 0x94D049BB133111EBL);
                int swapIdx = 1 + (int) Long.remainderUnsigned(mix, n - 2);
                int tmp = order[0];
                order[0] = order[swapIdx];
                order[swapIdx] = tmp;
            }
        }
        return order;
    }

    private static int[] rawOrder(long seed, long cycle, int cleanMask) {
        int[] order = unlockedTracks(cleanMask);
        long state = seed ^ (cycle * 0x9E3779B97F4A7C15L) ^ ((long) cleanMask * 0x517CC1B727220A95L);
        for (int i = order.length - 1; i > 0; i--) {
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
