package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ComputeFovModifierEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Small camera feel layer over the vanilla movement effects: a short FOV
 * push when the sprint engages, a downward head dip and a soft FOV squeeze
 * on hard landings, and a permanent shallow slump while an empty stomach
 * makes every step heavier. Amplitudes stay below the vanilla sprint
 * FOV motion and Camera Overhaul's shake so the additions read as weight,
 * not as new noise.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class CameraFeelClient {
    /** Per-tick decay rates. */
    private static final float SPRINT_DECAY = 0.13F;
    private static final float LANDING_DECAY = 0.17F;
    /** FOV bump of a sprint engage, as a multiplier delta on the vanilla scale. */
    private static final float SPRINT_FOV_KICK = 0.045F;
    /** FOV squeeze factor at the peak of a hard landing. */
    private static final float LANDING_FOV_SQUEEZE = 0.12F;
    /** Head dip of the hardest landing, in degrees. */
    private static final float LANDING_PITCH_DEGREES = 1.6F;
    /** Maximum pitch slump of an emptied stomach while walking, in degrees. */
    private static final float HEAVINESS_PITCH_DEGREES = 0.8F;

    private static float sprintKick;
    private static float landingKick;
    private static boolean wasSprinting;
    private static float previousLandFall;

    private CameraFeelClient() {
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (minecraft.level == null || player == null || minecraft.isPaused()
                || !minecraft.level.dimension().equals(Level.OVERWORLD)) {
            sprintKick = landingKick = 0.0F;
            wasSprinting = false;
            previousLandFall = 0.0F;
            return;
        }
        boolean sprinting = player.isSprinting();
        if (sprinting && !wasSprinting) {
            sprintKick = Math.min(1.0F, sprintKick + 0.9F);
        }
        wasSprinting = sprinting;
        if (player.onGround() && previousLandFall > 1.0F) {
            landingKick = Math.min(1.0F, landingKick
                    + Mth.clamp((previousLandFall - 0.6F) / 2.6F, 0.25F, 1.0F));
        }
        previousLandFall = player.onGround() ? 0.0F : player.fallDistance;
        sprintKick = Math.max(0.0F, sprintKick - SPRINT_DECAY * sprintKick);
        landingKick = Math.max(0.0F, landingKick - LANDING_DECAY * landingKick);
    }

    @SubscribeEvent
    public static void onFovModifier(ComputeFovModifierEvent event) {
        if (!(event.getPlayer() instanceof LocalPlayer)) {
            return;
        }
        float modifier = event.getFovModifier() + SPRINT_FOV_KICK * sprintKick
                - LANDING_FOV_SQUEEZE * landingKick;
        event.setNewFovModifier(modifier);
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (!(event.getCamera().getEntity() instanceof LocalPlayer) || player == null) {
            return;
        }
        float lure = (float) Mth.lerp(event.getPartialTick(), 0.0F, landingKick);
        float pitch = LANDING_PITCH_DEGREES * lure * lure;
        if (player.onGround() && !player.isSprinting()) {
            // The slump only walks: sprinting, falling and flying postures
            // already carry their own lean.
            pitch += heavinessSlump(player);
        }
        if (pitch == 0.0F) {
            return;
        }
        event.setPitch(event.getPitch() + pitch);
    }

    /** Heaviness slump of an empty stomach while walking on the ground. */
    private static float heavinessSlump(LocalPlayer player) {
        int food = player.getFoodData().getFoodLevel();
        if (food >= 6 || player.getAbilities().flying) {
            return 0.0F;
        }
        float heaviness = Mth.clamp((6.0F - food) / 6.0F, 0.0F, 1.0F);
        boolean walking = Mth.lengthSquared(player.getDeltaMovement().x, player.getDeltaMovement().z) > 0.002D;
        return walking ? HEAVINESS_PITCH_DEGREES * heaviness : 0.0F;
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        sprintKick = landingKick = 0.0F;
        wasSprinting = false;
        previousLandFall = 0.0F;
    }
}
