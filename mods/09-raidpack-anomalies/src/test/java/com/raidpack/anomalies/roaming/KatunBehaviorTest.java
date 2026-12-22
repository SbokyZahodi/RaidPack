package com.raidpack.anomalies.roaming;

import com.raidpack.client.roaming.KatunVisual;
import net.minecraft.world.phys.Vec3;

/**
 * Framework-free unit tests for Катун (Katun — Gravitational Bubble):
 * <ul>
 *   <li>3-pass cycle -> mandatory safe cooldown transition & intensity recharge.</li>
 *   <li>Gentle mid-pass steering angle limit (no sharp 90-degree homing; sidestepping works).</li>
 *   <li>Billiard-ball horizontal wall reflection angle, restitution, and bounce cue rate cap.</li>
 *   <li>Cooldown & non-hunt contact safety invariants (zero damage/knockback during COOLDOWN,
 *       no double-hit within a single pass).</li>
 *   <li>Continuous 3D audio loop volume/pitch bounds and phase readability.</li>
 * </ul>
 */
public final class KatunBehaviorTest {
    private KatunBehaviorTest() {
    }

    public static void main(String[] args) {
        testThreePassCycleMandatoryCooldown();
        testGentleSteeringLimit();
        testBilliardWallReflectionAndRateCap();
        testCooldownAndContactSafetyInvariant();
        testAudioLoopVolumeAndPitchBounds();
        System.out.println("KatunBehaviorTest passed.");
    }

    private static void testThreePassCycleMandatoryCooldown() {
        check(KatunBehavior.MAX_PASSES == 3, "Katun must use a 3-pass rhythm");
        check(KatunBehavior.COOLDOWN_TICKS >= 100 && KatunBehavior.COOLDOWN_TICKS <= 120,
                "Cooldown duration must be 100..120 ticks, got " + KatunBehavior.COOLDOWN_TICKS);
        check(KatunBehavior.TELEGRAPH_TICKS >= 18 && KatunBehavior.TELEGRAPH_TICKS <= 22,
                "Telegraph duration must be 18..22 ticks, got " + KatunBehavior.TELEGRAPH_TICKS);
        check(KatunBehavior.HUNT_TICKS >= 38 && KatunBehavior.HUNT_TICKS <= 46,
                "Hunt pass duration must be 38..46 ticks, got " + KatunBehavior.HUNT_TICKS);

        // Pass 1 & 2 with target in range -> inter-pass pause -> next pass
        check(KatunBehavior.nextPassTransition(1, true) == KatunBehavior.PassOutcome.INTER_PASS_PAUSE,
                "Pass 1 with target must pause before pass 2");
        check(KatunBehavior.nextPassTransition(2, true) == KatunBehavior.PassOutcome.INTER_PASS_PAUSE,
                "Pass 2 with target must pause before pass 3");
        // Pass 1 & 2 with target lost -> return to patrol
        check(KatunBehavior.nextPassTransition(1, false) == KatunBehavior.PassOutcome.RETURN_TO_PATROL,
                "Pass 1 without target must return to patrol");
        check(KatunBehavior.nextPassTransition(2, false) == KatunBehavior.PassOutcome.RETURN_TO_PATROL,
                "Pass 2 without target must return to patrol");
        // Pass 3 ALWAYS enters mandatory cooldown whether target is still in range or not!
        check(KatunBehavior.nextPassTransition(3, true) == KatunBehavior.PassOutcome.MANDATORY_COOLDOWN,
                "Pass 3 with target MUST enter mandatory cooldown");
        check(KatunBehavior.nextPassTransition(3, false) == KatunBehavior.PassOutcome.MANDATORY_COOLDOWN,
                "Pass 3 without target MUST enter mandatory cooldown");

        // Cooldown intensity stays dimmed (~0.08) for the main safe window, then rises smoothly on wake-up.
        float iStart = KatunBehavior.computeCooldownIntensity(0.0F);
        float iMid = KatunBehavior.computeCooldownIntensity(0.5F);
        float iWake = KatunBehavior.computeCooldownIntensity(1.0F);
        check(Math.abs(iStart - 0.08F) < 1.0E-4F, "Cooldown start intensity must be ~0.08");
        check(Math.abs(iMid - 0.08F) < 1.0E-4F, "Cooldown mid intensity must stay dimmed at ~0.08");
        check(iWake >= 0.25F && iWake <= 0.35F, "Cooldown end intensity must wake smoothly, got " + iWake);
    }

