package com.raidpack.compat.oculus;

import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.lang.reflect.Method;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

/**
 * Exposes up to 16 dynamic colored scene-space anomaly point lights to Oculus
 * shaderpacks (Hysteria, Project Y Zone Lite) so Electra, Kissel, Burner,
 * Blackhole and roaming anomalies illuminate real G-buffer albedo and normals
 * without post-tonemap gray wash or texture blur.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class OculusAnomalyLightUniforms {
    public static final int PACK_COUNT = 8;
    public static final int MAX_LIGHTS = PACK_COUNT * 2;
    private static final long NATIVE_CONSUMPTION_WINDOW_NANOS = 150_000_000L;

    @FunctionalInterface
    public interface LightProvider {
        /**
         * Packs up to {@link #MAX_LIGHTS} anomaly point lights in scene space
         * (world-relative-to-camera) into {@code packs} and returns the count.
         */
        int fillSceneLights(Minecraft mc, float partialTick, Matrix4f[] packs);
    }

    private static volatile LightProvider provider;
    private static final Matrix4f[] PACKS = createPacks();
    private static int lightCount;
    private static boolean frameUpdated;
    private static long lastConsumedNanos;
    private static boolean loggedError;

    private OculusAnomalyLightUniforms() {
    }

    private static Matrix4f[] createPacks() {
        Matrix4f[] packs = new Matrix4f[PACK_COUNT];
        for (int i = 0; i < PACK_COUNT; i++) {
            packs[i] = new Matrix4f().zero();
        }
        return packs;
    }

    public static void setProvider(LightProvider nextProvider) {
        provider = nextProvider;
    }

    /** Called alongside {@link OculusWindUniforms#register(Object)} from Oculus CommonUniforms. */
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
            Method uniformMatrix = holderType.getMethod("uniformMatrix", freqType, String.class, Supplier.class);

            uniform1f.invoke(uniformHolder, perFrame, "projectyAnomalyLightCount",
                    (DoubleSupplier) OculusAnomalyLightUniforms::sampleCount);
            for (int i = 0; i < PACK_COUNT; i++) {
                final int index = i;
                uniformMatrix.invoke(uniformHolder, perFrame, "projectyAnomalyLightPack" + i,
                        (Supplier<Matrix4f>) () -> samplePack(index));
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            if (!loggedError) {
                loggedError = true;
                LogUtils.getLogger().warn("RaidPack could not bind Oculus anomaly light uniforms; falling back to screen-space lighting", exception);
            }
        }
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            frameUpdated = false;
        }
    }

    /** True while an active shaderpack is consuming native G-buffer anomaly lights this frame. */
    public static boolean isNativeShaderConsuming() {
        long consumed = lastConsumedNanos;
        return consumed != 0L && (System.nanoTime() - consumed) <= NATIVE_CONSUMPTION_WINDOW_NANOS;
    }

    public static void reset() {
        lightCount = 0;
        frameUpdated = false;
        lastConsumedNanos = 0L;
        for (Matrix4f pack : PACKS) {
            pack.zero();
        }
    }

    private static void ensureUpdated() {
        lastConsumedNanos = System.nanoTime();
        if (frameUpdated) {
            return;
        }
        frameUpdated = true;
        LightProvider active = provider;
        Minecraft mc = Minecraft.getInstance();
        if (active == null || mc.level == null || mc.player == null) {
            lightCount = 0;
            return;
        }
        float partial = mc.isPaused() ? 0.0F : mc.getFrameTime();
        try {
            int count = active.fillSceneLights(mc, partial, PACKS);
            lightCount = Math.max(0, Math.min(MAX_LIGHTS, count));
        } catch (RuntimeException exception) {
            lightCount = 0;
            LogUtils.getLogger().warn("Failed to pack native Oculus anomaly lights", exception);
        }
    }

    private static double sampleCount() {
        ensureUpdated();
        return lightCount;
    }

    private static Matrix4f samplePack(int index) {
        ensureUpdated();
        return new Matrix4f(PACKS[index]);
    }
}
