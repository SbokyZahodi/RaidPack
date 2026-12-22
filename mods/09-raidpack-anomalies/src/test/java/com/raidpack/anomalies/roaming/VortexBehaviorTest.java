package com.raidpack.anomalies.roaming;

import com.raidpack.client.roaming.VortexVisual;
import net.minecraft.world.phys.Vec3;

/**
 * Offline unit tests for Воронка (Vortex — Mobile Carousel) predator behavior and audio modulation:
 * - Escalating suction tension climb vs distance & line-of-sight
 * - Immediate suction cutoff and rapid tension decay behind solid cover
 * - Capture orbit, spin-and-fling release impulse, and core/peak triggers
 * - Post-throw calm cooldown window guarantees
 * - Moving 3D loop audio modulation across phases and tension
 */
public final class VortexBehaviorTest {
    public static void main(String[] args) {
        testTensionClimbWithDistanceAndLoS();
        testCoverCounterplayStopsSuctionImmediately();
        testStrikeTriggerOrbitAndFlingImpulse();
        testPostThrowCooldownSafety();
        testAudioModulation();
        System.out.println("VortexBehaviorTest: tension climb, cover cutoff, orbit/fling impulse, cooldown safety, and audio modulation passed.");
    }

    private static void testTensionClimbWithDistanceAndLoS() {
        float rateFar = VortexBehavior.tensionClimbPerTick(16.0D);
        float rateMid = VortexBehavior.tensionClimbPerTick(11.0D);
        float rateClose = VortexBehavior.tensionClimbPerTick(6.0D);
        float rateOutOfRange = VortexBehavior.tensionClimbPerTick(19.5D);

        require(rateFar >= 0.010F && rateFar <= 0.015F,
                "Expected ~0.012/tick at 16 blocks, got " + rateFar);
        require(rateClose >= 0.025F && rateClose <= 0.032F,
                "Expected ~0.028/tick at 6 blocks, got " + rateClose);
        require(rateClose > rateMid && rateMid > rateFar,
                "Closer prey must ramp suction tension faster: " + rateFar + " < " + rateMid + " < " + rateClose);
        require(rateOutOfRange == 0.0F,
                "Beyond suction range tension must not climb, got " + rateOutOfRange);

        // Simulate standing in the open at 11 blocks: should reach 1.0 in roughly 2.0-3.5 seconds (40-70 ticks).
        float tension = 0.0F;
        int ticksToFull = 0;
        while (tension < 1.0F && ticksToFull < 200) {
            tension = VortexBehavior.stepTension(tension, 11.0D, true);
            ticksToFull++;
        }
        require(tension == 1.0F, "Tension must saturate cleanly at 1.0");
        require(ticksToFull >= 40 && ticksToFull <= 70,
                "Expected ~2.5s to full tension at 11 blocks, got " + ticksToFull + " ticks");

        // Stepping above 1.0 stays clamped.
        require(VortexBehavior.stepTension(1.0F, 4.0D, true) == 1.0F, "Tension must clamp at 1.0");
    }

    private static void testCoverCounterplayStopsSuctionImmediately() {
        Vec3 vortexPos = new Vec3(0.0D, 64.0D, 0.0D);
        Vec3 targetPos = new Vec3(10.0D, 64.0D, 0.0D);

        // In the open: inward suction escalates smoothly with tension.
        Vec3 pullLow = VortexBehavior.computeSuctionImpulse(vortexPos, targetPos, 0.20F, true);
        Vec3 pullMid = VortexBehavior.computeSuctionImpulse(vortexPos, targetPos, 0.60F, true);
        Vec3 pullHigh = VortexBehavior.computeSuctionImpulse(vortexPos, targetPos, 0.90F, true);

        require(pullLow.x < 0.0D && pullMid.x < pullLow.x && pullHigh.x < pullMid.x,
                "Open LoS suction must pull inward toward vortex and escalate with tension");
        require(Math.abs(pullLow.z) < 1.0E-6D && Math.abs(pullHigh.z) < 1.0E-6D,
                "Suction impulse must point straight toward vortex horizontally");
        require(pullHigh.length() < 0.15D,
                "Suction must fight player stride rather than hard-teleporting: " + pullHigh.length());

        // Very first tick behind cover (!hasLineOfSight): suction MUST stop immediately!
        Vec3 behindCover = VortexBehavior.computeSuctionImpulse(vortexPos, targetPos, 0.95F, false);
        require(behindCover.equals(Vec3.ZERO),
                "Suction must become exact ZERO on the first tick behind cover, got " + behindCover);
        require(VortexBehavior.suctionPullStrength(1.0F, 5.0D, false) == 0.0D,
                "Suction pull strength must be 0 without LoS");

        // Tension decays rapidly behind cover: full 1.0 -> 0.0 in ~1.5s (25-40 ticks).
        float t = 1.0F;
        int decayTicks = 0;
        while (t > 0.0F && decayTicks < 100) {
            t = VortexBehavior.stepTension(t, 8.0D, false);
            decayTicks++;
        }
        require(t == 0.0F, "Tension must decay cleanly to 0.0 behind cover");
        require(decayTicks >= 25 && decayTicks <= 40,
                "Expected ~1.5s tension decay behind cover, got " + decayTicks + " ticks");

        // Cover also prevents core-capture trigger through walls!
        require(!VortexBehavior.shouldTriggerStrike(1.0F, 0.8D, 1.65F, false),
                "Vortex must never capture a player through solid cover");
    }

