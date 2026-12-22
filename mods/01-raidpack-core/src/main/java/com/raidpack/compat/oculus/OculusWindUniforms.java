package com.raidpack.compat.oculus;

import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import com.raidpack.blowout.BlowoutPhase;
import com.raidpack.client.BlowoutClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Method;
import java.util.function.DoubleSupplier;

/**
 * Exposes Project Y's smoothed blowout intensity and continuous wind phase to
 * Oculus shaderpacks so canopy leaves and their shadows escalate in lockstep
 * with the grass during rainstorms and emissions.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class OculusWindUniforms {
    private static final double SMOOTH_TAU_SECONDS = 0.55;

    private static ClientLevel currentLevel;
    private static long previousNanos;
    private static boolean started;
    private static boolean wasPaused;
    private static double windPhase = 1.0;
    private static double smoothedRain;
    private static double smoothedBlowout;
    private static boolean loggedError;

    private OculusWindUniforms() {
    }

    /** Called by {@code coremods/oculus_wind_uniforms.js} from Oculus CommonUniforms. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void register(Object uniformHolder) {
        if (uniformHolder == null) {
            return;
        }
        try {
            ClassLoader loader = uniformHolder.getClass().getClassLoader();
            Class<?> holderType = Class.forName("net.irisshaders.iris.gl.uniform.UniformHolder", false, loader);
            Class<?> freqType = Class.forName("net.irisshaders.iris.gl.uniform.UniformUpdateFrequency", false, loader);
            Object perFrame = Enum.valueOf((Class<? extends Enum>) freqType, "PER_FRAME");
            Method uniform1f = holderType.getMethod("uniform1f", freqType, String.class, DoubleSupplier.class);
            uniform1f.invoke(uniformHolder, perFrame, "projectyBlowout", (DoubleSupplier) OculusWindUniforms::blowout);
            uniform1f.invoke(uniformHolder, perFrame, "projectyWindTime", (DoubleSupplier) OculusWindUniforms::windTime);
            OculusHeadlampUniforms.register(uniformHolder);
            OculusAnomalyLightUniforms.register(uniformHolder);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            if (!loggedError) {
                loggedError = true;
                LogUtils.getLogger().warn("RaidPack could not bind Oculus wind uniforms; canopy wind stays rain-driven", exception);
            }
        }
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            currentLevel = null;
            started = false;
            wasPaused = false;
            windPhase = 1.0;
            smoothedRain = 0.0;
            smoothedBlowout = 0.0;
            return;
        }
        if (currentLevel != level) {
            currentLevel = level;
            started = false;
            wasPaused = false;
            windPhase = 1.0;
        }
        float rainTarget = level.getRainLevel(event.renderTickTime);
        float blowoutTarget = 0.0f;
        if (level.dimension().equals(Level.OVERWORLD)) {
            BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
            blowoutTarget = blowoutWind(snapshot.phase(), snapshot.progress());
        }
        advance(System.nanoTime(), mc.isPaused(), rainTarget, blowoutTarget);
    }

    static void advance(long nowNanos, boolean paused, float targetRain, float targetBlowout) {
        double clampedRain = clamp01(targetRain);
        double clampedBlowout = clamp01(targetBlowout);
        if (!started) {
            smoothedRain = clampedRain;
            smoothedBlowout = clampedBlowout;
        } else if (!paused && !wasPaused) {
            double dt = Math.max(0L, nowNanos - previousNanos) * 1.0e-9;
            double alpha = 1.0 - Math.exp(-dt / SMOOTH_TAU_SECONDS);
            smoothedRain += (clampedRain - smoothedRain) * alpha;
            smoothedBlowout += (clampedBlowout - smoothedBlowout) * alpha;
            windPhase += dt * windSpeed(smoothedRain, smoothedBlowout);
        }
        previousNanos = nowNanos;
        started = true;
        wasPaused = paused;
    }

    public static double blowout() {
        return smoothedBlowout;
    }

    public static double windTime() {
        return windPhase;
    }

    public static double windSpeed(double rain, double blowout) {
        double rainStrength = clamp01(rain / 0.85);
        double blowoutStrength = clamp01(blowout);
        double storm = Math.max(rainStrength * 0.75, blowoutStrength);
        return 1.0 + 0.70 * storm + 0.25 * blowoutStrength * blowoutStrength;
    }

    public static float blowoutWind(BlowoutPhase phase, float progress) {
        if (phase == null || phase == BlowoutPhase.IDLE) {
            return 0.0f;
        }
        float p = (float) clamp01(progress);
        return switch (phase) {
            case PRESSURE -> 0.18f + 0.14f * p;
            case WARNING -> {
                float ramp = smoothstep(p);
                float surge = smoothstep((p - 0.72f) / 0.28f);
                yield 0.28f + 0.44f * ramp + 0.18f * surge;
            }
            case STRIKE -> 0.94f + 0.06f * smoothstep(p / 0.25f);
            case FADING -> (float) Math.pow(1.0 - p, 1.6);
            case IDLE -> 0.0f;
        };
    }

    private static float smoothstep(float value) {
        float x = (float) clamp01(value);
        return x * x * (3.0f - 2.0f * x);
    }

    private static double clamp01(double value) {
        return Double.isFinite(value) ? Math.max(0.0, Math.min(1.0, value)) : 0.0;
    }
}
