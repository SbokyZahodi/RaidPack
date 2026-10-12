package com.example.examplemod.ai.ambient;

/** Pure timing/personality rules shared by the authoritative AI and offline checks. */
public final class NpcAmbientRules {
    private NpcAmbientRules() {}

    public static boolean threatened(boolean target, boolean investigation, boolean alert,
                                     boolean blowout, int ticksSinceHurt) {
        return target || investigation || alert || blowout || ticksSinceHurt < 200;
    }

    public static NpcActivity travel(long personality, long tick) {
        // Long, individually offset intervals; no pose flicker on every movement hop.
        return Math.floorMod(Math.floorDiv(tick, 360) + Math.floorMod(personality, 11), 4) == 0
                ? NpcActivity.LOW_READY : NpcActivity.RELAXED;
    }

    public static NpcActivity rest(int choice, boolean companion) {
        return switch (Math.floorMod(choice, 5)) {
            case 0 -> NpcActivity.STRETCH;
            case 1 -> NpcActivity.CHECK_GEAR;
            case 2 -> companion ? NpcActivity.TALK : NpcActivity.LOOK_AROUND;
            case 3 -> NpcActivity.SIT;
            default -> NpcActivity.LOOK_AROUND;
        };
    }
}
