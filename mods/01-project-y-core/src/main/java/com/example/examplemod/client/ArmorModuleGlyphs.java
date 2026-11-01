package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;

/** Fine 12-unit line symbols for the four armour modules; no raster assets or backing panels. */
public final class ArmorModuleGlyphs {
    private static final float[][] LIGHTWEIGHT = {{0, 12, 10, 2}, {2, 10, 2, 5, 6, 1, 10, 0,
            12, 2, 11, 6, 7, 10, 2, 10}, {5, 7, 5, 4}, {7, 5, 10, 5}};
    private static final float[][] PLATES = {{1, 1, 6, 0, 11, 1, 11, 6, 9, 10, 6, 12,
            3, 10, 1, 6, 1, 1}};
    private static final float[][] LIFE_SUPPORT = {{4, 0, 8, 0, 8, 4, 12, 4, 12, 8, 8, 8,
            8, 12, 4, 12, 4, 8, 0, 8, 0, 4, 4, 4, 4, 0}};
    private static final float[][] ION = {{4, 5, 1, 5, 2, 2, 4, 1, 5, 4},
            {7, 4, 8, 1, 10, 2, 11, 5, 8, 5}, {5, 8, 3, 11, 6, 12, 9, 11, 7, 8}};

    private ArmorModuleGlyphs() {
    }

    /**
     * Draws the glyph of a module; (x, y) is the top-left corner of a 12*scale box.
     *
     * @return false when the id is empty or unknown, so nothing was drawn
     */
    public static boolean draw(ExtendedGuiGraphics modern, String moduleId,
                               float x, float y, float scale, int color, int shadowColor) {
        float[][] paths = paths(moduleId);
        if (paths == null) {
            return false;
        }
        float thickness = 0.8F * scale;
        if ((shadowColor >>> 24) != 0) {
            stroke(modern, paths, x + 0.5F * scale, y + 0.5F * scale, scale, thickness, shadowColor);
        }
        stroke(modern, paths, x, y, scale, thickness, color);
        if (paths == ION) {
            modern.setColor(color);
            modern.fillCircle(x + 6 * scale, y + 6 * scale, 1.2F * scale);
        }
        return true;
    }

    private static float[][] paths(String moduleId) {
        if (moduleId == null) {
            return null;
        }
        return switch (moduleId) {
            case "lightweight", "mobility" -> LIGHTWEIGHT;
            case "plates" -> PLATES;
            case "life_support", "regeneration" -> LIFE_SUPPORT;
            case "ion" -> ION;
            default -> null;
        };
    }

    private static void stroke(ExtendedGuiGraphics modern, float[][] paths, float x, float y,
                               float scale, float thickness, int color) {
        for (float[] path : paths) {
            for (int point = 2; point < path.length; point += 2) {
                FieldHudArt.line(modern, x + path[point - 2] * scale, y + path[point - 1] * scale,
                        x + path[point] * scale, y + path[point + 1] * scale, thickness, color);
            }
        }
    }
}
