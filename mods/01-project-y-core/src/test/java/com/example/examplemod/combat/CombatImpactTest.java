package com.example.examplemod.combat;

import com.example.examplemod.armor.ArmorStats;

/**
 * Framework-free regression check for combat impact math.
 * Run via {@code combatImpactTest} (wired into {@code check}).
 */
public final class CombatImpactTest {
    private CombatImpactTest() {
    }

    public static void main(String[] args) {
        check(CombatImpact.kindOf(ArmorStats.DamageCategory.BULLET) == CombatImpact.Kind.BULLET,
                "bullet category must map");
        check(CombatImpact.kindOf(ArmorStats.DamageCategory.MUTANT) == CombatImpact.Kind.MUTANT,
                "mutant category must map");
        check(CombatImpact.kindOf(ArmorStats.DamageCategory.ANOMALY) == null,
                "anomaly hits are owned by the anomaly overlay");
        check(CombatImpact.kindOf(ArmorStats.DamageCategory.OTHER) == null,
                "fall/starve must not punch the camera");

        check(CombatImpact.trauma(0.0F, CombatImpact.Kind.BULLET) == 0.0F, "zero damage is silent");
        check(CombatImpact.trauma(6.0F, CombatImpact.Kind.BULLET) > 0.4F
                        && CombatImpact.trauma(6.0F, CombatImpact.Kind.BULLET) < 0.6F,
                "a mid rifle pellet should land around half trauma");
        check(CombatImpact.trauma(40.0F, CombatImpact.Kind.BULLET) == 1.0F, "huge hits clamp");
        check(CombatImpact.trauma(6.0F, CombatImpact.Kind.MUTANT)
                        > CombatImpact.trauma(6.0F, CombatImpact.Kind.BULLET),
                "claws read heavier per point of damage");

        ArmorStats jacket = new ArmorStats(0.0F, 500, 0.05F, 0.05F, 0.0F, 0.0F, 0.0F, 0.0F);
        ArmorStats vest = new ArmorStats(0.05F, 500, 0.40F, 0.30F, 0.0F, 0.0F, 0.0F, 0.0F);
        check(!CombatImpact.armored(null, CombatImpact.Kind.BULLET), "no suit is not armored");
        check(!CombatImpact.armored(jacket, CombatImpact.Kind.BULLET), "a jacket must not read as plate");
        check(CombatImpact.armored(vest, CombatImpact.Kind.BULLET), "a vest must read as plate");

        check(Math.abs(CombatImpact.yawTo(0.0F, 1.0F)) < 0.01F, "south is yaw 0");
        check(Math.abs(CombatImpact.relativeYaw(0.0F, 1.0F, 0.0F)) < 0.01F,
                "attacker in front of a south-facing player is relative 0");
        float right = CombatImpact.relativeYaw(-10.0F, 0.0F, 0.0F);
        check(right > 80.0F && right < 100.0F, "west of a south-facing player is the right side");

        check(Math.abs(CombatImpact.relativeYaw(-10.0F, 0.0F, 90.0F)) < 0.01F,
                "turning toward a right-hand source moves its marker to the front");
        check(Math.abs(CombatImpact.relativeYaw(0.0F, 10.0F, 90.0F) + 90.0F) < 0.01F,
                "a fixed frontal source moves to the left when turning right");
        check(Math.abs(CombatImpact.relativeYaw(0.0F, -10.0F, 179.0F) - 1.0F) < 0.01F,
                "source direction stays continuous at the yaw wrap");

        CombatImpact.Punch front = CombatImpact.punch(0.0F, 10.0F, 0.0F, 1.0F);
        check(Math.abs(front.yaw()) < 0.05F, "a frontal hit must not yaw");
        check(front.pitch() > 0.9F, "a frontal hit ducks the camera");

        CombatImpact.Punch fromRight = CombatImpact.punch(-10.0F, 0.0F, 0.0F, 1.0F);
        check(fromRight.yaw() < -0.9F, "a shot from the right yaws the camera left");

        check(CombatImpact.addPunch(0.8F, 0.5F) == 1.0F, "stacked punches clamp");
        check(CombatImpact.addPunch(-0.8F, -0.5F) == -1.0F, "negative stacked punches clamp");
        check(Math.abs(CombatImpact.wrapDegrees(270.0F) + 90.0F) < 0.01F, "270 wraps to -90");

        System.out.println("CombatImpactTest OK: trauma, armor read and directional punch hold.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
