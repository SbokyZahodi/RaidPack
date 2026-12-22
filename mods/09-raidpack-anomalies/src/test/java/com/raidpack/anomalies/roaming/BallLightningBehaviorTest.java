package com.raidpack.anomalies.roaming;

import com.raidpack.client.roaming.BallLightningVisual;
import net.minecraft.world.phys.Vec3;

/**
 * Framework-free unit tests for Ball Lightning (Шаровая молния) predator anomaly:
 * chase vs walk/sprint speed balance, detection & escape counterplay,
 * PATROL -> TELEGRAPH -> HUNT -> STRIKE -> COOLDOWN -> PATROL transitions,
 * obstacle-avoidance steering math, hover bounds, and dual-layer audio modulation.
 */
public final class BallLightningBehaviorTest {
    private static final double VANILLA_WALK_SPEED = 0.215D;
    private static final double VANILLA_SPRINT_SPEED = 0.280D;

    private BallLightningBehaviorTest() {
    }

    public static void main(String[] args) {
        testSpeedBalanceAndSprintEscape();
        testDetectionAndEscapeRules();
        testTelegraphHuntStrikeCooldownLifecycle();
        testEscapeTransitionsToSearchAndPatrol();
        testObstacleSteeringMath();
        testHoverHeightBounds();
        testAudioModulation();
        System.out.println("BallLightningBehaviorTest passed.");
    }

    private static void testSpeedBalanceAndSprintEscape() {
        check(BallLightningBehavior.PATROL_SPEED >= 0.10D && BallLightningBehavior.PATROL_SPEED <= 0.13D,
                "Patrol speed should be in [0.10, 0.13], got " + BallLightningBehavior.PATROL_SPEED);
        check(BallLightningBehavior.CHASE_SPEED > VANILLA_WALK_SPEED,
                "Chase speed must exceed walking speed (~0.215), got " + BallLightningBehavior.CHASE_SPEED);
        check(BallLightningBehavior.CHASE_SPEED < VANILLA_SPRINT_SPEED,
                "Chase speed must be slower than sprinting (~0.280), got " + BallLightningBehavior.CHASE_SPEED);

        // Simulate a player sprinting directly away from 10 blocks: must break 32 blocks cleanly.
        double dist = 10.0D;
        int ticks = 0;
        while (dist <= BallLightningBehavior.ESCAPE_HARD_RANGE && ticks < 600) {
            dist += (VANILLA_SPRINT_SPEED - BallLightningBehavior.CHASE_SPEED);
            ticks++;
        }
        check(dist > BallLightningBehavior.ESCAPE_HARD_RANGE,
                "Sprinting directly away must reliably open distance past 32 blocks");
        check(ticks < 500, "Sprint escape should happen within reasonable stamina window, took " + ticks + " ticks");
    }

    private static void testDetectionAndEscapeRules() {
        // Detection: within 24 blocks with LOS, or within 14 blocks nearby without LOS.
        check(BallLightningBehavior.shouldDetect(23.5D, true), "Should detect at 23.5m with LOS");
        check(!BallLightningBehavior.shouldDetect(24.5D, true), "Should not detect past 24m even with LOS");
        check(BallLightningBehavior.shouldDetect(13.5D, false), "Should detect nearby at 13.5m without LOS");
        check(!BallLightningBehavior.shouldDetect(18.0D, false), "Should not detect at 18m behind cover");

        // Escape: hard break past 32m, or > 22m without LOS for > 50 ticks.
        check(!BallLightningBehavior.shouldEscape(31.5D, true, 0), "Should keep chasing at 31.5m with LOS");
        check(BallLightningBehavior.shouldEscape(32.5D, true, 0), "Should break lock past 32m even with LOS");
        check(!BallLightningBehavior.shouldEscape(25.0D, false, 45), "Should not break lock before 50 no-LOS ticks");
        check(BallLightningBehavior.shouldEscape(25.0D, false, 51), "Should break lock > 22m after > 50 no-LOS ticks");
        check(!BallLightningBehavior.shouldEscape(18.0D, false, 80), "Should not lose close target <= 22m");

        // Contact strike reach: radius + 0.55.
        float r = RoamingAnomalyType.BALL_LIGHTNING.defaultRadius(); // 0.95
        check(BallLightningBehavior.shouldStrike(r + 0.50D, r), "Should strike within radius + 0.55");
        check(!BallLightningBehavior.shouldStrike(r + 0.70D, r), "Should not strike past radius + 0.55");
    }

