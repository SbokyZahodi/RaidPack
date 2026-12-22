package com.raidpack.movement;

import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Client-only camera smoothing for server-authoritative step-ups.
 *
 * <p>Vanilla interpolates entity Y over a single tick, which makes walking up
 * one-block slopes snap abruptly. This handler cancels the one-tick snap and
 * eases the first-person camera Y smoothly from the previous height without
 * adding any pitch jerk.</p>
 */
@Mod.EventBusSubscriber(
        modid = ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = Dist.CLIENT)
public final class SlopeMovementClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Method CAMERA_SET_POSITION = resolveCameraSetPosition();

    private static final double MIN_STEP_HEIGHT = 0.15D;
    private static final double MAX_STEP_HEIGHT = 1.1D;
    private static final double MAX_HORIZONTAL_STEP_SQR = 16.0D;
    private static final double MIN_HORIZONTAL_MOVEMENT_SQR = 0.0009D;
    private static final double MAX_VERTICAL_VELOCITY = 0.15D;
    private static final double MAX_SMOOTH_OFFSET = 1.5D;
    private static final double DECAY_PER_TICK = 0.55D;
    private static final double EPSILON = 0.002D;

    private static final Map<Player, TrackingState> STATES = new WeakHashMap<>();

    private SlopeMovementClient() {
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof LocalPlayer player)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) {
            return;
        }

        TrackingState state = STATES.computeIfAbsent(player, ignored -> new TrackingState());
        Vec3 currentPosition = player.position();
        ResourceKey<Level> dimension = player.level().dimension();

        if (state.dimension != null && !state.dimension.equals(dimension)) {
            state.reset();
        }
        state.dimension = dimension;

        Vec3 previousPosition = state.lastPosition;
        state.lastPosition = currentPosition;

        if (previousPosition == null || shouldReset(player, previousPosition, currentPosition)) {
            state.resetOffset();
            return;
        }

        double stepDelta = isStep(player, previousPosition, currentPosition)
                ? currentPosition.y - previousPosition.y
                : 0.0D;
        state.advance(stepDelta);
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (CAMERA_SET_POSITION == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null
                || !player.isAlive()
                || !mc.options.getCameraType().isFirstPerson()
                || event.getCamera().getEntity() != player) {
            return;
        }

        TrackingState state = STATES.get(player);
        if (state == null || !state.isActive()) {
            return;
        }

        double deltaY = state.sampleOffsetY(Mth.clamp(event.getPartialTick(), 0.0D, 1.0D));
        if (Math.abs(deltaY) < 1.0E-4D) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 pos = camera.getPosition();
        try {
            CAMERA_SET_POSITION.invoke(camera, pos.x, pos.y + deltaY, pos.z);
        } catch (ReflectiveOperationException error) {
            LOGGER.debug("Failed to apply smooth step camera offset", error);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        STATES.clear();
    }

    private static boolean shouldReset(LocalPlayer player, Vec3 previousPosition, Vec3 currentPosition) {
        if (!player.isAlive()
                || player.isPassenger()
                || player.isFallFlying()
                || player.getAbilities().flying) {
            return true;
        }
        double horizontalDeltaSqr = currentPosition.subtract(previousPosition).horizontalDistanceSqr();
        double verticalDelta = Math.abs(currentPosition.y - previousPosition.y);
        return horizontalDeltaSqr > MAX_HORIZONTAL_STEP_SQR || verticalDelta > MAX_STEP_HEIGHT + 0.5D;
    }

    private static boolean isStep(LocalPlayer player, Vec3 previousPosition, Vec3 currentPosition) {
        double verticalDelta = currentPosition.y - previousPosition.y;
        double horizontalDeltaSqr = currentPosition.subtract(previousPosition).horizontalDistanceSqr();

        return player.onGround()
                && !player.isPassenger()
                && !player.isFallFlying()
                && !player.getAbilities().flying
                && Math.abs(player.getDeltaMovement().y) <= MAX_VERTICAL_VELOCITY
                && verticalDelta >= MIN_STEP_HEIGHT
                && verticalDelta <= MAX_STEP_HEIGHT
                && horizontalDeltaSqr >= MIN_HORIZONTAL_MOVEMENT_SQR;
    }

    private static Method resolveCameraSetPosition() {
        try {
            return ObfuscationReflectionHelper.findMethod(
                    Camera.class, "m_90584_", double.class, double.class, double.class);
        } catch (RuntimeException error) {
            LOGGER.warn("Could not resolve Camera#setPosition (m_90584_); step camera smoothing disabled", error);
            return null;
        }
    }

    static final class TrackingState {
        private ResourceKey<Level> dimension;
        private Vec3 lastPosition;
        private double prevOffsetY;
        private double currentOffsetY;
        private double lastStepDelta;

        void advance(double stepDelta) {
            lastStepDelta = stepDelta;
            prevOffsetY = Mth.clamp(currentOffsetY - stepDelta, -MAX_SMOOTH_OFFSET, 0.0D);
            currentOffsetY = prevOffsetY * DECAY_PER_TICK;
            if (Math.abs(prevOffsetY) < EPSILON && Math.abs(currentOffsetY) < EPSILON && lastStepDelta == 0.0D) {
                resetOffset();
            }
        }

        double sampleOffsetY(double partialTick) {
            return (1.0D - partialTick) * lastStepDelta + Mth.lerp(partialTick, prevOffsetY, currentOffsetY);
        }

        boolean isActive() {
            return lastStepDelta != 0.0D
                    || Math.abs(prevOffsetY) >= EPSILON
                    || Math.abs(currentOffsetY) >= EPSILON;
        }

        void resetOffset() {
            prevOffsetY = 0.0D;
            currentOffsetY = 0.0D;
            lastStepDelta = 0.0D;
        }

        void reset() {
            dimension = null;
            lastPosition = null;
            resetOffset();
        }
    }
}
