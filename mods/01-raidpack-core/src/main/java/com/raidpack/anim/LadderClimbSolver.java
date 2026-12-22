package com.raidpack.anim;

import com.raidpack.anim.AnimMath.Quatd;
import com.raidpack.anim.AnimMath.Vec3d;
import com.raidpack.anim.AnimSprings.CriticalSpring;
import com.raidpack.anim.AnimSprings.DampedSpring;
import com.raidpack.anim.HumanoidSkeleton.SkeletonPose;
import com.raidpack.anim.HumanoidSkeleton.WorldTransforms;
import com.raidpack.anim.TwoBoneIk.ArmIkResult;
import com.raidpack.anim.TwoBoneIk.ArmIkTarget;
import com.raidpack.anim.TwoBoneIk.LegIkResult;
import com.raidpack.anim.TwoBoneIk.LegIkTarget;

import java.util.ArrayList;
import java.util.List;

/**
 * Exact 1:1 Java port of the calibrated anim-studio {@code LadderClimbController} with zero
 * Minecraft dependencies.
 *
 * <p>Features true World Rung Locking (0.25m Minecraft / FramedBlocks rung grid), 3-point contact
 * invariant (double-grip overlap before release), diagonal contralateral rhythm with functional
 * foot lag, default accelerated tactical rail-slide descent with physical braking catch impulse,
 * 6-DOF torso/pelvis weight shift, heavy-armor mass &amp; clearance scaling, and anatomical
 * {@code +-78 deg} soft-damped neck cone.</p>
 */
public final class LadderClimbSolver {
    public static final double RUNG_SPACING = 0.25;
    public static final double CYCLE_HEIGHT = 0.50;
    public static final double WALL_Z = 0.54;
    public static final double RUNG_Z = 0.40;
    public static final double RAIL_HALF_WIDTH = 0.32;
    public static final double HAND_GRIP_X = 0.205;
    public static final double HAND_SLIDE_X = 0.315;
    public static final double FOOT_GRIP_X = 0.155;
    public static final double FOOT_SLIDE_X = 0.255;

    public static final double ROPE_RUNG_Z = 0.30;
    public static final double ROPE_HAND_GRIP_X = 0.068;
    public static final double ROPE_HAND_SLIDE_X = 0.075;
    public static final double ROPE_FOOT_GRIP_X = 0.095;
    public static final double ROPE_FOOT_SLIDE_X = 0.105;

    public static final double CAM_YAW_SOFT_DEG = 58.0;
    public static final double CAM_YAW_MAX_DEG = 78.0;
    public static final double CAM_PITCH_MIN_DEG = -76.0;
    public static final double CAM_PITCH_MAX_DEG = 74.0;

    public enum LadderMode {
        UP,
        HOLD,
        DOWN,
        SLIDE
    }

    /**
     * Explicit ladder command passed alongside {@link HumanoidLocomotion.Input}.
     *
     * <p>{@code slidePreference}: {@code null} = auto (accelerated rail-slide on downward velocity &lt; -0.15 m/s),
     * {@code Boolean.TRUE} = force rail-slide, {@code Boolean.FALSE} = force rung-by-rung stepping.</p>
     */
    public record LadderInput(
            boolean climbing,
            double ladderYaw,
            double ladderVelY,
            Boolean slidePreference,
            double lookYawRelRad,
            double lookPitchRad,
            boolean ropeMode,
            boolean hasWorldY,
            double worldY) {
        public static final LadderInput NONE = new LadderInput(
                false, 0.0, 0.0, null, 0.0, 0.0, false, false, 0.0);

        public static LadderInput studio(double ladderVelY, Boolean slidePreference,
                                         double lookYawRelRad, double lookPitchRad) {
            return new LadderInput(true, 0.0, ladderVelY, slidePreference,
                    lookYawRelRad, lookPitchRad, false, false, 0.0);
        }
    }

    public record NeckYawResult(double yawDeg, boolean clamped, boolean inSoftZone) {
    }

    public record ClimbEvent(String name, double intensity) {
    }

    public static final class LimbTrack {
        public final int side; // +1 left, -1 right
        public boolean locked = true;
        public boolean wasLocked = true;
        public int rungIndex;
        public double swingU;
        public Vec3d worldPos = new Vec3d(0.0, 0.0, RUNG_Z);
        public double targetRungY;
        public double slideMm;

