package com.raidpack.client;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffects;

/** Authored 12-unit line symbols, shared with the physical watch display. */
public final class StatusEffectGlyphs {
    private static final int HARMFUL = 0xFFE1806E;
    private static final float[][] LIGHTNING = {{7, 0, 2, 7, 6, 7, 4, 12, 10, 4, 6, 4, 7, 0}};
    private static final float[][] CROSS = {{4, 0, 8, 0, 8, 4, 12, 4, 12, 8, 8, 8,
            8, 12, 4, 12, 4, 8, 0, 8, 0, 4, 4, 4, 4, 0}};
    private static final float[][] FIST = {{2, 12, 2, 8, 0, 5, 1, 3, 3, 5, 3, 1,
            5, 0, 6, 1, 8, 0, 9, 1, 11, 1, 12, 3, 12, 7, 10, 9, 10, 12, 2, 12},
            {6, 1, 6, 4}, {9, 1, 9, 4}, {3, 5, 6, 6}};
    private static final float[][] SHIELD = {{1, 1, 6, 0, 11, 1, 11, 6, 9, 10, 6, 12,
            3, 10, 1, 6, 1, 1}};
    private static final float[][] PROPHYLAXIS = {
            {1, 1, 6, 0, 11, 1, 11, 6, 9, 10, 6, 12, 3, 10, 1, 6, 1, 1},
            {6, 3, 6, 8},
            {3.5F, 5.5F, 8.5F, 5.5F}
    };
    private static final float[][] HEART = {{6, 3, 3, 1, 1, 2, 0, 5, 2, 8, 6, 12,
            10, 8, 12, 5, 11, 2, 9, 1, 6, 3}};
    private static final float[][] DROP = {{6, 0, 2, 6, 1, 9, 2, 11, 6, 12, 10, 11,
            11, 9, 10, 6, 6, 0}};
    private static final float[][] FLAME = {{6, 0, 6, 5, 9, 3, 11, 7, 11, 9, 9, 12,
            3, 12, 1, 9, 1, 6, 3, 8, 4, 4, 6, 0}};
    private static final float[][] HOURGLASS = {{1, 0, 11, 0, 11, 2, 7, 6, 11, 10,
            11, 12, 1, 12, 1, 10, 5, 6, 1, 2, 1, 0}, {4, 3, 8, 3}, {4, 10, 8, 10}};
    private static final float[][] PICK = {{1, 3, 4, 1, 8, 1, 11, 4}, {8, 2, 2, 11}};
    private static final float[][] ARROW = {{2, 5, 6, 1, 10, 5}, {6, 1, 6, 11}, {2, 12, 10, 12}};
    private static final float[][] EYE = {{0, 6, 3, 3, 9, 3, 12, 6, 9, 9, 3, 9, 0, 6},
            {5, 5, 7, 5, 7, 7, 5, 7, 5, 5}};
    private static final float[][] SPIRAL = {{6, 6, 7, 5, 9, 6, 9, 9, 6, 11, 2, 9,
            1, 5, 4, 1, 9, 1, 12, 5}};
    private static final float[][] WATER = {{0, 9, 3, 7, 6, 9, 9, 7, 12, 9},
            {1, 12, 4, 10, 7, 12, 10, 10}, {5, 0, 3, 3, 5, 5, 7, 3, 5, 0}};
    private static final float[][] SKULL = {{2, 9, 0, 6, 1, 2, 4, 0, 8, 0, 11, 2,
            12, 6, 10, 9, 9, 9, 9, 12, 3, 12, 3, 9, 2, 9}, {3, 5, 4, 5}, {8, 5, 9, 5},
            {6, 7, 5, 9, 7, 9, 6, 7}, {5, 10, 5, 12}, {7, 10, 7, 12}};
    private static final float[][] FOOD = {{2, 0, 2, 12}, {0, 0, 0, 4, 4, 4, 4, 0},
            {10, 0, 8, 3, 8, 6, 10, 6, 10, 12}, {10, 0, 10, 6}};
    private static final float[][] FEATHER = {{0, 12, 10, 2}, {2, 10, 2, 5, 6, 1, 10, 0,
            12, 2, 11, 6, 7, 10, 2, 10}, {5, 7, 5, 4}, {7, 5, 10, 5}};
    private static final float[][] GHOST = {{1, 12, 1, 5, 2, 2, 5, 0, 7, 0, 10, 2,
            11, 5, 11, 12, 8, 10, 6, 12, 4, 10, 1, 12}, {4, 5, 4, 6}, {8, 5, 8, 6}};
    private static final float[][] SUN = {{4, 4, 8, 4, 8, 8, 4, 8, 4, 4},
            {6, 0, 6, 2}, {6, 10, 6, 12}, {0, 6, 2, 6}, {10, 6, 12, 6},
            {1, 1, 3, 3}, {9, 9, 11, 11}, {1, 11, 3, 9}, {9, 3, 11, 1}};
    private static final float[][] CLOVER = {{6, 6, 3, 5, 1, 2, 3, 0, 6, 1, 6, 6,
            7, 3, 10, 1, 12, 3, 11, 6, 6, 6, 9, 7, 11, 10, 9, 12, 6, 11, 6, 6,
            5, 9, 2, 11, 0, 9, 1, 6, 6, 6}, {6, 6, 2, 12}};
    private static final float[][] FLAG = {{1, 12, 1, 0, 6, 0, 8, 2, 12, 2,
            12, 8, 7, 8, 5, 6, 1, 6}};
    private static final float[][] MEDAL = {{2, 0, 4, 4}, {10, 0, 8, 4},
            {6, 3, 7, 6, 11, 6, 8, 8, 9, 12, 6, 10, 3, 12, 4, 8, 1, 6, 5, 6, 6, 3}};
    private static final float[][] CONDUIT = {{6, 1, 11, 6, 6, 11, 1, 6, 6, 1},
            {4, 6, 6, 4, 8, 6, 6, 8, 4, 6}, {0, 1, 0, 3}, {12, 9, 12, 11}};
    private static final float[][] DOLPHIN = {{0, 7, 3, 4, 5, 4, 6, 1, 8, 4,
            11, 5, 12, 7, 9, 7, 6, 6, 5, 9, 3, 7, 0, 7}, {0, 12, 3, 10, 6, 12, 9, 10, 12, 12}};
    private static final float[][] LEVITATION = {{2, 5, 6, 1, 10, 5}, {6, 1, 6, 9},
            {0, 12, 3, 10, 6, 12, 9, 10, 12, 12}};
    private static final float[][] RADIATION = {{4, 5, 1, 5, 2, 2, 4, 1, 5, 4},
            {7, 4, 8, 1, 10, 2, 11, 5, 8, 5}, {5, 8, 3, 11, 6, 12, 9, 11, 7, 8}};