    private static void testStrikeTriggerOrbitAndFlingImpulse() {
        float radius = RoamingAnomalyType.VORTEX.defaultRadius();
        require(VortexBehavior.shouldTriggerStrike(1.0F, 12.0D, radius, true),
                "Peak tension 1.0 with LoS must trigger strike");
        require(VortexBehavior.shouldTriggerStrike(0.2F, radius + 0.2D, radius, true),
                "Entering core (< radius + 0.5) with LoS must trigger strike");
        require(!VortexBehavior.shouldTriggerStrike(0.65F, radius + 2.5D, radius, true),
                "Mid tension outside core must not trigger premature strike");

        Vec3 vortexPos = new Vec3(10.0D, 64.0D, -5.0D);
        Vec3 targetPos = new Vec3(11.2D, 64.0D, -5.0D);

        // Orbit velocity stays finite, lifts upward, and steers smoothly around core.
        for (int i = 0; i < VortexBehavior.STRIKE_RELEASE_TICK; i++) {
            float progress = i / (float) VortexBehavior.STRIKE_RELEASE_TICK;
            double angle = i * 0.34D;
            Vec3 orbit = VortexBehavior.computeOrbitVelocity(vortexPos, targetPos, angle, progress);
            require(Double.isFinite(orbit.x) && Double.isFinite(orbit.y) && Double.isFinite(orbit.z),
                    "Non-finite orbit velocity at tick " + i);
            require(orbit.horizontalDistance() <= 0.85D && orbit.y >= -0.25D && orbit.y <= 0.40D,
                    "Orbit velocity out of safe bounds: " + orbit);
        }

        // Fling release impulse: ~1.35 horizontal + ~0.72 vertical, directed away from core.
        Vec3 fling = VortexBehavior.computeThrowImpulse(vortexPos, targetPos, 0.6D);
        double hSpeed = fling.horizontalDistance();
        require(Math.abs(hSpeed - VortexBehavior.THROW_HORIZONTAL_SPEED) < 1.0E-4D,
                "Expected horizontal fling ~1.35, got " + hSpeed);
        require(Math.abs(fling.y - VortexBehavior.THROW_VERTICAL_SPEED) < 1.0E-4D,
                "Expected vertical fling ~0.72, got " + fling.y);
        // Outward dot check: player at +X from core should not be thrown straight back through core.
        double outwardDot = fling.x * (targetPos.x - vortexPos.x) + fling.z * (targetPos.z - vortexPos.z);
        require(outwardDot > 0.0D, "Fling impulse should eject player outward from vortex core");

        // Degenerate zero-offset player still yields exact fling speed without NaN.
        Vec3 centeredFling = VortexBehavior.computeThrowImpulse(vortexPos, vortexPos, 1.2D);
        require(Double.isFinite(centeredFling.x) && Double.isFinite(centeredFling.z)
                        && Math.abs(centeredFling.horizontalDistance() - VortexBehavior.THROW_HORIZONTAL_SPEED) < 1.0E-4D,
                "Centered player fling must remain finite and full strength");
    }

    private static void testPostThrowCooldownSafety() {
        require(VortexBehavior.COOLDOWN_TICKS >= 100 && VortexBehavior.COOLDOWN_TICKS <= 130,
                "Cooldown window should be ~5.5s (110 ticks), got " + VortexBehavior.COOLDOWN_TICKS);
        require(VortexBehavior.isCooldownSafe(RoamingPhase.COOLDOWN),
                "COOLDOWN phase must be reported safe");
        require(!VortexBehavior.isCooldownSafe(RoamingPhase.HUNT)
                        && !VortexBehavior.isCooldownSafe(RoamingPhase.STRIKE),
                "HUNT and STRIKE must not be reported safe");

        RoamingAnomalyInstance inst = new RoamingAnomalyInstance(
                1, RoamingAnomalyType.VORTEX, "minecraft:overworld", "",
                new Vec3(0.0D, 64.0D, 0.0D), 24.0D, 42L, false, Long.MAX_VALUE);
        inst.setPhase(RoamingPhase.COOLDOWN, VortexBehavior.COOLDOWN_TICKS);
        inst.setIntensity(VortexBehavior.COOLDOWN_INTENSITY);
        inst.setSecondaryMetric(0.0F);
        inst.clearTarget();

        require(inst.targetEntityId() == -1 && inst.targetUuid() == null,
                "Cooldown state must clear locked target");
        require(inst.secondaryMetric() == 0.0F && Math.abs(inst.intensity() - 0.12F) < 1.0E-5F,
                "Cooldown state must stay calm with zero tension and 0.12 intensity");
    }

