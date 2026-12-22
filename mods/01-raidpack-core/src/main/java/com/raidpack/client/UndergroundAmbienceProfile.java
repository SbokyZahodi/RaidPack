package com.raidpack.client;

import java.util.Locale;

/**
 * Pure geometry classification, X-18 style dark-subterranean mix curves,
 * surface-leak filtering, and spatial one-shot scheduling for underground
 * laboratories, bunkers, and tunnels.
 *
 * <p>Kept independent of Minecraft types so every outdoor, surface-building,
 * shallow-lab, deep-lab, safe-zone, blowout, and combat state can be unit-tested
 * offline.</p>
 */
public final class UndergroundAmbienceProfile {
    /** Weight threshold above which surface music and distant outdoor cries yield. */
    public static final float SURFACE_SUPPRESS_THRESHOLD = 0.35F;
    /** Weight threshold above which all AmbientSounds loops and vanilla cave cues are blocked. */
    public static final float AMBIENT_BLOCK_THRESHOLD = 0.45F;
    /** Weight threshold that triggers a flush of lingering AmbientSounds loops on entry. */
    public static final float AMBIENT_FLUSH_THRESHOLD = 0.45F;
    /** Weight threshold required before underground spatial one-shots can trigger. */
    public static final float ONESHOT_MIN_WEIGHT = 0.45F;
    /** Weight threshold required for rare deep-lab eerie resonance cues. */
    public static final float EERIE_MIN_WEIGHT = 0.55F;

    /** Smooth immersion ramp speed per tick (~3.3s from 0 to 1). */
    private static final float RAMP_IN_PER_TICK = 0.015F;
    /** Smooth exit ramp speed per tick (~2.0s from 1 to 0). */
    private static final float RAMP_OUT_PER_TICK = 0.025F;

    /**
     * Underground laboratories stay genuinely silent between diegetic 3D sounds:
     * no continuous room hiss, machinery hum, or musical horror drones — only real
     * silence plus concrete room acoustics (Sound Physics Remastered) and spatial cues.
     */
    private static final float ROOM_MAX_VOLUME = 0.0F;
    private static final float DRONE_BASE_VOLUME = 0.0F;
    private static final float DRONE_DEPTH_BONUS = 0.0F;
    private static final float DRONE_LAB_BONUS = 0.0F;

    private UndergroundAmbienceProfile() {
    }

    public enum OneShotFamily {
        METAL,
        THUD,
        DRIP,
        DRAFT,
        ELECTRIC,
        EERIE
    }

    public record EnvironmentSignal(
            float targetWeight,
            float depthIntensity,
            boolean suppressSurface,
            boolean labCharacter
    ) {
        public static final EnvironmentSignal SURFACE = new EnvironmentSignal(0.0F, 0.0F, false, false);
    }

    public record MixTargets(
            float roomVolume,
            float droneVolume,
            float oneShotScale
    ) {
        public static final MixTargets SILENT = new MixTargets(0.0F, 0.0F, 0.0F);
    }

    /**
     * Recognizes explicitly authored 3D underground facility, lab, bunker, or tunnel regions
     * by type or id so they gain stronger laboratory character without hardcoding coordinates.
     */
    public static boolean isUndergroundRegionDescriptor(String regionId, String regionType) {
        String id = regionId == null ? "" : regionId.toLowerCase(Locale.ROOT);
        String type = regionType == null ? "" : regionType.toLowerCase(Locale.ROOT);
        if (type.contains("underground") || type.contains("laboratory") || type.equals("lab")
                || type.contains("bunker") || type.contains("catacomb") || type.contains("tunnel")) {
            return true;
        }
        return id.contains("_lab") || id.contains("lab_") || id.contains("underground")
                || id.contains("bunker") || id.contains("catacomb") || id.contains("_tunnel")
                || id.contains("tunnel_") || id.contains("x18") || id.contains("x16") || id.contains("x10");
    }