    private StatusEffectGlyphs() {
    }

    /** Icon colour the glyph would draw with, or 0 when there is no authored symbol. */
    public static int color(MobEffect effect) {
        float[][] paths = paths(effect);
        if (paths == null) {
            return 0;
        }
        int color = effect.getCategory() == MobEffectCategory.HARMFUL ? HARMFUL : FieldHudArt.TEXT;
        if (effect == MobEffects.MOVEMENT_SLOWDOWN || effect == MobEffects.DIG_SLOWDOWN
                || effect == MobEffects.HUNGER || effect.getCategory() == MobEffectCategory.NEUTRAL
                || paths == RADIATION) {
            color = FieldHudArt.AMBER;
        }
        return color;
    }

    @FunctionalInterface
    public interface Stroke {
        void line(float x1, float y1, float x2, float y2);
    }

    /** Reuse the authored 12-unit symbols on a physical display, without a GUI render pass. */
    public static boolean draw(MobEffect effect, Stroke stroke) {
        float[][] paths = paths(effect);
        if (paths == null) return false;
        for (float[] path : paths) {
            for (int point = 2; point < path.length; point += 2) {
                stroke.line(path[point - 2], path[point - 1], path[point], path[point + 1]);
            }
        }
        if (effect == MobEffects.WEAKNESS || effect == MobEffects.DIG_SLOWDOWN
                || effect == MobEffects.BLINDNESS || effect == MobEffects.DARKNESS || effect == MobEffects.UNLUCK) {
            stroke.line(0, 12, 12, 0);
        }
        if (paths == RADIATION) {
            for (int i = 0; i < 8; i++) {
                double angle = i * Math.PI / 4;
                double next = (i + 1) * Math.PI / 4;
                stroke.line(6 + 1.2F * (float) Math.cos(angle), 6 + 1.2F * (float) Math.sin(angle),
                        6 + 1.2F * (float) Math.cos(next), 6 + 1.2F * (float) Math.sin(next));
            }
        }
        return true;
    }

