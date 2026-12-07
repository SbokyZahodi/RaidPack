package com.example.examplemod.ai.mutant;

import java.util.Map;

/** Timing from the STALCRAFT 2019 MCSA frames and base_*.smm attack settings. */
public enum MutantAttack {
    MELEE("attack"), SLAM("slam");

    static final int RECOVERY_TICKS = 16;
    private static final int SOURCE_FPS = 24;
    private static final Map<String, Timing> MELEE_TIMINGS = Map.of(
            "boar", new Timing(50, 1.8F, .3F),
            "cat", new Timing(30, 1F, .3F),
            "chimera", new Timing(30, 1F, .3F),
            "dog", new Timing(25, 1F, .3F),
            "flesh", new Timing(50, 1F, .3F),
            "krovosos", new Timing(47, 1.6F, .3F),
            "pseudodog", new Timing(30, 1F, .3F),
            "pseudogigant", new Timing(34, 1F, .5F),
            "snork", new Timing(40, 1F, .3F),
            "tushkan", new Timing(40, 2F, .3F)
    );
    private static final Timing SLAM_TIMING = new Timing(100, 2F, .5F);

    private final String clip;

    MutantAttack(String clip) {
        this.clip = clip;
    }

    public String clip() {
        return clip;
    }

    public Timing timing(String kind) {
        return this == SLAM ? SLAM_TIMING : MELEE_TIMINGS.get(kind);
    }

    public record Timing(int frames, float speed, float impactProgress) {
        private float playbackTicks() {
            return (frames - 1) * 20F / (SOURCE_FPS * speed);
        }

        public int durationTicks() {
            return (int) Math.ceil(playbackTicks());
        }

        int impactTick() {
            return (int) Math.ceil(playbackTicks() * impactProgress);
        }

        long readyAt(long startedAt) {
            return startedAt + durationTicks() + RECOVERY_TICKS;
        }
    }
}
