package com.example.examplemod.medical.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.medical.MedicalItem;
import com.example.examplemod.medical.CaffeineUseSequence;
import com.example.examplemod.medical.MedkitUseSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.client.renderer.texture.OverlayTexture;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Custom first-person application animation for medical items.
 *
 * <p>The items use {@code UseAnim.NONE}, so vanilla keeps the held item at
 * its normal steady-hand position ({@code (side * 0.56, -0.52, -0.72)}, see
 * {@code ItemInHandRenderer#applyItemArmTransform}) and adds no animation of
 * its own. {@link RenderHandEvent} fires <em>before</em> those vanilla
 * transforms, which lets this handler shift the item in camera space and
 * rotate it around the held-item pivot without cancelling or replicating
 * any vanilla rendering.</p>
 *
 * <p>Each pose has three phases over the use progress: a smooth bring-up
 * (handled by the blend), a looping application motion, and a short
 * pull-away at the end. Releasing early fades the pose back to the vanilla
 * hand position so the item never snaps.</p>
 *
 * <p>The bandage additionally renders the player's left forearm (the vanilla
 * {@code renderLeftHand} skin mesh, repositioned) across the lower view, and
 * the roll orbits that forearm while feeding gauze - so the left hand
 * visibly participates even though vanilla never renders an arm under a
 * held item. The med cocktail draws both forearms: the left wrist is the
 * injection target and the right hand holds the syringe. The medkit draws
 * both hands, a hinged case and a separate dressing packet.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class MedicalFirstPersonAnimator {
    /** Ticks to move the item from the vanilla hand pose into the application pose. */
    private static final float BLEND_IN_TICKS = 7.0F;
    /** Ticks to fall back to the vanilla hand pose after the channel ends. */
    private static final float BLEND_OUT_TICKS = 5.0F;

    /** Vanilla steady-hand pivot used as the rotation centre. */
    private static final float PIVOT_X = 0.56F;
    private static final float PIVOT_Y = -0.52F;
    private static final float PIVOT_Z = -0.72F;

    // Bandage scene tuning (camera space: +x right, +y up, -z forward).
    /** Wrap target on the forearm (wrist area) the roll orbits around. */
    private static final float WRAP_X = -0.03F;
    private static final float WRAP_Y = -0.46F;
    private static final float WRAP_Z = -0.85F;
    /** Fist (far end) of the presented left forearm, just past the wrist. */
    private static final float BANDAGE_FIST_X = WRAP_X + 0.09F;
    private static final float BANDAGE_FIST_Y = WRAP_Y + 0.04F;
    private static final float BANDAGE_FIST_Z = WRAP_Z + 0.05F;
    /** Yaw presenting the forearm: extends right and slightly up across the view. */
    private static final float BANDAGE_YAW_DEG = -78.0F;
    /** Slight pitch so the forearm reads in depth instead of flat on screen. */
    private static final float BANDAGE_PITCH_DEG = 10.0F;
    /** How far below the view the arm starts while the scene blends in. */
    private static final float ARM_RISE = 0.85F;
    private static final float WRAP_ORBIT_RADIUS = 0.16F;
    private static final float WRAP_CYCLES = 3.0F;
    /** The roll model is oversized next to the forearm; shrink it for the wrap. */
    private static final float WRAP_ROLL_SCALE = 0.75F;
    /** Model display yaw to cancel so the roll axis can be laid along the forearm. */
    private static final float WRAP_MODEL_YAW = 45.0F;

    // Injection scene below the crosshair. The needle points down at the
    // opposite wrist; the gripping hand stays beside the visible barrel.
    // Hands use model-space wrist anchors, mirrored for left-handed use.
    private static final float INJECT_WRIST_X = -0.08F;
    private static final float INJECT_WRIST_Y = -0.43F;
    private static final float INJECT_WRIST_Z = -0.95F;
    private static final float INJECT_ITEM_X = -0.02F;
    private static final float INJECT_ITEM_Y = -0.09F;
    private static final float INJECT_ITEM_Z = -0.95F;
    private static final float INJECT_JAB_Y = 0.08F;
    private static final float INJECT_GRIP_X = 0.09F;
    private static final float INJECT_GRIP_Y = 0.07F;
    private static final float INJECT_GRIP_Z = -0.02F;
    private static final float INJECT_SCALE = 0.70F;
    private static final float INJ_LEFT_YAW_DEG = -65.0F;
    private static final float INJ_LEFT_PITCH_DEG = -12.0F;
    private static final float INJ_RIGHT_YAW_DEG = 35.0F;
    private static final float INJ_RIGHT_PITCH_DEG = -12.0F;

    private static boolean active;
    private static long releasedAt;
    private static float releaseBlend;
    private static float releaseProgress;
    private static String releaseKey;
    private static InteractionHand releaseHand;

    private MedicalFirstPersonAnimator() {
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            active = false;
            releaseKey = null;
            releaseHand = null;
            return;
        }
        // Two-hand scenes temporarily reserve the other hand, including its item.
        if (player.isUsingItem() && player.getUseItem().getItem() instanceof MedicalItem medical
                && usesBothHands(medical.animationKey())
                && player.getUsedItemHand() != event.getHand()) {
            event.setCanceled(true);
            return;
        }
        if (player.isUsingItem()
                && player.getUsedItemHand() == event.getHand()
                && player.getUseItem().getItem() instanceof MedicalItem medical) {
            ItemStack stack = player.getUseItem();
            int duration = stack.getUseDuration();
            // Remaining ticks decrement on tick boundaries; partialTick
            // restores the sub-tick part so progress is per-frame smooth.
            float elapsed = (duration - player.getUseItemRemainingTicks()) + event.getPartialTick();
            float progress = Mth.clamp(elapsed / duration, 0.0F, 1.0F);
            float blend = Mth.clamp(elapsed / BLEND_IN_TICKS, 0.0F, 1.0F);
            active = true;
            releaseBlend = blend;
            releaseProgress = progress;
            releaseKey = medical.animationKey();
            releaseHand = event.getHand();
            apply(event, player, releaseKey, blend, progress);
            return;
        }

        // Fade-out (and extra-arm rendering) belongs to the hand that was
        // using the item only. The other hand keeps vanilla rendering so an
        // off-hand item is never dragged into the application pose.
        if (releaseHand != null && event.getHand() != releaseHand) {
            if (usesBothHands(releaseKey)
                    && (active || (Util.getMillis() - releasedAt) / 50.0F < BLEND_OUT_TICKS)) {
                event.setCanceled(true);
            }
            return;
        }
        if (active) {
            active = false;
            releasedAt = Util.getMillis();
        }
        if (releaseKey == null) {
            return;
        }
        if (!(event.getItemStack().getItem() instanceof MedicalItem medical)
                || !releaseKey.equals(medical.animationKey())) {
            releaseKey = null;
            releaseHand = null;
            return;
        }
        float since = (Util.getMillis() - releasedAt) / 50.0F;
        float blend = releaseBlend * (1.0F - Mth.clamp(since / BLEND_OUT_TICKS, 0.0F, 1.0F));
        if (blend < 0.004F) {
            releaseKey = null;
            releaseHand = null;
            return;
        }
        apply(event, player, releaseKey, blend, releaseProgress);
    }

    private static void apply(RenderHandEvent event, LocalPlayer player,
                              String key, float blend, float progress) {
        float e = blend * blend * (3.0F - 2.0F * blend); // smoothstep
        if (e <= 0.002F) {
            return;
        }
        HumanoidArm arm = event.getHand() == InteractionHand.MAIN_HAND
                ? player.getMainArm() : player.getMainArm().getOpposite();
        float side = arm == HumanoidArm.RIGHT ? 1.0F : -1.0F;

        if ("tablets".equals(key)) {
            renderTablets(event, player, e, progress, side);
            return;
        }
        if ("medkit".equals(key)) {
            renderMedkit(event, player, e, progress, side);
            return;
        }

        float dx;
        float dy;
        float dz;
        if ("bandage".equals(key)) {
            // Wrap the bandage around the raised left forearm: the roll
            // orbits the forearm axis while feeding gauze, then pulls away.
            // The extra arm is drawn only for a free off-hand, so a held
            // off-hand item is never overdrawn.
            if (event.getHand() == InteractionHand.MAIN_HAND
                    && player.getOffhandItem().isEmpty()) {
                renderBandageArm(event, player, e);
            }
            float theta = progress * (float) (Math.PI * 2.0) * WRAP_CYCLES;
            float wrapRamp = smoothstep((progress - 0.05F) / 0.20F);
            float finish = smoothstep((progress - 0.85F) / 0.15F);
            dx = WRAP_X - side * PIVOT_X;
            dy = (WRAP_Y - PIVOT_Y) + Mth.sin(theta) * WRAP_ORBIT_RADIUS * wrapRamp
                    - finish * 0.15F;
            dz = (WRAP_Z - PIVOT_Z) + Mth.cos(theta) * WRAP_ORBIT_RADIUS * wrapRamp
                    + finish * 0.15F;
        } else if ("medcocktail".equals(key)) {
            float jab = smoothstep((progress - 0.30F) / 0.12F)
                    * (1.0F - smoothstep((progress - 0.74F) / 0.14F));
            float finish = smoothstep((progress - 0.88F) / 0.12F);
            float itemX = side * (INJECT_ITEM_X + finish * 0.12F);
            float itemY = INJECT_ITEM_Y - jab * INJECT_JAB_Y - finish * 0.18F;
            float itemZ = INJECT_ITEM_Z + finish * 0.04F;
            boolean targetArmFree = event.getHand() == InteractionHand.MAIN_HAND
                    ? player.getOffhandItem().isEmpty() : player.getMainHandItem().isEmpty();
            renderInjectionArms(event, player, e, jab, finish, side, itemX, itemY, itemZ,
                    targetArmFree);
            dx = itemX - side * PIVOT_X;
            dy = itemY - PIVOT_Y;
            dz = itemZ - PIVOT_Z;
        } else {
            return;
        }

        PoseStack pose = event.getPoseStack();
        // Camera-space offset, then rotate around the held-item pivot so the
        // vanilla steady-hand position stays the anchor of the motion.
        pose.translate(dx * e, dy * e, dz * e);
        pose.translate(side * PIVOT_X, PIVOT_Y, PIVOT_Z);
        if ("bandage".equals(key)) {
            float theta = progress * (float) (Math.PI * 2.0) * WRAP_CYCLES;
            // The roll axis runs along the model X (the octagon on the front
            // face is just the label art). Vertex order: cancel the model
            // display yaw, feed-spin around the roll axis, then tilt the
            // axis up to the forearm pitch so it lies along the arm.
            pose.scale(WRAP_ROLL_SCALE, WRAP_ROLL_SCALE, WRAP_ROLL_SCALE);
            pose.mulPose(Axis.ZP.rotationDegrees((BANDAGE_YAW_DEG + 90.0F) * e));
            pose.mulPose(Axis.XP.rotationDegrees(theta * e));
            pose.mulPose(Axis.YP.rotationDegrees(-WRAP_MODEL_YAW * e));
        } else if ("medcocktail".equals(key)) {
            float scale = Mth.lerp(e, 1.0F, INJECT_SCALE);
            pose.scale(scale, scale, scale);
            // Cancel the model's display tilt; keep the needle steady during contact.
            pose.mulPose(Axis.ZP.rotationDegrees(side * 82.0F * e));
        }
        pose.translate(-side * PIVOT_X, -PIVOT_Y, -PIVOT_Z);
    }

    private static boolean usesBothHands(String key) {
        return "tablets".equals(key) || "medkit".equals(key);
    }

    private static void renderMedkit(RenderHandEvent event, LocalPlayer player,
                                     float blend, float progress, float side) {
        event.setCanceled(true);
        MedkitUseSequence.Pose sequence = MedkitUseSequence.at(progress);
        MedkitUseSequence.Point kit = MedkitUseSequence.mix(
                new MedkitUseSequence.Point(PIVOT_X, PIVOT_Y, PIVOT_Z), sequence.kit(), blend);
        float slide = (1.0F - blend) * ARM_RISE;
        MedkitUseSequence.Point hand = sequence.workingHand().offset(0.0F, -slide, 0.0F);
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();
        if (!player.isInvisible() && Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player)
                instanceof PlayerRenderer renderer) {
            // The case hand also presents its wrist as the treatment target.
            renderInjectionArm(pose, buffer, light, player, renderer, side > 0.0F,
                    side * (kit.x() - 0.14F), kit.y() + 0.16F - slide, kit.z() + 0.10F,
                    side * (35.0F + sequence.treat() * 15.0F), -14.0F);
            renderInjectionArm(pose, buffer, light, player, renderer, side < 0.0F,
                    side * (hand.x() - 0.04F), hand.y() + 0.04F, hand.z() + 0.015F,
                    side * (-48.0F - sequence.treat() * 18.0F), -18.0F);
        }

        pose.pushPose();
        pose.translate(side * kit.x(), kit.y(), kit.z());
        pose.mulPose(Axis.YP.rotationDegrees(side * Mth.lerp(blend, 45.0F, -15.0F)));
        pose.mulPose(Axis.XP.rotationDegrees((18.0F + sequence.treat() * 8.0F) * blend));
        pose.mulPose(Axis.ZP.rotationDegrees(side * (-5.0F + sequence.press() * 2.0F) * blend));
        float scale = Mth.lerp(blend, 0.45F, 0.55F);
        pose.scale(scale, scale, scale);
        MedkitVisual.renderCase(event.getItemStack(), pose, buffer, light, sequence.open() * blend);
        pose.popPose();

        if (sequence.dressingVisible()) {
            pose.pushPose();
            pose.translate(side * hand.x(), hand.y(), hand.z());
            pose.mulPose(Axis.ZP.rotationDegrees(side * (sequence.extract() * 24.0F
                    * (1.0F - sequence.treat()))));
            pose.scale(0.45F, 0.45F * (1.0F - sequence.press() * 0.22F), 0.45F);
            MedkitVisual.renderDressing(event.getItemStack(), pose, buffer, light);
            pose.popPose();
        }
    }

    private static void renderTablets(RenderHandEvent event, LocalPlayer player,
                                      float blend, float progress, float side) {
        event.setCanceled(true);
        CaffeineUseSequence.Pose sequence = CaffeineUseSequence.at(progress);
        CaffeineUseSequence.Point pack = CaffeineUseSequence.mix(
                new CaffeineUseSequence.Point(PIVOT_X, PIVOT_Y, PIVOT_Z), sequence.pack(), blend);
        CaffeineUseSequence.Point palm = sequence.palm();
        float slide = (1.0F - blend) * ARM_RISE;
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();

        if (!player.isInvisible() && Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player)
                instanceof PlayerRenderer renderer) {
            // Pack hand remains above the receiving hand only during the press.
            renderInjectionArm(pose, buffer, light, player, renderer, side > 0.0F,
                    side * (pack.x() + 0.13F), pack.y() - 0.06F, pack.z() + 0.035F,
                    side * (25.0F + sequence.press() * 12.0F), -12.0F);
            // Opposite palm rises separately, then flicks the loose tablet toward the mouth.
            renderInjectionArm(pose, buffer, light, player, renderer, side < 0.0F,
                    side * palm.x(), palm.y() - slide, palm.z(),
                    side * (-55.0F + sequence.lift() * 35.0F + sequence.toss() * 20.0F),
                    -20.0F - sequence.toss() * 40.0F);
            if (sequence.tabletVisible()) {
                CaffeineUseSequence.Point tablet = sequence.tablet();
                pose.pushPose();
                pose.translate(side * tablet.x(), tablet.y() - slide, tablet.z());
                pose.mulPose(Axis.ZP.rotationDegrees(side * sequence.toss() * 100.0F));
                TabletVisual.render(pose, buffer, light);
                pose.popPose();
            }
        }

        pose.pushPose();
        pose.translate(side * pack.x(), pack.y(), pack.z());
        // Flip the blister so a tablet can be pressed down into the waiting palm.
        pose.mulPose(Axis.XP.rotationDegrees(150.0F + sequence.press() * 16.0F));
        pose.mulPose(Axis.ZP.rotationDegrees(side * (-15.0F + sequence.press() * 12.0F)));
        pose.scale(0.60F, 0.60F, 0.60F);
        Minecraft.getInstance().getItemRenderer().renderStatic(event.getItemStack(), ItemDisplayContext.NONE,
                light, OverlayTexture.NO_OVERLAY, pose, buffer, player.level(), player.getId());
        pose.popPose();
    }

    /**
     * Draws the player's left forearm across the lower view with the exact
     * skin of the local player. The fist is placed at its contact point and
     * the forearm is mapped through the vanilla {@code ItemInHandRenderer}
     * hand chain, so the mesh keeps its normal size instead of filling the
     * screen; the slide-in keeps it from popping when the scene blends.
     */
    private static void renderBandageArm(RenderHandEvent event, LocalPlayer player, float e) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player)
                instanceof PlayerRenderer renderer)) {
            return;
        }
        float slide = (1.0F - e) * ARM_RISE;
        renderArm(event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight(),
                player, renderer, false,
                BANDAGE_FIST_X, BANDAGE_FIST_Y - slide, BANDAGE_FIST_Z,
                BANDAGE_YAW_DEG, BANDAGE_PITCH_DEG);
    }

    private static void renderInjectionArms(RenderHandEvent event, LocalPlayer player,
                                            float e, float jab, float finish, float side,
                                            float itemX, float itemY, float itemZ,
                                            boolean leftArm) {
        if (player.isInvisible() || !(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player)
                instanceof PlayerRenderer renderer)) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();
        float slide = (1.0F - e) * ARM_RISE;
        if (leftArm) {
            renderInjectionArm(pose, buffer, light, player, renderer, side < 0.0F,
                    side * INJECT_WRIST_X,
                    INJECT_WRIST_Y - jab * 0.012F - slide - finish * 0.18F, INJECT_WRIST_Z,
                    side * INJ_LEFT_YAW_DEG, INJ_LEFT_PITCH_DEG);
        }
        renderInjectionArm(pose, buffer, light, player, renderer, side > 0.0F,
                Mth.lerp(e, side * PIVOT_X, itemX) + side * INJECT_GRIP_X,
                Mth.lerp(e, PIVOT_Y, itemY) + INJECT_GRIP_Y - slide,
                Mth.lerp(e, PIVOT_Z, itemZ) + INJECT_GRIP_Z,
                side * INJ_RIGHT_YAW_DEG, INJ_RIGHT_PITCH_DEG);
    }

    private static void renderInjectionArm(PoseStack pose, MultiBufferSource buffer, int light,
                                           LocalPlayer player, PlayerRenderer renderer, boolean right,
                                           float x, float y, float z, float roll, float pitch) {
        pose.pushPose();
        pose.translate(x, y, z);
        pose.mulPose(Axis.ZP.rotationDegrees(roll));
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        // Extend along the arm only, around the wrist anchor below. The
        // shoulder end must leave the view instead of exposing the mesh cap.
        // Keep the width, depth and injection contact point unchanged.
        pose.scale(0.8F, 1.6F, 0.8F);
        // ModelPart already includes the shoulder pivot. Anchor the wrist in
        // model pixels / 16, without adding vanilla's camera placement again.
        // RenderArmEvent armor replacements consume the same model space.
        float wristX = ("slim".equals(player.getModelName()) ? 5.5F : 6.0F) / 16.0F;
        pose.translate(right ? wristX : -wristX, -10.0F / 16.0F, 0.0F);
        if (right) {
            renderer.renderRightHand(pose, buffer, light, player);
        } else {
            renderer.renderLeftHand(pose, buffer, light, player);
        }
        pose.popPose();
    }

    /**
     * Places a first-person forearm so its fist sits at the given camera-space
     * contact point. The orientation (yaw around Z, then pitch around X) points
     * the forearm back toward its off-screen shoulder, then the vanilla
     * {@code ItemInHandRenderer#renderPlayerArm} tail
     * ({@code translate(-side, 3.6, 3.5)}, {@code Z side*120}, {@code X 200},
     * {@code Y side*-135}, {@code translate(side*5.6, 0, 0)}) maps the skin
     * mesh from model space into camera space at its normal size. Calling
     * {@code renderRightHand}/{@code renderLeftHand} without that tail was
     * what blew the hand up into the screen-filling black block.
     */
    private static void renderArm(PoseStack pose, MultiBufferSource buffer, int light,
                                  LocalPlayer player, PlayerRenderer renderer, boolean right,
                                  float fistX, float fistY, float fistZ,
                                  float yawDeg, float pitchDeg) {
        float side = right ? 1.0F : -1.0F;
        pose.pushPose();
        pose.translate(fistX, fistY, fistZ);
        pose.mulPose(Axis.ZP.rotationDegrees(yawDeg));
        pose.mulPose(Axis.XP.rotationDegrees(pitchDeg));
        pose.translate(side * -1.0F, 3.6F, 3.5F);
        pose.mulPose(Axis.ZP.rotationDegrees(side * 120.0F));
        pose.mulPose(Axis.XP.rotationDegrees(200.0F));
        pose.mulPose(Axis.YP.rotationDegrees(side * -135.0F));
        pose.translate(side * 5.6F, 0.0F, 0.0F);
        if (right) {
            renderer.renderRightHand(pose, buffer, light, player);
        } else {
            renderer.renderLeftHand(pose, buffer, light, player);
        }
        pose.popPose();
    }

    private static float smoothstep(float value) {
        float clamped = Mth.clamp(value, 0.0F, 1.0F);
        return clamped * clamped * (3.0F - 2.0F * clamped);
    }
}