    private static float[][] paths(MobEffect effect) {
        if (effect == MobEffects.MOVEMENT_SPEED) return LIGHTNING;
        if (effect == MobEffects.MOVEMENT_SLOWDOWN) return HOURGLASS;
        if (effect == MobEffects.REGENERATION || effect == MobEffects.HEAL) return CROSS;
        if (effect == MobEffects.DAMAGE_BOOST || effect == MobEffects.WEAKNESS) return FIST;
        if (effect == MobEffects.DAMAGE_RESISTANCE) return SHIELD;
        if (effect == MobEffects.ABSORPTION || effect == MobEffects.HEALTH_BOOST || effect == MobEffects.HARM) return HEART;
        if (effect == MobEffects.POISON) return DROP;
        if (effect == MobEffects.WITHER) return SKULL;
        if (effect == MobEffects.FIRE_RESISTANCE) return FLAME;
        if (effect == MobEffects.DIG_SPEED || effect == MobEffects.DIG_SLOWDOWN) return PICK;
        if (effect == MobEffects.JUMP) return ARROW;
        if (effect == MobEffects.NIGHT_VISION || effect == MobEffects.BLINDNESS || effect == MobEffects.DARKNESS) return EYE;
        if (effect == MobEffects.CONFUSION) return SPIRAL;
        if (effect == MobEffects.WATER_BREATHING) return WATER;
        if (effect == MobEffects.HUNGER || effect == MobEffects.SATURATION) return FOOD;
        if (effect == MobEffects.SLOW_FALLING) return FEATHER;
        if (effect == MobEffects.INVISIBILITY) return GHOST;
        if (effect == MobEffects.GLOWING) return SUN;
        if (effect == MobEffects.LUCK || effect == MobEffects.UNLUCK) return CLOVER;
        if (effect == MobEffects.BAD_OMEN) return FLAG;
        if (effect == MobEffects.HERO_OF_THE_VILLAGE) return MEDAL;
        if (effect == MobEffects.CONDUIT_POWER) return CONDUIT;
        if (effect == MobEffects.DOLPHINS_GRACE) return DOLPHIN;
        if (effect == MobEffects.LEVITATION) return LEVITATION;
        // Optional mod effects can use the same four symbols as the concept;
        // this only changes their appearance, never creates an effect.
        String id = effect.getDescriptionId();
        if (id.equals("effect.raidpack.healing")) return CROSS;
        if (id.equals("effect.raidpack.prophylaxis")) return PROPHYLAXIS;
        if (id.endsWith(".bleeding") || id.endsWith(".bleed")) return DROP;
        if (id.endsWith(".radiation")) return RADIATION;
        if (id.endsWith(".painkiller") || id.endsWith(".pain_relief")) return CROSS;
        if (id.endsWith(".stamina") || id.endsWith(".endurance")) return LIGHTNING;
        return null;
    }

}