        LimbTrack(int side) {
            this.side = side;
        }
    }

    public static final class LadderTelemetry {
        public boolean leftHandLocked = true;
        public boolean rightHandLocked = true;
        public boolean leftFootLocked = true;
        public boolean rightFootLocked = true;
        public double leftElbowDeg = 85.0;
        public double rightElbowDeg = 95.0;
        public double leftKneeDeg = 70.0;
        public double rightKneeDeg = 80.0;
        public double maxGripSlideMm;
        public double pelvisY = 0.655;
    }

    private record CycleEval(
            boolean locked,
            int rungFrom,
            int rungTo,
            double u,
            double rungY,
            double stanceS,
            double yFrom,
            double yTo) {
    }

    private CharacterProfile profile;
    public double time;
    public double climbY = 0.04;
    public double verticalVel;
    public LadderMode mode = LadderMode.HOLD;
    private boolean wasSliding;
    private boolean ropeMode;

    private final CriticalSpring velSpring = new CriticalSpring(11.5, 0.0);
    private final CriticalSpring dirBlend = new CriticalSpring(8.5, 0.0);
    private final CriticalSpring moveWeight = new CriticalSpring(10.0, 0.0);
    private final CriticalSpring slideBlend = new CriticalSpring(12.5, 0.0);
    private final CriticalSpring holdSettleSpring = new CriticalSpring(10.0, 0.04);

    public final CriticalSpring headYawSpring = new CriticalSpring(15.0, 0.0);
    public final CriticalSpring headPitchSpring = new CriticalSpring(14.0, 0.0);
    private final CriticalSpring chestGlanceSpring = new CriticalSpring(9.5, 0.0);

    private final DampedSpring pullImpulseSpring = new DampedSpring(16.0, 0.78, 0.0);
    private final CriticalSpring camRollSpring = new CriticalSpring(12.0, 0.0);
    private final CriticalSpring camPitchSpring = new CriticalSpring(12.0, 0.0);

    public final LimbTrack leftHand = new LimbTrack(+1);
    public final LimbTrack rightHand = new LimbTrack(-1);
    public final LimbTrack leftFoot = new LimbTrack(+1);
    public final LimbTrack rightFoot = new LimbTrack(-1);

    public final List<ClimbEvent> events = new ArrayList<>(4);
    public final LadderTelemetry telemetry = new LadderTelemetry();
    public double camRollRad;
    public double camPitchRad;

    private final WorldTransforms upperScratch = new WorldTransforms();

    public LadderClimbSolver(CharacterProfile profile) {
        this.profile = profile != null ? profile : CharacterProfile.STALKER;
    }

    /**
     * Exact 1:1 port of anim-studio {@code applyNeckYawCone}: softly damps outward head-turn
     * sensitivity from {@code +-58 deg} to {@code +-78 deg} and enforces a hard anatomical stop
     * at {@code +-78 deg}, preventing 360-degree spins into the player's own torso.
     */
    public static NeckYawResult applyNeckYawCone(double currentYawDeg, double deltaDeg) {
        boolean pushingOutward = (currentYawDeg > 0.0 && deltaDeg > 0.0)
                || (currentYawDeg < 0.0 && deltaDeg < 0.0);
        double effectiveDelta = deltaDeg;
        if (pushingOutward) {
            double absYaw = Math.abs(currentYawDeg);
            if (absYaw >= CAM_YAW_MAX_DEG) {
                effectiveDelta = 0.0;
            } else if (absYaw > CAM_YAW_SOFT_DEG) {
                double t = (absYaw - CAM_YAW_SOFT_DEG) / (CAM_YAW_MAX_DEG - CAM_YAW_SOFT_DEG);
                double damp = Math.max(0.06, 1.0 - t * t * (3.0 - 2.0 * t));
                effectiveDelta *= damp;
            }
        }
        double next = AnimMath.clamp(currentYawDeg + effectiveDelta, -CAM_YAW_MAX_DEG, CAM_YAW_MAX_DEG);
        boolean clamped = Math.abs(next) >= CAM_YAW_MAX_DEG - 0.15 && pushingOutward;
        boolean inSoft = Math.abs(next) > CAM_YAW_SOFT_DEG;
        return new NeckYawResult(next, clamped, inSoft);
    }

