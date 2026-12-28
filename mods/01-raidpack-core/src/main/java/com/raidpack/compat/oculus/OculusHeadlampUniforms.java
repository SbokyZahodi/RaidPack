package com.raidpack.compat.oculus;

import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import com.raidpack.client.PlayerDeathClient;
import com.raidpack.client.ProjectYNvgClient;
import com.raidpack.inventory.HeadlampProfile;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.lang.reflect.Method;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

/**
 * Exposes per-frame headlamp spotlight uniforms to Oculus shaderpacks
 * (Hysteria, Project Y Zone Lite) so the beam illuminates true unlit G-buffer
 * albedo and surface normals without post-tonemap quantization or desaturation.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class OculusHeadlampUniforms {
    private static final double POWER_ON_TAU_SEC = 0.026;
    private static final double POWER_OFF_TAU_SEC = 0.034;
    private static final long NATIVE_CONSUMPTION_WINDOW_NANOS = 150_000_000L;

    private static HeadlampProfile lastProfile = HeadlampProfile.STALKER_LED;
    private static boolean lastWasNvgIr;
    private static ClientLevel lastLevel;
    private static long lastAdvanceNanos;
    private static long lastConsumedNanos;
    private static boolean frameUpdated;
    private static float smoothedPower;

    private static final Vector3f POS = new Vector3f(0.0F, 0.088F, 0.0F);
    private static final Vector3f DIR = new Vector3f(0.0F, 0.0F, -1.0F);
    private static final Vector4f BEAM = new Vector4f(28.0F, 0.986F, 0.915F, 2.15F);
    private static final Vector4f SPILL = new Vector4f(14.5F, 0.665F, 0.52F, 0.0F);
    private static final Vector3f COLOR = new Vector3f(1.0F, 0.96F, 0.89F);

    private static boolean loggedError;

    private OculusHeadlampUniforms() {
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
            Method uniform3f = holderType.getMethod("uniform3f", freqType, String.class, Supplier.class);
            Method uniform4f = holderType.getMethod("uniform4f", freqType, String.class, Supplier.class);

            uniform1f.invoke(uniformHolder, perFrame, "projectyHeadlampPower", (DoubleSupplier) OculusHeadlampUniforms::samplePower);
            uniform3f.invoke(uniformHolder, perFrame, "projectyHeadlampPos", (Supplier<Vector3f>) OculusHeadlampUniforms::samplePos);
            uniform3f.invoke(uniformHolder, perFrame, "projectyHeadlampDir", (Supplier<Vector3f>) OculusHeadlampUniforms::sampleDir);
            uniform4f.invoke(uniformHolder, perFrame, "projectyHeadlampBeam", (Supplier<Vector4f>) OculusHeadlampUniforms::sampleBeam);
            uniform4f.invoke(uniformHolder, perFrame, "projectyHeadlampSpill", (Supplier<Vector4f>) OculusHeadlampUniforms::sampleSpill);
            uniform3f.invoke(uniformHolder, perFrame, "projectyHeadlampColor", (Supplier<Vector3f>) OculusHeadlampUniforms::sampleColor);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            if (!loggedError) {
                loggedError = true;
                LogUtils.getLogger().warn("RaidPack could not bind Oculus headlamp uniforms; falling back to screen-space beam", exception);
            }
        }
    }

    /**
     * True while an active shaderpack is actively consuming the native G-buffer
     * headlamp uniforms on the render thread; lets the screen-space fallback step aside.
     */
    public static boolean isNativeShaderConsuming() {
        long consumed = lastConsumedNanos;
        return consumed != 0L && (System.nanoTime() - consumed) <= NATIVE_CONSUMPTION_WINDOW_NANOS;
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            frameUpdated = false;
        }
    }

    public static void reset() {
        smoothedPower = 0.0F;
        lastWasNvgIr = false;
        lastAdvanceNanos = 0L;
        lastConsumedNanos = 0L;
        frameUpdated = false;
        lastLevel = null;
    }

    private static void ensureUpdated() {
        long now = System.nanoTime();
        lastConsumedNanos = now;
        if (!frameUpdated) {
            frameUpdated = true;
            updateForCurrentFrame(now);
        }
    }

    private static double samplePower() {
        ensureUpdated();
        return smoothedPower;
    }

    private static Vector3f samplePos() {
        ensureUpdated();
        return new Vector3f(POS);
    }

    private static Vector3f sampleDir() {
        ensureUpdated();
        return new Vector3f(DIR);
    }

    private static Vector4f sampleBeam() {
        ensureUpdated();
        return new Vector4f(BEAM);
    }

    private static Vector4f sampleSpill() {
        ensureUpdated();
        return new Vector4f(SPILL);
    }

    private static Vector3f sampleColor() {
        ensureUpdated();
        return new Vector3f(COLOR);
    }

    private static void updateForCurrentFrame(long now) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            smoothedPower = 0.0F;
            lastAdvanceNanos = now;
            lastLevel = null;
            return;
        }
        if (lastLevel != mc.level) {
            lastLevel = mc.level;
            smoothedPower = 0.0F;
            lastWasNvgIr = false;
            lastAdvanceNanos = now;
        }

        double dt = 0.0;
        if (lastAdvanceNanos != 0L && !mc.isPaused()) {
            dt = Math.min(0.10, Math.max(0.0, (now - lastAdvanceNanos) * 1.0e-9));
        }
        lastAdvanceNanos = now;

        float partialTick = mc.isPaused() ? 0.0F : mc.getFrameTime();
        boolean allowed = (mc.player.isAlive() || PlayerDeathClient.preserveScreenEffects(mc.player))
                && !mc.player.isSpectator();
        HeadlampProfile active = allowed ? ProjectYNvgClient.activeHeadEmitterProfile(mc) : null;
        boolean nvgIr = active != null && ProjectYNvgClient.isActiveEmitterNvgIr(mc);
        if (active != null) {
            lastProfile = active;
        }
        if (nvgIr) {
            // Track NVG tube warmup so IR illumination stays in phase with the phosphor overlay
            // and never flashes unfiltered white light on toggle, F5, or 3D PDA transitions.
            float w = ProjectYNvgClient.warmup(partialTick);
            float t = Mth.clamp(w / 0.22F, 0.0F, 1.0F);
            smoothedPower = t * t * (3.0F - 2.0F * t);
            lastWasNvgIr = true;
        } else if (lastWasNvgIr) {
            smoothedPower = 0.0F;
            lastWasNvgIr = false;
            if (active != null) {
                smoothedPower = advanceSmooth(smoothedPower, 1.0F, dt, POWER_ON_TAU_SEC);
            }
        } else {
            float target = active != null ? 1.0F : 0.0F;
            smoothedPower = advanceSmooth(smoothedPower, target, dt,
                    target > smoothedPower ? POWER_ON_TAU_SEC : POWER_OFF_TAU_SEC);
        }

        if (smoothedPower <= 0.0015F) {
            smoothedPower = 0.0F;
            return;
        }

        Camera camera = mc.gameRenderer.getMainCamera();
        boolean firstPerson = mc.options.getCameraType().isFirstPerson();
        if (firstPerson) {
            Vector3f look = camera.getLookVector();
            Vector3f up = camera.getUpVector();
            Vector3f left = camera.getLeftVector();
            // Scene space (world-relative-to-camera): forehead sits slightly above and forward of camera.
            POS.set(
                    up.x * 0.088F - left.x * 0.014F + look.x * 0.045F,
                    up.y * 0.088F - left.y * 0.014F + look.y * 0.045F,
                    up.z * 0.088F - left.z * 0.014F + look.z * 0.045F);
            DIR.set(
                    look.x - up.x * 0.022F,
                    look.y - up.y * 0.022F,
                    look.z - up.z * 0.022F).normalize();
        } else {
            Vec3 camPos = camera.getPosition();
            Vec3 eyePos = mc.player.getEyePosition(partialTick);
            Vec3 look = mc.player.getViewVector(partialTick).normalize();
            Vec3 lampWorld = eyePos.add(0.0, 0.095, 0.0).add(look.scale(0.16));
            POS.set(
                    (float) (lampWorld.x - camPos.x),
                    (float) (lampWorld.y - camPos.y),
                    (float) (lampWorld.z - camPos.z));
            DIR.set((float) look.x, (float) look.y, (float) look.z).normalize();
        }

        HeadlampProfile p = lastProfile;
        boolean underwater = camera.getFluidInCamera() == FogType.WATER;
        float rangeScale = underwater ? 0.62F : 1.0F;
        BEAM.set(p.range() * rangeScale, p.innerCos(), p.outerCos(), p.intensity());
        SPILL.set(p.spillRange() * rangeScale, p.spillOuterCos(), p.spillIntensity(), underwater ? 1.0F : 0.0F);
        COLOR.set(
                p.coreR() * (underwater ? 0.85F : 1.0F),
                p.coreG() * (underwater ? 0.97F : 1.0F),
                p.coreB() * (underwater ? 1.06F : 1.0F));
    }

    private static float advanceSmooth(float current, float target, double dtSeconds, double tauSeconds) {
        if (dtSeconds <= 0.0 || tauSeconds <= 1.0e-6) {
            return current;
        }
        float alpha = (float) (1.0 - Math.exp(-dtSeconds / tauSeconds));
        float next = current + (target - current) * alpha;
        if (Math.abs(target - next) < 0.0015F) {
            return target;
        }
        return Mth.clamp(next, 0.0F, 1.0F);
    }
}
