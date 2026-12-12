package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

import java.util.IdentityHashMap;
import java.util.Map;

/** Filtering for standalone GUI art reduced far below its source resolution. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class SmoothGuiTextures {
    private static final Map<AbstractTexture, Integer> PREPARED = new IdentityHashMap<>();

    private SmoothGuiTextures() { }

    @SubscribeEvent
    public static void reloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources -> PREPARED.clear());
    }

    public static void draw(GuiGraphics graphics, ResourceLocation location, float opacity, Runnable draw) {
        drawTinted(graphics, location, 1.0F, 1.0F, 1.0F, opacity, draw);
    }

    public static void drawTinted(GuiGraphics graphics, ResourceLocation location,
                                  float r, float g, float b, float opacity, Runnable draw) {
        graphics.flush();
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(location);
        int id = texture.getId();
        int binding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        boolean blending = GL11.glIsEnabled(GL11.GL_BLEND);
        int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        try {
            texture.bind();
            if (!Integer.valueOf(id).equals(PREPARED.get(texture))) {
                // A full mip chain averages thin contours instead of dropping
                // random source pixels when a 768px image becomes a small icon.
                int width = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
                int height = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
                int levels = 31 - Integer.numberOfLeadingZeros(Math.max(1, Math.max(width, height)));
                // SimpleTexture allocates level zero only and caps MAX_LEVEL at zero.
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, levels);
                GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
                PREPARED.put(texture, id);
            }
            texture.setFilter(true, true);
            RenderSystem.enableBlend();
            // Keep opaque destination alpha intact (e.g. offscreen 3D PDA glass capture)
            // instead of defaultBlendFunc's (ONE, ZERO) alpha overwrite which punches holes.
            RenderSystem.blendFuncSeparate(
                    GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            graphics.setColor(r, g, b, opacity);
            draw.run();
        } finally {
            graphics.setColor(1, 1, 1, 1);
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            if (!blending) RenderSystem.disableBlend();
            RenderSystem.bindTexture(binding);
        }
    }
}
