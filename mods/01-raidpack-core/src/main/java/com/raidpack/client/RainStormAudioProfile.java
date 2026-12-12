package com.raidpack.client;

/**
 * Pure audio mix curves for rain wind layers (trees, open storm gusts,
 * muffled shelter wind) and distant rolling thunder cadence.
 *
 * <p>Kept independent of Minecraft classes so every outdoor, sheltered,
 * underground, and blowout-yield state is directly unit-testable.</p>
 */
public final class RainStormAudioProfile {
    static final float MIN_RAIN_FOR_WIND = 0.05F;
    static final float MIN_RAIN_FOR_STORM_WIND = 0.42F;
    static final float MIN_RAIN_FOR_THUNDER = 0.30F;

    private static final float WIND_TREES_MAX = 0.34F;
    private static final float WIND_STORM_MAX = 0.30F;
    private static final float WIND_SHELTER_MAX = 0.36F;

    private static final int SURFACE_ROOF_FULL_DEPTH = 10;
    private static final int SURFACE_ROOF_CUTOFF_DEPTH = 18;
    private static final float SHELTER_THUNDER_FACTOR = 0.68F;

    private RainStormAudioProfile() {
    }

    public record Targets(
            float windTreesVolume,
            float windStormVolume,
            float windShelterVolume,
            float thunderAudibility
    ) {
        public static final Targets SILENT = new Targets(0.0F, 0.0F, 0.0F, 0.0F);
    }

    /**
     * Computes target volumes for all three wind beds and distant thunder audibility.
     *
     * @param rainLevel      vanilla rain level in {@code 0..1}
     * @param exposedToSky   whether precipitation reaches the listener's head
     * @param precipitating  whether the current biome can rain here
     * @param skyLight       sky light at listener head ({@code 0..15})
     * @param roofDepth      blocks between motion-blocking heightmap and head Y ({@code <= 0} outdoors)
     * @param gustModulation slow breathing multiplier around {@code 1.0}
     * @param blowoutActive  whether a blowout/pressure precursor owns the soundscape
     */
    public static Targets compute(
            float rainLevel,
            boolean exposedToSky,
            boolean precipitating,
            int skyLight,
            int roofDepth,
            float gustModulation,
            boolean blowoutActive
    ) {
        if (blowoutActive || !precipitating || rainLevel <= MIN_RAIN_FOR_WIND) {
            return Targets.SILENT;
        }
        float rain = clamp01(rainLevel);
        float intensity = (float) Math.sqrt(rain);
        float gust = Math.max(0.5F, Math.min(1.25F, gustModulation));
        float stormFactor = smoothstep((rain - MIN_RAIN_FOR_STORM_WIND) / 0.48F);

        float rawTrees = WIND_TREES_MAX * intensity * gust;
        float rawStorm = WIND_STORM_MAX * stormFactor * gust;

        if (exposedToSky) {
            float thunderAudibility = rain >= MIN_RAIN_FOR_THUNDER ? 1.0F : 0.0F;
            return new Targets(rawTrees, rawStorm, 0.0F, thunderAudibility);
        }

        float indoorsAudibility = shelterAudibility(skyLight, roofDepth);
        if (indoorsAudibility <= 0.001F) {
            return Targets.SILENT;
        }

        // Open doorways and porches let part of the outdoor wind bleed through,
        // while deeper interior rooms shift cleanly to the muffled shelter wind.
        float openAirLeak = clamp01((skyLight - 6) / 9.0F) * 0.45F;
        float trees = rawTrees * openAirLeak;
        float storm = rawStorm * openAirLeak * 0.75F;
        float shelter = WIND_SHELTER_MAX * intensity * indoorsAudibility * (1.0F - 0.35F * openAirLeak) * gust;
        float thunderAudibility = rain >= MIN_RAIN_FOR_THUNDER
                ? indoorsAudibility * (SHELTER_THUNDER_FACTOR + (1.0F - SHELTER_THUNDER_FACTOR) * openAirLeak)
                : 0.0F;
        return new Targets(trees, storm, shelter, thunderAudibility);
    }

    /**
     * How strongly outside storm wind penetrates a covered space ({@code 0..1}).
     * Surface buildings and porches stay audible; deep underground bunkers fade to silence.
     */
    public static float shelterAudibility(int skyLight, int roofDepth) {
        float clampedSky = clamp01(skyLight / 12.0F);
        float roofFactor;
        if (roofDepth <= SURFACE_ROOF_FULL_DEPTH) {
            roofFactor = 1.0F;
        } else if (roofDepth >= SURFACE_ROOF_CUTOFF_DEPTH) {
            roofFactor = 0.0F;
        } else {
            roofFactor = 1.0F - (float) (roofDepth - SURFACE_ROOF_FULL_DEPTH)
                    / (SURFACE_ROOF_CUTOFF_DEPTH - SURFACE_ROOF_FULL_DEPTH);
        }
        return Math.max(roofFactor, clampedSky);
    }

    /** Slow natural breathing wave (0.78 .. 1.08) so looped wind gusts stay organic. */
    public static float gustModulation(long ticks) {
        double seconds = ticks * 0.05;
        double slow = Math.sin(seconds * (2.0 * Math.PI / 23.0));
        double drift = Math.sin(seconds * (2.0 * Math.PI / 41.0) + 1.3);
        return (float) (0.93 + 0.10 * slow + 0.05 * drift);
    }

    /** Delay in ticks before the first distant thunder roll after rain becomes audible. */
    public static int initialThunderDelayTicks(float randomUnit) {
        float r = clamp01(randomUnit);
        return Math.round((10.0F + 14.0F * r) * 20.0F);
    }

    /** Delay in ticks between subsequent distant thunder rolls, shorter in heavy rain. */
    public static int nextThunderDelayTicks(float rainLevel, float randomUnit) {
        float storminess = storminess(rainLevel);
        float r = clamp01(randomUnit);
        float minSec = lerp(42.0F, 20.0F, storminess);
        float maxSec = lerp(88.0F, 48.0F, storminess);
        return Math.round((minSec + (maxSec - minSec) * r) * 20.0F);
    }

    /** Playback volume for one distant thunder roll. */
    public static float thunderVolume(float rainLevel, float audibility, float randomUnit) {
        if (rainLevel < MIN_RAIN_FOR_THUNDER || audibility <= 0.05F) {
            return 0.0F;
        }
        float storminess = storminess(rainLevel);
        float base = lerp(0.34F, 0.50F, storminess);
        float variation = 0.85F + 0.25F * clamp01(randomUnit);
        return Math.min(0.65F, base * variation * clamp01(audibility));
    }

    /** Subtle pitch variety for distant thunder rolls. */
    public static float thunderPitch(float randomUnit) {
        return 0.90F + 0.14F * clamp01(randomUnit);
    }

    private static float storminess(float rainLevel) {
        return clamp01((rainLevel - MIN_RAIN_FOR_THUNDER) / 0.65F);
    }

    private static float smoothstep(float value) {
        float x = clamp01(value);
        return x * x * (3.0F - 2.0F * x);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float clamp01(float value) {
        if (Float.isNaN(value) || value <= 0.0F) {
            return 0.0F;
        }
        return Math.min(1.0F, value);
    }
}
