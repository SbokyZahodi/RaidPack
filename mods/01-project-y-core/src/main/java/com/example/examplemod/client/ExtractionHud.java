package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Server-authoritative extraction countdown in the shared field HUD coordinates. */
final class ExtractionHud {
    private static final int WIDTH = 280;
    private static final int HEIGHT = 66;
    // Matches AgropromRaid.EXTRACTION_CHANNEL_TICKS; no local extraction completion.
    private static final int CHANNEL_SECONDS = 8;

    private ExtractionHud() {
    }

    static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                     RaidHudClient.Snapshot raid, int screenWidth) {
        if (!raid.active() || raid.channelExit().isBlank()) {
            return;
        }
        int top = raid.outsideBoundary() ? RaidBoundaryHud.BOTTOM + 8 : 18;
        int width = Math.min(WIDTH, screenWidth - 2 * FieldHudLayout.MARGIN);
        int left = (screenWidth - width) / 2;
        int right = left + width;
        ui.setColor(0xD9101518);
        ui.fillRoundRect(left, top, right, top + HEIGHT, 5);
        ui.setColor(0x99626A6C);
        ui.setStrokeWidth(1);
        ui.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, top + HEIGHT - 0.5F, 5);

        PdaGlyphs.draw(ui, PdaGlyphs.Icon.ARROW, left + 14, top + 14, 18, GlassTheme.ACCENT);
        text(graphics, font, "ВЫХОД ИЗ РЕЙДА", left + 42, top + 13, GlassTheme.TEXT, 0.9F);

        String countdown = Math.max(0, raid.channelRemainingSeconds()) + " с";
        float countdownScale = 1.7F;
        float countdownLeft = right - 14 - font.width(countdown) * countdownScale;
        text(graphics, font, countdown, countdownLeft, top + 15, GlassTheme.ACCENT, countdownScale);

        String exit = NotificationPresentation.fit(font, exitLabel(raid.channelExit()),
                (int) ((countdownLeft - left - 54) / 0.85F));
        text(graphics, font, exit, left + 42, top + 32, GlassTheme.MUTED, 0.85F);

        int barLeft = left + 14;
        int barRight = right - 14;
        int barTop = top + HEIGHT - 15;
        ui.setColor(GlassTheme.HUD_BAR_BACKGROUND);
        ui.fillRoundRect(barLeft, barTop, barRight, barTop + 3, 1.5F);
        float progress = Math.max(0, Math.min(1, 1 - raid.channelRemainingSeconds() / (float) CHANNEL_SECONDS));
        if (progress > 0) {
            ui.setColor(GlassTheme.ACCENT);
            ui.fillRoundRect(barLeft, barTop, barLeft + (barRight - barLeft) * progress,
                    barTop + 3, 1.5F);
        }
    }

    private static String exitLabel(String id) {
        return switch (id) {
            case "north" -> "Северный выход";
            case "west" -> "Западный выход";
            case "northwest" -> "Северо-западный выход";
            case "east" -> "Восточный выход";
            case "northeast" -> "Северо-восточный выход";
            case "central" -> "Центральный выход";
            case "south" -> "Южный выход";
            default -> "Точка выхода";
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