    /**
     * Classifies whether the listener is inside an underground laboratory, bunker, or tunnel.
     *
     * <p>Distinguishes true underground complexes from large surface hangars, depots, and
     * multi-storey surface buildings by combining sky-light seal, solid overburden above the
     * ceiling ({@code solidAbove >= 3}), and either burial beneath surrounding terrain
     * ({@code groundDepth}) or genuine earth/stone overburden ({@code earthAbove}).</p>
     */
    public static EnvironmentSignal classifyEnvironment(
            boolean eligible,
            boolean inSafeZone,
            boolean inLabZone,
            int headSkyLight,
            int avgSkyLight,
            int roofDepth,
            int solidAbove,
            int earthAbove,
            int groundDepth
    ) {
        if (!eligible || inSafeZone) {
            return EnvironmentSignal.SURFACE;
        }
        // Weighted sky exposure: head block dominates, neighbors smooth doorway/shaft transitions.
        float effectiveSky = 0.65F * Math.max(0, headSkyLight) + 0.35F * Math.max(0, avgSkyLight);
        float skySeal = 1.0F - smoothstep((effectiveSky - 1.5F) / 6.0F);
        if (skySeal <= 0.01F) {
            return EnvironmentSignal.SURFACE;
        }

        // Single-block hangar/depot roofs (solidAbove <= 1) and low overhangs (roofDepth < 3) stay surface.
        float roofMass;
        if (roofDepth < 3 || solidAbove <= 1) {
            roofMass = 0.0F;
        } else if (solidAbove == 2) {
            roofMass = 0.35F;
        } else {
            roofMass = 1.0F;
        }

        // True subterranean check: either below surrounding terrain or beneath earth/rock overburden.
        float groundBurial = smoothstep((groundDepth - 1.5F) / 4.5F);
        float earthBurial = smoothstep((earthAbove - 1.5F) / 2.5F);
        float burial = Math.max(groundBurial, earthBurial);

        // Explicit 3D lab/bunker zone reinforces classification near shafts and entry corridors.
        if (inLabZone && roofDepth >= 2) {
            roofMass = Math.max(roofMass, 0.85F);
            burial = Math.max(burial, 0.90F);
        }

        float targetWeight = clamp01(skySeal * roofMass * burial);
        if (targetWeight <= 0.02F) {
            return EnvironmentSignal.SURFACE;
        }

        float depthFromGround = smoothstep((groundDepth - 3.0F) / 14.0F);
        float depthFromEarth = smoothstep((earthAbove - 2.0F) / 12.0F);
        float depthIntensity = clamp01(Math.max(depthFromGround, depthFromEarth) + (inLabZone ? 0.15F : 0.0F));
        boolean labCharacter = inLabZone || (groundDepth >= 6 && solidAbove >= 4);
        boolean suppressSurface = targetWeight >= SURFACE_SUPPRESS_THRESHOLD;
        return new EnvironmentSignal(targetWeight, depthIntensity, suppressSurface, labCharacter);
    }

    /** Linearly ramps the live immersion weight toward the environment target with gentle hysteresis. */
    public static float stepWeight(float currentWeight, float targetWeight) {
        float current = clamp01(currentWeight);
        float target = clamp01(targetWeight);
        if (target > current) {
            return Math.min(target, current + RAMP_IN_PER_TICK);
        }
        return Math.max(target, current - RAMP_OUT_PER_TICK);
    }

    /**
     * Subterranean ambience beds and random 3D one-shots are currently disabled:
     * underground spaces rely on genuine silence (surface ambience/rain/music still
     * muted) plus live concrete acoustics from Sound Physics Remastered.
     */
    public static final boolean SYNTH_AMBIENCE_ENABLED = false;

    /**
     * Computes target levels for the continuous subterranean room-tone bed, the rotating
     * dark-ambient layer, and the spatial one-shot scale.
     */
    public static MixTargets computeMix(
            float weight,
            float depthIntensity,
            boolean labCharacter,
            long clockTicks,
            boolean blowoutAudible,
            boolean blowoutStrike,
            float combatTension
    ) {
        if (!SYNTH_AMBIENCE_ENABLED) {
            return MixTargets.SILENT;
        }
        float w = clamp01(weight);
        if (w <= 0.005F) {
            return MixTargets.SILENT;
        }
        float depth = clamp01(depthIntensity);
        float tension = clamp01(combatTension);

        double seconds = clockTicks * 0.05D;
        float roomBreath = (float) (0.86D + 0.14D * Math.sin(seconds * (2.0D * Math.PI / 37.0D)));
        float droneBreath = (float) (0.78D
                + 0.14D * Math.sin(seconds * (2.0D * Math.PI / 53.0D) + 0.9D)
                + 0.08D * Math.sin(seconds * (2.0D * Math.PI / 29.0D) + 2.1D));

        // Yield to blowout shelter rumble while keeping concrete lab atmosphere alive underneath.
        float blowoutFactor = blowoutStrike ? 0.38F : (blowoutAudible ? 0.56F : 1.0F);
        // Duck the dark drone slightly during heavy gunfights so footsteps and mutant audio cut through.
        float combatDuck = 1.0F - 0.28F * tension;

        float room = ROOM_MAX_VOLUME * w * roomBreath * blowoutFactor;
        float droneBase = DRONE_BASE_VOLUME + DRONE_DEPTH_BONUS * depth + (labCharacter ? DRONE_LAB_BONUS : 0.0F);
        float drone = droneBase * w * droneBreath * blowoutFactor * combatDuck;

        float oneShotScale = (!blowoutAudible && w >= ONESHOT_MIN_WEIGHT)
                ? clamp01(w * (0.76F + 0.24F * depth)) * (1.0F - 0.30F * tension)
                : 0.0F;
        return new MixTargets(room, drone, oneShotScale);
    }

    /**
     * Attenuation factor applied to RainStormAudioClient when the player descends underground.
     * Preserves muffled shelter rain in surface buildings while sealing shallow underground labs.
     */
    public static float surfaceRainScale(float undergroundWeight) {
        return 1.0F - smoothstep(clamp01(undergroundWeight) / 0.75F);
    }

