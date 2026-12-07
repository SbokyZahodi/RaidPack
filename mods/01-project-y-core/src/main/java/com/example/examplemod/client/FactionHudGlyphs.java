package com.example.examplemod.client;

import com.example.examplemod.simulation.api.Faction;
import icyllis.modernui.mc.ExtendedGuiGraphics;

/** Compact faction emblems; a dark outline keeps them readable without a HUD card. */
final class FactionHudGlyphs {
    private static final int OUTLINE = 0xE6101415;
    private static final float[] BANDIT_SHIELD = {1.8F, 2.3F, 4.8F, 0.8F, 11.2F, 0.8F, 14.2F, 2.3F,
            13.2F, 4.5F, 14, 6.2F, 13.4F, 10, 11.4F, 13, 8, 15.2F,
            4.6F, 13, 2.6F, 10, 2, 6.2F, 2.8F, 4.5F, 1.8F, 2.3F};

    private FactionHudGlyphs() {}

    static void draw(ExtendedGuiGraphics ui, Faction faction, float x, float y) {
        draw(ui, faction, x, y, switch (faction) {
            case STALKER -> 0xFF79C9BB;
            case MERCENARY -> 0xFF9CC7E8;
            case ZOMBIFIED -> 0xFF9BC27A;
            default -> FieldHudArt.AMBER;
        });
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
            } else if (faction == Faction.MERCENARY) {
                mercenary(ui, color);
            } else if (faction == Faction.ZOMBIFIED) {
                shambler(ui, color);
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

    /** Shadow of Chernobyl bandit mark: a broken skull with a short jaw in a shield. */
    private static void skull(ExtendedGuiGraphics ui, int color) {
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 2; i < BANDIT_SHIELD.length; i += 2) {
                FieldHudArt.line(ui, BANDIT_SHIELD[i - 2], BANDIT_SHIELD[i - 1],
                        BANDIT_SHIELD[i], BANDIT_SHIELD[i + 1],
                        pass == 0 ? 2.2F : 0.9F, pass == 0 ? OUTLINE : color);
            }
        }

        ui.setColor(OUTLINE);
        ui.fillCircle(8, 7, 4.8F);
        ui.fillRoundRect(3.6F, 7, 12.4F, 11.2F, 1.6F);
        ui.fillRoundRect(5.5F, 10, 10.5F, 13, 0.8F);
        ui.setColor(color);
        ui.fillCircle(8, 7, 4.1F);
        ui.fillRoundRect(4.2F, 7, 11.8F, 10.6F, 1.3F);
        ui.fillRoundRect(6.1F, 10, 9.9F, 12.4F, 0.5F);

        // Uneven breaks in the crown are the recognizable feature of the original.
        FieldHudArt.line(ui, 7.1F, 2.7F, 6.3F, 5, 1.3F, OUTLINE);
        FieldHudArt.line(ui, 6.3F, 5, 7.7F, 5.8F, 1.1F, OUTLINE);
        FieldHudArt.line(ui, 7.7F, 5.8F, 8.4F, 5.2F, 0.8F, OUTLINE);
        FieldHudArt.line(ui, 10.1F, 3.1F, 9.5F, 4.6F, 1, OUTLINE);
        FieldHudArt.line(ui, 5.2F, 7.8F, 6.6F, 7.5F, 1.9F, OUTLINE);
        FieldHudArt.line(ui, 9.4F, 7.5F, 10.8F, 7.8F, 1.9F, OUTLINE);
        ui.setColor(OUTLINE);
        ui.fillRoundRect(7.3F, 9.1F, 8.7F, 10.5F, 0.6F);
        FieldHudArt.line(ui, 8, 11.3F, 8, 12.4F, 0.7F, OUTLINE);
    }

    /** Contractor mark: a diamond reticle, distinct from every field faction. */
    private static void mercenary(ExtendedGuiGraphics ui, int color) {
        FieldHudArt.line(ui, 8, 1.4F, 14.6F, 8, 2.2F, OUTLINE);
        FieldHudArt.line(ui, 14.6F, 8, 8, 14.6F, 2.2F, OUTLINE);
        FieldHudArt.line(ui, 8, 14.6F, 1.4F, 8, 2.2F, OUTLINE);
        FieldHudArt.line(ui, 1.4F, 8, 8, 1.4F, 2.2F, OUTLINE);
        FieldHudArt.line(ui, 8, 2.4F, 13.6F, 8, 1.2F, color);
        FieldHudArt.line(ui, 13.6F, 8, 8, 13.6F, 1.2F, color);
        FieldHudArt.line(ui, 8, 13.6F, 2.4F, 8, 1.2F, color);
        FieldHudArt.line(ui, 2.4F, 8, 8, 2.4F, 1.2F, color);
        ui.setColor(color);
        ui.fillCircle(8, 8, 1.8F);
        FieldHudArt.line(ui, 8, 0.6F, 8, 2.6F, 1.4F, color);
        FieldHudArt.line(ui, 8, 13.4F, 8, 15.4F, 1.4F, color);
        FieldHudArt.line(ui, 0.6F, 8, 2.6F, 8, 1.4F, color);
        FieldHudArt.line(ui, 13.4F, 8, 15.4F, 8, 1.4F, color);
    }

    /** A leaning walker with outstretched arms: the infected are read at a glance. */
    private static void shambler(ExtendedGuiGraphics ui, int color) {
        ui.setColor(OUTLINE);
        ui.fillCircle(8, 3.6F, 3.1F);
        ui.setColor(color);
        ui.fillCircle(8, 3.6F, 2.3F);
        FieldHudArt.line(ui, 8, 6, 6.2F, 10.6F, 2.6F, OUTLINE);
        FieldHudArt.line(ui, 6.2F, 10.6F, 3.2F, 14.6F, 2.4F, OUTLINE);
        FieldHudArt.line(ui, 6.2F, 10.6F, 9.8F, 14.6F, 2.4F, OUTLINE);
        FieldHudArt.line(ui, 6.8F, 8.2F, 2.2F, 9.8F, 2.2F, OUTLINE);
        FieldHudArt.line(ui, 7.4F, 8.8F, 12.4F, 10.6F, 2.2F, OUTLINE);
        ui.setColor(color);
        ui.fillCircle(8, 3.6F, 1.5F);
        FieldHudArt.line(ui, 8, 6, 6.2F, 10.6F, 1.5F, color);
        FieldHudArt.line(ui, 6.2F, 10.6F, 3.2F, 14.6F, 1.3F, color);
        FieldHudArt.line(ui, 6.2F, 10.6F, 9.8F, 14.6F, 1.3F, color);
        FieldHudArt.line(ui, 6.8F, 8.2F, 2.2F, 9.8F, 1.1F, color);
        FieldHudArt.line(ui, 7.4F, 8.8F, 12.4F, 10.6F, 1.1F, color);
    }
}
