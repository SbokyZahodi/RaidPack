package com.raidpack.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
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

    private ExtractionHud() {
    }

    static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                     RaidHudClient.Snapshot raid, int screenWidth) {
        if (!raid.active() || raid.channelExit().isBlank()) {
            return;
        }
        int top = 18;
        int width = Math.min(WIDTH, screenWidth - 2 * FieldHudLayout.MARGIN);
        int left = (screenWidth - width) / 2;
        int right = left + width;
        FieldInventoryTheme.panel(graphics, ui, left, top, right, top + HEIGHT);

        float centerX = left + 29;
        float centerY = top + HEIGHT / 2.0F;
        float progress = Math.max(0, Math.min(1, 1 - raid.channelRemainingSeconds() / (float) CHANNEL_SECONDS));
        countdownRing(ui, centerX, centerY, 17.5F, progress);
        ExtractionFlareGlyph.draw(ui, centerX - 13, centerY - 13, 26, GlassTheme.ACCENT);

        String countdown = tr("g1.extraction.countdown", Math.max(0, raid.channelRemainingSeconds()));
        float countdownScale = 1.35F;
        float countdownLeft = right - 12 - font.width(countdown) * countdownScale;
        text(graphics, font, countdown, countdownLeft, top + 19, GlassTheme.ACCENT, countdownScale);

        int textLeft = left + 59;
        int availableWidth = Math.max(0, (int) (countdownLeft - textLeft - 10));
        String title = NotificationPresentation.fit(font, tr("g1.extraction.title"), (int) (availableWidth / 0.9F));
        text(graphics, font, title, textLeft, top + 13, GlassTheme.TEXT, 0.9F);
        String exit = NotificationPresentation.fit(font, exitLabel(raid.channelExit()),
                (int) (availableWidth / 0.85F));
        text(graphics, font, exit, textLeft, top + 30, GlassTheme.MUTED, 0.85F);
    }

    /** A subdued track and a clockwise amber arc display the actual channel progress. */
    private static void countdownRing(ExtendedGuiGraphics ui, float x, float y, float radius, float progress) {
        ui.setColor(GlassTheme.HUD_BAR_BACKGROUND);
        ui.setStrokeWidth(1.4F);
        ui.strokeCircle(x, y, radius);
        ui.setStrokeWidth(1.0F);
        int segments = (int) Math.ceil(progress * 64);
        for (int i = 0; i < segments; i++) {
            double a = -Math.PI / 2 + Math.PI * 2 * progress * i / segments;
            double b = -Math.PI / 2 + Math.PI * 2 * progress * (i + 1) / segments;
            FieldHudArt.line(ui, x + (float) Math.cos(a) * radius, y + (float) Math.sin(a) * radius,
                    x + (float) Math.cos(b) * radius, y + (float) Math.sin(b) * radius,
                    1.4F, GlassTheme.ACCENT);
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