    public static double clampLadderPitch(double pitchDeg) {
        return AnimMath.clamp(pitchDeg, CAM_PITCH_MIN_DEG, CAM_PITCH_MAX_DEG);
    }

    public static double rungLocalY(int k, double climbY) {
        return (k + 0.5) * RUNG_SPACING - climbY;
    }

    /**
     * Maps raw Minecraft vertical ladder speed onto the calibrated Studio climbing speed spectrum
     * so 4.0 m/s vanilla ascent never turns into cartoon-fast hamster arms while keeping
     * accelerated downward rail-slide crisp and physical.
     */
    public static double mapMinecraftClimbVel(double rawVy, boolean isPlayerProfile) {
        if (!isPlayerProfile) {
            return AnimMath.clamp(rawVy, -3.6, 1.8);
        }
        if (rawVy > 0.08) {
            // Map MC climb-up (0.5..4.0 m/s) smoothly onto Studio golden cadence (0.65..1.30 m/s)
            double norm = AnimMath.clamp(rawVy / 4.0, 0.0, 1.0);
            return AnimMath.lerp(0.65, 1.25, norm);
        }
        if (rawVy < -0.15) {
            // Downward rail-slide: scale directly onto -3.4 m/s slide spectrum
            return Math.min(-3.2, Math.max(-4.8, rawVy));
        }
        return 0.0;
    }

    public void setProfile(CharacterProfile profile) {
        if (profile != null) {
            this.profile = profile;
        }
    }

    public void reset(double initialY) {
        this.time = 0.0;
        this.climbY = initialY;
        this.verticalVel = 0.0;
        this.mode = LadderMode.HOLD;
        this.wasSliding = false;
        this.ropeMode = false;
        this.velSpring.reset(0.0);
        this.dirBlend.reset(0.0);
        this.moveWeight.reset(0.0);
        this.slideBlend.reset(0.0);
        this.holdSettleSpring.reset(initialY);
        this.headYawSpring.reset(0.0);
        this.headPitchSpring.reset(0.0);
        this.chestGlanceSpring.reset(0.0);
        this.pullImpulseSpring.reset(0.0);
        this.camRollSpring.reset(0.0);
        this.camPitchSpring.reset(0.0);
        this.events.clear();
        this.camRollRad = 0.0;
        this.camPitchRad = 0.0;
        for (LimbTrack limb : new LimbTrack[]{leftHand, rightHand, leftFoot, rightFoot}) {
            limb.locked = true;
            limb.wasLocked = true;
            limb.slideMm = 0.0;
        }
    }

