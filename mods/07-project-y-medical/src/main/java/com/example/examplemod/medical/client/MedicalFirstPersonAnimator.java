package com.example.examplemod.medical.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.medical.MedicalItem;
import com.example.examplemod.medical.CaffeineUseSequence;
import com.example.examplemod.medical.MedkitUseSequence;
import com.example.examplemod.medical.MedCocktailUseSequence;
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
 * <p>Shared medical sequences choreograph the hands and moving item parts.
 * Releasing early fades the pose back to the vanilla hand position.</p>
 *
 * <p>The med cocktail draws both forearms: the left wrist is the injection
 * target and the right hand holds the syringe. The medkit draws both hands, a
 * hinged case and a loose tablet carried from the case to the mouth.</p>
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

    // Both-hand scenes raise the arms from below the view while blending in.
    /** How far below the view the arms start while the scene blends in. */
    private static final float ARM_RISE = 0.85F;

    private static boolean active;
    private static long releasedAt;
    private static float releaseBlend;
    private static float releaseProgress;
    private static String releaseKey;
    private static InteractionHand releaseHand;
    private static LocalPlayer owner;
    private static long lastAppliedAt;

    private MedicalFirstPersonAnimator() {
    }

    /** Whether the application scene still owns the first-person hands during its fade-out. */
    public static boolean isReturningHands(LocalPlayer player) {
        if (owner != player || releaseHand == null || releaseKey == null) {
            return false;
        }
        // FPM intercepts equipment getters during its body pass and calls the
        // hand policy again. Read the inventory directly to avoid recursion.
        var inventory = player.getInventory();
        ItemStack held = releaseHand == InteractionHand.MAIN_HAND
                ? inventory.getSelected() : inventory.offhand.get(0);
        return held.getItem() instanceof MedicalItem medical
                && releaseKey.equals(medical.animationKey())
                && Util.getMillis() - (active ? lastAppliedAt : releasedAt) < BLEND_OUT_TICKS * 50;
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (owner != player) {
            active = false;
            releaseKey = null;
            releaseHand = null;
            owner = player;
        }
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
            lastAppliedAt = Util.getMillis();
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
        if ("medcocktail".equals(key)) {
            renderMedCocktail(event, player, e, progress, side);
            return;
        }
    }

    private static boolean usesBothHands(String key) {
        return "tablets".equals(key) || "medkit".equals(key) || "medcocktail".equals(key);
    }

    private static void renderMedkit(RenderHandEvent event, LocalPlayer player,
                                     float blend, float progress, float side) {
        event.setCanceled(true);
        MedkitUseSequence.Pose sequence = MedkitUseSequence.at(progress);
        MedkitUseSequence.Point kit = MedkitUseSequence.mix(
                new MedkitUseSequence.Point(PIVOT_X, PIVOT_Y + 1.0F / 16.0F, PIVOT_Z), sequence.kit(), blend);
        float slide = (1.0F - blend) * ARM_RISE;
        MedkitUseSequence.Point hand = sequence.workingHand().offset(0.0F, -slide, 0.0F);
        MedkitUseSequence.Point support = sequence.supportHand().offset(
                kit.x() - sequence.kit().x(), kit.y() - sequence.kit().y(), kit.z() - sequence.kit().z());
        MedkitUseSequence.Point kitRotation = sequence.kitRotation();
        MedkitUseSequence.Point handRotation = sequence.handRotation();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();
        if (!player.isInvisible() && Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player)
                instanceof PlayerRenderer renderer) {
            // Keep the supporting fist below the side of the tray, with its elbow outside the view.
            renderInjectionArm(pose, buffer, light, player, renderer, side > 0.0F,
                    side * support.x(), support.y() - slide, support.z(),
                    side * sequence.supportRotation().z(), sequence.supportRotation().x(),
                    12.0F / 16.0F, 1.35F);
            renderInjectionArm(pose, buffer, light, player, renderer, side < 0.0F,
                    side * hand.x(), hand.y(), hand.z(),
                    side * handRotation.z(), handRotation.x(), 12.0F / 16.0F, 1.35F);
        }

        pose.pushPose();
        pose.translate(side * kit.x(), kit.y(), kit.z());
        pose.mulPose(Axis.YP.rotationDegrees(side * Mth.lerp(blend, 162.0F, kitRotation.y())));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.lerp(blend, MedkitUseSequence.HELD_PITCH, kitRotation.x())));
        pose.mulPose(Axis.ZP.rotationDegrees(side * Mth.lerp(blend, -6.0F, kitRotation.z())));
        pose.scale(0.64F, 0.64F, 0.64F);
        MedkitVisual.renderCase(event.getItemStack(), pose, buffer, light, sequence.open() * blend);
        pose.popPose();

        if (sequence.tabletVisible()) {
            pose.pushPose();
            MedkitUseSequence.Point tablet = sequence.tablet();
            pose.translate(side * tablet.x(), tablet.y() - slide, tablet.z());
            pose.mulPose(Axis.ZP.rotationDegrees(side * handRotation.z()));
            pose.mulPose(Axis.XP.rotationDegrees(handRotation.x()));
            float scale = .65F * sequence.tabletScale() * blend;
            pose.scale(scale, scale, scale);
            TabletVisual.render(pose, buffer, light);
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
        CaffeineUseSequence.Point grip = sequence.packHand().offset(
                pack.x() - sequence.pack().x(), pack.y() - sequence.pack().y(), pack.z() - sequence.pack().z());
        CaffeineUseSequence.Point packRotation = sequence.packRotation();
        CaffeineUseSequence.Point gripRotation = sequence.packHandRotation();
        CaffeineUseSequence.Point palmRotation = sequence.palmRotation();
        float slide = (1.0F - blend) * ARM_RISE;
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();

        if (!player.isInvisible() && Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player)
                instanceof PlayerRenderer renderer) {
            // Anchor at the fist tip, as for the medkit; keep the sleeve behind the blister.
            renderInjectionArm(pose, buffer, light, player, renderer, side > 0.0F,
                    side * grip.x(), grip.y() - slide, grip.z(),
                    side * gripRotation.z(), gripRotation.x(), 12.0F / 16.0F, 1.35F);
            renderInjectionArm(pose, buffer, light, player, renderer, side < 0.0F,
                    side * palm.x(), palm.y() - slide, palm.z(),
                    side * palmRotation.z(), palmRotation.x(), 12.0F / 16.0F, 1.35F);
            if (sequence.tabletVisible()) {
                CaffeineUseSequence.Point tablet = sequence.tablet();
                pose.pushPose();
                pose.translate(side * tablet.x(), tablet.y() - slide, tablet.z());
                pose.mulPose(Axis.ZP.rotationDegrees(side * palmRotation.z()));
                pose.mulPose(Axis.XP.rotationDegrees(palmRotation.x()));
                float scale = .65F * sequence.tabletScale() * blend;
                pose.scale(scale, scale, scale);
                TabletVisual.render(event.getItemStack(), pose, buffer, light);
                pose.popPose();
            }
        }

        pose.pushPose();
        pose.translate(side * pack.x(), pack.y(), pack.z());
        pose.mulPose(Axis.ZP.rotationDegrees(side * packRotation.z()));
        pose.mulPose(Axis.XP.rotationDegrees(packRotation.x()));
        pose.scale(CaffeineUseSequence.PACK_SCALE, CaffeineUseSequence.PACK_SCALE,
                CaffeineUseSequence.PACK_SCALE);
        CaffeineBlisterVisual.render(event.getItemStack(), pose, buffer, light, sequence.cellCollapse(), side < 0);
        pose.popPose();
    }

    private static void renderMedCocktail(RenderHandEvent event, LocalPlayer player,
                                          float blend, float progress, float side) {
        event.setCanceled(true);
        MedCocktailUseSequence.Pose frame = MedCocktailUseSequence.at(progress);
        MedCocktailUseSequence.Point syringe = MedCocktailUseSequence.mix(
                new MedCocktailUseSequence.Point(PIVOT_X, PIVOT_Y, PIVOT_Z), frame.syringe(), blend);
        MedCocktailUseSequence.Point grip = frame.workingHand().offset(
                syringe.x() - frame.syringe().x(), syringe.y() - frame.syringe().y(),
                syringe.z() - frame.syringe().z());
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();
        float slide = (1.0F - blend) * ARM_RISE;
        if (!player.isInvisible() && Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player)
                instanceof PlayerRenderer renderer) {
            MedCocktailUseSequence.Point target = frame.targetHand();
            renderInjectionArm(pose, buffer, light, player, renderer, side < 0.0F,
                    side * target.x(), target.y() - slide, target.z(),
                    side * frame.targetRotation().z(), frame.targetRotation().x(), 12.0F / 16.0F, 1.35F);
            renderInjectionArm(pose, buffer, light, player, renderer, side > 0.0F,
                    side * grip.x(), grip.y() - slide, grip.z(),
                    side * frame.handRotation().z(), frame.handRotation().x(), 12.0F / 16.0F, 1.35F);
        }
        pose.pushPose();
        pose.translate(side * syringe.x(), syringe.y(), syringe.z());
        // Rotate the syringe's -X needle toward the wrist; mirror using a proper Y rotation.
        pose.mulPose(Axis.ZP.rotationDegrees(side * frame.syringeRotation().z()));
        pose.mulPose(Axis.XP.rotationDegrees(frame.syringeRotation().x()));
        if (side < 0) pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.scale(MedCocktailUseSequence.SCALE, MedCocktailUseSequence.SCALE, MedCocktailUseSequence.SCALE);
        MedCocktailVisual.render(event.getItemStack(), pose, buffer, light, frame.dose());
        pose.popPose();
    }

    private static void renderInjectionArm(PoseStack pose, MultiBufferSource buffer, int light,
                                           LocalPlayer player, PlayerRenderer renderer, boolean right,
                                           float x, float y, float z, float roll, float pitch,
                                           float wristY, float armLength) {
        pose.pushPose();
        pose.translate(x, y, z);
        pose.mulPose(Axis.ZP.rotationDegrees(roll));
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        // Extend along the arm only, around the wrist anchor below. The
        // shoulder end must leave the view instead of exposing the mesh cap.
        // Keep the width, depth and injection contact point unchanged.
        pose.scale(0.8F, armLength, 0.8F);
        // ModelPart already includes the shoulder pivot. Anchor the wrist in
        // model pixels / 16, without adding vanilla's camera placement again.
        // RenderArmEvent armor replacements consume the same model space.
        float wristX = ("slim".equals(player.getModelName()) ? 5.5F : 6.0F) / 16.0F;
        // The medkit targets the fist tip: the 2px shoulder pivot plus the 10px arm end.
        pose.translate(right ? wristX : -wristX, -wristY, 0.0F);
        if (right) {
            renderer.renderRightHand(pose, buffer, light, player);
        } else {
            renderer.renderLeftHand(pose, buffer, light, player);
        }
        pose.popPose();
    }
}
