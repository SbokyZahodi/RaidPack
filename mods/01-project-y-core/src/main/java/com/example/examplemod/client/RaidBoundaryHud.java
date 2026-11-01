package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Persistent warning driven by the server's raid boundary check. */
final class RaidBoundaryHud {
    private static final int TOP = 18;
    static final int BOTTOM = TOP + 52;

    private RaidBoundaryHud() {
    }

    static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                     RaidHudClient.Snapshot raid, int screenWidth) {
        if (!raid.active() || !raid.outsideBoundary()) {
            return;
        }
        int width = Math.min(340, screenWidth - 2 * FieldHudLayout.MARGIN);
        int left = (screenWidth - width) / 2;
        ui.setColor(0xD9101518);
        ui.fillRoundRect(left, TOP, left + width, BOTTOM, 5);
        ui.setColor(0x99626A6C);
        ui.setStrokeWidth(1);
        ui.strokeRoundRect(left + 0.5F, TOP + 0.5F, left + width - 0.5F, BOTTOM - 0.5F, 5);

        text(graphics, font, "ЗА ГРАНИЦЕЙ РЕЙДА", left + 14,
                TOP + 11, GlassTheme.ACCENT, 1.0F, width - 108);
        text(graphics, font, "+2/тик", left + width - 60,
                TOP + 11, GlassTheme.ACCENT, 0.9F, 48);
        text(graphics, font, "Радиация накапливается. Вернитесь в зону рейда.",
                left + 14, TOP + 31, GlassTheme.MUTED, 0.85F, width - 28);
    }

    private static void text(GuiGraphics graphics, Font font, String text,
                                     float left, float y, int color, float scale, int maxWidth) {
        scale = Math.min(scale, maxWidth / (float) Math.max(1, font.width(text)));
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(left, y, 0);
            graphics.pose().scale(scale, scale, 1);
            graphics.drawString(font, text, 0, 0, color, false);
        } finally {
            graphics.pose().popPose();
        }
    }
}