    private static void testTelegraphHuntStrikeCooldownLifecycle() {
        float radius = RoamingAnomalyType.BALL_LIGHTNING.defaultRadius();

        // 1. PATROL spots player -> TELEGRAPH with telegraph event
        BallLightningBehavior.TransitionResult t0 = BallLightningBehavior.evaluatePhaseStep(
                RoamingPhase.PATROL, 10, radius, true, 16.0D, true, 0, 0);
        check(t0.nextPhase() == RoamingPhase.TELEGRAPH, "PATROL should enter TELEGRAPH");
        check(t0.emitTelegraph(), "Entering TELEGRAPH must emit telegraph cue");
        check(t0.nextDurationTicks() == BallLightningBehavior.TELEGRAPH_TICKS, "TELEGRAPH duration must match");

        // 2. Mid-TELEGRAPH stays in TELEGRAPH and ramps intensity
        BallLightningBehavior.TransitionResult tMid = BallLightningBehavior.evaluatePhaseStep(
                RoamingPhase.TELEGRAPH, BallLightningBehavior.TELEGRAPH_TICKS / 2, radius, true, 15.0D, true, 0, 0);
        check(tMid.nextPhase() == RoamingPhase.TELEGRAPH, "Mid-TELEGRAPH should hold");
        check(tMid.intensity() > 0.70F, "TELEGRAPH should flare bright");

        // 3. End of TELEGRAPH -> HUNT
        BallLightningBehavior.TransitionResult tHunt = BallLightningBehavior.evaluatePhaseStep(
                RoamingPhase.TELEGRAPH, BallLightningBehavior.TELEGRAPH_TICKS, radius, true, 14.0D, true, 0, 0);
        check(tHunt.nextPhase() == RoamingPhase.HUNT, "TELEGRAPH completion must enter HUNT");

        // 4. Close-range HUNT (< 6m) triggers periodic DISCHARGE sparks
        BallLightningBehavior.TransitionResult tClose = BallLightningBehavior.evaluatePhaseStep(
                RoamingPhase.HUNT, 25, radius, true, 4.5D, true, 0, 0);
        check(tClose.nextPhase() == RoamingPhase.HUNT, "4.5m stays in HUNT");
        check(tClose.emitCloseDischarge(), "Chasing < 6m with cooldown 0 must emit close DISCHARGE");
        check(tClose.nextCloseDischargeCooldown() == BallLightningBehavior.CLOSE_DISCHARGE_INTERVAL,
                "Close discharge cooldown must reset");

        // 5. Contact distance -> STRIKE
        BallLightningBehavior.TransitionResult tStrike = BallLightningBehavior.evaluatePhaseStep(
                RoamingPhase.HUNT, 40, radius, true, radius + 0.30D, true, 0, 5);
        check(tStrike.nextPhase() == RoamingPhase.STRIKE, "Contact must enter STRIKE");
        check(tStrike.triggerStrike(), "Entering STRIKE must trigger shock damage/knockback");
        check(tStrike.intensity() == 1.0F, "STRIKE intensity should peak at 1.0");

        // 6. End of STRIKE hold -> COOLDOWN (clears target)
        BallLightningBehavior.TransitionResult tCool = BallLightningBehavior.evaluatePhaseStep(
                RoamingPhase.STRIKE, BallLightningBehavior.STRIKE_HOLD_TICKS, radius, true, 1.0D, true, 0, 0);
        check(tCool.nextPhase() == RoamingPhase.COOLDOWN, "STRIKE must transition to COOLDOWN");
        check(tCool.clearTarget(), "COOLDOWN must clear target lock");
        check(tCool.nextDurationTicks() == BallLightningBehavior.COOLDOWN_TICKS, "COOLDOWN should last 45 ticks");

        // 7. During COOLDOWN, even with player right next to it, must NOT re-lock or strike (no stunlock!)
        BallLightningBehavior.TransitionResult tCoolMid = BallLightningBehavior.evaluatePhaseStep(
                RoamingPhase.COOLDOWN, 15, radius, true, 1.0D, true, 0, 0);
        check(tCoolMid.nextPhase() == RoamingPhase.COOLDOWN, "COOLDOWN must not re-aggro mid-recovery");
        check(!tCoolMid.triggerStrike() && !tCoolMid.emitTelegraph(), "COOLDOWN must stay safe");
        check(tCoolMid.intensity() < 0.30F, "COOLDOWN should be visibly dimmed");

        // 8. End of COOLDOWN -> PATROL
        BallLightningBehavior.TransitionResult tDone = BallLightningBehavior.evaluatePhaseStep(
                RoamingPhase.COOLDOWN, BallLightningBehavior.COOLDOWN_TICKS, radius, false, 99.0D, false, 0, 0);
        check(tDone.nextPhase() == RoamingPhase.PATROL, "COOLDOWN completion must return to PATROL");
    }

