package com.raidpack.anim;

import com.raidpack.anim.AnimMath.Quatd;
import com.raidpack.anim.AnimMath.Vec3d;
import com.raidpack.anim.AnimSprings.AngleSpring;
import com.raidpack.anim.AnimSprings.CriticalSpring;
import com.raidpack.anim.HumanoidLocomotion.Input;
import com.raidpack.anim.HumanoidSkeleton.WorldTransforms;
import com.raidpack.anim.LadderClimbSolver.LadderInput;
import com.raidpack.anim.LadderClimbSolver.LadderMode;
import com.raidpack.anim.SurfaceSampler.SurfaceSample;
import com.raidpack.movement.ladder.LadderGeometry;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Comprehensive offline kinematic, continuity, IK, DQS, locomotion, weapon, and NPC
 * corpse-looting verification suite; never boots Minecraft or OpenGL.
 */
public final class CharacterAnimEngineTest {
    public static void main(String[] args) {
        springsAndHermite();
        footContactAndIk();
        walkAndSprint();
        purePartialTickAndClips();
        rampAndHeadStabilization();
        downhillMicroStepRampAndStairs();
        strafeBackpedalCrouchAndJump();
        weaponLayersAndRecoil();
        watchInspectOverlay();
        minecraftSpeedsAndFirstPersonClearance();
        npcCorpseLootingAndInterrupt();
        traderSocialPosturesAndTurnInPlace();
        dqsRigidHelmetInvariance();
        ladderClimbingAndNeckCone();
        determinism();
        System.out.println("CharacterAnimEngineTest: all 15 biomechanical, downhill, social, ladder, FPM & DQS test groups passed; no game started.");
    }

    private static void springsAndHermite() {
        CriticalSpring s = new CriticalSpring(10.0, 0.0);
        for (int i = 0; i < 6; i++) s.step(1.0, 0.02);
        double valBefore = s.value;
        require(s.velocity > 1.0, "Spring should build positive velocity");
        s.step(-1.0, 0.005);
        require(Math.abs(s.value - valBefore) < 0.05, "No discontinuous snap on reversal");
        require(s.velocity > 0.0, "Momentum carries briefly forward before reversing");

        AngleSpring a = new AngleSpring(12.0, Math.PI - 0.15);
        for (int i = 0; i < 40; i++) {
            a.step(-Math.PI + 0.15, 0.02);
            require(Math.abs(a.value) > 2.5, "AngleSpring took the long way across +-PI");
        }

        double[] times = {0.0, 0.5, 1.0};
        double[] values = {0.0, 1.0, 2.0};
        double eps = 1.0e-3;
        double vL = (AnimMath.evalHermiteTrack(times, values, 0.5, false, 1.0)
                - AnimMath.evalHermiteTrack(times, values, 0.5 - eps, false, 1.0)) / eps;
        double vR = (AnimMath.evalHermiteTrack(times, values, 0.5 + eps, false, 1.0)
                - AnimMath.evalHermiteTrack(times, values, 0.5, false, 1.0)) / eps;
        require(Math.abs(vL - 2.0) < 0.05 && Math.abs(vR - 2.0) < 0.05, "Hermite track must have C1 velocity");
    }

    private static void footContactAndIk() {
        for (double pitch : new double[]{-0.4, -0.2, 0.0, 0.25, 0.65, 0.85}) {
            Vec3d ankle = TwoBoneIk.computeAnklePosForGroundContact(Vec3d.ZERO, Vec3d.UP, 0.0, pitch, 0.0);
            Quatd rot = Quatd.fromAxisAngle(Vec3d.LEFT, pitch);
            Vec3d heel = ankle.add(rot.rotate(new Vec3d(0.0, -HumanoidSkeleton.ANKLE_HEIGHT, -HumanoidSkeleton.FOOT_BACK)));
            Vec3d ball = ankle.add(rot.rotate(new Vec3d(0.0, -HumanoidSkeleton.ANKLE_HEIGHT, HumanoidSkeleton.FOOT_BALL_FORWARD)));
            require(Math.abs(Math.min(heel.y(), ball.y())) < 1.0e-4, "Foot sole must remain flush at Y=0 for pitch=" + pitch);
        }

        Vec3d hip = new Vec3d(HumanoidSkeleton.HIP_HALF_WIDTH, HumanoidSkeleton.PELVIS_HEIGHT, 0.0);
        Vec3d ankle = new Vec3d(HumanoidSkeleton.HIP_HALF_WIDTH, HumanoidSkeleton.ANKLE_HEIGHT + 0.06, 0.04);
        TwoBoneIk.LimbSolution sol = TwoBoneIk.solveTwoBoneLimb(
                hip, ankle, Vec3d.FORWARD, HumanoidSkeleton.THIGH_LENGTH, HumanoidSkeleton.SHIN_LENGTH, +1, 1.82);
        require(sol.bendAngle() > 0.1, "Knee must bend naturally");
        require(sol.jointWorldPos().z() > (hip.z() + ankle.z()) * 0.5 + 0.05, "Knee must protrude forward (+Z)");
        require(Math.abs(hip.dist(sol.jointWorldPos()) - HumanoidSkeleton.THIGH_LENGTH) < 1.0e-4, "Thigh length preserved");
        require(Math.abs(sol.jointWorldPos().dist(sol.endWorldPos()) - HumanoidSkeleton.SHIN_LENGTH) < 1.0e-4, "Shin length preserved");
    }

    private static void walkAndSprint() {
        CharacterAnimEngine walkEng = new CharacterAnimEngine(CharacterProfile.STALKER, 1, Vec3d.ZERO, 0.0, 60);
        double px = 0.0, pz = 0.0;
        int doubleSupport = 0, flight = 0;
        double maxSlide = 0.0, maxKnee = 0.0, minStanceKnee = Double.POSITIVE_INFINITY;

        // Verify tall natural standing posture across STALKER, HEAVY, and CAUTIOUS (no buckled knees!)
        for (Object[] spec : new Object[][]{
                {CharacterProfile.STALKER, 15.0},
                {CharacterProfile.HEAVY, 18.0},
                {CharacterProfile.CAUTIOUS, 30.0}}) {
            CharacterProfile prof = (CharacterProfile) spec[0];
            double limitDeg = (Double) spec[1];
            CharacterAnimEngine idleEng = new CharacterAnimEngine(prof, 3, Vec3d.ZERO, 0.0, 60);
            for (int t = 0; t < 40; t++) {
                idleEng.stepFixed(Input.standing(Vec3d.ZERO, 0.0), SurfaceSampler.FLAT, 1.0 / 60.0);
            }
            CharacterAnimEngine.RenderState rs = idleEng.sampleRenderState(1.0);
            double maxIdleKnee = Math.max(rs.telemetry().leftKneeDeg, rs.telemetry().rightKneeDeg);
            require(maxIdleKnee < limitDeg,
                    "Standing " + prof.id() + " knees buckled too deep: " + maxIdleKnee + " deg (limit " + limitDeg + ")");
        }

        for (int t = 0; t < 240; t++) {
            double spd = 1.55;
            pz += spd / 60.0;
            walkEng.stepFixed(new Input(new Vec3d(px, 0.0, pz), new Vec3d(0.0, 0.0, spd), 0.0, 0.0,
                    true, 0.0, false, false, false, false), SurfaceSampler.FLAT, 1.0 / 60.0);
            CharacterAnimEngine.RenderState rs = walkEng.sampleRenderState(1.0);
            assertFiniteAndLengths(rs.world(), "walk " + t);
            if (t >= 60) {
                if (rs.telemetry().doubleSupport) doubleSupport++;
                if (rs.telemetry().flightPhase) flight++;
                maxSlide = Math.max(maxSlide, Math.max(rs.telemetry().leftSlideMm, rs.telemetry().rightSlideMm));
                maxKnee = Math.max(maxKnee, Math.max(rs.telemetry().leftKneeDeg, rs.telemetry().rightKneeDeg));
                minStanceKnee = Math.min(minStanceKnee, Math.min(rs.telemetry().leftKneeDeg, rs.telemetry().rightKneeDeg));
            }
        }
        require(doubleSupport > 15, "Walk must exhibit double support");
        require(flight == 0, "Walk must have zero flight ticks, got " + flight);
        require(maxSlide < 2.0, "Walk foot slide must be <2mm, got " + maxSlide);
        require(maxKnee > 25.0 && maxKnee < 95.0, "Walk knee angle out of range: " + maxKnee);
        require(minStanceKnee < 20.0, "Walk mid-stance knee must straighten (<20 deg), got " + minStanceKnee);

        // Sprint at 20 Hz (authentic Minecraft tick rate!)
        CharacterAnimEngine sprintEng = new CharacterAnimEngine(CharacterProfile.STALKER, 2, Vec3d.ZERO, 0.0, 20);
        pz = 0.0;
        int sprintFlight = 0;
        double sprintMaxSlide = 0.0;
        for (int t = 0; t < 80; t++) {
            double spd = 5.55;
            pz += spd / 20.0;
            sprintEng.stepFixed(new Input(new Vec3d(0.0, 0.0, pz), new Vec3d(0.0, 0.0, spd), 0.0, 0.0,
                    true, 0.0, true, false, false, false), SurfaceSampler.FLAT, 0.05);
            CharacterAnimEngine.RenderState rs = sprintEng.sampleRenderState(1.0);
            assertFiniteAndLengths(rs.world(), "sprint20 " + t);
            if (t >= 25) {
                if (rs.telemetry().flightPhase) sprintFlight++;
                sprintMaxSlide = Math.max(sprintMaxSlide, Math.max(rs.telemetry().leftSlideMm, rs.telemetry().rightSlideMm));
            }
        }
        require(sprintFlight > 5, "Sprint at 20Hz must exhibit flight phase");
        require(sprintMaxSlide < 5.0, "Sprint foot slide must stay <5mm, got " + sprintMaxSlide);
    }

