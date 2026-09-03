package com.example.examplemod.movement;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.WeakHashMap;

/** Client-only camera feedback for the server-authoritative step movement. */
@Mod.EventBusSubscriber(
        modid = ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = Dist.CLIENT)
public final class SlopeMovementClient {
    private static final double MIN_STEP_HEIGHT = 0.15D;
    private static final double MAX_STEP_HEIGHT = 1.1D;
    private static final double MIN_HORIZONTAL_MOVEMENT_SQR = 0.0009D;
    private static final double MAX_VERTICAL_VELOCITY = 0.15D;
    private static final int ANIMATION_TICKS = 5;
    private static final float MAX_CAMERA_PITCH = 2.5F;

    private static final Map<Player, Vec3> LAST_POSITIONS = new WeakHashMap<>();
    private static final Map<LocalPlayer, StepAnimation> ANIMATIONS = new WeakHashMap<>();

    private SlopeMovementClient() {
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof LocalPlayer player)) {
            return;
        }

        Vec3 currentPosition = player.position();
        Vec3 previousPosition = LAST_POSITIONS.put(player, currentPosition);
        StepAnimation animation = ANIMATIONS.get(player);
        if (animation != null) {
            animation.age++;
            if (animation.age > ANIMATION_TICKS) {
                ANIMATIONS.remove(player);
            }
        }

        if (previousPosition != null && isStep(player, previousPosition, currentPosition)) {
            ANIMATIONS.put(player, new StepAnimation());
        }
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }

        StepAnimation animation = ANIMATIONS.get(player);
        if (animation == null) {
            return;
        }

        double progress = Mth.clamp(
                (animation.age + event.getPartialTick()) / (double) ANIMATION_TICKS,
                0.0D,
                1.0D);
        float lift = (float) Math.sin(progress * Math.PI) * MAX_CAMERA_PITCH;
        event.setPitch(event.getPitch() + lift);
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

    private static final class StepAnimation {
        private int age;
    }
}