    private static void testAudioModulation() {
        float patrolVol = VortexVisual.computePrimaryLoopVolume(RoamingPhase.PATROL, 0.26F, 0.0F);
        float coolVol = VortexVisual.computePrimaryLoopVolume(RoamingPhase.COOLDOWN, 0.12F, 0.0F);
        float huntLowVol = VortexVisual.computePrimaryLoopVolume(RoamingPhase.HUNT, 0.60F, 0.20F);
        float huntHighVol = VortexVisual.computePrimaryLoopVolume(RoamingPhase.HUNT, 0.95F, 0.90F);
        float strikeVol = VortexVisual.computePrimaryLoopVolume(RoamingPhase.STRIKE, 1.0F, 1.0F);

        require(coolVol < patrolVol && patrolVol < huntLowVol && huntLowVol < huntHighVol && huntHighVol < strikeVol,
                "Primary loop volume must scale calmly from COOLDOWN -> PATROL -> HUNT -> STRIKE");

        float coolPitch = VortexVisual.computePrimaryLoopPitch(RoamingPhase.COOLDOWN, 0.12F, 0.0F);
        float huntHighPitch = VortexVisual.computePrimaryLoopPitch(RoamingPhase.HUNT, 0.95F, 0.90F);
        float strikePitch = VortexVisual.computePrimaryLoopPitch(RoamingPhase.STRIKE, 1.0F, 1.0F);
        require(coolPitch < huntHighPitch && huntHighPitch < strikePitch,
                "Primary loop pitch must drop in COOLDOWN and rise into HUNT/STRIKE");

        // Secondary pull loop: silent on PATROL & COOLDOWN, proportional to tension during HUNT!
        require(VortexVisual.computeSecondaryLoopVolume(RoamingPhase.PATROL, 0.26F, 0.0F) == 0.0F,
                "Pull loop must be silent during PATROL");
        require(VortexVisual.computeSecondaryLoopVolume(RoamingPhase.COOLDOWN, 0.12F, 0.0F) == 0.0F,
                "Pull loop must be silent during COOLDOWN");

        float pullLow = VortexVisual.computeSecondaryLoopVolume(RoamingPhase.HUNT, 0.60F, 0.25F);
        float pullMid = VortexVisual.computeSecondaryLoopVolume(RoamingPhase.HUNT, 0.80F, 0.60F);
        float pullPeak = VortexVisual.computeSecondaryLoopVolume(RoamingPhase.HUNT, 0.98F, 1.00F);
        require(pullLow > 0.15F && pullMid > pullLow && pullPeak > pullMid,
                "Pull loop volume must scale proportionally with tension: "
                        + pullLow + " < " + pullMid + " < " + pullPeak);

        float pullPitchLow = VortexVisual.computeSecondaryLoopPitch(RoamingPhase.HUNT, 0.60F, 0.25F);
        float pullPitchHigh = VortexVisual.computeSecondaryLoopPitch(RoamingPhase.HUNT, 0.98F, 0.95F);
        require(pullPitchHigh > pullPitchLow, "Pull loop pitch must rise with suction tension");

        // All audio targets stay inside RoamingAnomalyAudioClient's safe range across all phases.
        for (RoamingPhase phase : RoamingPhase.values()) {
            for (float tension : new float[]{0.0F, 0.35F, 0.75F, 1.0F}) {
                float pv = VortexVisual.computePrimaryLoopVolume(phase, 0.5F, tension);
                float pp = VortexVisual.computePrimaryLoopPitch(phase, 0.5F, tension);
                float sv = VortexVisual.computeSecondaryLoopVolume(phase, 0.5F, tension);
                float sp = VortexVisual.computeSecondaryLoopPitch(phase, 0.5F, tension);
                require(pv >= 0.0F && pv <= 1.5F && sv >= 0.0F && sv <= 1.5F,
                        "Volume out of [0..1.5] for " + phase);
                require(pp >= 0.52F && pp <= 1.95F && sp >= 0.52F && sp <= 1.95F,
                        "Pitch out of [0.52..1.95] for " + phase);
            }
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
