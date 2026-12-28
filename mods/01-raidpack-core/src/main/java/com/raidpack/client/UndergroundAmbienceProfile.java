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
    /** Namespace used by RaidPack's own outdoor world-murmur cues (distant crows and roars). */
    public static final String RAIDPACK_NAMESPACE = "raidpack";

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
     * Universal real-field-recording subterranean laboratory bed (X-18 reference):
     * single stereo stream ({@code room_loop.ogg}, 0% synth, 0% hiss > 700 Hz)
     * paired with 6 families of real-IR-convolved 3D mono physical events.
     * Drone channels stay silent so only 1 OpenAL STREAMING slot is ever held.
     */
    private static final float ROOM_BASE_VOLUME = 0.78F;
    private static final float ROOM_DEPTH_BONUS = 0.10F;
    private static final float ROOM_LAB_BONUS = 0.06F;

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
     * Computes target levels for the continuous real-field subterranean concrete bed
     * (single stereo stream) and the 3D spatial physical one-shot scale.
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
        float w = clamp01(weight);
        if (w <= 0.005F) {
            return MixTargets.SILENT;
        }
        float depth = clamp01(depthIntensity);
        float tension = clamp01(combatTension);

        double seconds = clockTicks * 0.05D;
        float roomBreath = (float) (0.90D + 0.10D * Math.sin(seconds * (2.0D * Math.PI / 43.0D)));

        // Yield to blowout shelter rumble while keeping deep concrete weight alive underneath.
        float blowoutFactor = blowoutStrike ? 0.35F : (blowoutAudible ? 0.55F : 1.0F);
        // Duck slightly during heavy gunfights so footsteps and mutant audio stay crystal clear.
        float combatDuck = 1.0F - 0.28F * tension;

        float roomBase = ROOM_BASE_VOLUME + ROOM_DEPTH_BONUS * depth + (labCharacter ? ROOM_LAB_BONUS : 0.0F);
        float room = clamp01(roomBase * w * roomBreath * blowoutFactor * combatDuck);

        float oneShotScale = (!blowoutAudible && w >= ONESHOT_MIN_WEIGHT)
                ? clamp01(w * (0.80F + 0.20F * depth)) * (1.0F - 0.30F * tension)
                : 0.0F;
        return new MixTargets(room, 0.0F, oneShotScale);
    }

    /**
     * Attenuation factor applied to RainStormAudioClient when the player descends underground.
     * Preserves muffled shelter rain in surface buildings while sealing shallow underground labs.
     */
    public static float surfaceRainScale(float undergroundWeight) {
        return 1.0F - smoothstep(clamp01(undergroundWeight) / 0.75F);
    }

    /**
     * Immediate single-column subterranean test that works on tick 1 after teleport/login,
     * in subterranean safe zones, and in spectator mode without waiting for the multi-tick
     * immersion ramp. Distinguishes buried bunkers/labs/tunnels from open surface hangars
     * and normal 1-2 storey surface buildings.
     */
    public static boolean isSubterraneanImmediate(
            boolean inLabZone,
            int headSkyLight,
            int roofDepth,
            int solidAbove,
            int earthAbove
    ) {
        if (inLabZone && headSkyLight <= 2 && roofDepth >= 2) {
            return true;
        }
        if (headSkyLight > 0 || roofDepth < 4 || solidAbove < 3) {
            return false;
        }
        return earthAbove >= 2 || (roofDepth >= 6 && solidAbove >= 4);
    }

    /**
     * Filters out inappropriate surface/cave ambience sounds:
     * <ul>
     * <li>Cave frogs ({@code animals.frog-cave1}) and AmbientSounds cave loops are always blocked.</li>
     * <li>Outdoor AmbientSounds wildlife (crows, birds, owls, frogs, crickets, cicadas, wolves)
     *     are blocked inside dark enclosed interiors/bunkers ({@code headSkyLight <= 4}) and underground.</li>
     * <li>All AmbientSounds events, RaidPack distant outdoor crows/roars, and vanilla Minecraft cave
     *     stingers are blocked immediately whenever physically underground or immersed underground.</li>
     * </ul>
     */
    public static boolean shouldBlockWorldSound(
            String namespace,
            String path,
            int headSkyLight,
            float undergroundWeight
    ) {
        return shouldBlockWorldSound(namespace, path, headSkyLight, undergroundWeight, false);
    }

    public static boolean shouldBlockWorldSound(
            String namespace,
            String path,
            int headSkyLight,
            float undergroundWeight,
            boolean physicallyUnderground
    ) {
        if (namespace == null || path == null) {
            return false;
        }
        if (AmbientSoundsBridge.NAMESPACE.equals(namespace)) {
            if (physicallyUnderground) {
                return true;
            }
            if (path.contains("frog-cave") || path.startsWith("cave.")) {
                return true;
            }
            if (isOutdoorWildlifePath(path) && (headSkyLight <= 4 || undergroundWeight >= 0.25F)) {
                return true;
            }
            return undergroundWeight >= AMBIENT_BLOCK_THRESHOLD;
        }
        if (RAIDPACK_NAMESPACE.equals(namespace)) {
            if (("blowout_crows".equals(path) || "zone_distant_roar".equals(path))
                    && (physicallyUnderground || undergroundWeight >= SURFACE_SUPPRESS_THRESHOLD)) {
                return true;
            }
        }
        if ("minecraft".equals(namespace)) {
            if ("ambient.cave".equals(path)
                    && (physicallyUnderground || undergroundWeight >= 0.25F || headSkyLight <= 2)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isOutdoorWildlifePath(String path) {
        return path.startsWith("animals.")
                || path.contains("frog")
                || path.contains("cricket")
                || path.contains("crow")
                || path.contains("bird");
    }

    /** Duration in ticks before rotating the active X-18 drone bed (55-90s). */
    public static int droneRotationTicks(float randomUnit) {
        float r = clamp01(randomUnit);
        return Math.round((55.0F + 35.0F * r) * 20.0F);
    }

    /** First one-shot delay after entering an underground space (6-11s). */
    public static int initialOneShotDelayTicks(float randomUnit) {
        float r = clamp01(randomUnit);
        return Math.round((6.0F + 5.0F * r) * 20.0F);
    }

    /** Delay between subsequent diegetic spatial one-shots (14-36s, natural X-18 tense pauses). */
    public static int nextOneShotDelayTicks(float depthIntensity, float randomUnit) {
        float depth = clamp01(depthIntensity);
        float r = clamp01(randomUnit);
        float minSec = lerp(18.0F, 14.0F, depth);
        float maxSec = lerp(36.0F, 28.0F, depth);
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
                22.0F,                                     // METAL (structural steel/girder groans)
                20.0F,                                     // THUD (distant bunker doors, pipes, settling)
                20.0F,                                     // DRIP (cold subterranean water drops)
                16.0F,                                     // DRAFT (crumbling concrete plaster & stones)
                labCharacter ? 9.0F : 5.0F,                // ELECTRIC (dry old relay / starter flicker)
                allowEerie ? (14.0F + 6.0F * depth) : 0.0F // EERIE (X-18 concrete metal scrape/drag)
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
            case METAL -> 0.72F;
            case THUD -> 0.76F;
            case DRIP -> 0.72F;
            case DRAFT -> 0.66F;
            case ELECTRIC -> 0.64F;
            case EERIE -> 0.72F;
        };
        float variation = 0.86F + 0.24F * clamp01(randomUnit);
        return Math.min(0.95F, base * variation * clamp01(oneShotScale));
    }

    public static float oneShotPitch(OneShotFamily family, float randomUnit) {
        float r = clamp01(randomUnit);
        if (family == OneShotFamily.ELECTRIC || family == OneShotFamily.EERIE) {
            return 0.97F + 0.06F * r;
        }
        return 0.95F + 0.10F * r;
    }

    /** Horizontal 3D placement distance around the player (blocks) for spatial one-shots. */
    public static double oneShotDistance(OneShotFamily family, float randomUnit) {
        float r = clamp01(randomUnit);
        if (family == OneShotFamily.DRIP || family == OneShotFamily.ELECTRIC) {
            return 7.5D + 5.5D * r;
        }
        return 9.5D + 7.0D * r;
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
