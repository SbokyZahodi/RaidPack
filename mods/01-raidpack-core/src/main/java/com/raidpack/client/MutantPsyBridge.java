package com.raidpack.client;

import net.minecraft.util.Mth;

/**
 * Lightweight client bridge for mutant psy-vision (pseudodog aim defense triple-vision)
 * and Bayun cat drowsiness vignette, consumed by {@code HudShaderSystem}.
 */
public final class MutantPsyBridge {
    private static float prevPsy, psy;
    private static float prevDrowsy, drowsy;
    private static float prevTime, time;

    private MutantPsyBridge() {}

    public static void publish(float prevPsyVal, float psyVal,
                               float prevDrowsyVal, float drowsyVal,
                               float prevTimeVal, float timeVal) {
        prevPsy = prevPsyVal;
        psy = psyVal;
        prevDrowsy = prevDrowsyVal;
        drowsy = drowsyVal;
        prevTime = prevTimeVal;
        time = timeVal;
    }

    public static void reset() {
        prevPsy = psy = 0.0F;
        prevDrowsy = drowsy = 0.0F;
        prevTime = time = 0.0F;
    }

    public static float psyStrength(float partialTick) {
        return Mth.lerp(partialTick, prevPsy, psy);
    }

    public static float drowsyStrength(float partialTick) {
        return Mth.lerp(partialTick, prevDrowsy, drowsy);
    }

    public static float effectTime(float partialTick) {
        return Mth.lerp(partialTick, prevTime, time);
    }
}
