package com.example.examplemod.compat.tacz;

/** Shared hearing range and distance gain, independent of Minecraft/audio devices. */
public final class GunfireAcoustics {
    public static final int HEARING_DISTANCE = 124;
    private static final double NEAR_DISTANCE = 16;

    private GunfireAcoustics() {}

    public static float volume(double distance) {
        if (!Double.isFinite(distance) || distance >= HEARING_DISTANCE) return 0;
        double remaining = Math.min(1, (HEARING_DISTANCE - Math.max(0, distance))
                / (HEARING_DISTANCE - NEAR_DISTANCE));
        return (float) (.9 * remaining * remaining);
    }
}