    private static void testEscapeTransitionsToSearchAndPatrol() {
        float radius = RoamingAnomalyType.BALL_LIGHTNING.defaultRadius();

        // Hard distance break (> 32m) -> SEARCH
        BallLightningBehavior.TransitionResult escHard = BallLightningBehavior.evaluatePhaseStep(
                RoamingPhase.HUNT, 100, radius, true, 33.0D, true, 0, 5);
        check(escHard.nextPhase() == RoamingPhase.SEARCH, "Opening distance > 32m must transition HUNT -> SEARCH");
        check(escHard.clearTarget(), "Escape must clear target lock");
        check(escHard.nextDurationTicks() == BallLightningBehavior.SEARCH_TICKS, "SEARCH duration should be 30 ticks");

        // No-LOS break (> 22m for > 50 ticks) -> SEARCH
        BallLightningBehavior.TransitionResult escLos = BallLightningBehavior.evaluatePhaseStep(
                RoamingPhase.HUNT, 100, radius, true, 24.0D, false, 50, 5);
        check(escLos.nextPhase() == RoamingPhase.SEARCH, "Broken LOS > 22m for > 50 ticks must enter SEARCH");

        // Target entering safe zone (hasValidTarget = false) -> SEARCH
        BallLightningBehavior.TransitionResult escSafe = BallLightningBehavior.evaluatePhaseStep(
                RoamingPhase.HUNT, 100, radius, false, Double.POSITIVE_INFINITY, false, 0, 5);
        check(escSafe.nextPhase() == RoamingPhase.SEARCH, "Invalid/safe-zone target must break chase into SEARCH");

        // SEARCH finishes cleanly -> PATROL
        BallLightningBehavior.TransitionResult searchEnd = BallLightningBehavior.evaluatePhaseStep(
                RoamingPhase.SEARCH, BallLightningBehavior.SEARCH_TICKS, radius, false, Double.POSITIVE_INFINITY, false, 0, 0);
        check(searchEnd.nextPhase() == RoamingPhase.PATROL, "SEARCH completion must return to PATROL");
    }

    private static void testObstacleSteeringMath() {
        // Heading +X into a tree/wall with normal (-1, 0, 0): must steer cleanly sideways (Z axis) without stalling.
        Vec3 desired = new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 wallNormal = new Vec3(-1.0D, 0.0D, 0.0D);

        double signPos = BallLightningBehavior.chooseSteerSign(desired, wallNormal, 1.0D);
        double signNeg = BallLightningBehavior.chooseSteerSign(desired, wallNormal, -1.0D);
        check(signPos == 1.0D && signNeg == -1.0D, "Head-on hit should preserve previous commit sign to avoid oscillation");

        Vec3 steered = BallLightningBehavior.computeObstacleAvoidanceDir(desired, wallNormal, signPos, 0.85D);
        double len = Math.hypot(steered.x, steered.z);
        check(Math.abs(len - 1.0D) < 1.0E-5D, "Steered direction must be normalized horizontal unit vector");
        check(Math.abs(steered.y) < 1.0E-6D, "Steered direction must remain horizontal");
        check(Math.abs(steered.z) > 0.75D, "Head-on obstacle steer must deflect strongly tangentially around trunk");

        // Angled approach (heading +X, +0.4Z into normal (-1, 0, 0)) should pick the +Z side naturally.
        Vec3 angled = new Vec3(1.0D, 0.0D, 0.4D).normalize();
        double chosen = BallLightningBehavior.chooseSteerSign(angled, wallNormal, -1.0D);
        Vec3 angledSteer = BallLightningBehavior.computeObstacleAvoidanceDir(angled, wallNormal, chosen, 0.80D);
        check(angledSteer.z > 0.5D, "Angled approach should curve in the matching tangential direction");
    }

