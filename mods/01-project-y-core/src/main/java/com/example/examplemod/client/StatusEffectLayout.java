package com.example.examplemod.client;

import java.util.Locale;

/** Countdown rules shared by the watch's effect readout and offline checks. */
public final class StatusEffectLayout {
    private StatusEffectLayout() {
    }

    public static String duration(int ticks, boolean infinite) {
        if (infinite) {
            return "∞";
        }
        // Round up so an active sub-second effect never reads as expired.
        long seconds = (Math.max(0L, ticks) + 19L) / 20L;
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }
}