    public void step(LadderInput input, double dt) {
        events.clear();
        if (dt <= 0.0 || input == null) {
            return;
        }
        time += dt;
        ropeMode = input.ropeMode();

        double mass = AnimMath.clamp(profile.massInertia(), 0.65, 2.0);
        double invMass = 1.0 / Math.pow(mass, 0.35);

        double rawReqVelY = Double.isFinite(input.ladderVelY()) ? input.ladderVelY() : 0.0;
        // Default descent is accelerated tactical rail-slide unless slidePreference is explicitly FALSE.
        boolean sliding = Boolean.TRUE.equals(input.slidePreference())
                || (!Boolean.FALSE.equals(input.slidePreference()) && rawReqVelY < -0.15);
        double reqVelY = sliding
                ? Math.min(-3.2, rawReqVelY < -0.15 ? rawReqVelY : -3.4)
                : rawReqVelY;

        double prevVel = verticalVel;
        boolean brakingFromSlide = wasSliding && !sliding;
        velSpring.omega = (brakingFromSlide ? 16.5 : Math.abs(reqVelY) < 0.05 ? 14.0 : 10.5) * invMass;
        verticalVel = velSpring.step(reqVelY, dt);

        if (!wasSliding && sliding) {
            events.add(new ClimbEvent("ladder_slide_start", 0.75));
        } else if (brakingFromSlide && prevVel < -1.2) {
            double catchForce = AnimMath.clamp(Math.abs(prevVel) * 0.85, 1.4, 3.2) * Math.pow(mass, 0.3);
            pullImpulseSpring.velocity += catchForce;
            events.add(new ClimbEvent("ladder_slide_catch", AnimMath.clamp(Math.abs(prevVel) / 3.4, 0.5, 1.0)));
        }
        wasSliding = sliding;

        double slideW = slideBlend.step(sliding ? 1.0 : 0.0, dt);
        boolean isMoving = Math.abs(verticalVel) > 0.06;

        if (slideW > 0.45) {
            mode = LadderMode.SLIDE;
        } else if (verticalVel > 0.08) {
            mode = LadderMode.UP;
        } else if (verticalVel < -0.08) {
            mode = LadderMode.DOWN;
        } else {
            mode = LadderMode.HOLD;
        }

        if (isMoving || slideW > 0.15) {
            climbY += verticalVel * dt;
            holdSettleSpring.reset(climbY);
        } else {
            // Gently settle onto nearest 4-point hold anchor (n * 0.25 + 0.04) so no limb hangs mid-swing!
            long nearestStep = Math.round((climbY - 0.04) / RUNG_SPACING);
            double settleY = nearestStep * RUNG_SPACING + 0.04;
            climbY = holdSettleSpring.step(settleY, dt);
        }

        double dirTarget = sliding ? -1.0 : AnimMath.clamp(verticalVel / 0.85, -1.0, 1.0);
        dirBlend.step(dirTarget, dt);
        moveWeight.step(isMoving && !sliding ? 1.0 : 0.0, dt);

        double maxYawRad = CAM_YAW_MAX_DEG * AnimMath.DEG2RAD;
        double clampedYaw = AnimMath.clamp(input.lookYawRelRad(), -maxYawRad, maxYawRad);
        double clampedPitch = AnimMath.clamp(
                input.lookPitchRad(),
                CAM_PITCH_MIN_DEG * AnimMath.DEG2RAD,
                CAM_PITCH_MAX_DEG * AnimMath.DEG2RAD);
        headYawSpring.step(clampedYaw, dt);
        headPitchSpring.step(clampedPitch, dt);

        double excessYaw = Math.max(0.0, Math.abs(clampedYaw) - 35.0 * AnimMath.DEG2RAD) * Math.signum(clampedYaw);
        chestGlanceSpring.step(excessYaw * 0.30, dt);

        updateLimbEvents(slideW);

        double pullDip = pullImpulseSpring.step(0.0, dt);
        double activeW = moveWeight.value * (1.0 - slideW);
        double cyclePhase = (((climbY / CYCLE_HEIGHT) % 1.0) + 1.0) % 1.0;
        double phi = cyclePhase * AnimMath.TAU;
        double targetRoll = Math.sin(phi) * 0.012 * activeW * Math.pow(mass, 0.35);
        double slideSpdNorm = AnimMath.clamp(Math.abs(verticalVel) / 3.4, 0.0, 1.0);
        double targetPitch = (Math.cos(phi * 2.0) * 0.006 * activeW + pullDip * 0.028) * (1.0 - slideW * 0.55)
                + slideW * slideSpdNorm * Math.sin(time * 38.0) * 0.0024;
        camRollRad = camRollSpring.step(targetRoll, dt);
        camPitchRad = camPitchSpring.step(targetPitch, dt);
    }

