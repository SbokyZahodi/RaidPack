package com.raidpack.ai.mutant;

import java.util.Map;

/** Timing from the STALCRAFT 2019 MCSA frames and base_*.smm attack settings. */
public enum MutantAttack {
    MELEE("attack"), SLAM("slam"), MELEE_MOVE("attack_move");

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
    /**
     * Running-attack timings aligned with STALCRAFT 2019 {@code attack_run}
     * ({@code attack_move}) clips: fast impact on the move, 3-tick active sweep
     * window and brisk recovery so predators never freeze like statues mid-chase.
     */
    private static final Map<String, Timing> MELEE_MOVE_TIMINGS = Map.of(
            "boar", new Timing(22, 1.25F, .32F, 3, 7),
            "cat", new Timing(25, 1.45F, .28F, 3, 5),
            "chimera", new Timing(20, 1.30F, .42F, 3, 7),
            "dog", new Timing(26, 1.50F, .38F, 3, 6),
            "flesh", new Timing(30, 1.35F, .30F, 3, 9),
            "krovosos", new Timing(26, 1.30F, .35F, 3, 6),
            "pseudodog", new Timing(30, 1.55F, .32F, 3, 6),
            "pseudogigant", new Timing(30, 1.15F, .40F, 3, 12),
            "snork", new Timing(34, 1.65F, .35F, 3, 6),
            "tushkan", new Timing(20, 1.35F, .40F, 3, 5)
    );
    private static final Timing SLAM_TIMING = new Timing(100, 2F, .5F, 1, RECOVERY_TICKS);

    private final String clip;

    MutantAttack(String clip) {
        this.clip = clip;
    }

    public String clip() {
        return clip;
    }

    public boolean isMelee() {
        return this == MELEE || this == MELEE_MOVE;
    }

    public boolean isRunningAttack() {
        return this == MELEE_MOVE;
    }

    public Timing timing(String kind) {
        return switch (this) {
            case SLAM -> SLAM_TIMING;
            case MELEE_MOVE -> MELEE_MOVE_TIMINGS.get(kind);
            case MELEE -> MELEE_TIMINGS.get(kind);
        };
    }

    public record Timing(int frames, float speed, float impactProgress, int activeTicks, int recoveryTicks) {
        public Timing(int frames, float speed, float impactProgress) {
            this(frames, speed, impactProgress, 3, RECOVERY_TICKS);
        }

        private float playbackTicks() {
            return (frames - 1) * 20F / (SOURCE_FPS * speed);
        }

        public int durationTicks() {
            return (int) Math.ceil(playbackTicks());
        }

        int impactTick() {
            return (int) Math.ceil(playbackTicks() * impactProgress);
        }

        int impactEndTick() {
            return Math.min(durationTicks() - 1, impactTick() + Math.max(0, activeTicks - 1));
        }

        long readyAt(long startedAt) {
            return startedAt + durationTicks() + recoveryTicks;
        }
    }
}
