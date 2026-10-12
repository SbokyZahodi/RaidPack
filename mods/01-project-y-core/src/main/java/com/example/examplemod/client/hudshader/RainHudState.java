package com.example.examplemod.client.hudshader;

/** Tick-based clock and moisture, independent of world time and rendering. */
final class RainHudState {
    private float previousWetness;
    private float wetness;
    private long ticks;
    private long lastRainTick = -1000;

    void tick(float exposure) {
        ticks++;
        previousWetness = wetness;
        exposure = Math.max(0.0F, Math.min(1.0F, exposure));
        if (exposure > 0.001F) {
            lastRainTick = ticks;
            // About two seconds to wet the view; a gradual weather change follows its strength.
            wetness += (exposure - wetness) * 0.075F;
        } else {
            wetness = Math.max(0.0F, wetness - 1.0F / 240.0F);
        }
    }

    float wetness(float partialTick) {
        return previousWetness + (wetness - previousWetness) * partialTick;
    }

    float time(float partialTick) {
        return (ticks + partialTick) / 20.0F;
    }

    float lastRainTime() {
        return lastRainTick / 20.0F;
    }

    void reset() {
        previousWetness = wetness = 0.0F;
        ticks = 0;
        lastRainTick = -1000;
    }
}