    private CycleEval evalLimbCycle(LimbTrack limb, double offset, int baseRungOffset, double duty, double slideW) {
        double c = climbY / CYCLE_HEIGHT - offset;
        int cycleIdx = (int) Math.floor(c);
        double frac = c - cycleIdx;

        boolean locked = slideW < 0.5 && frac < duty;
        int rungFrom = 2 * cycleIdx + baseRungOffset;
        int rungTo = rungFrom + 2;

        if (slideW >= 0.5) {
            limb.wasLocked = limb.locked;
            limb.locked = false;
            limb.rungIndex = rungFrom;
            limb.swingU = 0.0;
            limb.slideMm = 0.0;
            double yFrom = rungLocalY(rungFrom, climbY);
            double yTo = rungLocalY(rungTo, climbY);
            return new CycleEval(false, rungFrom, rungTo, 0.0, yFrom, 0.0, yFrom, yTo);
        }

        if (locked) {
            double targetY = rungLocalY(rungFrom, climbY);
            limb.slideMm = 0.0;
            limb.wasLocked = limb.locked;
            limb.locked = true;
            limb.rungIndex = rungFrom;
            limb.swingU = 0.0;
            limb.targetRungY = targetY;
            return new CycleEval(true, rungFrom, rungTo, 0.0, targetY, frac / duty, targetY, targetY);
        } else {
            double u = AnimMath.clamp((frac - duty) / (1.0 - duty), 0.0, 1.0);
            limb.wasLocked = limb.locked;
            limb.locked = false;
            limb.swingU = u;
            limb.slideMm = 0.0;
            return new CycleEval(false, rungFrom, rungTo, u, 0.0, 0.0,
                    rungLocalY(rungFrom, climbY), rungLocalY(rungTo, climbY));
        }
    }

    private void updateLimbEvents(double slideW) {
        boolean prevLH = leftHand.locked;
        boolean prevRH = rightHand.locked;
        boolean prevLF = leftFoot.locked;
        boolean prevRF = rightFoot.locked;

        evalLimbCycle(leftHand, 0.00, 6, 0.62, slideW);
        evalLimbCycle(rightHand, 0.50, 7, 0.62, slideW);
        evalLimbCycle(rightFoot, 0.06, 1, 0.56, slideW);
        evalLimbCycle(leftFoot, 0.56, 2, 0.56, slideW);

        if (slideW < 0.35 && Math.abs(verticalVel) > 0.12) {
            double intensity = AnimMath.clamp(0.45 + Math.abs(verticalVel) * 0.35, 0.35, 1.0);
            if (!prevLH && leftHand.locked) {
                events.add(new ClimbEvent("ladder_hand_l", intensity));
                pullImpulseSpring.velocity += 1.6 * intensity;
            }
            if (!prevRH && rightHand.locked) {
                events.add(new ClimbEvent("ladder_hand_r", intensity));
                pullImpulseSpring.velocity += 1.6 * intensity;
            }
            if (!prevLF && leftFoot.locked) {
                events.add(new ClimbEvent("ladder_foot_l", intensity * 0.9));
            }
            if (!prevRF && rightFoot.locked) {
                events.add(new ClimbEvent("ladder_foot_r", intensity * 0.9));
            }
        }
    }

