package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Fullscreen raid transition veil, drawn after everything else in 2D.
 *
 * <p>The veil is deliberately not a {@code GuiOverlay}: overlay ordering is
 * shared with third-party layers (JourneyMap minimap, TaCZ gun HUD), so a
 * plain overlay can end up underneath them. Instead the veil renders on
 * {@link RenderGuiEvent.Post} with the lowest priority — after all vanilla
 * and modded overlays, including chat — and, when a screen is open (screens
 * render above the GUI), again on {@link ScreenEvent.Render.Post}. Either way
 * the deploy fade reads as a full blackout with no HUD shining through.</p>
 *
 * <p>Event order alone does not order buffered draw calls. Flush the HUD
 * before drawing the veil, and keep the veil above text/item depth layers.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class RaidTransitionOverlay {
    private static final int TITLE_COLOR = 0xFFFFFF;
    private static final int SUBTITLE_COLOR = 0xFFB347;

    private RaidTransitionOverlay() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderGuiPost(RenderGuiEvent.Post event) {
        if (Minecraft.getInstance().screen != null) {
            // An open screen renders above the GUI; the screen hook below
            // covers this frame instead, so the veil is never drawn twice.
            return;
        }
        render(event.getGuiGraphics(),
                Minecraft.getInstance().getWindow().getGuiScaledWidth(),
                Minecraft.getInstance().getWindow().getGuiScaledHeight());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        render(event.getGuiGraphics(), event.getScreen().width, event.getScreen().height);
    }

    private static void render(GuiGraphics graphics, int width, int height) {
        float black = clamp(RaidTransitionClient.blackAlpha());
        float titleAlpha = clamp(RaidTransitionClient.titleAlpha());
        if (black <= 0.001F && titleAlpha <= 0.001F) {
            return;
        }
        if (Minecraft.getInstance().player == null) {
            return;
        }

        // Modern UI text and HUD geometry can still be queued in separate
        // render-type buffers. Submit them before the fullscreen cover so
        // the final batch cannot draw minimap labels over the black screen.
        graphics.flush();
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(0.0F, 0.0F, 1000.0F);
            if (black > 0.001F) {
                int alpha = Math.round(black * 255.0F);
                graphics.fill(0, 0, width, height, alpha << 24);
                // The title is the only content that belongs above the veil.
                graphics.flush();
            }

            if (titleAlpha > 0.001F && RaidTransitionClient.hasTitle()) {
                drawTitleCard(graphics, Minecraft.getInstance().font, width, height, titleAlpha);
            }
            graphics.flush();
        } finally {
            graphics.pose().popPose();
        }
    }

    private static void drawTitleCard(GuiGraphics graphics, Font font, int width, int height,
                                      float alpha) {
        Component name = RaidTransitionClient.title();
        Component subtitle = RaidTransitionClient.subtitle();
        int textAlpha = Math.round(alpha * 255.0F);
        int titleY = Math.round(height * 0.24F);

        graphics.pose().pushPose();
        graphics.pose().translate(width / 2.0F, titleY, 0.0F);
        graphics.pose().scale(2.0F, 2.0F, 1.0F);
        try {
            int titleWidth = font.width(name);
            graphics.drawString(font, name, -titleWidth / 2, 0,
                    (textAlpha << 24) | TITLE_COLOR, true);
        } finally {
            graphics.pose().popPose();
        }

        int subtitleY = titleY + 30;
        if (!subtitle.getString().isBlank()) {
            int subtitleWidth = font.width(subtitle);
            graphics.drawString(font, subtitle, width / 2 - subtitleWidth / 2, subtitleY,
                    (textAlpha << 24) | SUBTITLE_COLOR, true);
        }

    }

    private static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