    /**
     * Filters out inappropriate surface/cave ambience sounds:
     * <ul>
     * <li>Cave frogs ({@code animals.frog-cave1}) are always blocked in the Zone.</li>
     * <li>Swamp frogs and swamp crickets are blocked indoors/underground ({@code headSkyLight <= 4}).</li>
     * <li>All AmbientSounds events and vanilla Minecraft cave stingers are blocked once underground.</li>
     * </ul>
     */
    public static boolean shouldBlockWorldSound(
            String namespace,
            String path,
            int headSkyLight,
            float undergroundWeight
    ) {
        if (namespace == null || path == null) {
            return false;
        }
        if (AmbientSoundsBridge.NAMESPACE.equals(namespace)) {
            if (path.contains("frog-cave")) {
                return true;
            }
            if ((path.contains("frog") || path.contains("cricket-swamp"))
                    && (headSkyLight <= 4 || undergroundWeight >= 0.25F)) {
                return true;
            }
            if (path.startsWith("cave.")) {
                return true;
            }
            return undergroundWeight >= AMBIENT_BLOCK_THRESHOLD;
        }
        if ("minecraft".equals(namespace)) {
            if ("ambient.cave".equals(path) && (undergroundWeight >= 0.25F || headSkyLight <= 2)) {
                return true;
            }
        }
        return false;
    }

    /** Duration in ticks before rotating the active X-18 drone bed (55-90s). */
    public static int droneRotationTicks(float randomUnit) {
        float r = clamp01(randomUnit);
        return Math.round((55.0F + 35.0F * r) * 20.0F);
    }

    /** First one-shot delay after entering an underground space (4-9s). */
    public static int initialOneShotDelayTicks(float randomUnit) {
        float r = clamp01(randomUnit);
        return Math.round((4.0F + 5.0F * r) * 20.0F);
    }

    /** Delay between subsequent diegetic spatial one-shots (10-30s, slightly denser deep down). */
    public static int nextOneShotDelayTicks(float depthIntensity, float randomUnit) {
        float depth = clamp01(depthIntensity);
        float r = clamp01(randomUnit);
        float minSec = lerp(13.0F, 10.0F, depth);
        float maxSec = lerp(30.0F, 22.0F, depth);
        return Math.round((minSec + (maxSec - minSec) * r) * 20.0F);
    }

    /** Weighted random choice of one-shot family without consecutive repeats. */
    public static OneShotFamily pickOneShotFamily(
            float weight,
            float depthIntensity,
            boolean labCharacter,
            OneShotFamily lastFamily,
            float randomUnit
    ) {
        float depth = clamp01(depthIntensity);
        boolean allowEerie = weight >= EERIE_MIN_WEIGHT;
        float[] weights = new float[]{
                24.0F,                                     // METAL
                20.0F,                                     // THUD
                28.0F,                                     // DRIP
                15.0F,                                     // DRAFT
                labCharacter ? 4.0F : 3.0F,                // ELECTRIC (very rare dead-wire click)
                allowEerie ? (10.0F + 6.0F * depth) : 0.0F // EERIE
        };
        OneShotFamily[] families = OneShotFamily.values();
        if (lastFamily != null) {
            weights[lastFamily.ordinal()] = 0.0F;
        }
        float total = 0.0F;
        for (float w : weights) {
            total += w;
        }
        if (total <= 0.0F) {
            return OneShotFamily.METAL;
        }
        float pick = clamp01(randomUnit) * total;
        float acc = 0.0F;
        for (int i = 0; i < families.length; i++) {
            acc += weights[i];
            if (pick <= acc && weights[i] > 0.0F) {
                return families[i];
            }
        }
        return OneShotFamily.METAL;
    }

    public static float oneShotVolume(OneShotFamily family, float oneShotScale, float randomUnit) {
        if (oneShotScale <= 0.01F || family == null) {
            return 0.0F;
        }
        float base = switch (family) {
            case METAL -> 0.78F;
            case THUD -> 0.82F;
            case DRIP -> 0.66F;
            case DRAFT -> 0.62F;
            case ELECTRIC -> 0.62F;
            case EERIE -> 0.72F;
        };
        float variation = 0.85F + 0.28F * clamp01(randomUnit);
        return Math.min(0.95F, base * variation * clamp01(oneShotScale));
    }

    public static float oneShotPitch(OneShotFamily family, float randomUnit) {
        float r = clamp01(randomUnit);
        if (family == OneShotFamily.ELECTRIC) {
            return 0.96F + 0.08F * r;
        }
        if (family == OneShotFamily.EERIE) {
            return 0.90F + 0.10F * r;
        }
        return 0.92F + 0.14F * r;
    }

    /** Horizontal 3D placement distance around the player (blocks) for spatial one-shots. */
    public static double oneShotDistance(OneShotFamily family, float randomUnit) {
        float r = clamp01(randomUnit);
        if (family == OneShotFamily.DRIP || family == OneShotFamily.ELECTRIC) {
            return 6.0D + 5.5D * r;
        }
        return 8.5D + 6.5D * r;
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
