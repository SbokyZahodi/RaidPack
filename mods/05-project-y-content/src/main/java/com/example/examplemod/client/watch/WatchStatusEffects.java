package com.example.examplemod.client.watch;

import com.example.examplemod.client.FieldHudArt;
import com.example.examplemod.client.StatusEffectGlyphs;
import com.example.examplemod.client.StatusEffectHud;
import com.example.examplemod.client.StatusEffectLayout;
import com.example.examplemod.content.watch.WatchEffectLayout;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

import java.lang.ref.WeakReference;

/** Owner-only, emissive effect symbols and countdowns below the food strip. */
final class WatchStatusEffects {
    private static WeakReference<LocalPlayer> owner = new WeakReference<>(null);
    private static long pageStarted;
    private static boolean inspecting;

    private WatchStatusEffects() { }

    static void draw(PoseStack pose, MultiBufferSource buffers, RenderType material, float z) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        boolean looking = WatchClient.ownsHands(mc.player);
        long tick = mc.player.level().getGameTime();
        if (owner.get() != mc.player || looking && !inspecting) {
            pageStarted = tick;
            owner = new WeakReference<>(mc.player);
        }
        inspecting = looking;
        var effects = StatusEffectHud.visibleEffects(mc.player);
        int first = WatchEffectLayout.first(effects.size(), tick - pageStarted);
        int end = Math.min(first + WatchEffectLayout.CAPACITY, effects.size());
        for (int index = first; index < end; index++) {
            var instance = effects.get(index);
            float left = WatchEffectLayout.left(index - first);
            float top = WatchEffectLayout.top(index - first);
            float unit = WatchEffectLayout.ICON_SIZE / 12F;
            int color = StatusEffectGlyphs.color(instance.getEffect());
            if (color != 0) {
                VertexConsumer out = buffers.getBuffer(material);
                StatusEffectGlyphs.draw(instance.getEffect(), (x1, y1, x2, y2) ->
                        stroke(pose, out, left - x1 * unit, top - y1 * unit,
                                left - x2 * unit, top - y2 * unit, z, .8F * unit, color));
            } else {
                TextureAtlasSprite sprite = mc.getMobEffectTextures().get(instance.getEffect());
                VertexConsumer out = buffers.getBuffer(RenderType.entityTranslucentEmissive(sprite.atlasLocation()));
                float right = left - WatchEffectLayout.ICON_SIZE;
                float bottom = top - WatchEffectLayout.ICON_SIZE;
                vertex(pose, out, right, bottom, z, sprite.getU1(), sprite.getV1(), 0xFFFFFF);
                vertex(pose, out, right, top, z, sprite.getU1(), sprite.getV0(), 0xFFFFFF);
                vertex(pose, out, left, top, z, sprite.getU0(), sprite.getV0(), 0xFFFFFF);
                vertex(pose, out, left, bottom, z, sprite.getU0(), sprite.getV1(), 0xFFFFFF);
            }
            String timer = StatusEffectLayout.duration(instance.getDuration(), instance.isInfiniteDuration());
            text(pose, buffers, mc.font, timer, left - WatchEffectLayout.ICON_SIZE - WatchEffectLayout.TEXT_GAP,
                    top - .004F, z - .0002F, WatchEffectLayout.TEXT_WIDTH, WatchEffectLayout.TEXT_SCALE);
        }
        int pages = WatchEffectLayout.pages(effects.size());
        if (pages > 1) {
            String page = (first / WatchEffectLayout.CAPACITY + 1) + "/" + pages;
            text(pose, buffers, mc.font, page, .016F, -.109F, z - .0002F, .032F, .0008F);
        }
    }

    private static void text(PoseStack pose, MultiBufferSource buffers, Font font, String text,
                             float x, float y, float z, float width, float preferredScale) {
        float scale = Math.min(preferredScale, width / Math.max(1, font.width(text)));
        pose.pushPose();
        try {
            pose.translate(x, y, z);
            // Match the watch face: screen right is -X, screen down is -Y.
            pose.scale(-scale, -scale, scale);
            font.drawInBatch(text, 0, 0, FieldHudArt.TEXT, false, pose.last().pose(), buffers,
                    Font.DisplayMode.NORMAL, 0, 0xF000F0);
        } finally { pose.popPose(); }
    }

    private static void stroke(PoseStack pose, VertexConsumer out, float x1, float y1, float x2, float y2,
                               float z, float width, int color) {
        float dx = x2 - x1, dy = y2 - y1;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length <= 0) return;
        float nx = -dy / length * width / 2F, ny = dx / length * width / 2F;
        vertex(pose, out, x1 + nx, y1 + ny, z, 0, 0, color);
        vertex(pose, out, x2 + nx, y2 + ny, z, 0, 1, color);
        vertex(pose, out, x2 - nx, y2 - ny, z, 1, 1, color);
        vertex(pose, out, x1 - nx, y1 - ny, z, 1, 0, color);
    }

    private static void vertex(PoseStack pose, VertexConsumer out, float x, float y, float z,
                               float u, float v, int color) {
        out.vertex(pose.last().pose(), x, y, z).color(color >> 16 & 255, color >> 8 & 255, color & 255, 255)
                .uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(0xF000F0)
                .normal(pose.last().normal(), 0, 0, -1).endVertex();
    }
}
