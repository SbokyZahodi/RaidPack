package com.example.examplemod.client.watch;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.compat.tacz.WatchGunCompat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Takes the watch hand for inspection; everything else keeps its native TaCZ/vanilla timeline.
 *
 * <p>The watch always sits on the left wrist, so a right-handed player keeps a normal right
 * hand and held item, and the left item is lowered below the view. A left-handed player loses
 * the main hand instead. A TaCZ gun carries both of its hands inside the model, so the whole
 * weapon is lowered below the view as one piece. When the right hand holds nothing it is
 * lowered too, leaving a single raised arm with the watch.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class WatchFirstPersonAnimator {
    private static Method vanillaHand;
    private static boolean renderingNative;

    private WatchFirstPersonAnimator() { }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void render(RenderHandEvent event) {
        if (renderingNative) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player != null && com.example.examplemod.ai.corpse.client.SkinningClient.ownsHands(player)) return;
        if (player == null || !WatchClient.ownsHands(player) || mc.getCameraEntity() != player
                || !mc.options.getCameraType().isFirstPerson()) return;
        var frame = WatchClient.frame(player, event.getPartialTick());
        // A TaCZ gun carries both hands inside its model: the whole weapon goes down as one piece.
        boolean gunHeld = WatchGunCompat.holdsFirstPersonGun(player);
        boolean rightHandEmpty = player.getItemInHand(WatchHands.rightHand(player.getMainArm())).isEmpty();
        if (WatchHands.lowersHand(event.getHand(), player.getMainArm(), gunHeld, rightHandEmpty)
                && !event.isCanceled()) {
            // This hand belongs to the scene: keep its native item animation below the view.
            event.setCanceled(true);
            PoseStack pose = event.getPoseStack();
            pose.pushPose();
            try {
                pose.translate(0, -2.8F * frame.lowered(), -.15F * frame.lowered());
                renderingNative = true;
                nativeHand(event, player, event.getHand(), event.getItemStack());
            } finally {
                renderingNative = false;
                pose.popPose();
            }
        }
        // Empty off-hand events may be omitted by vanilla. Render the whole scene once from main.
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (frame.wrist() <= 0 || !(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        float lift = frame.wrist();
        float time = player.tickCount + event.getPartialTick();
        float breath = (float) Math.sin(time * .085F) * .0018F * lift;
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        try {
            // Raise the forearm from below, settle the wrist, then reverse the same path on release.
            pose.translate(Mth.lerp(lift, -.38F, -.055F), Mth.lerp(lift, -1.12F, -.16F) + breath,
                    Mth.lerp(lift, -.85F, -.72F));
            pose.mulPose(Axis.ZP.rotationDegrees(Mth.lerp(lift, -32F, -12F)));
            pose.mulPose(Axis.YP.rotationDegrees(Mth.lerp(lift, 110F, 180F)));
            pose.mulPose(Axis.XP.rotationDegrees(Mth.lerp(lift, -20F, 4F)));
            float pivot = ("slim".equals(player.getModelName()) ? 5.5F : 6F) / 16F;
            pose.translate(-pivot, -10F / 16F, 0);
            // The skin hook mounts the watch after the final limb pose; armor attaches in its own mesh space.
            renderer.renderLeftHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
        } finally { pose.popPose(); }
    }

    private static void nativeHand(RenderHandEvent source, LocalPlayer player, InteractionHand hand, ItemStack stack) {
        PoseStack pose = source.getPoseStack();
        pose.pushPose();
        try {
            float swing = hand == player.swingingArm ? source.getSwingProgress() : 0;
            RenderHandEvent nested = new RenderHandEvent(hand, pose, source.getMultiBufferSource(), source.getPackedLight(),
                    source.getPartialTick(), source.getInterpolatedPitch(), swing, source.getEquipProgress(), stack);
            // Replay the normal Forge hand pipeline, including OculusGunBuffers and TaCZ initialization.
            if (MinecraftForge.EVENT_BUS.post(nested)) return;
            if (vanillaHand == null) vanillaHand = ObfuscationReflectionHelper.findMethod(ItemInHandRenderer.class,
                    "m_109371_", AbstractClientPlayer.class, float.class, float.class, InteractionHand.class,
                    float.class, ItemStack.class, float.class, PoseStack.class, MultiBufferSource.class, int.class);
            vanillaHand.invoke(Minecraft.getInstance().gameRenderer.itemInHandRenderer, player,
                    source.getPartialTick(), source.getInterpolatedPitch(), hand, swing, stack,
                    source.getEquipProgress(), pose, source.getMultiBufferSource(), source.getPackedLight());
        } catch (IllegalAccessException | InvocationTargetException exception) {
            throw new IllegalStateException("Unable to render native hand during watch inspection", exception);
        } finally { pose.popPose(); }
    }
}