    private static void purePartialTickAndClips() {
        CharacterAnimEngine eng = new CharacterAnimEngine(CharacterProfile.STALKER, 5, Vec3d.ZERO, 0.0, 20);
        eng.playActionClip("check_watch");
        eng.stepFixed(Input.standing(Vec3d.ZERO, 0.0), SurfaceSampler.FLAT, 0.05);
        int evBefore = eng.recentEvents().size();
        double timeBefore = eng.locomotion.time;
        Vec3d h0 = eng.sampleRenderState(0.25).world().worldPos[HumanoidSkeleton.HAND_L];
        Vec3d h1 = eng.sampleRenderState(0.75).world().worldPos[HumanoidSkeleton.HAND_L];
        Vec3d h2 = eng.sampleRenderState(0.25).world().worldPos[HumanoidSkeleton.HAND_L];
        require(eng.recentEvents().size() == evBefore, "Pure render sampling must not emit events");
        require(eng.locomotion.time == timeBefore, "Pure render sampling must not advance clock");
        require(h0.dist(h2) < 1.0e-6, "Repeated partialTick sample must be identical");
        require(h0.dist(h1) > 1.0e-4, "Different partialTick must interpolate smoothly");

        // Clip event single-fire check
        AnimClip.Instance radio = new AnimClip.Instance(AnimClip.RADIO_CALL);
        List<String> fired = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            radio.step(0.05);
            for (AnimClip.FiredEvent ev : radio.firedEvents) fired.add(ev.name());
        }
        require(fired.equals(List.of("radio_ptt_press", "radio_ptt_release")),
                "Radio clip events mismatch: " + fired);
    }

    private static void rampAndHeadStabilization() {
        // Sloped ramp: rises from z=2 to z=7.5 to height 1.05m
        SurfaceSampler ramp = (x, z, refY) -> {
            if (z <= 2.0) return new SurfaceSample(0.0, Vec3d.UP);
            if (z >= 7.5) return new SurfaceSample(1.05, Vec3d.UP);
            double slope = 1.05 / 5.5;
            double h = (z - 2.0) * slope;
            Vec3d n = new Vec3d(0.0, 1.0, -slope).normalize();
            return new SurfaceSample(h, n);
        };

        CharacterAnimEngine eng = new CharacterAnimEngine(CharacterProfile.STALKER, 13, new Vec3d(0.0, 0.0, 2.0), 0.0, 60);
        double z = 2.0;
        double minClear = Double.POSITIVE_INFINITY;
        double maxKnee = 0.0;
        double maxHeadYawSin = 0.0;
        double maxHeadRollSin = 0.0;

        for (int t = 0; t < 90; t++) {
            double spd = 5.0;
            z += spd / 60.0;
            double gy = ramp.heightAt(0.0, z, 0.0);
            eng.stepFixed(new Input(new Vec3d(0.0, gy, z), new Vec3d(0.0, 0.0, spd), 0.0, 0.0,
                    true, 0.0, true, false, false, false), ramp, 1.0 / 60.0);
            CharacterAnimEngine.RenderState rs = eng.sampleRenderState(1.0);
            assertFiniteAndLengths(rs.world(), "ramp " + t);
            double clear = rs.world().worldPos[HumanoidSkeleton.PELVIS].y() - gy;
            minClear = Math.min(minClear, clear);
            maxKnee = Math.max(maxKnee, Math.max(rs.telemetry().leftKneeDeg, rs.telemetry().rightKneeDeg));
            if (t >= 30) {
                Quatd qHead = rs.world().worldRot[HumanoidSkeleton.HEAD];
                maxHeadYawSin = Math.max(maxHeadYawSin, Math.abs(qHead.rotate(Vec3d.FORWARD).x()));
                maxHeadRollSin = Math.max(maxHeadRollSin, Math.abs(qHead.rotate(Vec3d.UP).x()));
            }
        }
        require(minClear > 0.48, "Pelvis sank into uphill ramp: " + minClear);
        require(maxKnee < 112.0, "Knee over-folded on uphill ramp: " + maxKnee);
        require(maxHeadYawSin < 0.03 && maxHeadRollSin < 0.03,
                "Head wobbled during sprint: yawSin=" + maxHeadYawSin + " rollSin=" + maxHeadRollSin);
    }

    private static void downhillMicroStepRampAndStairs() {
        // 1. Grounded hysteresis contract: slopes & stairs stay grounded; jumps & 1m+ drops go airborne immediately.
        require(HumanoidLocomotion.resolveGroundedHysteresis(true, 0.0, 0.0, true, 0.0, 0.0),
                "Raw onGround=true must stay grounded");
        require(HumanoidLocomotion.resolveGroundedHysteresis(false, -0.08, -2.1, true, 0.05, 0.14),
                "FramedBlocks slope micro-step drop (14cm) must stay grounded");
        require(HumanoidLocomotion.resolveGroundedHysteresis(false, -0.15, -3.0, true, 0.12, 0.50),
                "Vanilla 0.5m stair step-down must stay grounded");
        require(!HumanoidLocomotion.resolveGroundedHysteresis(false, 0.42, 8.4, true, 0.01, 0.08),
                "Upward jump takeoff must go airborne immediately");
        require(!HumanoidLocomotion.resolveGroundedHysteresis(false, -0.10, -2.0, true, 0.05, 1.05),
                "Walking off a 1m+ cliff/ledge must go airborne immediately");
        require(!HumanoidLocomotion.resolveGroundedHysteresis(false, -0.15, -2.5, false, 0.15, 0.18),
                "Already airborne character approaching landing must remain airborne until onGround=true");

        // 2. Descending a 1:2 (26.6 deg) FramedBlocks micro-stepped ramp (8 micro-steps/block) at MC walk speed (4.32 m/s)
        SurfaceSampler microStepRamp = (x, z, refY) -> {
            double h;
            if (z <= 1.0) {
                h = 5.0;
            } else if (z >= 11.0) {
                h = 0.0;
            } else {
                // Quantize into 1/8-block (0.125m) horizontal micro-steps just like FramedBlocks slope_slab collision
                double continuous = 5.0 - (z - 1.0) * 0.5;
                h = Math.floor(continuous * 8.0) / 8.0;
            }
            // Smoothed slope normal over 0.26m span (matches WorldSurfaceSampler)
            double eps = 0.26;
            double zP = z + eps, zM = z - eps;
            double hP = zP <= 1.0 ? 5.0 : (zP >= 11.0 ? 0.0 : Math.floor((5.0 - (zP - 1.0) * 0.5) * 8.0) / 8.0);
            double hM = zM <= 1.0 ? 5.0 : (zM >= 11.0 ? 0.0 : Math.floor((5.0 - (zM - 1.0) * 0.5) * 8.0) / 8.0);
            double dhdz = (hP - hM) / (2.0 * eps);
            return new SurfaceSample(h, new Vec3d(0.0, 1.0, -dhdz).normalize());
        };

        CharacterAnimEngine eng = new CharacterAnimEngine(
                CharacterProfile.PLAYER_STALKER, 19, new Vec3d(0.0, 5.0, 1.0), 0.0, 60);
        eng.reset(new Vec3d(0.0, 5.0, 1.0), 0.0, microStepRamp);

        double z = 1.0;
        int flightTicks = 0;
        double maxFootStepJump = 0.0;
        Vec3d prevRelL = null;
        Vec3d prevRelR = null;
        for (int t = 0; t < 130; t++) {
            double spd = 4.32;
            z += spd / 60.0;
            double gy = microStepRamp.heightAt(0.0, z, 5.0);
            // Simulate realistic MC micro-drop hovering 8cm above the stepped collision every few frames
            double simPy = gy + ((t % 6 == 2 || t % 6 == 3) ? 0.08 : 0.0);
            eng.stepFixed(new Input(new Vec3d(0.0, simPy, z), new Vec3d(0.0, -2.16, spd), 0.0, 1.2,
                    true, 0.0, false, false, false, true), microStepRamp, 1.0 / 60.0);
            CharacterAnimEngine.RenderState rs = eng.sampleRenderState(1.0);
            assertFiniteAndLengths(rs.world(), "downhill " + t);
            Vec3d relL = rs.world().worldPos[HumanoidSkeleton.FOOT_L].sub(rs.rootOrigin());
            Vec3d relR = rs.world().worldPos[HumanoidSkeleton.FOOT_R].sub(rs.rootOrigin());
            if (t >= 20) {
                if (rs.telemetry().flightPhase || rs.telemetry().airborne) {
                    flightTicks++;
                }
                if (prevRelL != null) {
                    maxFootStepJump = Math.max(maxFootStepJump, Math.max(relL.dist(prevRelL), relR.dist(prevRelR)));
                }
                // At least one foot must remain forward/underneath (never both feet tucked far behind pelvis!)
                double maxFootZ = Math.max(relL.z(), relR.z());
                require(maxFootZ > -0.10,
                        "Both feet tucked behind pelvis during downhill walk at t=" + t + " relL=" + relL + " relR=" + relR);
            }
            prevRelL = relL;
            prevRelR = relR;
        }
        require(flightTicks == 0, "Downhill walk must have zero airborne/flight flickers, got " + flightTicks);
        require(maxFootStepJump < 0.11, "Downhill foot motion jumped discontinuously: maxJump=" + maxFootStepJump + "m");
    }

    private static void strafeBackpedalCrouchAndJump() {
        // Lateral strafe anti-crossover & <5mm steady slide
        CharacterAnimEngine eng = new CharacterAnimEngine(CharacterProfile.STALKER, 21, Vec3d.ZERO, 0.0, 60);
        double x = 0.0;
        double minSepX = Double.POSITIVE_INFINITY;
        double maxSlide = 0.0;
        for (int t = 0; t < 180; t++) {
            double vx = t < 90 ? 1.4 : -1.4;
            x += vx / 60.0;
            eng.stepFixed(new Input(new Vec3d(x, 0.0, 0.0), new Vec3d(vx, 0.0, 0.0), 0.0, 0.0,
                    true, 0.0, false, false, false, true), SurfaceSampler.FLAT, 1.0 / 60.0);
            CharacterAnimEngine.RenderState rs = eng.sampleRenderState(1.0);
            assertFiniteAndLengths(rs.world(), "strafe " + t);
            double sep = rs.world().worldPos[HumanoidSkeleton.FOOT_L].x() - rs.world().worldPos[HumanoidSkeleton.FOOT_R].x();
            minSepX = Math.min(minSepX, sep);
            if ((t >= 35 && t < 88) || (t >= 130 && t < 178)) {
                maxSlide = Math.max(maxSlide, Math.max(rs.telemetry().leftSlideMm, rs.telemetry().rightSlideMm));
            }
        }
        require(minSepX > 0.14, "Feet crossed during lateral strafe: minSepX=" + minSepX);
        require(maxSlide < 5.0, "Lateral strafe foot slide >5mm: " + maxSlide);

        // Crouch drops pelvis & keeps head level
        CharacterAnimEngine crouchEng = new CharacterAnimEngine(CharacterProfile.STALKER, 23, Vec3d.ZERO, 0.0, 60);
        double standY = crouchEng.sampleRenderState(1.0).world().worldPos[HumanoidSkeleton.PELVIS].y();
        for (int t = 0; t < 90; t++) {
            crouchEng.stepFixed(new Input(Vec3d.ZERO, Vec3d.ZERO, 0.0, 0.0,
                    true, 0.0, false, true, false, false), SurfaceSampler.FLAT, 1.0 / 60.0);
        }
        CharacterAnimEngine.RenderState crouched = crouchEng.sampleRenderState(1.0);
        double drop = standY - crouched.world().worldPos[HumanoidSkeleton.PELVIS].y();
        require(drop > 0.14 && drop < 0.25, "Crouch pelvis drop expected 14..25cm, got " + (drop * 100.0));
        require(Math.abs(crouched.world().worldRot[HumanoidSkeleton.HEAD].rotate(Vec3d.FORWARD).y()) < 0.06,
                "Crouch head must remain level on horizon");

        // Jump + landing shock absorption
        CharacterAnimEngine jumpEng = new CharacterAnimEngine(CharacterProfile.STALKER, 24, Vec3d.ZERO, 0.0, 60);
        double y = 0.0, vy = 0.0;
        boolean grounded = true;
        double maxDip = 0.0;
        for (int t = 0; t < 120; t++) {
            if (t == 10) {
                vy = 6.35;
                grounded = false;
            }
            double landingSpeed = 0.0;
            if (!grounded) {
                vy -= 18.5 / 60.0;
                y += vy / 60.0;
                if (y <= 0.0) {
                    landingSpeed = vy;
                    y = 0.0;
                    vy = 0.0;
                    grounded = true;
                }
            }
            jumpEng.stepFixed(new Input(new Vec3d(0.0, y, 0.0), new Vec3d(0.0, vy, 0.0), 0.0, 0.0,
                    grounded, landingSpeed, false, false, false, false), SurfaceSampler.FLAT, 1.0 / 60.0);
            maxDip = Math.max(maxDip, jumpEng.sampleRenderState(1.0).telemetry().landingDip);
        }
        require(maxDip > 0.05, "Jump landing must trigger weighted shock absorption, got " + maxDip);
    }

    private static void weaponLayersAndRecoil() {
        CharacterAnimEngine lowEng = new CharacterAnimEngine(CharacterProfile.STALKER, 24, Vec3d.ZERO, 0.0, 60);
        lowEng.setPostureClip("low_ready");
        for (int t = 0; t < 60; t++) {
            lowEng.stepFixed(new Input(Vec3d.ZERO, Vec3d.ZERO, 0.0, 0.0,
                    true, 0.0, false, false, false, true), SurfaceSampler.FLAT, 1.0 / 60.0);
        }
        WorldTransforms lw = lowEng.sampleRenderState(1.0).world();
        Vec3d lGrip = lw.worldPos[HumanoidSkeleton.HAND_R].add(lw.worldRot[HumanoidSkeleton.HAND_R].rotate(new Vec3d(0.005, -0.050, 0.032)));
        Vec3d lSupp = lw.worldPos[HumanoidSkeleton.HAND_L].add(lw.worldRot[HumanoidSkeleton.HAND_L].rotate(new Vec3d(-0.010, -0.045, 0.028)));
        Vec3d lDir = lSupp.sub(lGrip).normalize();
        double lDist = lSupp.dist(lGrip);
        require(lDir.z() > 0.70 && lDir.y() < -0.15 && lDist >= 0.22 && lDist <= 0.36,
                "LOW_READY barrel must aim forward-down (z>0.70, y<-0.15, dist 22..36cm), got dir=" + lDir + " dist=" + lDist);

        CharacterAnimEngine eng = new CharacterAnimEngine(CharacterProfile.STALKER, 25, Vec3d.ZERO, 0.0, 60);
        eng.setPostureClip("low_ready");
        double z = 0.0;
        for (int t = 0; t < 80; t++) {
            z += 5.55 / 60.0;
            eng.stepFixed(new Input(new Vec3d(0.0, 0.0, z), new Vec3d(0.0, 0.0, 5.55), 0.0, 0.0,
                    true, 0.0, true, false, false, false), SurfaceSampler.FLAT, 1.0 / 60.0);
        }
        require(eng.sampleRenderState(1.0).tacSprintWeight() > 0.7, "low_ready + sprint must auto-blend tac_sprint");

        eng.setPostureClip("ads");
        for (int t = 0; t < 60; t++) {
            eng.stepFixed(new Input(new Vec3d(0.0, 0.0, z), Vec3d.ZERO, 0.0, 0.0,
                    true, 0.0, false, false, false, true), SurfaceSampler.FLAT, 1.0 / 60.0);
        }
        CharacterAnimEngine.RenderState ads = eng.sampleRenderState(1.0);
        WorldTransforms aw = ads.world();
        Vec3d aGrip = aw.worldPos[HumanoidSkeleton.HAND_R].add(aw.worldRot[HumanoidSkeleton.HAND_R].rotate(new Vec3d(0.005, -0.050, 0.032)));
        Vec3d aSupp = aw.worldPos[HumanoidSkeleton.HAND_L].add(aw.worldRot[HumanoidSkeleton.HAND_L].rotate(new Vec3d(-0.010, -0.045, 0.028)));
        Vec3d barrel = aSupp.sub(aGrip).normalize();
        double aDist = aSupp.dist(aGrip);
        require(barrel.z() > 0.98 && Math.abs(barrel.y()) < 0.10 && aDist >= 0.22 && aDist <= 0.35,
                "ADS barrel must aim level straight forward (z>0.98, |y|<0.10, dist 22..35cm), got dir=" + barrel + " dist=" + aDist);

        double handYBefore = ads.world().worldPos[HumanoidSkeleton.HAND_L].y();
        eng.triggerRecoil(1.0);
        double maxLift = 0.0;
        for (int t = 0; t < 45; t++) {
            eng.stepFixed(new Input(new Vec3d(0.0, 0.0, z), Vec3d.ZERO, 0.0, 0.0,
                    true, 0.0, false, false, false, true), SurfaceSampler.FLAT, 1.0 / 60.0);
            maxLift = Math.max(maxLift, eng.sampleRenderState(1.0).world().worldPos[HumanoidSkeleton.HAND_L].y() - handYBefore);
        }
        require(maxLift > 0.015, "Recoil impulse must kick hands visibly");
    }

    private static void watchInspectOverlay() {
        CharacterAnimEngine base = new CharacterAnimEngine(CharacterProfile.STALKER, 15, Vec3d.ZERO, 0.0, 20);
        CharacterAnimEngine watch = new CharacterAnimEngine(CharacterProfile.STALKER, 15, Vec3d.ZERO, 0.0, 20);
        watch.setWatchInspectWeight(1.0);
        double z = 0.0;
        for (int t = 0; t < 40; t++) {
            z += 1.55 * 0.05;
            Input in = new Input(new Vec3d(0.0, 0.0, z), new Vec3d(0.0, 0.0, 1.55), 0.0, 0.0,
                    true, 0.0, false, false, false, false);
            base.stepFixed(in, SurfaceSampler.FLAT, 0.05);
            watch.stepFixed(in, SurfaceSampler.FLAT, 0.05);
        }
        WorldTransforms wb = base.sampleRenderState(1.0).world();
        WorldTransforms ww = watch.sampleRenderState(1.0).world();
        assertFiniteAndLengths(ww, "watch_inspect");
        require(wb.worldPos[HumanoidSkeleton.FOOT_L].dist(ww.worldPos[HumanoidSkeleton.FOOT_L]) < 1.0e-5,
                "Watch inspection must preserve 22-bone leg locomotion");
        require(ww.worldPos[HumanoidSkeleton.HAND_L].y() > wb.worldPos[HumanoidSkeleton.HAND_L].y() + 0.25,
                "Watch inspection must raise left wrist cleanly to reading height");
    }

    private static void minecraftSpeedsAndFirstPersonClearance() {
        // 1. EXACT 1:1 POLYGON EQUIVALENCE PROOF:
        //    - MC Walk (4.32 m/s, PLAYER_STALKER) MUST match Polygon Walk (1.55 m/s, STALKER) across ALL 22 bones!
        //    - MC Sprint (5.61 m/s, PLAYER_STALKER) MUST match Polygon Jog / Лёгкий бег (3.25 m/s, STALKER) across ALL 22 bones!
        //    - MC Strafe (4.32 m/s, PLAYER_STALKER) MUST match Polygon Strafe (1.395 m/s, STALKER) across ALL 22 bones!
        assertExactPolygonParity("idle",   0.0,  0.0,  false, false, false, 0.0,   0.0,   false, false, false);
        assertExactPolygonParity("walk",   4.32, 0.0,  false, false, true,  1.55,  0.0,   false, false, true);
        assertExactPolygonParity("jog",    5.61, 0.0,  true,  false, false, 3.25,  0.0,   false, false, false);
        assertExactPolygonParity("strafe", 0.0,  4.32, false, false, true,  0.0,   1.395, false, false, true);
        assertExactPolygonParity("back",  -3.55, 0.0,  false, false, true, -1.271, 0.0,   false, false, true);
        assertExactPolygonParity("crouch", 1.30, 0.0,  false, true,  true,  1.05,  0.0,   false, true,  true);

        // 2. Minecraft normal W-walk (4.32 m/s -> Polygon 1.55 m/s): exact Polygon walk cadence & zero flight!
        CharacterAnimEngine walkEng = new CharacterAnimEngine(CharacterProfile.PLAYER_STALKER, 41, Vec3d.ZERO, 0.0, 60);
        double pz = 0.0;
        int walkFlight = 0;
        double maxWalkSlide = 0.0;
        double maxWalkRunBlend = 0.0;
        double minHandRelZ = Double.POSITIVE_INFINITY, maxHandRelZ = Double.NEGATIVE_INFINITY;
        double avgWalkCadence = 0.0;
        int walkCount = 0;
        for (int t = 0; t < 180; t++) {
            double spd = 4.32;
            pz += spd / 60.0;
            walkEng.stepFixed(new Input(new Vec3d(0.0, 0.0, pz), new Vec3d(0.0, 0.0, spd), 0.0, 0.0,
                    true, 0.0, false, false, false, true), SurfaceSampler.FLAT, 1.0 / 60.0);
            CharacterAnimEngine.RenderState rs = walkEng.sampleRenderState(1.0);
            assertFiniteAndLengths(rs.world(), "mc_walk " + t);
            if (t >= 60) {
                if (rs.telemetry().flightPhase) walkFlight++;
                maxWalkSlide = Math.max(maxWalkSlide, Math.max(rs.telemetry().leftSlideMm, rs.telemetry().rightSlideMm));
                maxWalkRunBlend = Math.max(maxWalkRunBlend, rs.telemetry().runBlend);
                double relZ = rs.world().worldPos[HumanoidSkeleton.HAND_L].z() - pz;
                minHandRelZ = Math.min(minHandRelZ, relZ);
                maxHandRelZ = Math.max(maxHandRelZ, relZ);
                avgWalkCadence += rs.telemetry().cadenceSpm;
                walkCount++;
            }
        }
        avgWalkCadence /= Math.max(1, walkCount);
        require(walkFlight == 0, "MC 4.32 m/s normal walk must have zero flight ticks, got " + walkFlight);
        require(maxWalkRunBlend < 0.05, "MC 4.32 m/s normal walk must stay pure walk (runBlend=0), got " + maxWalkRunBlend);
        require(maxWalkSlide < 4.0, "MC 4.32 m/s walk slide must stay <4mm, got " + maxWalkSlide);
        require(avgWalkCadence >= 155.0 && avgWalkCadence <= 190.0, "MC 4.32 m/s walk cadence must match Polygon (~172 spm), got " + avgWalkCadence);
        require(maxHandRelZ - minHandRelZ > 0.25, "Walk arm swing must match Polygon (>25cm), got " + (maxHandRelZ - minHandRelZ));

        // 3. Minecraft Sprint (4.55 m/s turning & 5.61 m/s full -> Polygon 3.25 m/s Лёгкий бег): exact athletic run!
        CharacterAnimEngine sprintEng = new CharacterAnimEngine(CharacterProfile.PLAYER_STALKER, 42, Vec3d.ZERO, 0.0, 60);
        pz = 0.0;
        double maxSprintSlide = 0.0;
        double minSprintFwdY = Double.POSITIVE_INFINITY;
        double minSprintHandZ = Double.POSITIVE_INFINITY, maxSprintHandZ = Double.NEGATIVE_INFINITY;
        double minSprintPelvisY = Double.POSITIVE_INFINITY, maxSprintPelvisY = Double.NEGATIVE_INFINITY;
        double avgSprintCadence = 0.0;
        int sprintCount = 0;
        for (int t = 0; t < 180; t++) {
            double spd = t < 90 ? 4.55 : 5.61;
            pz += spd / 60.0;
            sprintEng.stepFixed(new Input(new Vec3d(0.0, 0.0, pz), new Vec3d(0.0, 0.0, spd), 0.0, 0.0,
                    true, 0.0, true, false, false, false), SurfaceSampler.FLAT, 1.0 / 60.0);
            CharacterAnimEngine.RenderState rs = sprintEng.sampleRenderState(1.0);
            assertFiniteAndLengths(rs.world(), "mc_sprint " + t);
            if (t == 85) {
                require(rs.telemetry().runBlend > 0.90, "4.55 m/s turning sprint must reach full runBlend, got " + rs.telemetry().runBlend);
            }
            if (t >= 110) {
                maxSprintSlide = Math.max(maxSprintSlide, Math.max(rs.telemetry().leftSlideMm, rs.telemetry().rightSlideMm));
                minSprintFwdY = Math.min(minSprintFwdY, rs.world().worldRot[HumanoidSkeleton.CHEST].rotate(Vec3d.FORWARD).y());
                double relZ = rs.world().worldPos[HumanoidSkeleton.HAND_L].z() - pz;
                minSprintHandZ = Math.min(minSprintHandZ, relZ);
                maxSprintHandZ = Math.max(maxSprintHandZ, relZ);
                double py = rs.world().worldPos[HumanoidSkeleton.PELVIS].y();
                minSprintPelvisY = Math.min(minSprintPelvisY, py);
                maxSprintPelvisY = Math.max(maxSprintPelvisY, py);
                avgSprintCadence += rs.telemetry().cadenceSpm;
                sprintCount++;
            }
        }
        avgSprintCadence /= Math.max(1, sprintCount);
        require(maxSprintSlide < 5.0, "MC 5.61 m/s sprint slide must stay <5mm, got " + maxSprintSlide);
        require(avgSprintCadence >= 215.0 && avgSprintCadence <= 260.0, "MC 5.61 m/s sprint cadence must match Polygon Лёгкий бег (~238 spm), got " + avgSprintCadence);
        require(minSprintFwdY < -0.18 && minSprintFwdY > -0.45, "Sprint forward lean must match Polygon (10..26 deg), got fwdY=" + minSprintFwdY);
        require(maxSprintHandZ - minSprintHandZ > 0.34, "Sprint arm pump must match Polygon (>34cm), got " + (maxSprintHandZ - minSprintHandZ));
        require(maxSprintPelvisY - minSprintPelvisY > 0.055, "Sprint pelvis bounce must match Polygon (>5.5cm), got " + (maxSprintPelvisY - minSprintPelvisY));

        // 4. First-Person Bodycam (Arma/Bodycam FPM): strong camera clearance + unobstructed legs/boots + live flank arms!
        double[][] cases = {
                {0.0, 0.0, 0.0, 1.62, 0.25},  // standing
                {4.32, 0.0, 0.0, 1.62, 0.25}, // walking
                {5.61, 1.0, 0.0, 1.62, 0.25}, // sprinting
                {1.30, 0.0, 1.0, 1.27, 0.27}, // crouch-walking
        };
        int[] upperBones = {
                HumanoidSkeleton.CHEST, HumanoidSkeleton.NECK,
                HumanoidSkeleton.UPPER_ARM_L, HumanoidSkeleton.FOREARM_L, HumanoidSkeleton.HAND_L,
                HumanoidSkeleton.UPPER_ARM_R, HumanoidSkeleton.FOREARM_R, HumanoidSkeleton.HAND_R
        };
        for (double[] c : cases) {
            double spd = c[0];
            boolean spr = c[1] > 0.5;
            boolean cr = c[2] > 0.5;
            double eyeY = c[3];
            double fpmBack = c[4];
            CharacterAnimEngine fpmEng = new CharacterAnimEngine(CharacterProfile.PLAYER_STALKER, 43, Vec3d.ZERO, 0.0, 60);
            fpmEng.setFirstPersonMode(true);
            double z = 0.0;
            double maxFootAheadDeg = Double.NEGATIVE_INFINITY;
            double minFpmHandZ = Double.POSITIVE_INFINITY, maxFpmHandZ = Double.NEGATIVE_INFINITY;
            for (int t = 0; t < 140; t++) {
                z += spd / 60.0;
                fpmEng.stepFixed(new Input(new Vec3d(0.0, 0.0, z), new Vec3d(0.0, 0.0, spd), 0.0, 1.25,
                        true, 0.0, spr, cr, false, !spr), SurfaceSampler.FLAT, 1.0 / 60.0);
                if (t >= 55) {
                    CharacterAnimEngine.RenderState rs = fpmEng.sampleFirstPersonBodyState(1.0);
                    CharacterAnimEngine.RenderState rs3 = fpmEng.sampleRenderState(1.0);
                    for (int b = 1; b < HumanoidSkeleton.BONE_COUNT; b++) {
                        double diff1p3p = rs.world().worldPos[b].dist(rs3.world().worldPos[b]) * 1000.0;
                        require(diff1p3p < 0.01, "FPM 1P body must match 3P Polygon pose 1:1, bone " + b + " diff=" + diff1p3p + "mm");
                    }
                    double extraBack = CharacterAnimEngine.firstPersonExtraBack(rs.telemetry().sprintBlend, rs.telemetry().crouchBlend);
                    double totalBack = fpmBack + extraBack;
                    Vec3d eye = new Vec3d(0.0, eyeY, z);
                    double minEyeDist = cr ? 0.23 : 0.30;
                    for (int b : upperBones) {
                        Vec3d bp = rs.world().worldPos[b];
                        Vec3d camRel = new Vec3d(bp.x(), bp.y(), bp.z() - totalBack);
                        double dist = camRel.dist(eye);
                        require(dist >= minEyeDist, "FPM Bodycam bone " + b + " too close to eye (" + dist + "m) at spd=" + spd + " crouch=" + cr);
                    }
                    double maxHandY = Math.max(
                            rs.world().worldPos[HumanoidSkeleton.HAND_L].y(),
                            rs.world().worldPos[HumanoidSkeleton.HAND_R].y());
                    require(maxHandY <= eyeY - 0.42, "FPM Bodycam wrists rose too high toward lens: handY=" + maxHandY + " eyeY=" + eyeY);

                    double handRelZ = rs.world().worldPos[HumanoidSkeleton.HAND_L].z() - z;
                    minFpmHandZ = Math.min(minFpmHandZ, handRelZ);
                    maxFpmHandZ = Math.max(maxFpmHandZ, handRelZ);

                    double chestFrontZ = rs.world().worldPos[HumanoidSkeleton.NECK].z() - totalBack + 2.0 * HumanoidSkeleton.MC_PX - z;
                    double chestAngle = Math.toDegrees(Math.atan2(chestFrontZ, Math.max(0.08, eyeY - rs.world().worldPos[HumanoidSkeleton.NECK].y())));
                    double frontFootZ = Math.max(
                            rs.world().worldPos[HumanoidSkeleton.FOOT_L].z(),
                            rs.world().worldPos[HumanoidSkeleton.FOOT_R].z()) - totalBack + 2.0 * HumanoidSkeleton.MC_PX - z;
                    double footAngle = Math.toDegrees(Math.atan2(frontFootZ, eyeY));
                    maxFootAheadDeg = Math.max(maxFootAheadDeg, footAngle - chestAngle);
                }
            }
            if (spd >= 4.0) {
                require(maxFootAheadDeg > 22.0, "FPM Bodycam legs/feet must have wide unobstructed view ahead of chest (>22 deg), got " + maxFootAheadDeg);
                require(maxFpmHandZ - minFpmHandZ > 0.25, "FPM Bodycam must preserve full Polygon arm swing (>25cm), got " + (maxFpmHandZ - minFpmHandZ));
            }
        }
    }

    private static void assertExactPolygonParity(String label,
                                                 double mcVz, double mcVx, boolean mcSprint, boolean mcCrouch, boolean mcStrafe,
                                                 double polyVz, double polyVx, boolean polySprint, boolean polyCrouch, boolean polyStrafe) {
        CharacterAnimEngine mcEng = new CharacterAnimEngine(CharacterProfile.PLAYER_STALKER, 55, Vec3d.ZERO, 0.0, 60);
        CharacterAnimEngine polyEng = new CharacterAnimEngine(CharacterProfile.STALKER, 55, Vec3d.ZERO, 0.0, 60);
        double mx = 0.0, mz = 0.0, px = 0.0, pz = 0.0;
        double maxBoneDiffMm = 0.0;
        for (int t = 0; t < 150; t++) {
            mx += mcVx / 60.0; mz += mcVz / 60.0;
            px += polyVx / 60.0; pz += polyVz / 60.0;
            mcEng.stepFixed(new Input(new Vec3d(mx, 0.0, mz), new Vec3d(mcVx, 0.0, mcVz), 0.0, 0.0,
                    true, 0.0, mcSprint, mcCrouch, false, mcStrafe), SurfaceSampler.FLAT, 1.0 / 60.0);
            polyEng.stepFixed(new Input(new Vec3d(px, 0.0, pz), new Vec3d(polyVx, 0.0, polyVz), 0.0, 0.0,
                    true, 0.0, polySprint, polyCrouch, false, polyStrafe), SurfaceSampler.FLAT, 1.0 / 60.0);
            if (t >= 60) {
                CharacterAnimEngine.RenderState rMc = mcEng.sampleRenderState(1.0);
                CharacterAnimEngine.RenderState rPoly = polyEng.sampleRenderState(1.0);
                for (int b = 1; b < HumanoidSkeleton.BONE_COUNT; b++) {
                    Vec3d dMc = rMc.world().worldPos[b].sub(rMc.rootOrigin());
                    Vec3d dPoly = rPoly.world().worldPos[b].sub(rPoly.rootOrigin());
                    maxBoneDiffMm = Math.max(maxBoneDiffMm, dMc.dist(dPoly) * 1000.0);
                }
            }
        }
        require(maxBoneDiffMm < 1.0, "MC " + label + " must match Polygon 1:1 (<1mm across all 22 bones), got " + maxBoneDiffMm + "mm");
    }

    private static void npcCorpseLootingAndInterrupt() {
        CharacterAnimEngine eng = new CharacterAnimEngine(CharacterProfile.STALKER, 31, Vec3d.ZERO, 0.0, 60);
        eng.setPostureClip("low_ready");

        AnimClip.CorpsePlacement place = AnimClip.computeCorpsePlacementForLooter(Vec3d.ZERO, 0.0, 1.32);
        WorldTransforms corpse = AnimClip.buildFallenNpcWorld(place.pos(), place.yaw(), SurfaceSampler.FLAT);
        Vec3d chestTop = corpse.worldPos[HumanoidSkeleton.CHEST].add(new Vec3d(0.0, 0.12, 0.0));

        double minHandDist = Double.POSITIVE_INFINITY;
        double maxLiftY = Double.NEGATIVE_INFINITY;
        double minHandSep = Double.POSITIVE_INFINITY;
        boolean sawScan = false;
        boolean sawSlung = false;
        Set<String> clipEvents = new HashSet<>();

        for (int t = 0; t < 270; t++) {
            eng.stepFixed(new Input(Vec3d.ZERO, Vec3d.ZERO, 0.0, 0.0,
                    true, 0.0, false, false, true, false), SurfaceSampler.FLAT, 1.0 / 60.0);
            CharacterAnimEngine.RenderState rs = eng.sampleRenderState(1.0);
            assertFiniteAndLengths(rs.world(), "loot " + t);
            for (CharacterAnimEngine.LoggedEvent ev : eng.recentEvents()) {
                if ("clip".equals(ev.kind())) clipEvents.add(ev.name());
            }
            if (t >= 45) {
                double kneeRY = rs.world().worldPos[HumanoidSkeleton.SHIN_R].y();
                require(kneeRY > 0.08 && kneeRY < 0.16, "Right knee must kneel cleanly on ground, got y=" + kneeRY);

                Vec3d tipL = rs.world().worldPos[HumanoidSkeleton.HAND_L]
                        .add(rs.world().worldRot[HumanoidSkeleton.HAND_L].rotate(new Vec3d(0.0, -0.07, 0.0)));
                Vec3d tipR = rs.world().worldPos[HumanoidSkeleton.HAND_R]
                        .add(rs.world().worldRot[HumanoidSkeleton.HAND_R].rotate(new Vec3d(0.0, -0.07, 0.0)));
                minHandDist = Math.min(minHandDist, tipR.dist(chestTop));
                maxLiftY = Math.max(maxLiftY, tipR.y());
                minHandSep = Math.min(minHandSep, tipL.dist(tipR));

                Vec3d headFwd = rs.world().worldRot[HumanoidSkeleton.HEAD].rotate(Vec3d.FORWARD);
                if (headFwd.y() > 0.10 && Math.abs(headFwd.x()) > 0.40) sawScan = true;
                if (rs.rifleSlung()) sawSlung = true;
            }
        }
        require(minHandDist < 0.18, "Looting hand must reach corpse chest rig (<18cm), got " + minHandDist);
        require(maxLiftY > 0.60, "Looting hand must lift item to own pouch (>0.60m), got " + maxLiftY);
        require(minHandSep > 0.08, "Looting hands must not overlap, minSep=" + minHandSep);
        require(sawScan, "Looting cycle must include perimeter scan look-around");
        require(sawSlung, "Rifle must sling onto back during corpse looting");
        for (String name : new String[]{"loot_pat_chest", "loot_grab_item", "loot_stow_item",
                "loot_scan_around", "loot_search_pocket", "loot_cycle_done"}) {
            require(clipEvents.contains(name), "Missing looting event: " + name);
        }

        // Combat interrupt: moving immediately cancels looting and unslings rifle
        double z = 0.0;
        for (int t = 0; t < 60; t++) {
            z += 2.2 / 60.0;
            eng.stepFixed(new Input(new Vec3d(0.0, 0.0, z), new Vec3d(0.0, 0.0, 2.2), 0.0, 0.0,
                    true, 0.0, false, false, true, false), SurfaceSampler.FLAT, 1.0 / 60.0);
        }
        CharacterAnimEngine.RenderState after = eng.sampleRenderState(1.0);
        require(!after.isLooting() && !after.rifleSlung(), "Movement must cancel looting and unsling weapon");
        require(after.world().worldPos[HumanoidSkeleton.PELVIS].y() > 0.58, "NPC must stand back up after interrupt");
    }

    private static void traderSocialPosturesAndTurnInPlace() {
        // 1. Distinct 22-bone silhouettes: Trader (STALKER + trader_idle) vs Fence (HEAVY + fence_idle)
        CharacterAnimEngine trader = new CharacterAnimEngine(CharacterProfile.STALKER, 61, Vec3d.ZERO, 0.0, 60);
        CharacterAnimEngine fence = new CharacterAnimEngine(CharacterProfile.HEAVY, 61, Vec3d.ZERO, 0.0, 60);
        trader.setPostureClip("trader_idle");
        fence.setPostureClip("fence_idle");
        for (int t = 0; t < 60; t++) {
            trader.stepFixed(Input.standing(Vec3d.ZERO, 0.0), SurfaceSampler.FLAT, 1.0 / 60.0);
            fence.stepFixed(Input.standing(Vec3d.ZERO, 0.0), SurfaceSampler.FLAT, 1.0 / 60.0);
        }
        WorldTransforms tw = trader.sampleRenderState(1.0).world();
        WorldTransforms fw = fence.sampleRenderState(1.0).world();
        assertFiniteAndLengths(tw, "trader_idle");
        assertFiniteAndLengths(fw, "fence_idle");
        double traderChestFwdY = tw.worldRot[HumanoidSkeleton.CHEST].rotate(Vec3d.FORWARD).y();
        double fenceChestFwdY = fw.worldRot[HumanoidSkeleton.CHEST].rotate(Vec3d.FORWARD).y();
        require(fenceChestFwdY < traderChestFwdY - 0.05,
                "Fence must lean further hunched than Trader: fenceFwdY=" + fenceChestFwdY + " traderFwdY=" + traderChestFwdY);

        // Verify hands clear torso chest armor on all social posture clips (no clipping through chest box!)
        for (String clipId : new String[]{"trader_idle", "trader_trading", "fence_idle", "fence_trading",
                "trader_inspect_gear", "fence_inspect_gear", "npc_survey_room", "npc_adjust_posture", "informant_idle"}) {
            CharacterAnimEngine eng = new CharacterAnimEngine(
                    clipId.startsWith("fence") ? CharacterProfile.HEAVY
                            : (clipId.equals("informant_idle") ? CharacterProfile.CAUTIOUS : CharacterProfile.STALKER),
                    62, Vec3d.ZERO, 0.0, 60);
            eng.setPostureClip(clipId);
            for (int t = 0; t < 180; t++) {
                eng.stepFixed(Input.standing(Vec3d.ZERO, 0.0), SurfaceSampler.FLAT, 1.0 / 60.0);
                WorldTransforms w = eng.sampleRenderState(1.0).world();
                assertFiniteAndLengths(w, clipId + " " + t);
                if (t >= 45) {
                    Vec3d chest = w.worldPos[HumanoidSkeleton.CHEST];
                    Vec3d handL = w.worldPos[HumanoidSkeleton.HAND_L];
                    Vec3d handR = w.worldPos[HumanoidSkeleton.HAND_R];
                    // Hand must stay either outside torso width (|x|>0.19) or forward of chest surface (z>0.17)
                    require(Math.abs(handL.x() - chest.x()) > 0.19 || (handL.z() - chest.z()) > 0.17,
                            clipId + ": left hand clipped into torso at t=" + t + " rel=" + handL.sub(chest));
                    require(Math.abs(handR.x() - chest.x()) > 0.19 || (handR.z() - chest.z()) > 0.17,
                            clipId + ": right hand clipped into torso at t=" + t + " rel=" + handR.sub(chest));
                }
            }
        }

        // 2. Decoupled glance vs engaged 2-Bone IK turn-in-place
        CharacterAnimEngine baseNpc = new CharacterAnimEngine(CharacterProfile.STALKER, 63, Vec3d.ZERO, 0.0, 60);
        baseNpc.setPostureClip("trader_idle");
        baseNpc.setStationaryFacing(true, 0.0, 12.0);
        for (int t = 0; t < 60; t++) {
            // Glance 34 deg left while body stays anchored at homeYaw=0
            baseNpc.stepFixed(Input.standing(Vec3d.ZERO, 0.60), SurfaceSampler.FLAT, 1.0 / 60.0);
        }
        require(Math.abs(baseNpc.locomotion.bodyYaw) < 0.05,
                "GLANCE must keep trader body anchored at homeYaw=0, got " + baseNpc.locomotion.bodyYaw);
        Vec3d glanceHeadFwd = baseNpc.sampleRenderState(1.0).world().worldRot[HumanoidSkeleton.HEAD].rotate(Vec3d.FORWARD);
        require(glanceHeadFwd.x() > 0.45, "GLANCE must turn head smoothly toward passerby, headFwd=" + glanceHeadFwd);

        // Engage player at +90 deg left -> body must smoothly turn with real 2-Bone IK stepping!
        double targetYaw = Math.PI * 0.5;
        baseNpc.setStationaryFacing(true, targetYaw, 16.0);
        boolean sawFootLift = false;
        for (int t = 0; t < 120; t++) {
            baseNpc.stepFixed(Input.standing(Vec3d.ZERO, targetYaw), SurfaceSampler.FLAT, 1.0 / 60.0);
            assertFiniteAndLengths(baseNpc.sampleRenderState(1.0).world(), "trader_turn " + t);
            if (baseNpc.locomotion.leftFoot.liftHeight > 0.03 || baseNpc.locomotion.rightFoot.liftHeight > 0.03) {
                sawFootLift = true;
            }
        }
        require(sawFootLift, "90-degree engaged trader turn must trigger real 2-Bone IK pivot steps");
        require(Math.abs(AnimMath.angleDelta(baseNpc.locomotion.bodyYaw, targetYaw)) < 0.12,
                "Trader body must finish facing customer at +90 deg, got " + baseNpc.locomotion.bodyYaw);

        // 3. Additive one-shot gestures preserve eye-locked gaze + smooth interruption
        double baseHeadFwdY = baseNpc.sampleRenderState(1.0).world().worldRot[HumanoidSkeleton.HEAD].rotate(Vec3d.FORWARD).y();
        double baseHandRY = baseNpc.sampleRenderState(1.0).world().worldPos[HumanoidSkeleton.HAND_R].y();
        baseNpc.playActionClip("npc_greet_nod");
        double minHeadFwdY = baseHeadFwdY;
        double maxHandRY = baseHandRY;
        for (int t = 0; t < 35; t++) {
            baseNpc.stepFixed(Input.standing(Vec3d.ZERO, targetYaw), SurfaceSampler.FLAT, 1.0 / 60.0);
            WorldTransforms gw = baseNpc.sampleRenderState(1.0).world();
            assertFiniteAndLengths(gw, "greet_nod " + t);
            Vec3d hf = gw.worldRot[HumanoidSkeleton.HEAD].rotate(Vec3d.FORWARD);
            minHeadFwdY = Math.min(minHeadFwdY, hf.y());
            maxHandRY = Math.max(maxHandRY, gw.worldPos[HumanoidSkeleton.HAND_R].y());
            // Head must stay facing customer (+X direction at yaw=+90 deg), never snapping back to +Z!
            require(hf.x() > 0.85, "Additive greet_nod lost eye-lock on +90deg customer: hf=" + hf);
        }
        require(baseHeadFwdY - minHeadFwdY > 0.15, "greet_nod must produce readable chin dip, got " + (baseHeadFwdY - minHeadFwdY));
        require(maxHandRY - baseHandRY > 0.04, "greet_nod must raise right hand visibly, got " + (maxHandRY - baseHandRY));

        // Interrupt mid-gesture with trade_open and deal_complete
        baseNpc.playActionClip("npc_trade_open");
        for (int t = 0; t < 20; t++) {
            baseNpc.stepFixed(Input.standing(Vec3d.ZERO, targetYaw), SurfaceSampler.FLAT, 1.0 / 60.0);
            assertFiniteAndLengths(baseNpc.sampleRenderState(1.0).world(), "trade_open " + t);
        }
        baseNpc.playActionClip("npc_deal_complete");
        for (int t = 0; t < 95; t++) {
            baseNpc.stepFixed(Input.standing(Vec3d.ZERO, targetYaw), SurfaceSampler.FLAT, 1.0 / 60.0);
            assertFiniteAndLengths(baseNpc.sampleRenderState(1.0).world(), "deal_complete " + t);
        }
    }

    private static void dqsRigidHelmetInvariance() {
        // Verify rigid head binding in DQS preserves exact distance between helmet crown and gas mask filter
        // even under extreme world coordinates (X=50000) and deep crouch/loot torso lean!
        Vec3d farOrigin = new Vec3d(50000.5, 64.0, -32000.25);
        CharacterAnimEngine eng = new CharacterAnimEngine(CharacterProfile.HEAVY, 9, farOrigin, 0.8, 20);
        for (int t = 0; t < 40; t++) {
            eng.stepFixed(new Input(farOrigin, Vec3d.ZERO, 0.8, 0.0,
                    true, 0.0, false, true, false, false),
                    (x, z, refY) -> new SurfaceSample(64.0, Vec3d.UP), 0.05);
        }
        WorldTransforms w = eng.sampleRenderState(1.0).world();
        float[] real = new float[HumanoidSkeleton.BONE_COUNT * 4];
        float[] dual = new float[HumanoidSkeleton.BONE_COUNT * 4];
        w.fillRelativeDualQuaternions(farOrigin.x(), farOrigin.y(), farOrigin.z(), real, dual);

        float crownY = (float) (32.0 * HumanoidSkeleton.MC_PX);
        float filterY = (float) (23.0 * HumanoidSkeleton.MC_PX); // below neck line, where old blend stretched filter!
        float filterZ = (float) (5.2 * HumanoidSkeleton.MC_PX);
        float bindDist = (float) Math.hypot(crownY - filterY, filterZ);

        float[] outP = new float[6];
        float[] outN = new float[6];
        HumanoidSkeleton.skinVertexDqs(0.0F, crownY, 0.0F, 0.0F, 1.0F, 0.0F,
                HumanoidSkeleton.HEAD, HumanoidSkeleton.HEAD, 1.0F, 0.0F, real, dual, outP, 0, outN, 0);
        HumanoidSkeleton.skinVertexDqs(0.0F, filterY, filterZ, 0.0F, 0.0F, 1.0F,
                HumanoidSkeleton.HEAD, HumanoidSkeleton.HEAD, 1.0F, 0.0F, real, dual, outP, 3, outN, 3);

        float dx = outP[0] - outP[3], dy = outP[1] - outP[4], dz = outP[2] - outP[5];
        float skinnedDist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        require(Math.abs(skinnedDist - bindDist) < 1.0e-4F,
                "Rigid DQS helmet/filter distance drifted: " + skinnedDist + " vs " + bindDist);
    }

    private static void ladderClimbingAndNeckCone() {
        // 1. Anatomical +-78 deg soft-damped neck cone & pitch bounds
        LadderClimbSolver.NeckYawResult freeTurn = LadderClimbSolver.applyNeckYawCone(0.0, 30.0);
        require(Math.abs(freeTurn.yawDeg() - 30.0) < 1.0e-6 && !freeTurn.clamped() && !freeTurn.inSoftZone(),
                "Free neck turn distorted: " + freeTurn);

        LadderClimbSolver.NeckYawResult softTurn = LadderClimbSolver.applyNeckYawCone(65.0, 10.0);
        require(softTurn.yawDeg() > 65.0 && softTurn.yawDeg() < 75.0 && softTurn.inSoftZone() && !softTurn.clamped(),
                "Soft damping zone (58..78 deg) failed: " + softTurn);

        LadderClimbSolver.NeckYawResult hardRight = LadderClimbSolver.applyNeckYawCone(78.0, 25.0);
        require(Math.abs(hardRight.yawDeg() - 78.0) < 1.0e-6 && hardRight.clamped(),
                "Hard +78 deg neck stop failed: " + hardRight);

        LadderClimbSolver.NeckYawResult hardLeft = LadderClimbSolver.applyNeckYawCone(-78.0, -25.0);
        require(Math.abs(hardLeft.yawDeg() + 78.0) < 1.0e-6 && hardLeft.clamped(),
                "Hard -78 deg neck stop failed: " + hardLeft);

        LadderClimbSolver.NeckYawResult inward = LadderClimbSolver.applyNeckYawCone(78.0, -15.0);
        require(Math.abs(inward.yawDeg() - 63.0) < 1.0e-6 && !inward.clamped(),
                "Inward release from neck stop must be undamped: " + inward);

        require(Math.abs(LadderClimbSolver.clampLadderPitch(-95.0) - LadderClimbSolver.CAM_PITCH_MIN_DEG) < 1.0e-6,
                "Ladder pitch min clamp failed");
        require(Math.abs(LadderClimbSolver.clampLadderPitch(95.0) - LadderClimbSolver.CAM_PITCH_MAX_DEG) < 1.0e-6,
                "Ladder pitch max clamp failed");

        // 2. Pure VoxelShape bounds resolver (vanilla LadderBlock + FramedLadderBlock opposite facings + rope)
        require(LadderGeometry.wallNormalFromBounds(0.0, 1.0, 0.8125, 1.0) == Direction.NORTH,
                "Vanilla south-wall ladder bounds should give NORTH normal");
        require(LadderGeometry.wallNormalFromBounds(0.0, 1.0, 0.0, 0.125) == Direction.SOUTH,
                "Framed north-wall ladder bounds should give SOUTH normal");
        require(LadderGeometry.wallNormalFromBounds(0.0, 0.125, 0.0, 1.0) == Direction.EAST,
                "West-wall ladder bounds should give EAST normal");
        require(LadderGeometry.wallNormalFromBounds(0.8125, 1.0, 0.0, 1.0) == Direction.WEST,
                "East-wall ladder bounds should give WEST normal");
        require(LadderGeometry.wallNormalFromBounds(0.4, 0.6, 0.4, 0.6) == null,
                "Centered climbing rope bounds must return null (ropeMode)");

        // 3. Climbing UP: 3-point contact invariant, double-grip overlap, slung rifle, elbow clearance, bone lengths
        CharacterAnimEngine eng = new CharacterAnimEngine(CharacterProfile.PLAYER_STALKER, 7, Vec3d.ZERO, 0.0, 60);
        eng.setPostureClip("low_ready");
        double dt = 1.0 / 60.0;
        int zeroHandTicks = 0;
        int doubleHandTicks = 0;
        double minLhY = Double.POSITIVE_INFINITY, maxLhY = Double.NEGATIVE_INFINITY;
        double minRhY = Double.POSITIVE_INFINITY, maxRhY = Double.NEGATIVE_INFINITY;
        double maxElbowZ = Double.NEGATIVE_INFINITY;
        Set<String> climbEvents = new HashSet<>();

        for (int t = 0; t < 180; t++) {
            eng.stepFixed(Input.standing(Vec3d.ZERO, 0.0), SurfaceSampler.FLAT, dt,
                    LadderInput.studio(1.05, null, 0.0, 6.0 * AnimMath.DEG2RAD));
            CharacterAnimEngine.RenderState rs = eng.sampleRenderState(1.0);
            assertFiniteAndLengths(rs.world(), "ladder up " + t);
            for (LadderClimbSolver.ClimbEvent ev : eng.ladder.events) {
                climbEvents.add(ev.name());
            }
            if (t >= 35) {
                require(rs.isClimbing(), "Engine must report isClimbing during ladder ascent");
                require(rs.hasRifle() && rs.rifleSlung(), "Carried firearm must sling onto back while climbing");
                require(rs.ladderMode() == LadderMode.UP, "Expected LadderMode.UP, got " + rs.ladderMode());
                boolean lh = eng.ladder.telemetry.leftHandLocked;
                boolean rh = eng.ladder.telemetry.rightHandLocked;
                if (!lh && !rh) zeroHandTicks++;
                if (lh && rh) doubleHandTicks++;
                double lhy = rs.world().worldPos[HumanoidSkeleton.HAND_L].y();
                double rhy = rs.world().worldPos[HumanoidSkeleton.HAND_R].y();
                minLhY = Math.min(minLhY, lhy);
                maxLhY = Math.max(maxLhY, lhy);
                minRhY = Math.min(minRhY, rhy);
                maxRhY = Math.max(maxRhY, rhy);
                maxElbowZ = Math.max(maxElbowZ, Math.max(
                        rs.world().worldPos[HumanoidSkeleton.FOREARM_L].z(),
                        rs.world().worldPos[HumanoidSkeleton.FOREARM_R].z()));
            }
        }
        require(zeroHandTicks == 0, "3-point contact violated: zero-hand ticks=" + zeroHandTicks);
        require(doubleHandTicks > 15, "Must overlap double-hand grip before release: " + doubleHandTicks);
        require(maxLhY - minLhY > 0.14 && maxRhY - minRhY > 0.14,
                "Both hands must cycle across rungs: dL=" + (maxLhY - minLhY) + " dR=" + (maxRhY - minRhY));
        require(maxElbowZ < LadderClimbSolver.RUNG_Z - 0.02,
                "Elbows must stay clear of ladder rungs: maxElbowZ=" + maxElbowZ);
        require(climbEvents.contains("ladder_hand_l") && climbEvents.contains("ladder_hand_r"),
                "Expected hand contact events during ascent, got " + climbEvents);
        require(climbEvents.contains("ladder_foot_l") && climbEvents.contains("ladder_foot_r"),
                "Expected foot contact events during ascent, got " + climbEvents);

        // 4. HOLD + head yaw clamp inside +-78 deg cone
        for (int t = 0; t < 65; t++) {
            eng.stepFixed(Input.standing(Vec3d.ZERO, 0.0), SurfaceSampler.FLAT, dt,
                    LadderInput.studio(0.0, null, 135.0 * AnimMath.DEG2RAD, 0.0));
            assertFiniteAndLengths(eng.sampleRenderState(1.0).world(), "ladder hold " + t);
        }
        require(eng.ladder.mode == LadderMode.HOLD, "Expected LadderMode.HOLD, got " + eng.ladder.mode);
        require(Math.abs(eng.ladder.headYawSpring.value * AnimMath.RAD2DEG) <= LadderClimbSolver.CAM_YAW_MAX_DEG + 0.25,
                "Ladder head yaw exceeded +-78 deg cone: " + eng.ladder.headYawSpring.value * AnimMath.RAD2DEG);
        require(eng.ladder.leftHand.locked && eng.ladder.rightHand.locked
                && eng.ladder.leftFoot.locked && eng.ladder.rightFoot.locked,
                "All 4 limbs must settle locked during HOLD");

        // 5. Default accelerated rail-slide descent (slidePreference == null -> automatic SLIDE!)
        boolean sawSlideStart = false;
        for (int t = 0; t < 70; t++) {
            eng.stepFixed(Input.standing(Vec3d.ZERO, 0.0), SurfaceSampler.FLAT, dt,
                    LadderInput.studio(-3.4, null, 0.0, 28.0 * AnimMath.DEG2RAD));
            assertFiniteAndLengths(eng.sampleRenderState(1.0).world(), "ladder slide " + t);
            for (LadderClimbSolver.ClimbEvent ev : eng.ladder.events) {
                if ("ladder_slide_start".equals(ev.name())) sawSlideStart = true;
            }
        }
        CharacterAnimEngine.RenderState slideRs = eng.sampleRenderState(1.0);
        require(sawSlideStart, "Expected ladder_slide_start event on default fast descent");
        require(slideRs.ladderMode() == LadderMode.SLIDE, "Expected automatic SLIDE mode on vy=-3.4");
        require(Math.abs(slideRs.world().worldPos[HumanoidSkeleton.HAND_L].x()) > 0.25
                && Math.abs(slideRs.world().worldPos[HumanoidSkeleton.HAND_R].x()) > 0.25,
                "Hands must grip outer side rails during rail-slide");

        // 6. Braking catch impulse (SLIDE -> HOLD)
        boolean sawSlideCatch = false;
        for (int t = 0; t < 50; t++) {
            eng.stepFixed(Input.standing(Vec3d.ZERO, 0.0), SurfaceSampler.FLAT, dt,
                    LadderInput.studio(0.0, null, 0.0, 6.0 * AnimMath.DEG2RAD));
            assertFiniteAndLengths(eng.sampleRenderState(1.0).world(), "ladder catch " + t);
            for (LadderClimbSolver.ClimbEvent ev : eng.ladder.events) {
                if ("ladder_slide_catch".equals(ev.name())) sawSlideCatch = true;
            }
        }
        require(sawSlideCatch, "Expected ladder_slide_catch event when braking from slide");
        require(eng.ladder.leftHand.locked && eng.ladder.rightHand.locked,
                "Hands must re-lock onto rungs after braking from slide");

        // 7. Heavy Bulat profile & Rope fallback mode
        CharacterAnimEngine heavy = new CharacterAnimEngine(CharacterProfile.PLAYER_HEAVY, 19, Vec3d.ZERO, 0.0, 60);
        heavy.setPostureClip("low_ready");
        for (int t = 0; t < 60; t++) {
            heavy.stepFixed(Input.standing(Vec3d.ZERO, 0.0), SurfaceSampler.FLAT, dt,
                    new LadderInput(true, 0.0, 0.90, false, 0.0, 0.0, false, false, 0.0));
            assertFiniteAndLengths(heavy.sampleRenderState(1.0).world(), "heavy ladder " + t);
        }
        CharacterAnimEngine rope = new CharacterAnimEngine(CharacterProfile.PLAYER_STALKER, 11, Vec3d.ZERO, 0.0, 60);
        for (int t = 0; t < 60; t++) {
            rope.stepFixed(Input.standing(Vec3d.ZERO, 0.0), SurfaceSampler.FLAT, dt,
                    new LadderInput(true, 0.0, 0.95, false, 0.0, 0.0, true, false, 0.0));
            CharacterAnimEngine.RenderState rrs = rope.sampleRenderState(1.0);
            assertFiniteAndLengths(rrs.world(), "rope climb " + t);
            if (t >= 35) {
                require(Math.abs(rrs.world().worldPos[HumanoidSkeleton.HAND_L].x()) < 0.14,
                        "Rope mode hands must stay close to central rope axis");
            }
        }
    }

    private static void determinism() {
        CharacterAnimEngine a = new CharacterAnimEngine(CharacterProfile.WOUNDED, 77, Vec3d.ZERO, 0.0, 20);
        CharacterAnimEngine b = new CharacterAnimEngine(CharacterProfile.WOUNDED, 77, Vec3d.ZERO, 0.0, 20);
        double x = 0.0, z = 0.0;
        for (int i = 0; i < 60; i++) {
            double spd = i < 30 ? 1.2 : 2.8;
            x += 0.3 * spd * 0.05;
            z += 0.95 * spd * 0.05;
            Input in = new Input(new Vec3d(x, 0.0, z), new Vec3d(0.3 * spd, 0.0, 0.95 * spd), 0.3, 0.0,
                    true, 0.0, false, false, false, false);
            a.stepFixed(in, SurfaceSampler.FLAT, 0.05);
            b.stepFixed(in, SurfaceSampler.FLAT, 0.05);
        }
        WorldTransforms wa = a.sampleRenderState(0.4).world();
        WorldTransforms wb = b.sampleRenderState(0.4).world();
        for (int i = 0; i < HumanoidSkeleton.BONE_COUNT; i++) {
            require(wa.worldPos[i].dist(wb.worldPos[i]) < 1.0e-12, "Non-deterministic bone " + i);
        }
    }

    private static void assertFiniteAndLengths(WorldTransforms w, String label) {
        for (int i = 0; i < HumanoidSkeleton.BONE_COUNT; i++) {
            Vec3d p = w.worldPos[i];
            require(Double.isFinite(p.x()) && Double.isFinite(p.y()) && Double.isFinite(p.z()),
                    label + ": non-finite bone pos " + i);
            require(w.worldRot[i].isFinite(), label + ": non-finite bone rot " + i);
        }
        int[][] pairs = {
                {HumanoidSkeleton.THIGH_L, HumanoidSkeleton.SHIN_L},
                {HumanoidSkeleton.SHIN_L, HumanoidSkeleton.FOOT_L},
                {HumanoidSkeleton.THIGH_R, HumanoidSkeleton.SHIN_R},
                {HumanoidSkeleton.SHIN_R, HumanoidSkeleton.FOOT_R},
                {HumanoidSkeleton.UPPER_ARM_L, HumanoidSkeleton.FOREARM_L},
                {HumanoidSkeleton.FOREARM_L, HumanoidSkeleton.HAND_L},
                {HumanoidSkeleton.UPPER_ARM_R, HumanoidSkeleton.FOREARM_R},
                {HumanoidSkeleton.FOREARM_R, HumanoidSkeleton.HAND_R},
        };
        double[] expected = {
                HumanoidSkeleton.THIGH_LENGTH, HumanoidSkeleton.SHIN_LENGTH,
                HumanoidSkeleton.THIGH_LENGTH, HumanoidSkeleton.SHIN_LENGTH,
                HumanoidSkeleton.UPPER_ARM_LENGTH, HumanoidSkeleton.FOREARM_LENGTH,
                HumanoidSkeleton.UPPER_ARM_LENGTH, HumanoidSkeleton.FOREARM_LENGTH,
        };
        for (int k = 0; k < pairs.length; k++) {
            double d = w.worldPos[pairs[k][0]].dist(w.worldPos[pairs[k][1]]);
            require(Math.abs(d - expected[k]) < 1.0e-4, label + ": bone length drift " + d + " vs " + expected[k]);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
