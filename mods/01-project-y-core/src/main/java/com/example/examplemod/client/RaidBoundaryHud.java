package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Persistent warning driven by the server's raid boundary check. */
final class RaidBoundaryHud {
    private static final int TOP = 18;
    static final int BOTTOM = TOP + 60;

    private RaidBoundaryHud() {
    }

    static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                     RaidHudClient.Snapshot raid, int screenWidth) {
        if (!raid.active() || !raid.outsideBoundary()) {
            return;
        }
        int width = Math.min(380, screenWidth - 2 * FieldHudLayout.MARGIN);
        int left = (screenWidth - width) / 2;
        ui.setColor(0xD9101518);
        ui.fillRoundRect(left, TOP, left + width, BOTTOM, 5);
        ui.setColor(0xFF8B6329);
        ui.setStrokeWidth(1);
        ui.strokeRoundRect(left + 0.5F, TOP + 0.5F, left + width - 0.5F, BOTTOM - 0.5F, 5);

        centeredText(graphics, font, "ВЫ ЗА ГРАНИЦЕЙ РЕЙДА", screenWidth / 2.0F,
                TOP + 13, GlassTheme.ACCENT, 1.1F, width - 28);
        centeredText(graphics, font, "Вернитесь в зону рейда — вы получаете урон от облучения",
                screenWidth / 2.0F, TOP + 35, GlassTheme.TEXT, 0.9F, width - 28);
    }

    private static void centeredText(GuiGraphics graphics, Font font, String text,
                                     float center, float y, int color, float scale, int maxWidth) {
        scale = Math.min(scale, maxWidth / (float) Math.max(1, font.width(text)));
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(center - font.width(text) * scale / 2, y, 0);
            graphics.pose().scale(scale, scale, 1);
            graphics.drawString(font, text, 0, 0, color, false);
        } finally {
            graphics.pose().popPose();
        }
    }
}
