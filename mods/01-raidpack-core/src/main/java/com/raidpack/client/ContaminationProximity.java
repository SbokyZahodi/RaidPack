package com.raidpack.client;

import net.minecraft.client.multiplayer.ClientLevel;

/**
 * Client-side proximity bridge between anomaly zone footprints and local
 * contamination detector audio. Allows the dosimeter and bio-detector to
 * warn the player a few blocks before entering an authored anomaly zone
 * without altering server contamination or HUD exposure visuals.
 */
public final class ContaminationProximity {
    /** Horizontal distance outside an anomaly zone border where early warnings start, in blocks (meters). */
    public static final double WARNING_DISTANCE = 3.0D;

    private static final Snapshot EMPTY = new Snapshot(null, 0.0F, 0.0F, 0.0F);
    private static volatile Snapshot snapshot = EMPTY;

    private ContaminationProximity() {
    }

    /** Maps horizontal distance to a zone border (blocks) to a 0..1 warning strength. */
    public static float proximityForDistance(double distanceBlocks) {
        if (Double.isNaN(distanceBlocks) || distanceBlocks >= WARNING_DISTANCE) {
            return 0.0F;
        }
        if (distanceBlocks <= 0.0D) {
            return 1.0F;
        }
        return (float) (1.0D - distanceBlocks / WARNING_DISTANCE);
    }

    public static void publish(ClientLevel level, float bio, float thermal, float radiation) {
        snapshot = level == null ? EMPTY : new Snapshot(
                level, clamp01(bio), clamp01(thermal), clamp01(radiation));
    }

    public static Snapshot forLevel(ClientLevel level) {
        Snapshot current = snapshot;
        return level != null && current.level() == level ? current : EMPTY;
    }

    public static void reset() {
        snapshot = EMPTY;
    }

    private static float clamp01(float value) {
        if (Float.isNaN(value) || value <= 0.0F) {
            return 0.0F;
        }
        return Math.min(1.0F, value);
    }

    public record Snapshot(ClientLevel level, float bio, float thermal, float radiation) {
    }
}