    private static void testGentleSteeringLimit() {
        Vec3 forward = new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 perpendicular = new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 steered = KatunBehavior.steerHorizontalDirection(forward, perpendicular, KatunBehavior.MAX_STEER_RAD_PER_TICK);

        double len = Math.hypot(steered.x, steered.z);
        check(Math.abs(len - 1.0D) < 1.0E-6D, "Steered vector must remain unit length");
        check(Math.abs(steered.y) < 1.0E-9D, "Steered vector must remain horizontal");

        double turnAngle = Math.acos(Math.max(-1.0D, Math.min(1.0D, forward.x * steered.x + forward.z * steered.z)));
        check(turnAngle <= KatunBehavior.MAX_STEER_RAD_PER_TICK + 1.0E-6D,
                "Turn per tick exceeded gentle limit: " + turnAngle);
        check(turnAngle > 0.01D && turnAngle < 0.06D,
                "Turn per tick must be noticeably gentle, got " + turnAngle);
        check(steered.z > 0.0D, "Must steer toward +Z side");

        // Verify a player sidestepping perpendicular to Katun's roll cannot be snapped onto in 10 ticks.
        Vec3 dir = forward;
        for (int t = 0; t < 10; t++) {
            dir = KatunBehavior.steerHorizontalDirection(dir, perpendicular, KatunBehavior.MAX_STEER_RAD_PER_TICK);
        }
        double totalTurnDeg = Math.toDegrees(Math.acos(Math.max(-1.0D, Math.min(1.0D, dir.x))));
        check(totalTurnDeg < 25.0D, "10 ticks of gentle steering must stay well below sharp 90-deg homing, got " + totalTurnDeg);
    }

    private static void testBilliardWallReflectionAndRateCap() {
        // 45-degree incidence off a wall with normal (-1, 0, 0)
        Vec3 incoming = new Vec3(0.40D, 0.0D, 0.40D);
        Vec3 normal = new Vec3(-1.0D, 0.0D, 0.0D);
        Vec3 reflected = RoamingAnomalyPhysics.reflectHorizontal(incoming, normal, KatunBehavior.RESTITUTION);

        double inSpeed = Math.hypot(incoming.x, incoming.z);
        double outSpeed = Math.hypot(reflected.x, reflected.z);
        check(Math.abs(outSpeed - inSpeed * KatunBehavior.RESTITUTION) < 1.0E-6D,
                "Reflected speed must match restitution 0.96");
        check(reflected.x < 0.0D && reflected.z > 0.0D,
                "Reflected direction must bounce off -X normal while keeping +Z tangential direction");

        // Verify angle of incidence equals angle of reflection for an oblique 30-degree diagonal wall.
        Vec3 diagNormal = new Vec3(-Math.cos(Math.toRadians(30.0D)), 0.0D, -Math.sin(Math.toRadians(30.0D)));
        Vec3 vel = new Vec3(0.52D, 0.0D, 0.0D);
        Vec3 reflDiag = RoamingAnomalyPhysics.reflectHorizontal(vel, diagNormal, KatunBehavior.RESTITUTION);
        double cosIn = -(vel.x * diagNormal.x + vel.z * diagNormal.z) / Math.hypot(vel.x, vel.z);
        double cosOut = (reflDiag.x * diagNormal.x + reflDiag.z * diagNormal.z) / Math.hypot(reflDiag.x, reflDiag.z);
        check(Math.abs(cosIn - cosOut) < 1.0E-6D,
                "Incidence angle must equal reflection angle on angled walls");

        // Bounce cue rate cap prevents audio spam in tight corners (>= 3 ticks minimum).
        check(!KatunBehavior.isBounceCueAllowed(0), "0 ticks since bounce must be suppressed");
        check(!KatunBehavior.isBounceCueAllowed(1), "1 tick since bounce must be suppressed");
        check(!KatunBehavior.isBounceCueAllowed(2), "2 ticks since bounce must be suppressed");
        check(KatunBehavior.isBounceCueAllowed(KatunBehavior.BOUNCE_CUE_COOLDOWN_TICKS),
                "Bounce cue must be allowed once cooldown ticks have elapsed");
    }

