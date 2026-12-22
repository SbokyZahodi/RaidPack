package com.raidpack.client.anim;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.raidpack.ExampleMod;
import com.raidpack.anim.AnimMath;
import com.raidpack.client.watch.WatchClient;
import com.raidpack.compat.firstperson.FirstPersonItemUseBridge;
import com.raidpack.movement.SprintClientMotion;
import com.raidpack.movement.SprintFirstPersonAnimator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Grounded, subtle first-person idle breathing, weighted walking sway, landing shock dip,
 * and damped camera-turn inertia for bare hands and ordinary held items.
 *
 * <p>Driven directly by {@link CharacterAnimClient}'s unified biomechanical clock and
 * strictly yields to all dedicated 1P scenes (TaCZ guns, watch dial, detector/scanner,
 * sledgehammer, food, meds, PDA, skinning, and sprint).</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class FirstPersonWalkHandAnimator {
    private FirstPersonWalkHandAnimator() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderHand(RenderHandEvent event) {
        if (event.isCanceled() || event.getItemStack().isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !player.isAlive() || player.isSpectator()
                || mc.getCameraEntity() != player || !mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        if (player.isUsingItem() || WatchClient.ownsHands(player)
                || FirstPersonItemUseBridge.ownsHands(player)
                || SprintClientMotion.hasWeaponInHands(player)
                || SprintClientMotion.isTaczKeepingGun(player)) {
            return;
        }

        float pitchDeg = player.getXRot();
        if (pitchDeg >= SprintFirstPersonAnimator.LOOK_DOWN_END_DEG) {
            return;
        }
        float partial = event.getPartialTick();
        float sprint = SprintClientMotion.frame(player, partial).sprint();
        float weight = (1.0F - sprint) * (1.0F - lookDownFade(pitchDeg));
        if (weight <= 0.01F) {
            return;
        }

        CharacterAnimClient.FirstPersonHandMotion m = CharacterAnimClient.sampleLocalHandMotion(player);
        if (m == null) {
            return;
        }

        boolean mainHand = event.getHand() == InteractionHand.MAIN_HAND;
        boolean rightSide = mainHand == (player.getMainArm() == HumanoidArm.RIGHT);
        float side = rightSide ? 1.0F : -1.0F;
        float itemDamp = event.getItemStack().isEmpty() ? 1.0F : 0.55F;

        double phi = m.gaitPhase() * AnimMath.TAU;
        float mv = (float) AnimMath.clamp(m.moveWeight(), 0.0, 1.0);
        float crouch = (float) AnimMath.clamp(m.crouchBlend(), 0.0, 1.0);
        float breath = (float) Math.sin(m.time() * 0.25 * AnimMath.TAU);

        // 1. Calm living breath + grounded figure-8 step cadence (muted while holding items)
        float stepX = (float) (Math.sin(phi) * 0.020 * mv * itemDamp);
        float stepY = (float) (-Math.abs(Math.cos(phi)) * 0.015 * mv * itemDamp + 0.006 * mv * itemDamp);
        float breathY = 0.0038F * breath * (1.0F - mv * 0.55F) * itemDamp;
        float crouchY = -0.024F * crouch;

        // 2. Weighted landing shock absorption from our 22-bone engine's landingDipSpring
        float landDip = (float) AnimMath.clamp(m.landingDip(), 0.0, 0.20);
        float landY = -landDip * 0.36F;
        float landPitch = -landDip * 24.0F;

        // 3. Damped camera turn lag (physical arm mass)
        float yawLag = (float) m.yawLag() * itemDamp;
        float pitchLag = (float) m.pitchLag() * itemDamp;

        float dx = (stepX * side - yawLag * 0.0020F) * weight;
        float dy = (stepY + breathY + crouchY + landY + pitchLag * 0.0015F) * weight;
        float dz = (float) (Math.cos(phi) * 0.008 * mv * itemDamp * side) * weight;

        float dPitch = (landPitch + pitchLag * 0.24F - crouch * 2.8F) * weight;
        float dYaw = (-yawLag * 0.32F) * weight;
        float dRoll = ((float) (Math.sin(phi) * 2.0 * mv * itemDamp) + breath * 0.42F * side - yawLag * 0.18F) * weight;

        PoseStack pose = event.getPoseStack();
        pose.translate(dx, dy, dz);
        pose.mulPose(Axis.YP.rotationDegrees(dYaw));
        pose.mulPose(Axis.XP.rotationDegrees(dPitch));
        pose.mulPose(Axis.ZP.rotationDegrees(dRoll));
    }

    private static float lookDownFade(float pitchDeg) {
        float start = SprintFirstPersonAnimator.LOOK_DOWN_START_DEG;
        float end = SprintFirstPersonAnimator.LOOK_DOWN_END_DEG;
        if (pitchDeg <= start) return 0.0F;
        if (pitchDeg >= end) return 1.0F;
        float t = (pitchDeg - start) / (end - start);
        return t * t * (3.0F - 2.0F * t);
    }
}
