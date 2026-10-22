package com.example.examplemod.ai.tactics;

/** Combat decisions independent of navigation and TaCZ weapon cooldowns. */
public final class NpcCombatTiming {
    private NpcCombatTiming() { }

    public static int reactionTicks(int jitter) {
        return 2 + Math.floorMod(jitter, 3);
    }

    public static int burstPauseTicks(int weaponCooldown, int jitter) {
        return Math.max(2, Math.min(6, weaponCooldown)) + Math.floorMod(jitter, 3);
    }

    /** Healthy fighters push to medium range; wounded fighters keep more space. */
    public static double preferredRange(double healthRatio, int salt) {
        return (healthRatio < 0.4 ? 16.0 : 9.0) + Math.floorMod(salt, 4);
    }

    public static float forward(double distance, double preferredRange) {
        if (distance > preferredRange + 2) return 0.8F;
        if (distance < 4) return -0.45F;
        return 0.0F;
    }
}