    private static void testCooldownAndContactSafetyInvariant() {
        float radius = RoamingAnomalyType.KATUN.defaultRadius(); // 1.35F

        // COOLDOWN MUST NEVER DEAL DAMAGE, EVEN AT ZERO DISTANCE!
        check(!KatunBehavior.shouldDealContactDamage(RoamingPhase.COOLDOWN, false, 0.0D, 0.0D, radius),
                "COOLDOWN must deal zero contact damage");
        check(!KatunBehavior.shouldDealContactDamage(RoamingPhase.PATROL, false, 0.0D, 0.0D, radius),
                "PATROL must deal zero contact damage");
        check(!KatunBehavior.shouldDealContactDamage(RoamingPhase.TELEGRAPH, false, 0.0D, 0.0D, radius),
                "TELEGRAPH must deal zero contact damage");
        check(!KatunBehavior.shouldDealContactDamage(RoamingPhase.SEARCH, false, 0.0D, 0.0D, radius),
                "SEARCH inter-pass pause must deal zero contact damage");
        check(!KatunBehavior.shouldDealContactDamage(RoamingPhase.STRIKE, false, 0.0D, 0.0D, radius),
                "STRIKE recoil pause must deal zero contact damage");

        // HUNT deals contact damage within radius + 0.55 horizontally and vertical overlap, only once per pass.
        check(KatunBehavior.shouldDealContactDamage(RoamingPhase.HUNT, false, radius + 0.50D, 0.0D, radius),
                "HUNT must hit within radius + 0.55");
        check(!KatunBehavior.shouldDealContactDamage(RoamingPhase.HUNT, true, 0.0D, 0.0D, radius),
                "HUNT must NOT double-hit in the same pass");
        check(!KatunBehavior.shouldDealContactDamage(RoamingPhase.HUNT, false, radius + 0.80D, 0.0D, radius),
                "HUNT must NOT hit outside horizontal reach");
        check(!KatunBehavior.shouldDealContactDamage(RoamingPhase.HUNT, false, 0.0D, 0.50D, radius),
                "HUNT must NOT hit when vertically separated");

        // Vertical overlap check: player standing on ground beneath hovering Katun overlaps; high roof does not.
        double katunY = 65.15D; // ground 64.0 + hover 1.15
        check(KatunBehavior.verticalGap(katunY, radius, 64.0D, 65.8D) == 0.0D,
                "Player at ground level must vertically overlap hovering Katun");
        check(KatunBehavior.verticalGap(katunY, radius, 70.0D, 71.8D) > 2.0D,
                "Player high above Katun must have positive vertical separation");
    }

    private static void testAudioLoopVolumeAndPitchBounds() {
        for (RoamingPhase phase : RoamingPhase.values()) {
            for (float inten : new float[]{0.0F, 0.08F, 0.28F, 0.65F, 1.0F}) {
                for (float sec : new float[]{0.0F, 0.5F, 1.0F}) {
                    float vol = KatunVisual.loopVolume(phase, inten, sec);
                    float pitch = KatunVisual.loopPitch(phase, inten, sec);
                    check(vol >= 0.0F && vol <= 1.5F,
                            "Loop volume out of bounds for " + phase + ": " + vol);
                    check(pitch >= 0.52F && pitch <= 1.95F,
                            "Loop pitch out of bounds for " + phase + ": " + pitch);
                }
            }
        }

        float coolVol = KatunVisual.loopVolume(RoamingPhase.COOLDOWN, 0.08F, 0.2F);
        float patrolVol = KatunVisual.loopVolume(RoamingPhase.PATROL, 0.28F, 0.0F);
        float huntVol = KatunVisual.loopVolume(RoamingPhase.HUNT, 0.90F, 0.2F);
        float coolPitch = KatunVisual.loopPitch(RoamingPhase.COOLDOWN, 0.08F, 0.2F);
        float huntPitch = KatunVisual.loopPitch(RoamingPhase.HUNT, 0.90F, 0.2F);

        check(coolVol < patrolVol && patrolVol < huntVol,
                "Loop volume must scale clearly: COOLDOWN < PATROL < HUNT ("
                        + coolVol + ", " + patrolVol + ", " + huntVol + ")");
        check(coolPitch < huntPitch,
                "Loop pitch must drop audibly during COOLDOWN (" + coolPitch + " vs " + huntPitch + ")");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("Check failed: " + message);
        }
    }
}
