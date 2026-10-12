package com.example.examplemod.client.hudshader;

/** Offline weather lifecycle tests. No game, window or graphics context. */
public final class RainHudStateTest {
    public static void main(String[] args) {
        RainHudState state = new RainHudState();
        for (int i = 0; i < 400; i++) state.tick(0.0F);
        require(state.wetness(1.0F) == 0.0F, "Dry weather must never wet the HUD");
        require(state.lastRainTime() < 0.0F, "Dry weather must not allow droplet births");
        for (int i = 0; i < 60; i++) state.tick(1.0F);
        require(state.wetness(1.0F) > 0.98F, "Exposure should wet the HUD within three seconds");
        float wet = state.wetness(1.0F);
        float lastRain = state.lastRainTime();
        state.tick(0.0F);
        require(state.wetness(0.0F) == wet, "Interpolation must begin at the previous tick");
        require(state.wetness(0.5F) < wet && state.wetness(0.5F) > state.wetness(1.0F),
                "Drying must interpolate continuously");
        for (int i = 0; i < 120; i++) state.tick(0.0F);
        require(state.wetness(1.0F) > 0.4F && state.wetness(1.0F) < 0.6F,
                "Shelter should dry existing drops gradually");
        require(state.lastRainTime() == lastRain, "Shelter must prevent new droplet births");
        for (int i = 0; i < 130; i++) state.tick(0.0F);
        require(state.wetness(1.0F) == 0.0F, "HUD must finish drying in twelve seconds");
        require(state.time(0.0F) > lastRain + 12.0F, "Animation must continue while droplets dry");
        for (int i = 0; i < 120; i++) state.tick(0.2F);
        require(Math.abs(state.wetness(1.0F) - 0.2F) < 0.001F, "Light rain must limit wetness");
        state.reset();
        require(state.wetness(1.0F) == 0.0F && state.time(0.0F) == 0.0F
                && state.lastRainTime() < 0.0F, "World changes and logout must clear rain history");
        for (int i = 0; i < 200; i++) state.tick(3.0F);
        require(state.wetness(1.0F) <= 1.0F, "Exposure must stay bounded");
        for (int i = 0; i < 250; i++) state.tick(-2.0F);
        require(state.wetness(1.0F) == 0.0F, "Negative exposure must not create negative wetness");
        System.out.println("Rain HUD state passed: exposure, shelter, drying, interpolation and reset.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
