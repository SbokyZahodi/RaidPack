package com.example.examplemod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** A tinted, translucent, full-bright icon on an object's display, including future status effects.
 * Supply a white RGBA texture with antialiased edges and a blur:true texture mcmeta.
 * Face coordinates: screen right is -X, screen top is +Y, outward normal is -Z.
 */
public final class SmoothWorldIcon {
    private static final Map<ResourceLocation, RenderType> RENDER_TYPES = new ConcurrentHashMap<>();

    private SmoothWorldIcon() { }

    public static void draw(PoseStack pose, MultiBufferSource buffers, ResourceLocation texture,
                            float centerX, float centerY, float z, float width, float height, int color) {
        VertexConsumer out = buffers.getBuffer(RENDER_TYPES.computeIfAbsent(texture, RenderType::entityTranslucentEmissive));
        float left = centerX + width / 2F;
        float right = centerX - width / 2F;
        float top = centerY + height / 2F;
        float bottom = centerY - height / 2F;
        vertex(pose, out, right, bottom, z, 1, 1, color);
        vertex(pose, out, right, top, z, 1, 0, color);
        vertex(pose, out, left, top, z, 0, 0, color);
        vertex(pose, out, left, bottom, z, 0, 1, color);
    }

    private static void vertex(PoseStack pose, VertexConsumer out, float x, float y, float z,
                               float u, float v, int color) {
        out.vertex(pose.last().pose(), x, y, z)
                .color(color >> 16 & 255, color >> 8 & 255, color & 255, 255)
                .uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(0xF000F0)
                .normal(pose.last().normal(), 0, 0, -1).endVertex();
    }
}
