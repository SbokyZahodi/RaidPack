package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.world.RaidModifier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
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
    private static final ResourceLocation TITLE_FONT = new ResourceLocation(ExampleMod.MODID, "raid_title");
    private static final int SUBTITLE_COLOR = 0xDFBE89;
    private static final int MODIFIER_TITLE_COLOR = 0xE89B4D;
    private static final int MODIFIER_SUMMARY_COLOR = 0xC7C2B6;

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
        int textAlpha = Math.round(alpha * 255.0F);
        // Minecraft treats a text alpha below four as an unspecified (opaque) alpha.
        if (textAlpha < 4) {
            return;
        }

        float uiScale = Math.min(width / 960.0F, height / 540.0F);
        float centerX = width * 0.5F;
        float titleY = height * 0.24F;
        float maxWidth = width * 0.8F;
        int alphaBits = textAlpha << 24;

        Component name = RaidTransitionClient.title().copy().withStyle(style -> style.withFont(TITLE_FONT));
        drawCenteredText(graphics, font, name, centerX, titleY, 5.0F * uiScale, maxWidth,
                alphaBits | 0xFFFFFF);

        Component subtitle = RaidTransitionClient.subtitle();
        boolean hasSubtitle = !subtitle.getString().isBlank();
        if (hasSubtitle) {
            drawCenteredText(graphics, font, subtitle, centerX, titleY + 54.0F * uiScale, 1.8F * uiScale,
                    maxWidth, alphaBits | SUBTITLE_COLOR);
        }

        RaidModifier modifier = RaidTransitionClient.modifier();
        if (modifier != null && modifier.isActive()) {
            float blockY = titleY + (hasSubtitle ? 76.0F : 54.0F) * uiScale;
            int dividerAlpha = Math.max(4, Math.round(alpha * 96.0F));
            int dividerHalf = Math.max(24, Math.round(72.0F * uiScale));
            int dividerX = Math.round(centerX);
            int dividerY = Math.round(blockY);
            graphics.fill(dividerX - dividerHalf, dividerY, dividerX + dividerHalf, dividerY + 1,
                    (dividerAlpha << 24) | SUBTITLE_COLOR);

            Component modHeading = Component.translatable("raid.examplemod.modifier.heading",
                    Component.translatable(modifier.titleKey()));
            drawCenteredText(graphics, font, modHeading, centerX, blockY + 9.0F * uiScale,
                    1.35F * uiScale, maxWidth, alphaBits | MODIFIER_TITLE_COLOR);

            Component modSummary = Component.translatable(modifier.summaryKey());
            drawCenteredText(graphics, font, modSummary, centerX, blockY + 25.0F * uiScale,
                    1.05F * uiScale, maxWidth, alphaBits | MODIFIER_SUMMARY_COLOR);
        }
    }

    private static void drawCenteredText(GuiGraphics graphics, Font font, Component text, float x, float y,
                                         float scale, float maxWidth, int color) {
        int textWidth = font.width(text);
        float fittedScale = Math.min(scale, maxWidth / Math.max(1, textWidth));

        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x - textWidth * fittedScale * 0.5F, y, 0.0F);
            graphics.pose().scale(fittedScale, fittedScale, 1.0F);
            graphics.drawString(font, text, 0, 0, color, true);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
