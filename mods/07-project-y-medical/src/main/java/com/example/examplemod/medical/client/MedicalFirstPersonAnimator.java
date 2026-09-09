package com.example.examplemod.medical.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.medical.MedicalItem;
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
 * held item. The medkit keeps its two-handed-look item motion without a
 * rendered arm.</p>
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
    /** Where the visible forearm's elbow end sits; pushed low-left so the cut stays near the screen edge. */
    private static final float ARM_SHOULDER_X = -0.58F;
    private static final float ARM_SHOULDER_Y = -0.58F;
    private static final float ARM_SHOULDER_Z = -0.85F;
    /** Z-rotation presenting the forearm: extends right and slightly up across the view. */
    private static final float ARM_PRESENT_DEG = -78.0F;
    /** Palm orientation around the forearm axis. */
    private static final float ARM_ROLL_DEG = 0.0F;
    /** How far below the view the arm starts while the scene blends in. */
    private static final float ARM_RISE = 0.85F;
    /** Wrap target on the forearm (wrist area) the roll orbits around. */
    private static final float WRAP_X = -0.03F;
    private static final float WRAP_Y = -0.46F;
    private static final float WRAP_Z = -0.85F;
    private static final float WRAP_ORBIT_RADIUS = 0.16F;
    private static final float WRAP_CYCLES = 3.0F;
    /** The roll model is oversized next to the forearm; shrink it for the wrap. */
    private static final float WRAP_ROLL_SCALE = 0.75F;
    /** Model display yaw to cancel so the roll axis can be laid along the forearm. */
    private static final float WRAP_MODEL_YAW = 45.0F;

    private static boolean active;
    private static long releasedAt;
    private static float releaseBlend;
    private static float releaseProgress;
    private static String releaseKey;

    private MedicalFirstPersonAnimator() {
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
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
            apply(event, player, releaseKey, blend, progress);
            return;
        }

        if (active) {
            active = false;
            releasedAt = Util.getMillis();
        }
        if (releaseKey == null) {
            return;
        }
        float since = (Util.getMillis() - releasedAt) / 50.0F;
        float blend = releaseBlend * (1.0F - Mth.clamp(since / BLEND_OUT_TICKS, 0.0F, 1.0F));
        if (blend < 0.004F) {
            releaseKey = null;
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
        } else {
            // Medkit pressed against the body: slow press cycles with a
            // rubbing yaw, then the case tilts down and drops out of view.
            float press = Mth.sin(progress * (float) (Math.PI * 2.0) * 3.5F);
            float rub = Mth.sin(progress * (float) (Math.PI * 2.0) * 1.75F + 0.8F);
            float finish = smoothstep((progress - 0.82F) / 0.18F);
            dx = -0.44F - finish * 0.10F;
            dy = 0.06F + press * 0.020F - finish * 0.18F;
            dz = 0.10F + finish * 0.05F;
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
            pose.mulPose(Axis.ZP.rotationDegrees((ARM_PRESENT_DEG + 90.0F) * e));
            pose.mulPose(Axis.XP.rotationDegrees(theta * e));
            pose.mulPose(Axis.YP.rotationDegrees(-WRAP_MODEL_YAW * e));
        } else {
            float press = Mth.sin(progress * (float) (Math.PI * 2.0) * 3.5F);
            float rub = Mth.sin(progress * (float) (Math.PI * 2.0) * 1.75F + 0.8F);
            float finish = smoothstep((progress - 0.82F) / 0.18F);
            pose.mulPose(Axis.YP.rotationDegrees((135.0F + rub * 4.0F) * e));
            pose.mulPose(Axis.XP.rotationDegrees((12.0F - finish * 25.0F) * e));
            pose.mulPose(Axis.ZP.rotationDegrees((-6.0F + press * 1.5F) * e));
        }
        pose.translate(-side * PIVOT_X, -PIVOT_Y, -PIVOT_Z);
    }

    /**
     * Draws the player's left forearm across the lower view with the exact
     * skin of the local player. The arm model extends +y in its local space
     * (model space is y-down), so a Z-rotation lays the forearm across the
     * view; the slide-in keeps it from popping when the scene blends.
     */
    private static void renderBandageArm(RenderHandEvent event, LocalPlayer player, float e) {
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        pose.pushPose();
        pose.translate(0.0F, -(1.0F - e) * ARM_RISE, 0.0F);
        pose.translate(ARM_SHOULDER_X, ARM_SHOULDER_Y, ARM_SHOULDER_Z);
        pose.mulPose(Axis.ZP.rotationDegrees(ARM_PRESENT_DEG));
        pose.mulPose(Axis.XP.rotationDegrees(ARM_ROLL_DEG));
        if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player)
                instanceof PlayerRenderer renderer) {
            renderer.renderLeftHand(pose, buffer, event.getPackedLight(), player);
        }
        pose.popPose();
    }

    private static float smoothstep(float value) {
        float clamped = Mth.clamp(value, 0.0F, 1.0F);
        return clamped * clamped * (3.0F - 2.0F * clamped);
    }
}
