package com.raidpack.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Server-authoritative extraction countdown in the shared field HUD coordinates. */
final class ExtractionHud {
    private static String tr(String key, Object... args) { return I18n.get(key, args); }
    private static final int WIDTH = 246;
    private static final int HEIGHT = 52;
    // Matches AgropromRaid.EXTRACTION_CHANNEL_TICKS; no local extraction completion.
    private static final int CHANNEL_SECONDS = 8;

    private static final UiAnim.FrameClock CLOCK = new UiAnim.FrameClock();
    private static ClientLevel lastLevel;
    private static float visibility;
    private static float visualProgress;
    private static float subSecondElapsed;
    private static int lastServerSeconds = -1;
    private static String lastExitId = "";
    private static int lastDisplayedSeconds;

    private ExtractionHud() {
    }

    static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                     RaidHudClient.Snapshot raid, int screenWidth) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != lastLevel) {
            reset();
            lastLevel = mc.level;
        }
        float rawDt = CLOCK.step();
        float dt = mc.isPaused() ? 0.0F : rawDt;

        boolean active = raid.active() && !raid.channelExit().isBlank();
        if (active) {
            int serverSec = Math.max(0, raid.channelRemainingSeconds());
            String exitId = raid.channelExit();
            boolean newlyStarted = !exitId.equals(lastExitId) || lastServerSeconds < 0 || serverSec > lastServerSeconds;
            if (newlyStarted || serverSec != lastServerSeconds) {
                lastExitId = exitId;
                lastServerSeconds = serverSec;
                lastDisplayedSeconds = serverSec;
                subSecondElapsed = 0.0F;
                if (newlyStarted) {
                    visualProgress = UiAnim.clamp01(1.0F - serverSec / (float) CHANNEL_SECONDS);
                }
            } else {
                // Smoothly bridge the 1-second server tick interval without ever predicting completion ahead of the server.
                subSecondElapsed = Math.min(0.95F, subSecondElapsed + dt);
            }
            float targetProgress = UiAnim.clamp01(
                    1.0F - Math.max(0.0F, serverSec - subSecondElapsed) / (float) CHANNEL_SECONDS);
            visualProgress = UiAnim.approach(visualProgress, targetProgress, dt, 16.0F, 0.001F);
            visibility = UiAnim.approach(visibility, 1.0F, dt, 16.0F);
        } else {
            lastServerSeconds = -1;
            subSecondElapsed = 0.0F;
            visibility = UiAnim.approach(visibility, 0.0F, dt, 16.0F);
            if (visibility <= 0.02F) {
                visibility = 0.0F;
                lastExitId = "";
                return;
            }
        }

        float ease = UiAnim.easeOutCubic(visibility);
        float alpha = ease;
        if (alpha < 0.04F) {
            return;
        }
        float slideY = -(1.0F - ease) * 8.0F;
        int top = Math.round(18 + slideY);
        int width = Math.min(WIDTH, screenWidth - 2 * FieldHudLayout.MARGIN);
        int left = (screenWidth - width) / 2;
        int right = left + width;
        FieldInventoryTheme.panel(graphics, ui, left, top, right, top + HEIGHT, alpha);

        float centerX = left + 29;
        float centerY = top + HEIGHT / 2.0F;
        countdownRing(ui, centerX, centerY, 17.5F, visualProgress, alpha);
        ExtractionFlareGlyph.draw(ui, centerX - 13, centerY - 13, 26, UiAnim.scaleAlpha(GlassTheme.ACCENT, alpha));

        String countdown = tr("g1.extraction.countdown", Math.max(0, lastDisplayedSeconds));
        float countdownScale = 1.35F;
        float countdownLeft = right - 12 - font.width(countdown) * countdownScale;
        text(graphics, font, countdown, countdownLeft, top + 19, UiAnim.scaleAlpha(GlassTheme.ACCENT, alpha), countdownScale);

        int textLeft = left + 59;
        int availableWidth = Math.max(0, (int) (countdownLeft - textLeft - 10));
        String title = NotificationPresentation.fit(font, tr("g1.extraction.title"), (int) (availableWidth / 0.9F));
        text(graphics, font, title, textLeft, top + 13, UiAnim.scaleAlpha(GlassTheme.TEXT, alpha), 0.9F);
        String exit = NotificationPresentation.fit(font, exitLabel(lastExitId),
                (int) (availableWidth / 0.85F));
        text(graphics, font, exit, textLeft, top + 30, UiAnim.scaleAlpha(GlassTheme.MUTED, alpha), 0.85F);
    }

    private static void reset() {
        CLOCK.reset();
        visibility = 0.0F;
        visualProgress = 0.0F;
        subSecondElapsed = 0.0F;
        lastServerSeconds = -1;
        lastExitId = "";
        lastDisplayedSeconds = 0;
    }

    /** A subdued track and a clockwise amber arc display the actual channel progress. */
    private static void countdownRing(ExtendedGuiGraphics ui, float x, float y, float radius, float progress, float alpha) {
        ui.setColor(UiAnim.scaleAlpha(GlassTheme.HUD_BAR_BACKGROUND, alpha));
        ui.setStrokeWidth(1.4F);
        ui.strokeCircle(x, y, radius);
        ui.setStrokeWidth(1.0F);
        int segments = (int) Math.ceil(progress * 64);
        int arcColor = UiAnim.scaleAlpha(GlassTheme.ACCENT, alpha);
        for (int i = 0; i < segments; i++) {
            double a = -Math.PI / 2 + Math.PI * 2 * progress * i / segments;
            double b = -Math.PI / 2 + Math.PI * 2 * progress * (i + 1) / segments;
            FieldHudArt.line(ui, x + (float) Math.cos(a) * radius, y + (float) Math.sin(a) * radius,
                    x + (float) Math.cos(b) * radius, y + (float) Math.sin(b) * radius,
                    1.4F, arcColor);
        }
    }

    private static String exitLabel(String id) {
        return switch (id) {
            case "north" -> tr("g1.extraction.north");
            case "west" -> tr("g1.extraction.west");
            case "northwest" -> tr("g1.extraction.northwest");
            case "east" -> tr("g1.extraction.east");
            case "northeast" -> tr("g1.extraction.northeast");
            case "central" -> tr("g1.extraction.central");
            case "south" -> tr("g1.extraction.south");
            default -> tr("g1.extraction.point");
        };
    }

    private static void text(GuiGraphics graphics, Font font, String text,
                             float x, float y, int color, float scale) {
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0);
            graphics.pose().scale(scale, scale, 1);
            graphics.drawString(font, text, 0, 0, color, false);
        } finally {
            graphics.pose().popPose();
        }
    }
}
