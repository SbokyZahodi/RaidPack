package com.example.examplemod.client;

import com.example.examplemod.simulation.api.Faction;
import icyllis.modernui.mc.ExtendedGuiGraphics;

/** Compact faction emblems; a dark outline keeps them readable without a HUD card. */
final class FactionHudGlyphs {
    private static final int OUTLINE = 0xE6101415;

    private FactionHudGlyphs() {}

    static void draw(ExtendedGuiGraphics ui, Faction faction, float x, float y) {
        draw(ui, faction, x, y,
                faction == Faction.STALKER ? 0xFF79C9BB : FieldHudArt.AMBER);
    }

    /** Inventory uses one amber palette while the field HUD keeps its faction colors. */
    static void draw(ExtendedGuiGraphics ui, Faction faction, float x, float y, int color) {
        if (faction == Faction.NONE) return;
        ui.pose().pushPose();
        ui.pose().translate(x, y, 0);
        ui.pose().scale(1.25F, 1.25F, 1);
        try {
            if (faction == Faction.BANDIT) {
                skull(ui, color);
            } else {
                emblem(ui, faction, 2.8F, OUTLINE);
                emblem(ui, faction, 1.2F, color);
            }
        } finally {
            ui.setStrokeWidth(1);
            ui.pose().popPose();
        }
    }

    private static void emblem(ExtendedGuiGraphics ui, Faction faction, float stroke, int color) {
        ui.setColor(color);
        ui.setStrokeWidth(stroke);
        if (faction == Faction.STALKER) {
            ui.strokeCircle(8, 8, 7);
            ui.fillCircle(8, 8, stroke > 2 ? 2 : 1.2F);
            // Three annular sectors form the radiation trefoil.
            for (int sector = 0; sector < 3; sector++) {
                double start = Math.toRadians(-120 + sector * 120);
                for (int step = 0; step < 4; step++) {
                    double a = start + Math.toRadians(step * 15);
                    double b = a + Math.toRadians(15);
                    radialLine(ui, a, 5.3F, b, 5.3F, stroke, color);
                    radialLine(ui, a, 2.8F, b, 2.8F, stroke, color);
                }
                radialLine(ui, start, 2.8F, start, 5.3F, stroke, color);
                radialLine(ui, start + Math.PI / 3, 2.8F, start + Math.PI / 3, 5.3F, stroke, color);
            }
        } else if (faction == Faction.MILITARY) {
            for (int point = 0; point < 10; point++) {
                double a = -Math.PI / 2 + point * Math.PI / 5;
                double b = a + Math.PI / 5;
                radialLine(ui, a, point % 2 == 0 ? 7 : 3,
                        b, point % 2 == 0 ? 3 : 7, stroke, color);
            }
        }
    }

    private static void radialLine(ExtendedGuiGraphics ui, double a, float radiusA,
                                   double b, float radiusB, float stroke, int color) {
        FieldHudArt.line(ui, 8 + (float) Math.cos(a) * radiusA, 8 + (float) Math.sin(a) * radiusA,
                8 + (float) Math.cos(b) * radiusB, 8 + (float) Math.sin(b) * radiusB, stroke, color);
    }

    private static void skull(ExtendedGuiGraphics ui, int color) {
        ui.setColor(OUTLINE);
        ui.fillCircle(8, 6.5F, 6.5F);
        ui.fillRoundRect(3.5F, 8, 12.5F, 15.5F, 1.5F);
        ui.setColor(color);
        ui.fillCircle(8, 6.5F, 5.5F);
        ui.fillRoundRect(4.5F, 8, 11.5F, 14.5F, 1);
        ui.setColor(OUTLINE);
        ui.fillCircle(5.7F, 6.5F, 1.7F);
        ui.fillCircle(10.3F, 6.5F, 1.7F);
        ui.fillCircle(8, 9.5F, 0.9F);
        FieldHudArt.line(ui, 6.5F, 12, 6.5F, 14.5F, 1, OUTLINE);
        FieldHudArt.line(ui, 9.5F, 12, 9.5F, 14.5F, 1, OUTLINE);
    }
}