    /** Pure skeletal pose evaluation for all 22 bones (1:1 identical to anim-studio). */
    public SkeletonPose evaluatePose(SkeletonPose outPose, Vec3d rootPos, double ladderYaw) {
        outPose.reset();

        double mass = AnimMath.clamp(profile.massInertia(), 0.65, 2.0);
        double heavyBonus = AnimMath.clamp((mass - 1.0) / 0.55, 0.0, 1.2);
        double mv = AnimMath.clamp(moveWeight.value, 0.0, 1.0);
        double dir = AnimMath.clamp(dirBlend.value, -1.0, 1.0);
        double slideW = AnimMath.clamp(slideBlend.value, 0.0, 1.0);
        double downW = Math.max(0.0, -dir) * (1.0 - slideW);
        double upW = Math.max(0.0, dir) * (1.0 - slideW);
        double holdW = (1.0 - mv) * (1.0 - slideW);

        double phase = (((climbY / CYCLE_HEIGHT) % 1.0) + 1.0) % 1.0;
        double phi = phase * AnimMath.TAU;
        double sin1 = Math.sin(phi);
        double cos2 = Math.cos(phi * 2.0);
        double breath = Math.sin(time * profile.breathRate() * AnimMath.TAU) * profile.breathDepth();

        // 1. Root anchored to ladder frame (keep root Y at 0 so pelvis encodes world Y just like HumanoidLocomotion!)
        outPose.setOffset(HumanoidSkeleton.ROOT, rootPos.x(), 0.0, rootPos.z());
        outPose.setRot(HumanoidSkeleton.ROOT, Quatd.fromAxisAngle(Vec3d.UP, ladderYaw));

        // 2. Pelvis 6-DOF kinematics
        double slideSpdNorm = AnimMath.clamp(Math.abs(verticalVel) / 3.4, 0.0, 1.0);
        double pelvisBaseY = 0.655 - heavyBonus * 0.012 - slideW * 0.030;
        double pullBounce = (cos2 * 0.012 * mv * (1.0 - slideW)) - pullImpulseSpring.value * 0.018;
        double slideVibe = slideW * slideSpdNorm * Math.sin(time * 42.0) * 0.0038;
        double pelvisLocalY = pelvisBaseY + pullBounce + slideVibe - 0.004 * breath * holdW;
        double pelvisWorldY = rootPos.y() + pelvisLocalY;

        double swayAmp = (0.030 + heavyBonus * 0.009) * (0.45 + 0.55 * mv) * (1.0 - slideW);
        double pelvisLocalX = -sin1 * swayAmp;

        double pelvisLocalZ = -0.095
                + upW * (0.014 + cos2 * 0.010)
                - downW * 0.025
                - slideW * 0.052
                - heavyBonus * 0.028;

        double pelvicYaw = sin1 * (0.085 + heavyBonus * 0.018) * (0.4 + 0.6 * mv) * (1.0 - slideW);
        double pelvicRoll = sin1 * 0.048 * (0.4 + 0.6 * mv) * (1.0 - slideW);
        double pelvicPitch = 0.018 + upW * 0.020 + downW * 0.050 - slideW * 0.075;

        outPose.setOffset(HumanoidSkeleton.PELVIS, pelvisLocalX, pelvisWorldY - HumanoidSkeleton.PELVIS_HEIGHT, pelvisLocalZ);
        outPose.setEuler(HumanoidSkeleton.PELVIS, pelvicPitch, pelvicYaw, pelvicRoll);

        // 3. Spine & Chest
        double reachShoulderTwist = -sin1 * (0.10 + heavyBonus * 0.02) * (0.4 + 0.6 * mv) * (1.0 - slideW);
        double torsoYaw = reachShoulderTwist + chestGlanceSpring.value;
        double torsoPitch = 0.012 + upW * 0.024 - downW * 0.030 - slideW * 0.085 - 0.014 * breath * (0.35 + 0.65 * holdW);
        double torsoRoll = -pelvicRoll * 0.85 - sin1 * 0.035 * mv * (1.0 - slideW);

        outPose.setEuler(HumanoidSkeleton.SPINE, torsoPitch * 0.46, torsoYaw * 0.42, torsoRoll * 0.45);
        outPose.setEuler(HumanoidSkeleton.CHEST, torsoPitch * 0.54, torsoYaw * 0.58, torsoRoll * 0.55);

        // 4. 4-limb world targets
        CycleEval lhEval = evalLimbCycle(leftHand, 0.00, 6, 0.62, slideW);
        CycleEval rhEval = evalLimbCycle(rightHand, 0.50, 7, 0.62, slideW);
        CycleEval rfEval = evalLimbCycle(rightFoot, 0.06, 1, 0.56, slideW);
        CycleEval lfEval = evalLimbCycle(leftFoot, 0.56, 2, 0.56, slideW);

        double effRungZ = ropeMode ? ROPE_RUNG_Z : RUNG_Z;
        double effHandGripX = ropeMode ? ROPE_HAND_GRIP_X : HAND_GRIP_X;
        double effHandSlideX = ropeMode ? ROPE_HAND_SLIDE_X : HAND_SLIDE_X;
        double effFootGripX = ropeMode ? ROPE_FOOT_GRIP_X : FOOT_GRIP_X;
        double effFootSlideX = ropeMode ? ROPE_FOOT_SLIDE_X : FOOT_SLIDE_X;

        Vec3d lhTarget = computeHandTarget(+1, lhEval, rootPos, ladderYaw, slideW, slideSpdNorm, effRungZ, effHandGripX, effHandSlideX);
        Vec3d rhTarget = computeHandTarget(-1, rhEval, rootPos, ladderYaw, slideW, slideSpdNorm, effRungZ, effHandGripX, effHandSlideX);

        FootTarget lfTarget = computeFootTarget(+1, lfEval, rootPos, ladderYaw, slideW, slideSpdNorm, effRungZ, effFootGripX, effFootSlideX);
        FootTarget rfTarget = computeFootTarget(-1, rfEval, rootPos, ladderYaw, slideW, slideSpdNorm, effRungZ, effFootGripX, effFootSlideX);

        leftHand.worldPos = lhTarget;
        rightHand.worldPos = rhTarget;
        Vec3d footFwdOff = new Vec3d(0.0, 0.0, 0.065).rotateY(ladderYaw);
        leftFoot.worldPos = new Vec3d(lfTarget.anklePos.x() + footFwdOff.x(), lfTarget.anklePos.y() - 0.092, lfTarget.anklePos.z() + footFwdOff.z());
        rightFoot.worldPos = new Vec3d(rfTarget.anklePos.x() + footFwdOff.x(), rfTarget.anklePos.y() - 0.092, rfTarget.anklePos.z() + footFwdOff.z());

        // 5. Clavicle elevation & protraction
        applyClavicle(outPose, +1, lhTarget, rootPos.y(), heavyBonus, breath, holdW);
        applyClavicle(outPose, -1, rhTarget, rootPos.y(), heavyBonus, breath, holdW);

        // 6. FK upper body -> vestibular head -> 2-Bone Arm & Leg IK
        outPose.setRot(HumanoidSkeleton.NECK, Quatd.IDENTITY);
        outPose.setRot(HumanoidSkeleton.HEAD, Quatd.IDENTITY);
        HumanoidSkeleton.computeWorldTransforms(outPose, upperScratch);

        Quatd chestWorldRot = upperScratch.worldRot[HumanoidSkeleton.CHEST];
        double headWorldYaw = ladderYaw + headYawSpring.value;
        double headWorldPitch = headPitchSpring.value + 0.008 * breath * holdW;
        Quatd targetHeadWorld = Quatd.fromEulerYXZ(headWorldPitch, headWorldYaw, 0.0);
        Quatd headDelta = chestWorldRot.conjugate().mul(targetHeadWorld).normalize();
        outPose.setRot(HumanoidSkeleton.NECK, Quatd.slerp(Quatd.IDENTITY, headDelta, 0.35));
        outPose.setRot(HumanoidSkeleton.HEAD, Quatd.slerp(Quatd.IDENTITY, headDelta, 0.65));

        double elbowOut = 0.68 + heavyBonus * 0.14 + slideW * 0.14;
        Vec3d leftPole = new Vec3d(elbowOut, -0.68, -0.34).normalize().rotateY(ladderYaw);
        Vec3d rightPole = new Vec3d(-elbowOut, -0.68, -0.34).normalize().rotateY(ladderYaw);

        double handPitch = AnimMath.lerp(-0.14, -0.05, slideW);
        ArmIkResult armL = TwoBoneIk.solveArmIk(outPose, upperScratch, +1,
                new ArmIkTarget(lhTarget, leftPole, 2.28, handPitch, 0.08, -0.10));
        ArmIkResult armR = TwoBoneIk.solveArmIk(outPose, upperScratch, -1,
                new ArmIkTarget(rhTarget, rightPole, 2.28, handPitch, -0.08, 0.10));

        double kneeFlare = (ropeMode ? 0.34 : 0.54) + heavyBonus * 0.14 + slideW * 0.16;
        LegIkResult legL = TwoBoneIk.solveLegIk(outPose, upperScratch, +1, new LegIkTarget(
                lfTarget.anklePos, ladderYaw + kneeFlare, Vec3d.UP, lfTarget.footPitch, -0.04, 2.12));
        LegIkResult legR = TwoBoneIk.solveLegIk(outPose, upperScratch, -1, new LegIkTarget(
                rfTarget.anklePos, ladderYaw - kneeFlare, Vec3d.UP, rfTarget.footPitch, 0.04, 2.12));

        telemetry.leftHandLocked = leftHand.locked;
        telemetry.rightHandLocked = rightHand.locked;
        telemetry.leftFootLocked = leftFoot.locked;
        telemetry.rightFootLocked = rightFoot.locked;
        telemetry.leftElbowDeg = armL.elbowBend() * AnimMath.RAD2DEG;
        telemetry.rightElbowDeg = armR.elbowBend() * AnimMath.RAD2DEG;
        telemetry.leftKneeDeg = legL.kneeBend() * AnimMath.RAD2DEG;
        telemetry.rightKneeDeg = legR.kneeBend() * AnimMath.RAD2DEG;
        telemetry.maxGripSlideMm = Math.max(
                Math.max(leftHand.slideMm, rightHand.slideMm),
                Math.max(leftFoot.slideMm, rightFoot.slideMm));
        telemetry.pelvisY = pelvisWorldY;
        return outPose;
    }

