package com.raidpack.ai.tactics;

import com.raidpack.ai.SquadRank;

/**
 * Pure-Java per-NPC suppression accumulator driven by nearby enemy shots,
 * bullet impacts on cover and direct hits. Higher ranks stay calmer and
 * recover faster; zombified fighters barely react to suppressive fire.
 */
public final class SuppressionModel {
    public static final double IMPACT_RADIUS = 4.5;
    public static final double NEAR_MISS_RADIUS = 3.2;
    public static final double UNDER_FIRE_THRESHOLD = 0.42;
    public static final double PINNED_THRESHOLD = 0.72;

    private double level;
    private long lastImpulseTick = Long.MIN_VALUE;

    public double level() { return level; }
    public boolean underFire() { return level >= UNDER_FIRE_THRESHOLD; }
    public boolean pinned() { return level >= PINNED_THRESHOLD; }
    public long lastImpulseTick() { return lastImpulseTick; }

    public void addImpact(double distance, SquadRank rank, boolean zombified, long now) {
        addImpact(distance, rank, zombified, false, now);
    }

    public void addImpact(double distance, SquadRank rank, boolean zombified, boolean heavySuppressor, long now) {
        if (distance > IMPACT_RADIUS || distance < 0.0) return;
        double proximity = 1.0 - (distance / IMPACT_RADIUS);
        add(0.15 + 0.18 * proximity, rank, zombified, heavySuppressor, now);
    }

    public void addNearMiss(double distanceToPath, SquadRank rank, boolean zombified, long now) {
        addNearMiss(distanceToPath, rank, zombified, false, now);
    }

    public void addNearMiss(double distanceToPath, SquadRank rank, boolean zombified, boolean heavySuppressor, long now) {
        if (distanceToPath > NEAR_MISS_RADIUS || distanceToPath < 0.0) return;
        double proximity = 1.0 - (distanceToPath / NEAR_MISS_RADIUS);
        add(0.12 + 0.14 * proximity, rank, zombified, heavySuppressor, now);
    }

    public void addDirectHit(SquadRank rank, boolean zombified, long now) {
        addDirectHit(rank, zombified, false, now);
    }

    public void addDirectHit(SquadRank rank, boolean zombified, boolean heavySuppressor, long now) {
        add(0.45, rank, zombified, heavySuppressor, now);
    }

    private void add(double raw, SquadRank rank, boolean zombified, boolean heavySuppressor, long now) {
        double scale = zombified ? 0.15 : switch (rank == null ? SquadRank.SKILLED : rank) {
            case NOVICE -> 1.25;
            case SKILLED -> 1.00;
            case VETERAN -> 0.80;
            case MASTER -> 0.65;
        };
        if (heavySuppressor && !zombified) {
            scale *= 0.45;
        }
        level = Math.min(1.0, level + raw * scale);
        lastImpulseTick = now;
    }

    /** Decays suppression once per server tick (20 TPS). */
    public void tick(SquadRank rank, boolean inCover, boolean zombified) {
        if (level <= 0.0) return;
        double baseDecay = zombified ? 0.025 : switch (rank == null ? SquadRank.SKILLED : rank) {
            case NOVICE -> 0.0085;
            case SKILLED -> 0.0115;
            case VETERAN -> 0.0145;
            case MASTER -> 0.0180;
        };
        double coverBonus = inCover ? 1.35 : 1.0;
        level = Math.max(0.0, level - baseDecay * coverBonus);
    }

    /** Extra ticks an NPC stays behind cover before peeking again while suppressed. */
    public int extraHideTicks(SquadRank rank) {
        if (!underFire()) return 0;
        double factor = switch (rank == null ? SquadRank.SKILLED : rank) {
            case NOVICE -> 1.35;
            case SKILLED -> 1.0;
            case VETERAN -> 0.75;
            case MASTER -> 0.55;
        };
        double excess = (level - UNDER_FIRE_THRESHOLD) / (1.0 - UNDER_FIRE_THRESHOLD);
        return (int) Math.round((12.0 + 34.0 * excess) * factor);
    }

    public void clear() {
        level = 0.0;
        lastImpulseTick = Long.MIN_VALUE;
    }
}