    private static void testHoverHeightBounds() {
        for (long t = 0; t < 200; t += 7) {
            double patrolY = BallLightningBehavior.computeHoverHeight(RoamingPhase.PATROL, t, 42L);
            check(patrolY >= 1.20D && patrolY <= 1.60D,
                    "Patrol hover height should stay in [1.20, 1.60], got " + patrolY);
            double cooldownY = BallLightningBehavior.computeHoverHeight(RoamingPhase.COOLDOWN, t, 42L);
            check(cooldownY < patrolY + 0.15D && cooldownY >= 1.00D,
                    "Cooldown hover height should stay low and stable, got " + cooldownY);
        }
    }

    private static void testAudioModulation() {
        float patrolHum = BallLightningVisual.computePrimaryLoopVolume(RoamingPhase.PATROL, 0.28F, 0.0F);
        float huntHum = BallLightningVisual.computePrimaryLoopVolume(RoamingPhase.HUNT, 0.90F, 0.80F);
        float coolHum = BallLightningVisual.computePrimaryLoopVolume(RoamingPhase.COOLDOWN, 0.18F, 0.0F);
        check(huntHum > patrolHum && patrolHum > coolHum,
                "Primary hum volume should satisfy HUNT > PATROL > COOLDOWN");

        float patrolCrackle = BallLightningVisual.computeSecondaryLoopVolume(RoamingPhase.PATROL, 0.28F, 0.0F);
        float telegraphCrackle = BallLightningVisual.computeSecondaryLoopVolume(RoamingPhase.TELEGRAPH, 0.80F, 0.85F);
        float huntFarCrackle = BallLightningVisual.computeSecondaryLoopVolume(RoamingPhase.HUNT, 0.78F, 0.10F);
        float huntCloseCrackle = BallLightningVisual.computeSecondaryLoopVolume(RoamingPhase.HUNT, 0.96F, 0.95F);
        float coolCrackle = BallLightningVisual.computeSecondaryLoopVolume(RoamingPhase.COOLDOWN, 0.18F, 0.0F);

        check(coolCrackle == 0.0F, "Crackle layer must be silent during safe COOLDOWN");
        check(telegraphCrackle > patrolCrackle * 3.0F, "Crackle must surge unmistakably on TELEGRAPH");
        check(huntCloseCrackle > huntFarCrackle && huntFarCrackle > patrolCrackle,
                "Crackle must intensify as Ball Lightning closes in during HUNT");

        // Verify all phases stay within RoamingAnomalyAudioClient's valid volume/pitch bounds.
        for (RoamingPhase phase : RoamingPhase.values()) {
            float pv = BallLightningVisual.computePrimaryLoopVolume(phase, 0.8F, 0.7F);
            float pp = BallLightningVisual.computePrimaryLoopPitch(phase, 0.8F, 0.7F);
            float sv = BallLightningVisual.computeSecondaryLoopVolume(phase, 0.8F, 0.7F);
            float sp = BallLightningVisual.computeSecondaryLoopPitch(phase, 0.8F, 0.7F);
            check(pv >= 0.0F && pv <= 1.5F, "Primary volume in bounds for " + phase);
            check(pp >= 0.52F && pp <= 1.95F, "Primary pitch in bounds for " + phase);
            check(sv >= 0.0F && sv <= 1.5F, "Secondary volume in bounds for " + phase);
            check(sp >= 0.52F && sp <= 1.95F, "Secondary pitch in bounds for " + phase);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("BallLightningBehaviorTest failed: " + message);
        }
    }
}
