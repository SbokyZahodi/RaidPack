package com.example.examplemod.ai.mutant;

public final class MutantSlopeRules {
    public static final double STEP_BONUS = 0.5D;
    public static final float FOOT_WIDTH = 0.6F;

    private MutantSlopeRules() { }

    public static boolean standable(double[] tops) {
        if (tops.length == 0) return false;
        int supported = 0;
        int tall = 0;
        double lowest = 1;
        double highest = 0;
        for (double top : tops) {
            lowest = Math.min(lowest, top);
            highest = Math.max(highest, top);
            if (top >= 0.05D) supported++;
            if (top > 0.9D) tall++;
        }
        if (highest < 0.05D || supported < 4) return false;
        return !(tall >= tops.length - 1 && lowest > 0.75D) && lowest < 0.95D;
    }

    public static boolean jump(double dy, double horizontalSqr, float stepHeight, float width,
                               boolean embedded, boolean framedPartial) {
        boolean risesPastStep = dy > stepHeight && horizontalSqr < Math.max(1.0D, width);
        if (risesPastStep) return true;
        return embedded && !framedPartial;
    }
}