    private Vec3d computeHandTarget(int side, CycleEval ev, Vec3d rootPos, double ladderYaw,
                                    double slideW, double slideSpdNorm,
                                    double effRungZ, double effHandGripX, double effHandSlideX) {
        double x = side * effHandGripX;
        double y;
        double z = effRungZ - 0.106;
        if (ev.locked) {
            y = ev.rungY - 0.015;
        } else {
            double u = ev.u;
            double shaped = AnimMath.smootherstep(0.0, 1.0, Math.pow(u, 0.92));
            double arc = Math.sin(u * Math.PI);
            y = AnimMath.lerp(ev.yFrom, ev.yTo, shaped) - 0.015 + 0.016 * arc;
            z -= 0.088 * arc;
            x += side * 0.032 * arc;
        }
        if (slideW > 0.001) {
            double slideX = side * effHandSlideX;
            double slideY = (side > 0 ? 1.48 : 1.36) + slideSpdNorm * Math.sin(time * 42.0 + side) * 0.0045;
            double slideZ = effRungZ - 0.098;
            x = AnimMath.lerp(x, slideX, slideW);
            y = AnimMath.lerp(y, slideY, slideW);
            z = AnimMath.lerp(z, slideZ, slideW);
        }
        return rootPos.add(new Vec3d(x, y, z).rotateY(ladderYaw));
    }

