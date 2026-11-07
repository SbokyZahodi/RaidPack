package com.example.examplemod.ai.events;

/** Server encounter transitions, independent of entities and rendering. */
public final class AnomalousEventRules {
    public static final int CASE_SLOTS = 6;
    public static final int WAVE_COUNT = 2;
    public static final long WARMUP = 20 * 20L;
    public static final long INTERMISSION = 25 * 20L;
    public static final int CARRIED_DOSE = 1; // per second before suit filtration
    public static final int FIELD_DOSE = 3;   // per second close to the unstable container
    public static boolean epicUnstableReward(int roll) {
        if (roll < 0 || roll >= 100) throw new IllegalArgumentException("Roll outside range");
        return roll >= 80;
    }
    private AnomalousEventRules() { }

    public static final class Rift {
        private boolean started, ready, claimed, waitingForClear;
        private int waves;
        private long next;
        public boolean start(long now, boolean guardsDead) {
            if (started || !guardsDead) return false;
            started = true;
            next = now + WARMUP;
            return true;
        }
        public boolean waveDue(long now, boolean previousCleared) {
            return started && !ready && !waitingForClear && waves < WAVE_COUNT && previousCleared && now >= next;
        }
        public void waveSpawned(long now) {
            if (!waveDue(now, true)) throw new IllegalStateException("Wave is not due");
            waves++;
            waitingForClear = true;
        }
        public void observeCleared(long now, boolean cleared) {
            if (waitingForClear && cleared) { waitingForClear = false; next = now + INTERMISSION; }
        }
        public boolean complete(long now, boolean previousCleared) {
            if (!started || ready || waitingForClear || waves != WAVE_COUNT || !previousCleared || now < next) return false;
            ready = true;
            return true;
        }
        public boolean claim() {
            if (!ready || claimed) return false;
            claimed = true;
            return true;
        }
        public boolean started() { return started; }
        public boolean ready() { return ready; }
        public int waves() { return waves; }
        public int progress(boolean cleared) {
            if (ready) return 100;
            if (!started) return 0;
            return Math.min(95, 10 + waves * 30 + (cleared ? 15 : 0));
        }
    }
}
