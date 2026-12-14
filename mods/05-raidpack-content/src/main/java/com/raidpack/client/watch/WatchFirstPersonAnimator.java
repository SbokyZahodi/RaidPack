package com.raidpack.client.watch;

import com.raidpack.ExampleMod;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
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

/** Lowers the native hand pass and raises the left wrist. FPM draws the relaxed right body arm. */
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
        if (player != null && (com.raidpack.ai.corpse.client.SkinningClient.ownsHands(player)
                || com.raidpack.client.AnomalyReactionFirstPersonAnimator.ownsHands(player))) return;
        if (player == null || !WatchClient.ownsHands(player) || mc.getCameraEntity() != player
                || !mc.options.getCameraType().isFirstPerson()) return;
        var frame = WatchClient.frame(player, event.getPartialTick());
        if (!event.isCanceled()) {
            // Keep the native item animation, including TaCZ's integral grip, below the view.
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
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        try {
            // The inherited first-person stack sways with steps and hits; the raised arm is anchored
            // to the camera instead, because the watch face is read rather than carried. The settled
            // hold is perfectly still: the display strokes are thin and emissive, and even a
            // subpixel idle sway makes their resolved borders crawl and flicker.
            WatchArmScene.apply(pose, lift, "slim".equals(player.getModelName()));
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