    private record FootTarget(Vec3d anklePos, double footPitch) {
    }

    private FootTarget computeFootTarget(int side, CycleEval ev, Vec3d rootPos, double ladderYaw,
                                         double slideW, double slideSpdNorm,
                                         double effRungZ, double effFootGripX, double effFootSlideX) {
        double x = side * effFootGripX;
        double y;
        double z = effRungZ - 0.104;
        double pitch;
        if (ev.locked) {
            y = ev.rungY + 0.095;
            pitch = AnimMath.lerp(-0.08, 0.22, ev.stanceS);
        } else {
            double u = ev.u;
            double shaped = AnimMath.smootherstep(0.0, 1.0, u);
            double arc = Math.sin(u * Math.PI);
            y = AnimMath.lerp(ev.yFrom, ev.yTo, shaped) + 0.095 + 0.025 * arc;
            z -= 0.110 * arc;
            x += side * 0.030 * arc;
            pitch = 0.26 * arc;
        }
        if (slideW > 0.001) {
            double slideX = side * effFootSlideX;
            double slideY = (side > 0 ? 0.30 : 0.22) + slideSpdNorm * Math.sin(time * 42.0 - side) * 0.0035;
            double slideZ = effRungZ - 0.095;
            x = AnimMath.lerp(x, slideX, slideW);
            y = AnimMath.lerp(y, slideY, slideW);
            z = AnimMath.lerp(z, slideZ, slideW);
            pitch = AnimMath.lerp(pitch, -0.18, slideW);
        }
        return new FootTarget(rootPos.add(new Vec3d(x, y, z).rotateY(ladderYaw)), pitch);
    }

    private static void applyClavicle(SkeletonPose outPose, int side, Vec3d targetPos, double rootY,
                                      double heavyBonus, double breath, double holdW) {
        int clavIdx = side > 0 ? HumanoidSkeleton.CLAVICLE_L : HumanoidSkeleton.CLAVICLE_R;
        double reachAbove = AnimMath.clamp((targetPos.y() - (rootY + 1.28)) / 0.36, -0.4, 1.0);
        double armorDamp = 1.0 - heavyBonus * 0.38;
        double lift = side * (0.03 + 0.13 * armorDamp * Math.max(0.0, reachAbove) + 0.018 * breath * holdW);
        double protract = -side * (0.06 + 0.10 * armorDamp * Math.max(0.0, reachAbove));
        outPose.setEuler(clavIdx, 0.0, protract, lift);
    }
}
