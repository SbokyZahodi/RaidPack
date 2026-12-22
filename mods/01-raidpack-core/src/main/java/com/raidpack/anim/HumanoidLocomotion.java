package com.raidpack.anim;

import com.raidpack.anim.AnimMath.Quatd;
import com.raidpack.anim.AnimMath.Vec3d;
import com.raidpack.anim.AnimSprings.AngleSpring;
import com.raidpack.anim.AnimSprings.CriticalSpring;
import com.raidpack.anim.AnimSprings.DampedSpring;
import com.raidpack.anim.AnimSprings.Vec3Spring;
import com.raidpack.anim.HumanoidSkeleton.SkeletonPose;
import com.raidpack.anim.HumanoidSkeleton.WorldTransforms;
import com.raidpack.anim.SurfaceSampler.SurfaceSample;
import com.raidpack.anim.TwoBoneIk.LegIkResult;
import com.raidpack.anim.TwoBoneIk.LegIkTarget;

import java.util.ArrayList;
import java.util.List;

/**
 * Biomechanical humanoid locomotion solver (Idle, Crouch, Half-Kneel Loot, Walk,
 * Jog, Sprint, 8-way Tactical Strafe, Backpedal, Jump/Landing, Turn-in-Place, Stop-Step).
 *
 * <p>Direct 1:1 port of the calibrated animation-studio solver with zero Minecraft dependencies.</p>
 */
public final class HumanoidLocomotion {
    public record Input(
            Vec3d position,
            Vec3d velocity,
            double lookYaw,
            double lookPitch,
            boolean grounded,
            double landingSpeed,
            boolean sprinting,
            boolean crouching,
            boolean looting,
            boolean strafeMode) {
        public static Input standing(Vec3d pos, double lookYaw) {
            return new Input(pos, Vec3d.ZERO, lookYaw, 0.0, true, 0.0, false, false, false, false);
        }
    }

    public record AnimEvent(String name, double intensity, Vec3d pos) {
    }

    public static final class FootState {
        public final int side; // +1 left, -1 right
        public boolean planted = true;
        public boolean wasPlanted = true;
        public Vec3d plantedPos;
        public double plantedYaw;
        public Vec3d plantedNormal = Vec3d.UP;
        public Vec3d liftOffPos;
        public double liftOffYaw;
        public Vec3d currentPos;
        public double currentYaw;
        public Vec3d currentNormal = Vec3d.UP;
        public double footPitch;
        public double footRoll;
        public double liftHeight;
        public double phase;
        public boolean inSwing;
        public double swingU;
        public boolean adjustActive;
        public double adjustT;
        public double adjustDur = 0.24;
        public Vec3d adjustFrom;
        public double adjustFromYaw;
        public Vec3d adjustTo;
        public double adjustToYaw;
        public Vec3d lastPlantedAnchor;
        public double slideDistance;

        FootState(int side, Vec3d worldPos, double yaw) {
            this.side = side;
            this.plantedPos = worldPos;
            this.plantedYaw = yaw;
            this.liftOffPos = worldPos;
            this.liftOffYaw = yaw;
            this.currentPos = worldPos;
            this.currentYaw = yaw;
            this.phase = side > 0 ? 0.0 : 0.5;
            this.adjustFrom = worldPos;
            this.adjustFromYaw = yaw;
            this.adjustTo = worldPos;
            this.adjustToYaw = yaw;
            this.lastPlantedAnchor = worldPos;
        }
    }

    public static final class Telemetry {
        public double speed;
        public double runBlend;
        public double sprintBlend;
        public double crouchBlend;
        public double lootBlend;
        public boolean looting;
        public double strafeWeight;
        public double backwardWeight;
        public double strideLength = 1.35;
        public double cadenceSpm;
        public double pelvisHeight = HumanoidSkeleton.PELVIS_HEIGHT;
        public boolean leftPlanted = true;
        public boolean rightPlanted = true;
        public double leftKneeDeg;
        public double rightKneeDeg;
        public double leftSlideMm;
        public double rightSlideMm;
        public boolean doubleSupport = true;
        public boolean flightPhase;
        public boolean grounded = true;
        public boolean airborne;
        public double landingDip;
        public boolean inTurnInPlace;
        public double backpackBounce;
        public double backpackRoll;
        public Vec3d comGroundPos = Vec3d.ZERO;
    }

    private final int seed;
    private CharacterProfile profile;
    public double time;
    public Vec3d pos;
    private Vec3d prevPos;
    public Vec3d vel = Vec3d.ZERO;
    private Vec3d prevVel = Vec3d.ZERO;
    public double speed;

    public double bodyYaw;
    private final AngleSpring bodyYawSpring;
    private final AngleSpring chestYawSpring;
    private final AngleSpring headYawSpring;
    public final CriticalSpring headPitchSpring;

    public double gaitPhase = 0.12;
    public final CriticalSpring moveWeight = new CriticalSpring(9.5, 0.0);
    public final CriticalSpring runBlend = new CriticalSpring(7.5, 0.0);
    public final CriticalSpring sprintBlend = new CriticalSpring(6.8, 0.0);
    public final CriticalSpring crouchBlend;
    public final CriticalSpring lootBlend = new CriticalSpring(7.5, 0.0);
    public final CriticalSpring airBlend = new CriticalSpring(14.0, 0.0);
    private final CriticalSpring strafeWeightSpring = new CriticalSpring(10.0, 0.0);
    private final CriticalSpring backwardWeightSpring = new CriticalSpring(10.0, 0.0);
    private final Vec3Spring localMoveDirSpring = new Vec3Spring(11.0, Vec3d.FORWARD);
    private final Vec3Spring accelLocalSpring = new Vec3Spring(7.2, Vec3d.ZERO);
    private final CriticalSpring turnRateSpring = new CriticalSpring(7.0, 0.0);
    private final CriticalSpring pelvisSlopeOffsetSpring = new CriticalSpring(14.0, 0.0);
    private final CriticalSpring slopeAngleSpring = new CriticalSpring(10.0, 0.0);

    public boolean grounded = true;
    private boolean wasGrounded = true;
    private double verticalVel;
    private double airTime;
    private int jumpLeadSide = 1;
    private final DampedSpring landingDipSpring = new DampedSpring(17.5, 0.76, 0.0);
    private final DampedSpring landingPitchSpring = new DampedSpring(15.0, 0.78, 0.0);

    private final DampedSpring backpackYSpring = new DampedSpring(14.5, 0.62, 0.0);
    private final DampedSpring backpackRollSpring = new DampedSpring(11.0, 0.66, 0.0);
    private double prevPelvisWorldY;

    private boolean turnActive;
    private double turnTargetYaw;
    private int turnNextSide = 1;
    private boolean wasMoving;
    private int idleStanceSide;
    private final CriticalSpring idleSideSpring;
    private boolean firstPersonTightFacing;
    private boolean hasStationaryBodyYaw;
    private double stationaryBodyYaw;
    private double stationaryTurnTriggerDeg = 40.0;

    public FootState leftFoot;
    public FootState rightFoot;
    public final List<AnimEvent> events = new ArrayList<>(4);
    public final Telemetry telemetry = new Telemetry();
    private final WorldTransforms upperScratch = new WorldTransforms();

    public HumanoidLocomotion(CharacterProfile profile, int seed, Vec3d position, double yaw) {
        this.seed = seed;
        this.profile = profile != null ? profile : CharacterProfile.STALKER;
        this.time = (Math.abs(seed * 17) % 100) * 0.13;
        this.pos = position != null ? position : Vec3d.ZERO;
        this.prevPos = this.pos;
        this.bodyYaw = AnimMath.wrapAngle(yaw);
        this.bodyYawSpring = new AngleSpring(8.5, yaw);
        this.chestYawSpring = new AngleSpring(11.0, yaw);
        this.headYawSpring = new AngleSpring(14.5, yaw);
        this.headPitchSpring = new CriticalSpring(14.0, 0.0);
        this.crouchBlend = new CriticalSpring(9.0, this.profile.crouchBias());
        this.prevPelvisWorldY = this.pos.y() + HumanoidSkeleton.PELVIS_HEIGHT;
        this.turnTargetYaw = this.bodyYaw;
        this.idleStanceSide = (seed & 1) == 0 ? 1 : -1;
        this.idleSideSpring = new CriticalSpring(3.2, this.idleStanceSide);

        RestFoot l = restFootWorld(1, this.pos, this.bodyYaw, null, 0.0);
        RestFoot r = restFootWorld(-1, this.pos, this.bodyYaw, null, 0.0);
        this.leftFoot = new FootState(1, l.pos(), l.yaw());
        this.rightFoot = new FootState(-1, r.pos(), r.yaw());
        syncInertiaSprings();
    }

    public CharacterProfile profile() {
        return profile;
    }

    public void setProfile(CharacterProfile profile) {
        if (profile != null && profile != this.profile) {
            this.profile = profile;
            syncInertiaSprings();
        }
    }

    /** Tighter body-to-camera yaw alignment when the local player is in First-Person view. */
    public void setFirstPersonTightFacing(boolean tight) {
        this.firstPersonTightFacing = tight;
    }

    /** Smoothly shifts stationary contrapposto weight side (+1 left lead, -1 right lead). */
    public void setIdleStanceSide(int side) {
        this.idleStanceSide = side >= 0 ? 1 : -1;
    }

    /**
     * Decouples stationary body-facing goal from look yaw (used by base Traders & Fence so
     * glances turn only the head/chest while engaged/trading turns the full body with 2-Bone IK steps).
     */
    public void setStationaryFacing(boolean overrideBodyYaw, double bodyYawTarget, double turnTriggerDeg) {
        this.hasStationaryBodyYaw = overrideBodyYaw;
        this.stationaryBodyYaw = AnimMath.wrapAngle(bodyYawTarget);
        this.stationaryTurnTriggerDeg = AnimMath.clamp(turnTriggerDeg, 10.0, 60.0);
    }

    private void syncInertiaSprings() {
        double invMass = 1.0 / AnimMath.clamp(profile.massInertia(), 0.5, 2.5);
        accelLocalSpring.setOmega(7.2 * Math.pow(invMass, 0.55));
        turnRateSpring.omega = 7.0 * Math.pow(invMass, 0.5);
        bodyYawSpring.omega = 8.5 * Math.pow(invMass, 0.45);
        backpackYSpring.omega = 14.5 * Math.pow(invMass, 0.4);
    }

    public void reset(Vec3d position, double yaw, SurfaceSampler terrain) {
        double gy = terrain != null ? terrain.heightAt(position.x(), position.z(), position.y()) : position.y();
        this.pos = new Vec3d(position.x(), gy, position.z());
        this.prevPos = this.pos;
        this.vel = Vec3d.ZERO;
        this.prevVel = Vec3d.ZERO;
        this.speed = 0.0;
        this.bodyYaw = AnimMath.wrapAngle(yaw);
        this.bodyYawSpring.reset(yaw);
        this.chestYawSpring.reset(yaw);
        this.headYawSpring.reset(yaw);
        this.headPitchSpring.reset(0.0);
        this.moveWeight.reset(0.0);
        this.runBlend.reset(0.0);
        this.sprintBlend.reset(0.0);
        this.crouchBlend.reset(profile.crouchBias());
        this.lootBlend.reset(0.0);
        this.airBlend.reset(0.0);
        this.strafeWeightSpring.reset(0.0);
        this.backwardWeightSpring.reset(0.0);
        this.localMoveDirSpring.reset(Vec3d.FORWARD);
        this.accelLocalSpring.reset(Vec3d.ZERO);
        this.turnRateSpring.reset(0.0);
        this.pelvisSlopeOffsetSpring.reset(0.0);
        this.slopeAngleSpring.reset(0.0);
        this.grounded = true;
        this.wasGrounded = true;
        this.verticalVel = 0.0;
        this.airTime = 0.0;
        this.landingDipSpring.reset(0.0);
        this.landingPitchSpring.reset(0.0);
        this.backpackYSpring.reset(0.0);
        this.backpackRollSpring.reset(0.0);
        this.turnActive = false;
        this.turnTargetYaw = this.bodyYaw;
        this.wasMoving = false;
        this.idleSideSpring.reset(this.idleStanceSide);

        RestFoot l = restFootWorld(1, this.pos, this.bodyYaw, terrain, 0.0);
        RestFoot r = restFootWorld(-1, this.pos, this.bodyYaw, terrain, 0.0);
        this.leftFoot = new FootState(1, l.pos(), l.yaw());
        this.rightFoot = new FootState(-1, r.pos(), r.yaw());
    }

    private SurfaceSample safeFootSample(double wx, double wz, SurfaceSampler terrain, double refY) {
        if (terrain == null) {
            return new SurfaceSample(refY, Vec3d.UP);
        }
        double maxStepUp = 0.26;
        double maxStepDown = 0.36;
        SurfaceSample s = terrain.sample(wx, wz, refY);
        if (s.height() - refY <= maxStepUp && refY - s.height() <= maxStepDown) {
            Vec3d n = s.normal();
            if (n.y() < 0.86) {
                double ny = AnimMath.clamp(n.y(), 0.86, 1.0);
                double horiz = Math.hypot(n.x(), n.z());
                if (horiz > 1.0e-4) {
                    double k = Math.sqrt(1.0 - ny * ny) / horiz;
                    return new SurfaceSample(s.height(), new Vec3d(n.x() * k, ny, n.z() * k));
                }
            }
            return s;
        }
        double pullX = AnimMath.lerp(wx, pos.x(), 0.72);
        double pullZ = AnimMath.lerp(wz, pos.z(), 0.72);
        SurfaceSample inner = terrain.sample(pullX, pullZ, refY);
        double clampedH = AnimMath.clamp(inner.height(), refY - maxStepDown, refY + maxStepUp);
        Vec3d safeNormal = Math.abs(inner.height() - clampedH) < 0.02 ? inner.normal() : Vec3d.UP;
        return new SurfaceSample(clampedH, safeNormal);
    }

    private record RestFoot(Vec3d pos, double yaw, Vec3d normal) {
    }

    private RestFoot restFootWorld(int side, Vec3d rootPos, double yaw, SurfaceSampler terrain, double lootWeight) {
        int lead = side == idleStanceSide ? 1 : -1;
        double standX = side * (HumanoidSkeleton.HIP_HALF_WIDTH + 0.030);
        double standZ = lead * 0.024;
        double standYaw = AnimMath.wrapAngle(yaw + side * (0.07 + (lead > 0 ? 0.02 : 0.0)));

        double lootW = AnimMath.clamp(lootWeight, 0.0, 1.0);
        double kneelX = side > 0 ? 0.185 : -0.155;
        double kneelZ = side > 0 ? 0.275 : -0.275;
        double kneelYaw = AnimMath.wrapAngle(yaw + (side > 0 ? 0.16 : -0.06));

        double localX = AnimMath.lerp(standX, kneelX, lootW);
        double localZ = AnimMath.lerp(standZ, kneelZ, lootW);
        Vec3d worldOff = new Vec3d(localX, 0.0, localZ).rotateY(yaw);
        double wx = rootPos.x() + worldOff.x();
        double wz = rootPos.z() + worldOff.z();
        SurfaceSample sample = safeFootSample(wx, wz, terrain, rootPos.y());
        return new RestFoot(
                new Vec3d(wx, sample.height(), wz),
                AnimMath.lerpAngle(standYaw, kneelYaw, lootW),
                sample.normal());
    }

    private double strideLength(double spd, double runB, double crouchB, double strafeW, double backW) {
        // Exact 1:1 mirror of anim-studio Polygon locomotion.js _strideLength!
        double legScale = (HumanoidSkeleton.THIGH_LENGTH + HumanoidSkeleton.SHIN_LENGTH) / 0.88;
        double base = (0.86 + 0.34 * spd + 0.16 * Math.sqrt(Math.max(0.0, spd)))
                * AnimMath.lerp(0.84, 0.90, runB)
                * (0.35 + 0.65 * legScale);
        double clamped = AnimMath.clamp(base, 0.72, 2.24);
        double crouchFactor = AnimMath.lerp(1.0, 0.74, crouchB);
        double dirFactor = 1.0 - strafeW * 0.44 - backW * 0.18;
        return clamped * profile.strideScale() * crouchFactor * AnimMath.clamp(dirFactor, 0.48, 1.0);
    }

    /**
     * Pure grounded hysteresis distinguishing real jumps/falls from Minecraft's brief
     * {@code !onGround()} flickers when walking or sprinting down FramedBlocks slopes,
     * stairs, or slabs. Genuine upward jumps trigger airborne immediately (zero lag);
     * slope/stair micro-drops stay smoothly grounded while solid support remains within
     * 0.58m directly beneath the feet.
     */
    public static boolean resolveGroundedHysteresis(boolean rawOnGround,
                                                    double deltaMoveY,
                                                    double rawVy,
                                                    boolean wasGrounded,
                                                    double offGroundTime,
                                                    double heightAboveSupport) {
        if (rawOnGround) {
            return true;
        }
        boolean jumpingUp = deltaMoveY > 0.10 || rawVy > 0.80;
        if (jumpingUp) {
            return false;
        }
        return wasGrounded && offGroundTime <= 0.65 && heightAboveSupport <= 0.58;
    }

    public void step(Input input, SurfaceSampler terrain, double dt) {
        events.clear();
        if (dt <= 0.0) {
            return;
        }
        time += dt;
        prevPos = pos;
        prevVel = vel;

        Vec3d inVel = input.velocity() != null ? input.velocity() : Vec3d.ZERO;
        Vec3d worldVel = new Vec3d(inVel.x(), 0.0, inVel.z());
        double worldSpeed = Math.hypot(worldVel.x(), worldVel.z());
        verticalVel = Double.isFinite(inVel.y()) ? inVel.y() : 0.0;

        double lookYaw = AnimMath.wrapAngle(input.lookYaw());
        double lookPitch = AnimMath.clamp(input.lookPitch(), -1.05, 1.05);

        // Map Minecraft player world speeds (1.30 crouch, 4.32 walk/strafe, 3.55 back, 5.61 sprint)
        // 1:1 onto Polygon's exact speed spectrum (crouchSpeed=1.05, walkSpeed=1.55, strafe=1.40,
        // back=1.27, jogSpeed=3.25) so every single bone, swing, bounce, and cadence matches Polygon 1:1!
        boolean playerSpeedProfile = profile.id().startsWith("player_");
        double simSpeed = worldSpeed;
        if (playerSpeedProfile && worldSpeed > 0.05) {
            boolean heavyPlayer = "player_heavy".equals(profile.id());
            double targetSim;
            if (input.crouching()) {
                double nomCrouch = heavyPlayer ? 1.18 : 1.30;
                targetSim = profile.crouchSpeed() * AnimMath.clamp(worldSpeed / nomCrouch, 0.0, 1.12);
            } else if (input.sprinting() && worldSpeed > 1.8) {
                double nomSprint = heavyPlayer ? 5.20 : 5.61;
                double sprintScale = AnimMath.lerp(0.84, 1.0, AnimMath.smoothstep(2.4, nomSprint, worldSpeed));
                targetSim = profile.jogSpeed() * sprintScale;
            } else {
                Vec3d rawLocal = worldVel.rotateY(-lookYaw).normalize(Vec3d.FORWARD);
                double latW = AnimMath.smoothstep(0.35, 0.85, Math.abs(rawLocal.x()));
                double bkW = AnimMath.smoothstep(-0.20, -0.75, rawLocal.z());
                double dirMul = 1.0 - latW * 0.10 - bkW * 0.18;
                double nomWalk = AnimMath.lerp(heavyPlayer ? 3.90 : 4.32, heavyPlayer ? 3.20 : 3.55, bkW);
                targetSim = profile.walkSpeed() * dirMul * AnimMath.clamp(worldSpeed / nomWalk, 0.0, 1.10);
            }
            simSpeed = Math.min(worldSpeed, targetSim);
        }
        double groundLockRatio = worldSpeed > 0.05 ? AnimMath.clamp(simSpeed / worldSpeed, 0.0, 1.0) : 1.0;
        vel = worldVel.scale(groundLockRatio);
        Vec3d excessVel = worldVel.scale(1.0 - groundLockRatio);
        speed = simSpeed;

        wasGrounded = grounded;
        grounded = input.grounded();

        Vec3d inPos = input.position();
        if (inPos != null) {
            // Teleport / large world discontinuity guard (>3m in a single tick): cleanly re-anchor feet.
            if (pos.dist(inPos) > 3.0) {
                reset(inPos, input.lookYaw(), terrain);
                return;
            }
            double groundH = terrain != null ? terrain.heightAt(inPos.x(), inPos.z(), inPos.y()) : inPos.y();
            double y = grounded ? inPos.y() : Math.max(groundH, inPos.y());
            // When terrain is stepped/sloped, smoothly track groundH instead of teleporting 12.5cm on micro-steps.
            if (terrain != null && grounded && Math.abs(inPos.y() - groundH) < 0.30) {
                double yAlpha = 1.0 - Math.exp(-28.0 * dt);
                y = Math.abs(pos.y() - groundH) < 0.28 ? AnimMath.lerp(pos.y(), groundH, yAlpha) : groundH;
            }
            pos = new Vec3d(inPos.x(), y, inPos.z());
        } else {
            double nx = pos.x() + vel.x() * dt;
            double nz = pos.z() + vel.z() * dt;
            double ny = terrain != null ? terrain.heightAt(nx, nz, pos.y()) : pos.y();
            pos = new Vec3d(nx, ny, nz);
        }

        // Shift carried foot anchors by excess world velocity (worldVel - simVel) BEFORE the
        // foot state machine runs — exact dual of Polygon's treadmill belt shift, guaranteeing
        // <0.01mm bone-for-bone parity across all 22 bones including lift-off & touchdown ticks!
        // On slopes, also carry lift-off & adjust vertical coordinates down/up with excess terrain travel
        // so swinging feet never float above downhill ramps.
        double exDx = excessVel.x() * dt;
        double exDz = excessVel.z() * dt;
        double exDy = (pos.y() - prevPos.y()) * (1.0 - groundLockRatio);
        if (Math.abs(exDx) > 1.0e-7 || Math.abs(exDz) > 1.0e-7) {
            double pyAlpha = 1.0 - Math.exp(-28.0 * dt);
            for (FootState f : new FootState[]{leftFoot, rightFoot}) {
                double pnx = f.plantedPos.x() + exDx;
                double pnz = f.plantedPos.z() + exDz;
                SurfaceSample ps = safeFootSample(pnx, pnz, terrain, pos.y());
                double smoothPy = Math.abs(ps.height() - f.plantedPos.y()) < 0.24
                        ? AnimMath.lerp(f.plantedPos.y(), ps.height(), pyAlpha)
                        : ps.height();
                f.plantedPos = new Vec3d(pnx, smoothPy, pnz);
                f.plantedNormal = ps.normal();
                f.liftOffPos = new Vec3d(f.liftOffPos.x() + exDx, f.liftOffPos.y() + exDy, f.liftOffPos.z() + exDz);
                f.lastPlantedAnchor = new Vec3d(f.lastPlantedAnchor.x() + exDx, smoothPy, f.lastPlantedAnchor.z() + exDz);
                f.adjustFrom = new Vec3d(f.adjustFrom.x() + exDx, f.adjustFrom.y() + exDy, f.adjustFrom.z() + exDz);
                f.adjustTo = new Vec3d(f.adjustTo.x() + exDx, f.adjustTo.y() + exDy, f.adjustTo.z() + exDz);
            }
        }

        // Takeoff & landing shock absorption
        if (wasGrounded && !grounded) {
            airTime = 0.0;
            double lRel = leftFoot.currentPos.sub(pos).rotateY(-bodyYaw).z();
            double rRel = rightFoot.currentPos.sub(pos).rotateY(-bodyYaw).z();
            jumpLeadSide = lRel >= rRel ? 1 : -1;
            leftFoot.planted = false;
            rightFoot.planted = false;
            leftFoot.adjustActive = false;
            rightFoot.adjustActive = false;
            events.add(new AnimEvent("jump_takeoff", 0.75, pos));
        }
        if (!grounded) {
            airTime += dt;
        }
        if (!wasGrounded && grounded) {
            double impactSpeed = Math.max(0.0, -(input.landingSpeed() < -0.1 ? input.landingSpeed() : verticalVel));
            double impactNorm = AnimMath.clamp((impactSpeed - 1.5) / 7.2, 0.20, 1.0)
                    * AnimMath.clamp(profile.massInertia(), 0.7, 1.8);
            landingDipSpring.velocity += AnimMath.clamp(impactNorm * 3.1, 0.45, 3.8);
            landingPitchSpring.velocity += AnimMath.clamp(impactNorm * 3.4, 0.4, 4.2);

            RestFoot restL = restFootWorld(1, pos, bodyYaw, terrain, 0.0);
            RestFoot restR = restFootWorld(-1, pos, bodyYaw, terrain, 0.0);
            plantAtRest(leftFoot, restL);
            plantAtRest(rightFoot, restR);
            events.add(new AnimEvent(impactNorm > 0.62 ? "land_heavy" : "land_soft",
                    AnimMath.clamp(impactNorm, 0.25, 1.0), pos));
        }

        double landingDip = AnimMath.clamp(landingDipSpring.step(0.0, dt), -0.04, 0.22);
        landingPitchSpring.step(0.0, dt);

        boolean isMoving = grounded && speed > 0.14;
        double airB = airBlend.step(grounded ? 0.0 : 1.0, dt);

        // 1. Gait state springs — exact 1:1 Polygon locomotion.js curves!
        double walkRef = profile.walkSpeed();
        double sprintRef = profile.sprintSpeed();
        boolean wantLoot = input.looting() && grounded && !isMoving;
        double lootB = lootBlend.step(wantLoot ? 1.0 : 0.0, dt);
        double crouchTarget = AnimMath.clamp((input.crouching() && !wantLoot ? 1.0 : 0.0)
                + profile.crouchBias() * (1.0 - lootB), 0.0, 1.0);
        double crouchB = crouchBlend.step(crouchTarget, dt);

        double moveTarget = grounded ? AnimMath.smoothstep(0.08, 0.55, speed) : 0.0;
        double runTarget = grounded && crouchB < 0.45
                ? AnimMath.smoothstep(walkRef * 1.18, walkRef * 1.95, speed) : 0.0;
        double sprintTarget = grounded && crouchB < 0.45
                ? AnimMath.smoothstep(AnimMath.lerp(walkRef, sprintRef, 0.55), sprintRef * 0.94, speed) : 0.0;

        double mv = moveWeight.step(moveTarget, dt);
        double runB = runBlend.step(runTarget, dt);
        double sprintB = sprintBlend.step(sprintTarget, dt);
        idleSideSpring.step(idleStanceSide, dt);

        // 2. Facing cascade + turn-in-place — exact 1:1 Polygon locomotion.js!
        double prevBodyYaw = bodyYaw;
        double moveYaw = speed > 0.14 ? Math.atan2(vel.x(), vel.z()) : lookYaw;

        if (speed > 0.14) {
            turnActive = false;
            double desiredBodyYaw = input.strafeMode() ? lookYaw : moveYaw;
            bodyYawSpring.omega = AnimMath.lerp(firstPersonTightFacing ? 11.5 : 8.0, 11.5, runB)
                    / Math.pow(profile.massInertia(), 0.45);
            bodyYaw = bodyYawSpring.step(desiredBodyYaw, dt);
        } else if (grounded) {
            double bodyGoalYaw = hasStationaryBodyYaw ? stationaryBodyYaw : lookYaw;
            double yawDiff = AnimMath.angleDelta(bodyYaw, bodyGoalYaw);
            double triggerDeg = firstPersonTightFacing ? 16.0 : stationaryTurnTriggerDeg;
            double triggerRad = triggerDeg * AnimMath.DEG2RAD;
            if (!turnActive && Math.abs(yawDiff) > triggerRad) {
                turnActive = true;
                turnTargetYaw = bodyGoalYaw;
                turnNextSide = yawDiff > 0.0 ? 1 : -1;
            }
            if (turnActive) {
                double retargetDeg = firstPersonTightFacing ? 6.0 : Math.min(12.0, triggerDeg * 0.5);
                if (Math.abs(AnimMath.angleDelta(turnTargetYaw, bodyGoalYaw)) > retargetDeg * AnimMath.DEG2RAD) {
                    turnTargetYaw = bodyGoalYaw;
                }
                bodyYawSpring.omega = (firstPersonTightFacing ? 11.5 : 6.2) / Math.pow(profile.massInertia(), 0.4);
                bodyYaw = bodyYawSpring.step(turnTargetYaw, dt);
                if (Math.abs(AnimMath.angleDelta(bodyYaw, turnTargetYaw)) < 3.5 * AnimMath.DEG2RAD) {
                    turnActive = false;
                }
            } else {
                bodyYaw = bodyYawSpring.step(bodyYaw, dt);
            }
        } else {
            bodyYawSpring.omega = firstPersonTightFacing ? 9.0 : 4.5;
            bodyYaw = bodyYawSpring.step(lookYaw, dt);
        }

        double headDiffFromBody = AnimMath.clamp(AnimMath.angleDelta(bodyYaw, lookYaw), -1.35, 1.35);
        double chestTargetYaw = AnimMath.wrapAngle(bodyYaw + headDiffFromBody * AnimMath.lerp(0.34, 0.22, mv));
        chestYawSpring.step(chestTargetYaw, dt);
        headYawSpring.step(AnimMath.wrapAngle(bodyYaw + headDiffFromBody), dt);
        headPitchSpring.step(lookPitch, dt);

        // 3. Linear acceleration, turn rate, and 8-way local movement decomposition
        double rawTurnRate = AnimMath.clamp(AnimMath.angleDelta(prevBodyYaw, bodyYaw) / dt, -5.5, 5.5);
        turnRateSpring.step(rawTurnRate, dt);

        Vec3d worldAccel = new Vec3d(
                AnimMath.clamp((vel.x() - prevVel.x()) / dt, -14.0, 14.0),
                0.0,
                AnimMath.clamp((vel.z() - prevVel.z()) / dt, -14.0, 14.0));
        accelLocalSpring.step(worldAccel.rotateY(-bodyYaw), dt);

        Vec3d rawMoveDirLocal = speed > 0.08
                ? vel.rotateY(-bodyYaw).normalize(Vec3d.FORWARD)
                : Vec3d.FORWARD;
        localMoveDirSpring.step(rawMoveDirLocal, dt);
        double strafeW = strafeWeightSpring.step(
                isMoving ? AnimMath.smoothstep(0.35, 0.85, Math.abs(rawMoveDirLocal.x())) : 0.0, dt);
        double backW = backwardWeightSpring.step(
                isMoving ? AnimMath.smoothstep(-0.20, -0.75, rawMoveDirLocal.z()) : 0.0, dt);

        // 4. Advance gait phase strictly from Polygon virtual speed (exact 1:1 Polygon rhythm!)
        double strideLen = strideLength(Math.max(speed, 0.4), runB, crouchB, strafeW, backW);
        if (isMoving) {
            gaitPhase = (gaitPhase + (speed * dt) / strideLen) % 1.0;
        }

        double baseDuty = AnimMath.lerp(
                AnimMath.lerp(0.60, 0.64, Math.max(crouchB, strafeW)),
                0.37,
                AnimMath.smoothstep(0.0, 1.0, runB * 0.78 + sprintB * 0.22));
        double asym = profile.asymmetry();
        double dutyLeft = AnimMath.clamp(baseDuty + asym * 0.07, 0.34, 0.72);
        double dutyRight = AnimMath.clamp(baseDuty - asym * 0.08, 0.30, 0.68);
        double rightPhaseOffset = 0.5 - asym * 0.055;

        // 5. Stop-settle transition
        if (grounded && wasMoving && !isMoving) {
            triggerStopSettle(terrain);
        }
        wasMoving = isMoving;

        // 6. Feet state machine
        if (!grounded) {
            updateAirborneFeet(dt);
        } else if (isMoving) {
            leftFoot.adjustActive = false;
            rightFoot.adjustActive = false;
            updateMovingFoot(leftFoot, gaitPhase, dutyLeft, strideLen, runB, sprintB, crouchB, strafeW, backW,
                    terrain, dt);
            updateMovingFoot(rightFoot, (gaitPhase + rightPhaseOffset) % 1.0, dutyRight, strideLen,
                    runB, sprintB, crouchB, strafeW, backW, terrain, dt);
        } else {
            updateIdleAndTurnFeet(terrain, dt);
        }

        // 7. Zero-lag slope height offset tracking
        SurfaceSample rootSample = terrain != null
                ? terrain.sample(pos.x(), pos.z(), pos.y())
                : new SurfaceSample(pos.y(), Vec3d.UP);
        double rootGroundY = rootSample.height();
        double minPlantedY = rootGroundY;
        if (grounded) {
            if (leftFoot.planted && rightFoot.planted) {
                minPlantedY = Math.min(leftFoot.currentPos.y(), rightFoot.currentPos.y());
            } else if (leftFoot.planted) {
                minPlantedY = leftFoot.currentPos.y();
            } else if (rightFoot.planted) {
                minPlantedY = rightFoot.currentPos.y();
            }
        }
        double rawSlopeOffset = grounded ? AnimMath.clamp(minPlantedY - rootGroundY, -0.22, 0.02) : 0.0;
        pelvisSlopeOffsetSpring.step(rawSlopeOffset, dt);

        Vec3d fwdDir = speed > 0.15
                ? vel.normalize(new Vec3d(Math.sin(bodyYaw), 0.0, Math.cos(bodyYaw)))
                : new Vec3d(Math.sin(bodyYaw), 0.0, Math.cos(bodyYaw));
        double rawSlopeAngle = grounded
                ? Math.asin(AnimMath.clamp(-rootSample.normal().dot(fwdDir), -0.45, 0.45)) : 0.0;
        slopeAngleSpring.step(rawSlopeAngle, dt);

        // 8. Secondary physics (gear bounce)
        double pelvisDeltaY = (telemetry.pelvisHeight - prevPelvisWorldY) / dt;
        prevPelvisWorldY = telemetry.pelvisHeight;
        double bounceTarget = AnimMath.clamp(-pelvisDeltaY * 0.042 + landingDip * 0.18, -0.055, 0.055);
        backpackYSpring.step(bounceTarget, dt);
        backpackRollSpring.step(AnimMath.clamp(
                -turnRateSpring.value * 0.06 - accelLocalSpring.x.value * 0.012, -0.18, 0.18), dt);

        // 9. Update diagnostics snapshot
        telemetry.speed = worldSpeed;
        telemetry.runBlend = runB;
        telemetry.sprintBlend = sprintB;
        telemetry.crouchBlend = crouchB;
        telemetry.lootBlend = lootB;
        telemetry.looting = lootB > 0.35;
        telemetry.strafeWeight = strafeW;
        telemetry.backwardWeight = backW;
        telemetry.strideLength = strideLen;
        telemetry.cadenceSpm = isMoving ? (speed / strideLen) * 120.0 : 0.0;
        telemetry.leftPlanted = leftFoot.planted;
        telemetry.rightPlanted = rightFoot.planted;
        telemetry.leftSlideMm = leftFoot.slideDistance * 1000.0;
        telemetry.rightSlideMm = rightFoot.slideDistance * 1000.0;
        telemetry.doubleSupport = grounded && leftFoot.planted && rightFoot.planted;
        telemetry.flightPhase = !grounded || (!leftFoot.planted && !rightFoot.planted);
        telemetry.grounded = grounded;
        telemetry.airborne = airB > 0.25;
        telemetry.landingDip = landingDip;
        telemetry.inTurnInPlace = turnActive;
        telemetry.backpackBounce = backpackYSpring.value;
        telemetry.backpackRoll = backpackRollSpring.value;
        telemetry.comGroundPos = new Vec3d(pos.x(), rootGroundY, pos.z());
    }

    private static void plantAtRest(FootState f, RestFoot r) {
        f.planted = true;
        f.inSwing = false;
        f.adjustActive = false;
        f.plantedPos = r.pos();
        f.currentPos = r.pos();
        f.plantedYaw = r.yaw();
        f.currentYaw = r.yaw();
        f.plantedNormal = r.normal();
        f.currentNormal = r.normal();
        f.lastPlantedAnchor = r.pos();
        f.liftHeight = 0.0;
        f.footPitch = 0.0;
    }

    private void updateAirborneFeet(double dt) {
        double k = 1.0 - Math.exp(-12.0 * dt);
        double climbFactor = AnimMath.clamp(verticalVel / 5.5, -1.0, 1.0);
        double ascend = Math.max(0.0, climbFactor);
        double descend = Math.max(0.0, -climbFactor);
        double moveBonus = AnimMath.clamp(speed / 4.5, 0.0, 1.0);

        for (FootState foot : new FootState[]{leftFoot, rightFoot}) {
            boolean isLead = foot.side == jumpLeadSide;
            double localX = foot.side * (HumanoidSkeleton.HIP_HALF_WIDTH + 0.025);
            double localZ = (isLead
                    ? (0.14 * ascend + 0.05 * descend)
                    : (-0.13 * ascend - 0.04 * descend)) * (0.55 + 0.45 * moveBonus);
            double tuckY = isLead ? (0.17 * ascend + 0.06 * descend) : (0.11 * ascend + 0.04 * descend);

            Vec3d off = new Vec3d(localX, 0.0, localZ).rotateY(bodyYaw);
            Vec3d targetPos = new Vec3d(pos.x() + off.x(), pos.y() + tuckY, pos.z() + off.z());

            foot.planted = false;
            foot.inSwing = true;
            foot.currentPos = foot.currentPos.lerpTo(targetPos, k);
            foot.plantedPos = foot.currentPos;
            foot.currentYaw = AnimMath.lerpAngle(foot.currentYaw, AnimMath.wrapAngle(bodyYaw + foot.side * 0.06), k);
            foot.currentNormal = Vec3d.UP;
            foot.liftHeight = 0.0;
            foot.footPitch = AnimMath.lerp(foot.footPitch, 0.34 * ascend + 0.14 * descend, k);
            foot.footRoll = 0.0;
            foot.slideDistance = 0.0;
        }
    }

    private void updateMovingFoot(FootState foot, double phase, double duty, double strideLen,
                                  double runB, double sprintB, double crouchB, double strafeW, double backW,
                                  SurfaceSampler terrain, double dt) {
        foot.phase = phase;
        foot.wasPlanted = foot.planted;
        boolean isStance = phase < duty;
        double asym = profile.asymmetry();
        boolean isWeakLeg = foot.side < 0 && asym > 0.0;

        // Exact 1:1 Polygon locomotion.js foot geometry!
        double stepHalfWidth = AnimMath.lerp(HumanoidSkeleton.HIP_HALF_WIDTH + 0.022,
                HumanoidSkeleton.HIP_HALF_WIDTH + 0.012, runB)
                + crouchB * 0.024 + strafeW * 0.022 + (isWeakLeg ? 0.020 * asym : 0.0);

        double legReach = HumanoidSkeleton.THIGH_LENGTH + HumanoidSkeleton.SHIN_LENGTH;
        double slopeAngle = slopeAngleSpring.value;
        double slopeStrideMod = 1.0 - AnimMath.clamp(Math.abs(slopeAngle) * 0.68, 0.0, 0.34);
        double stanceTravel = duty * strideLen * slopeStrideMod;
        double weakScale = isWeakLeg ? (1.0 - 0.24 * asym) : 1.0;
        double reachAhead = Math.min(legReach * 0.55, stanceTravel * 0.50 * weakScale);

        Vec3d travelDir = speed > 0.08
                ? vel.normalize(new Vec3d(Math.sin(bodyYaw), 0.0, Math.cos(bodyYaw)))
                : new Vec3d(Math.sin(bodyYaw), 0.0, Math.cos(bodyYaw));
        Vec3d travelLocal = travelDir.rotateY(-bodyYaw);
        double lateralStep = travelLocal.x() * stanceTravel * weakScale;

        double landLocalX;
        if (strafeW > 0.05) {
            boolean isLeadLateral = foot.side * travelLocal.x() > 0.0;
            double lateralBias = isLeadLateral ? 1.02 : 0.04;
            double normalX = foot.side * stepHalfWidth + travelLocal.x() * reachAhead;
            double strafeX = foot.side * stepHalfWidth + lateralStep * lateralBias;
            landLocalX = AnimMath.lerp(normalX, strafeX, strafeW);
        } else {
            landLocalX = foot.side * stepHalfWidth + travelLocal.x() * reachAhead;
        }
        double landLocalZ = travelLocal.z() * reachAhead;

        // Exact 1:1 Polygon anti-crossover & reach clamp
        double minSideX = HumanoidSkeleton.HIP_HALF_WIDTH * 0.88;
        double maxSideX = legReach * 0.76;
        if (foot.side > 0) {
            landLocalX = AnimMath.clamp(landLocalX, minSideX, maxSideX);
        } else {
            landLocalX = AnimMath.clamp(landLocalX, -maxSideX, -minSideX);
        }

        Vec3d landOffWorld = new Vec3d(landLocalX, 0.0, landLocalZ).rotateY(bodyYaw);
        double lx = pos.x() + landOffWorld.x();
        double lz = pos.z() + landOffWorld.z();
        SurfaceSample landSample = safeFootSample(lx, lz, terrain, pos.y());
        Vec3d landingPos = new Vec3d(lx, landSample.height(), lz);

        double diagYawBias = AnimMath.clamp(Math.atan2(travelLocal.x(), Math.max(0.25, Math.abs(travelLocal.z()))) * 0.32,
                -0.40, 0.40) * (1.0 - backW * 0.65);
        double landingYaw = AnimMath.wrapAngle(bodyYaw + diagYawBias + foot.side * AnimMath.lerp(0.06, 0.025, runB));

        if (isStance) {
            double s = phase / Math.max(0.01, duty);
            if (!foot.wasPlanted) {
                foot.planted = true;
                foot.inSwing = false;
                foot.plantedPos = landingPos;
                foot.plantedYaw = landingYaw;
                foot.plantedNormal = landSample.normal();
                foot.lastPlantedAnchor = landingPos;
                foot.slideDistance = 0.0;
                events.add(new AnimEvent(foot.side > 0 ? "footstep_l" : "footstep_r",
                        AnimMath.clamp(0.45 + runB * 0.55, 0.2, 1.0), landingPos));
            }

            Vec3d relPlanted = foot.plantedPos.sub(pos).rotateY(-bodyYaw);
            double rpx = relPlanted.x();
            double rpz = relPlanted.z();
            boolean adjusted = false;
            double horizDist = Math.hypot(rpx, rpz);
            double maxAnchorDist = legReach * 0.80;
            if (horizDist > maxAnchorDist) {
                double pull = maxAnchorDist / horizDist;
                rpx *= pull;
                rpz *= pull;
                adjusted = true;
            }
            if (strafeW > 0.25) {
                double minStanceSide = HumanoidSkeleton.HIP_HALF_WIDTH * 0.65;
                if (foot.side > 0 && rpx < minStanceSide) {
                    rpx = minStanceSide;
                    adjusted = true;
                } else if (foot.side < 0 && rpx > -minStanceSide) {
                    rpx = -minStanceSide;
                    adjusted = true;
                }
            }
            if (adjusted) {
                Vec3d wOff = new Vec3d(rpx, 0.0, rpz).rotateY(bodyYaw);
                double px = pos.x() + wOff.x();
                double pz = pos.z() + wOff.z();
                SurfaceSample clampedSample = safeFootSample(px, pz, terrain, pos.y());
                foot.plantedPos = new Vec3d(px, clampedSample.height(), pz);
                foot.plantedNormal = clampedSample.normal();
            }

            foot.slideDistance = Math.hypot(
                    foot.plantedPos.x() - foot.lastPlantedAnchor.x(),
                    foot.plantedPos.z() - foot.lastPlantedAnchor.z());

            double strikePitch = -AnimMath.lerp(0.28, 0.08, sprintB) * (1.0 - crouchB * 0.50)
                    * (1.0 - strafeW * 0.65) * (isWeakLeg ? 0.55 : 1.0);
            double pushPitch = AnimMath.lerp(0.46, 0.74, runB * 0.7 + sprintB * 0.3)
                    * (1.0 - crouchB * 0.35) * (1.0 - strafeW * 0.55) * (isWeakLeg ? 0.65 : 1.0);

            double pitch;
            if (backW > 0.45) {
                if (s < 0.22) pitch = AnimMath.lerp(0.24 * (1.0 - crouchB * 0.4), 0.0, AnimMath.smootherstep(0.0, 0.22, s));
                else if (s < 0.72) pitch = 0.0;
                else pitch = AnimMath.lerp(0.0, -0.18, AnimMath.smoothstep(0.72, 1.0, s));
            } else {
                if (s < 0.18) pitch = AnimMath.lerp(strikePitch, 0.0, AnimMath.smootherstep(0.0, 0.18, s));
                else if (s < 0.58) pitch = 0.0;
                else pitch = AnimMath.lerp(0.0, pushPitch, AnimMath.smoothstep(0.58, 1.0, s));
            }

            foot.currentPos = foot.plantedPos;
            foot.currentYaw = foot.plantedYaw;
            foot.currentNormal = foot.plantedNormal;
            foot.footPitch = pitch;
            foot.footRoll = 0.0;
            foot.liftHeight = 0.0;
            foot.swingU = 0.0;
        } else {
            double u = AnimMath.clamp((phase - duty) / Math.max(0.01, 1.0 - duty), 0.0, 1.0);
            if (foot.wasPlanted) {
                foot.planted = false;
                foot.inSwing = true;
                foot.liftOffPos = foot.plantedPos;
                foot.liftOffYaw = foot.plantedYaw;
            }
            foot.swingU = u;
            foot.slideDistance = 0.0;

            double horizU = AnimMath.smootherstep(0.0, 1.0, u);
            Vec3d p = foot.liftOffPos.lerpTo(landingPos, horizU);

            double vertU = landingPos.y() < foot.liftOffPos.y() ? Math.pow(u, 0.75) : horizU;
            double baseLineY = AnimMath.lerp(foot.liftOffPos.y(), landingPos.y(), vertU);
            SurfaceSample underSample = safeFootSample(p.x(), p.z(), terrain, pos.y());
            // True obstacle clearance = height protruding ABOVE the chord from liftOffPos to landingPos.
            // Never treat the higher rear liftOffPos on a downhill slope as an obstacle ahead of the foot!
            double chordExcess = 0.0;
            if (terrain != null) {
                for (int k = 1; k <= 4; k++) {
                    double s = k * 0.20;
                    double sx = AnimMath.lerp(foot.liftOffPos.x(), landingPos.x(), s);
                    double sz = AnimMath.lerp(foot.liftOffPos.z(), landingPos.z(), s);
                    double chordY = AnimMath.lerp(foot.liftOffPos.y(), landingPos.y(), s);
                    double sh = terrain.heightAt(sx, sz, pos.y());
                    if (sh - pos.y() <= 0.26) {
                        chordExcess = Math.max(chordExcess, sh - chordY);
                    }
                }
            }
            double stepClearance = AnimMath.clamp(chordExcess, 0.0, 0.20);
            double rawFloorY = landingPos.y() < foot.liftOffPos.y()
                    ? baseLineY
                    : Math.max(baseLineY, Math.min(underSample.height(), baseLineY + 0.14));
            double prevSwingY = foot.wasPlanted ? foot.liftOffPos.y() : foot.currentPos.y();
            double swingYAlpha = 1.0 - Math.exp(-32.0 * dt);
            double surfaceFloorY = Math.abs(rawFloorY - prevSwingY) < 0.22
                    ? AnimMath.lerp(prevSwingY, rawFloorY, swingYAlpha)
                    : rawFloorY;

            // Exact 1:1 Polygon locomotion.js swing arc & rear heel kick!
            double uphillLiftScale = 1.0 - AnimMath.clamp(slopeAngle * 0.95, 0.0, 0.35);
            double downhillLiftScale = 1.0 - AnimMath.clamp(-slopeAngle * 0.55, 0.0, 0.35);
            double tacticalLiftScale = 1.0 - crouchB * 0.32 - strafeW * 0.22 - backW * 0.18;
            double baseLift = (AnimMath.lerp(0.072, 0.145, runB) + sprintB * 0.050)
                    * (legReach / 0.62) * uphillLiftScale * downhillLiftScale * AnimMath.clamp(tacticalLiftScale, 0.48, 1.0);
            double weakLiftScale = isWeakLeg ? (1.0 - 0.55 * asym) : 1.0;
            double shapedU = Math.pow(u, AnimMath.lerp(0.88, 0.76, runB));
            double arc = Math.sin(shapedU * Math.PI);
            double estPelvisY = pos.y() + HumanoidSkeleton.PELVIS_HEIGHT + pelvisSlopeOffsetSpring.value
                    - Math.max(0.0, -slopeAngle) * 0.05;
            double maxSafeLift = Math.max(0.0, (estPelvisY - HumanoidSkeleton.ANKLE_HEIGHT - 0.40) - surfaceFloorY);
            double lift = Math.min(maxSafeLift,
                    (baseLift * weakLiftScale) * Math.pow(arc, 1.18) + stepClearance * Math.sin(u * Math.PI));

            if (runB > 0.05 && backW < 0.3 && strafeW < 0.5) {
                double kickEnv = Math.sin(AnimMath.clamp(u / 0.65, 0.0, 1.0) * Math.PI);
                double kickBack = -0.072 * runB * (0.68 + 0.32 * sprintB) * kickEnv;
                p = p.addScaled(travelDir, kickBack);
            }

            if (strafeW > 0.25) {
                Vec3d relSwing = p.sub(pos).rotateY(-bodyYaw);
                double minSwingSide = HumanoidSkeleton.HIP_HALF_WIDTH * 0.85;
                if (foot.side > 0 && relSwing.x() < minSwingSide) {
                    Vec3d wOff = new Vec3d(minSwingSide, 0.0, relSwing.z()).rotateY(bodyYaw);
                    p = new Vec3d(pos.x() + wOff.x(), p.y(), pos.z() + wOff.z());
                } else if (foot.side < 0 && relSwing.x() > -minSwingSide) {
                    Vec3d wOff = new Vec3d(-minSwingSide, 0.0, relSwing.z()).rotateY(bodyYaw);
                    p = new Vec3d(pos.x() + wOff.x(), p.y(), pos.z() + wOff.z());
                }
            }

            foot.currentPos = new Vec3d(p.x(), surfaceFloorY, p.z());
            foot.liftHeight = lift;
            foot.currentYaw = AnimMath.lerpAngle(foot.liftOffYaw, landingYaw, horizU);
            foot.currentNormal = foot.plantedNormal.lerpTo(landSample.normal(), horizU).normalize();

            double pushPitch = AnimMath.lerp(0.48, 0.76, runB * 0.7 + sprintB * 0.3) * (isWeakLeg ? 0.65 : 1.0);
            double strikePitch = -AnimMath.lerp(0.28, 0.08, sprintB) * (1.0 - crouchB * 0.45) * (isWeakLeg ? 0.55 : 1.0);
            if (u < 0.32) {
                foot.footPitch = AnimMath.lerp(pushPitch, 0.16 * (1.0 + runB * 0.8), AnimMath.smoothstep(0.0, 0.32, u));
            } else if (u < 0.72) {
                foot.footPitch = AnimMath.lerp(0.16 * (1.0 + runB * 0.8), strikePitch * 0.7, AnimMath.smoothstep(0.32, 0.72, u));
            } else {
                foot.footPitch = AnimMath.lerp(strikePitch * 0.7, strikePitch, AnimMath.smoothstep(0.72, 1.0, u));
            }
            foot.footRoll = 0.0;
        }
    }

    private void triggerStopSettle(SurfaceSampler terrain) {
        RestFoot restL = restFootWorld(1, pos, bodyYaw, terrain, 0.0);
        RestFoot restR = restFootWorld(-1, pos, bodyYaw, terrain, 0.0);
        double distL = Math.hypot(leftFoot.currentPos.x() - restL.pos().x(), leftFoot.currentPos.z() - restL.pos().z());
        double distR = Math.hypot(rightFoot.currentPos.x() - restR.pos().x(), rightFoot.currentPos.z() - restR.pos().z());

        if (distL > 0.09 || distR > 0.09) {
            boolean pickLeft = (!leftFoot.planted && rightFoot.planted)
                    || (leftFoot.planted == rightFoot.planted && distL >= distR);
            if (pickLeft) {
                anchorPlanted(rightFoot, terrain);
                startAdjust(leftFoot, restL);
            } else {
                anchorPlanted(leftFoot, terrain);
                startAdjust(rightFoot, restR);
            }
        } else {
            anchorPlanted(leftFoot, terrain);
            anchorPlanted(rightFoot, terrain);
        }
    }

    private void anchorPlanted(FootState foot, SurfaceSampler terrain) {
        SurfaceSample sample = safeFootSample(foot.currentPos.x(), foot.currentPos.z(), terrain, pos.y());
        foot.adjustActive = false;
        foot.planted = true;
        foot.inSwing = false;
        foot.plantedPos = new Vec3d(foot.currentPos.x(), sample.height(), foot.currentPos.z());
        foot.currentPos = foot.plantedPos;
        foot.plantedYaw = foot.currentYaw;
        foot.plantedNormal = sample.normal();
        foot.lastPlantedAnchor = foot.plantedPos;
        foot.liftHeight = 0.0;
    }

    private static void startAdjust(FootState foot, RestFoot rest) {
        foot.adjustActive = true;
        foot.adjustT = 0.0;
        foot.adjustDur = 0.24;
        foot.adjustFrom = foot.currentPos;
        foot.adjustFromYaw = foot.currentYaw;
        foot.adjustTo = rest.pos();
        foot.adjustToYaw = rest.yaw();
    }

    private void updateIdleAndTurnFeet(SurfaceSampler terrain, double dt) {
        double lootW = AnimMath.clamp(lootBlend.value, 0.0, 1.0);
        RestFoot restL = restFootWorld(1, pos, bodyYaw, terrain, lootW);
        RestFoot restR = restFootWorld(-1, pos, bodyYaw, terrain, lootW);

        if (lootW > 0.02 && !turnActive) {
            double kPos = 1.0 - Math.exp(-10.5 * dt);
            FootState[] feet = {leftFoot, rightFoot};
            RestFoot[] rests = {restL, restR};
            for (int i = 0; i < 2; i++) {
                FootState foot = feet[i];
                RestFoot rest = rests[i];
                foot.adjustActive = false;
                foot.wasPlanted = foot.planted;
                foot.planted = true;
                foot.inSwing = false;
                Vec3d nextP = foot.plantedPos.lerpTo(rest.pos(), kPos);
                SurfaceSample s = safeFootSample(nextP.x(), nextP.z(), terrain, pos.y());
                foot.plantedPos = new Vec3d(nextP.x(), s.height(), nextP.z());
                foot.plantedNormal = s.normal();
                foot.currentPos = foot.plantedPos;
                foot.plantedYaw = AnimMath.lerpAngle(foot.plantedYaw, rest.yaw(), kPos);
                foot.currentYaw = foot.plantedYaw;
                foot.currentNormal = s.normal();
                foot.lastPlantedAnchor = foot.plantedPos;
                foot.liftHeight = 0.0;
                double targetPitch = foot.side < 0 ? 1.18 * lootW : 0.0;
                foot.footPitch = AnimMath.lerp(foot.footPitch, targetPitch, kPos);
                foot.footRoll = 0.0;
                foot.slideDistance = 0.0;
            }
            return;
        }

        double distL = Math.hypot(leftFoot.currentPos.x() - restL.pos().x(), leftFoot.currentPos.z() - restL.pos().z());
        double distR = Math.hypot(rightFoot.currentPos.x() - restR.pos().x(), rightFoot.currentPos.z() - restR.pos().z());
        double yawErrL = Math.abs(AnimMath.angleDelta(leftFoot.currentYaw, restL.yaw()));
        double yawErrR = Math.abs(AnimMath.angleDelta(rightFoot.currentYaw, restR.yaw()));

        if (!leftFoot.adjustActive && !rightFoot.adjustActive) {
            boolean needL = distL > 0.12 || yawErrL > 26.0 * AnimMath.DEG2RAD;
            boolean needR = distR > 0.12 || yawErrR > 26.0 * AnimMath.DEG2RAD;
            if (needL || needR) {
                boolean pickLeft = needL && (!needR || turnNextSide > 0);
                FootState f = pickLeft ? leftFoot : rightFoot;
                RestFoot target = pickLeft ? restL : restR;
                f.adjustActive = true;
                f.adjustT = 0.0;
                f.adjustDur = 0.22;
                f.adjustFrom = f.currentPos;
                f.adjustFromYaw = f.currentYaw;
                f.adjustTo = target.pos();
                f.adjustToYaw = target.yaw();
                turnNextSide = -turnNextSide;
            }
        }

        FootState[] feet = {leftFoot, rightFoot};
        RestFoot[] rests = {restL, restR};
        for (int i = 0; i < 2; i++) {
            FootState foot = feet[i];
            RestFoot rest = rests[i];
            foot.wasPlanted = foot.planted;
            if (foot.adjustActive) {
                foot.adjustT += dt;
                foot.adjustTo = rest.pos();
                foot.adjustToYaw = rest.yaw();
                double u = AnimMath.clamp(foot.adjustT / foot.adjustDur, 0.0, 1.0);
                double s = AnimMath.smootherstep(0.0, 1.0, u);
                foot.planted = false;
                foot.inSwing = true;
                Vec3d p = foot.adjustFrom.lerpTo(foot.adjustTo, s);
                SurfaceSample sample = safeFootSample(p.x(), p.z(), terrain, pos.y());
                foot.currentPos = new Vec3d(p.x(), AnimMath.lerp(foot.adjustFrom.y(), foot.adjustTo.y(), s), p.z());
                foot.currentNormal = sample.normal();
                foot.currentYaw = AnimMath.lerpAngle(foot.adjustFromYaw, foot.adjustToYaw, s);
                foot.liftHeight = 0.075 * Math.sin(u * Math.PI);
                foot.footPitch = 0.14 * Math.sin(u * Math.PI * 2.0) * (1.0 - u);
                foot.slideDistance = 0.0;
                if (u >= 1.0) {
                    foot.adjustActive = false;
                    foot.planted = true;
                    foot.inSwing = false;
                    foot.plantedPos = foot.adjustTo;
                    foot.plantedYaw = foot.adjustToYaw;
                    foot.plantedNormal = rest.normal();
                    foot.lastPlantedAnchor = foot.plantedPos;
                    foot.liftHeight = 0.0;
                    foot.footPitch = 0.0;
                    events.add(new AnimEvent(foot.side > 0 ? "footstep_l" : "footstep_r", 0.28, foot.plantedPos));
                }
            } else {
                foot.planted = true;
                foot.inSwing = false;
                foot.liftHeight = 0.0;
                foot.footPitch = AnimMath.lerp(foot.footPitch, 0.0, Math.min(1.0, dt * 16.0));
                foot.footRoll = 0.0;
                foot.currentPos = foot.plantedPos;
                foot.currentYaw = foot.plantedYaw;
                foot.slideDistance = 0.0;
            }
        }
    }

    /** Pure pose evaluation (never mutates clocks). */
    public SkeletonPose evaluatePose(SkeletonPose outPose) {
        outPose.reset();

        double mv = AnimMath.clamp(moveWeight.value, 0.0, 1.0);
        double runB = AnimMath.clamp(runBlend.value, 0.0, 1.0);
        double sprintB = AnimMath.clamp(sprintBlend.value, 0.0, 1.0);
        double crouchB = AnimMath.clamp(crouchBlend.value, 0.0, 1.0);
        double lootB = AnimMath.clamp(lootBlend.value, 0.0, 1.0);
        double airB = AnimMath.clamp(airBlend.value, 0.0, 1.0);
        double strafeW = AnimMath.clamp(strafeWeightSpring.value, 0.0, 1.0);
        double backW = AnimMath.clamp(backwardWeightSpring.value, 0.0, 1.0);
        double landingDip = AnimMath.clamp(landingDipSpring.value, -0.04, 0.22);
        double landingPitch = AnimMath.clamp(landingPitchSpring.value, -0.1, 0.34);
        double asym = profile.asymmetry();

        double phi = gaitPhase * AnimMath.TAU;
        double sin1 = Math.sin(phi);
        double cos1 = Math.cos(phi);
        double cos2 = Math.cos(phi * 2.0);
        double sin2 = Math.sin(phi * 2.0);

        double breathPhase = time * profile.breathRate() * AnimMath.TAU;
        double breath = Math.sin(breathPhase) * profile.breathDepth();
        double breathSlow = Math.sin(breathPhase * 0.43 + 1.2) * profile.breathDepth();
        double idleWeight = 1.0 - mv;

        // 1. Root world transform
        outPose.setOffset(HumanoidSkeleton.ROOT, pos.x(), 0.0, pos.z());
        outPose.setRot(HumanoidSkeleton.ROOT, Quatd.fromAxisAngle(Vec3d.UP, bodyYaw));

        // 2. Pelvis 6-DOF kinematics — exact 1:1 mirror of anim-studio Polygon locomotion.js!
        double walkBounce = -cos2 * 0.018 * (1.0 - runB);
        double runBounce = Math.cos(phi * 2.0 - 0.55) * (0.044 * runB + 0.022 * sprintB);
        double limpDrop = asym > 0.0 ? (-Math.max(0.0, -sin1) * 0.032 * asym * mv) : 0.0;

        double downhillCushion = Math.max(0.0, -slopeAngleSpring.value) * 0.05 * mv * (1.0 - airB);
        double baseDrop = profile.pelvisDropBase()
                + runB * 0.024
                + sprintB * 0.016
                + crouchB * 0.195
                + lootB * 0.270
                + (strafeW * 0.022 + backW * 0.018) * mv
                + downhillCushion
                + landingDip;

        double supportGroundY = pos.y() + pelvisSlopeOffsetSpring.value;
        double plantedLowY = pos.y();
        if (grounded) {
            if (leftFoot.planted && rightFoot.planted) {
                plantedLowY = Math.min(leftFoot.currentPos.y(), rightFoot.currentPos.y());
            } else if (leftFoot.planted) {
                plantedLowY = leftFoot.currentPos.y();
            } else if (rightFoot.planted) {
                plantedLowY = rightFoot.currentPos.y();
            }
        }
        // Keep pelvis grounded smoothly without 1-frame 30cm snaps when stepping down slopes/stairs
        double smoothSupportY = grounded ? Math.min(supportGroundY, Math.max(plantedLowY, supportGroundY - 0.08)) : pos.y();
        double maxSafePelvisY = grounded
                ? smoothSupportY + HumanoidSkeleton.ANKLE_HEIGHT
                        + (HumanoidSkeleton.THIGH_LENGTH + HumanoidSkeleton.SHIN_LENGTH) * 0.996
                : pos.y() + HumanoidSkeleton.PELVIS_HEIGHT + 0.10;
        double minSafePelvisY = pos.y() + HumanoidSkeleton.PELVIS_HEIGHT - AnimMath.lerp(0.32, 0.36, lootB);

        double desiredPelvisWorldY = supportGroundY + HumanoidSkeleton.PELVIS_HEIGHT - baseDrop
                + (walkBounce + runBounce + limpDrop) * mv * (1.0 - airB) * (1.0 - crouchB * 0.45)
                - 0.004 * breath * idleWeight * (1.0 - airB);
        desiredPelvisWorldY = AnimMath.clamp(desiredPelvisWorldY, minSafePelvisY, maxSafePelvisY);

        double stanceSide = idleSideSpring.value;
        double idleShift = stanceSide * 0.018 * idleWeight * (1.0 - lootB)
                + Math.sin(time * 0.35) * 0.006 * idleWeight * (1.0 - lootB);
        double gaitSwayAmp = AnimMath.lerp(0.034, 0.018, runB) * profile.hipSwayScale()
                * (1.0 - airB) * (1.0 - strafeW * 0.55);
        double limpShift = asym * 0.032 * (0.4 + 0.6 * mv) * (1.0 - lootB);
        double pelvisLocalX = idleShift * (1.0 - airB) + sin1 * gaitSwayAmp * mv + limpShift - lootB * 0.020;

        double pelvisLocalZ = (0.012 * sin2 * runB + AnimMath.clamp(accelLocalSpring.z.value * 0.006, -0.04, 0.04)) * mv
                - crouchB * 0.048 - lootB * 0.010 - landingDip * 0.14;

        double pelvicList = (AnimMath.lerp(0.055, 0.085, runB) * sin1 * mv * (1.0 - airB)
                + 0.022 * stanceSide * idleWeight * (1.0 - airB) * (1.0 - lootB)) * profile.hipSwayScale()
                - lootB * 0.04;
        double strafePelvisYaw = AnimMath.clamp(localMoveDirSpring.x.value * 0.22 * strafeW, -0.25, 0.25);
        double pelvicYaw = -cos1 * AnimMath.lerp(0.095, 0.165, runB) * mv * (1.0 - airB) * (1.0 - strafeW * 0.5)
                + strafePelvisYaw - lootB * 0.10;
        double accelForward = accelLocalSpring.z.value;
        double accelLateral = accelLocalSpring.x.value;
        double turnRate = turnRateSpring.value;
        double pelvicPitch = (0.035 + 0.065 * runB + 0.04 * sprintB) * mv * (1.0 - backW * 0.5)
                + AnimMath.clamp(accelForward * 0.016, -0.10, 0.14)
                + crouchB * 0.20
                + lootB * 0.48
                + landingPitch * 0.38
                + airB * AnimMath.clamp(-verticalVel * 0.022, -0.10, 0.14);

        outPose.setOffset(HumanoidSkeleton.PELVIS, pelvisLocalX, desiredPelvisWorldY - HumanoidSkeleton.PELVIS_HEIGHT, pelvisLocalZ);
        outPose.setEuler(HumanoidSkeleton.PELVIS, pelvicPitch, pelvicYaw, pelvicList);

        // 3. Spine & Chest — exact 1:1 mirror of anim-studio Polygon locomotion.js!
        double chestRelYaw = AnimMath.angleDelta(bodyYaw, chestYawSpring.value);
        double counterTwist = -pelvicYaw * AnimMath.lerp(1.55, 1.95, runB) * (1.0 - strafeW * 0.55) * (1.0 - airB)
                - strafePelvisYaw * 0.85;
        double totalTorsoYaw = chestRelYaw + counterTwist;

        double slopeLean = slopeAngleSpring.value * (0.42 * mv + 0.15) * (1.0 - airB);
        double speedLean = (0.055 * mv + 0.14 * runB + 0.11 * sprintB) * profile.spineLeanScale() * (1.0 - backW * 0.65);
        double backLean = backW * 0.09 * mv;
        double accelLean = AnimMath.clamp(accelForward * 0.032 * profile.massInertia(), -0.22, 0.26);
        double totalTorsoPitch = profile.slouchPitch() + speedLean + backLean + accelLean + slopeLean
                + crouchB * 0.28 + landingPitch * 0.62 + airB * 0.09 - 0.014 * breath;

        double strafeBank = AnimMath.clamp(-localMoveDirSpring.x.value * 0.085 * strafeW * mv, -0.10, 0.10);
        double bankRoll = AnimMath.clamp(-turnRate * speed * 0.034 * profile.massInertia(), -0.24, 0.24)
                + AnimMath.clamp(accelLateral * 0.018, -0.10, 0.10) + strafeBank;
        double limpRoll = -asym * 0.055 * (0.5 + 0.5 * mv);
        double totalTorsoRoll = -pelvicList * 0.85 + bankRoll + limpRoll + 0.008 * breathSlow * idleWeight;

        outPose.setEuler(HumanoidSkeleton.SPINE, totalTorsoPitch * 0.44, totalTorsoYaw * 0.42, totalTorsoRoll * 0.45);
        outPose.setEuler(HumanoidSkeleton.CHEST, totalTorsoPitch * 0.56, totalTorsoYaw * 0.58, totalTorsoRoll * 0.55);

        outPose.setRot(HumanoidSkeleton.NECK, Quatd.IDENTITY);
        outPose.setRot(HumanoidSkeleton.HEAD, Quatd.IDENTITY);

        // 4. Arms
        solveArm(outPose, +1, phi, mv, runB, sprintB, crouchB, airB, landingDip, breath, breathSlow, asym);
        solveArm(outPose, -1, phi, mv, runB, sprintB, crouchB, airB, landingDip, breath, breathSlow, asym);

        // 5. FK for pelvis + torso -> Exact quaternion vestibular head stabilization -> 2-Bone Leg IK
        HumanoidSkeleton.computeWorldTransforms(outPose, upperScratch);

        Quatd chestWorldRot = upperScratch.worldRot[HumanoidSkeleton.CHEST];
        double headWorldYaw = headYawSpring.value;
        double headWorldPitch = headPitchSpring.value + 0.008 * breath * idleWeight
                + AnimMath.clamp(slopeAngleSpring.value * 0.25, -0.12, 0.12);
        double headWorldRoll = bankRoll * 0.16;
        Quatd targetHeadWorld = Quatd.fromEulerYXZ(headWorldPitch, headWorldYaw, headWorldRoll);
        Quatd headDeltaFromChest = chestWorldRot.conjugate().mul(targetHeadWorld).normalize();
        outPose.setRot(HumanoidSkeleton.NECK, Quatd.slerp(Quatd.IDENTITY, headDeltaFromChest, 0.34));
        outPose.setRot(HumanoidSkeleton.HEAD, Quatd.slerp(Quatd.IDENTITY, headDeltaFromChest, 0.66));

        Vec3d leftAnkleTarget = TwoBoneIk.computeAnklePosForGroundContact(
                leftFoot.currentPos, leftFoot.currentNormal, leftFoot.currentYaw,
                contactRollPitch(leftFoot), leftFoot.liftHeight);
        Vec3d rightAnkleTarget = TwoBoneIk.computeAnklePosForGroundContact(
                rightFoot.currentPos, rightFoot.currentNormal, rightFoot.currentYaw,
                contactRollPitch(rightFoot), rightFoot.liftHeight);

        double legMaxBend = AnimMath.lerp(1.82, 2.18, lootB);
        LegIkResult leftIk = TwoBoneIk.solveLegIk(outPose, upperScratch, +1, new LegIkTarget(
                leftAnkleTarget, leftFoot.currentYaw, leftFoot.currentNormal,
                leftFoot.footPitch, leftFoot.footRoll, legMaxBend));
        LegIkResult rightIk = TwoBoneIk.solveLegIk(outPose, upperScratch, -1, new LegIkTarget(
                rightAnkleTarget, rightFoot.currentYaw, rightFoot.currentNormal,
                rightFoot.footPitch, rightFoot.footRoll, legMaxBend));

        telemetry.pelvisHeight = desiredPelvisWorldY;
        telemetry.leftKneeDeg = leftIk.kneeBend() * AnimMath.RAD2DEG;
        telemetry.rightKneeDeg = rightIk.kneeBend() * AnimMath.RAD2DEG;
        return outPose;
    }

    private double contactRollPitch(FootState foot) {
        if (!grounded) {
            return 0.0;
        }
        if (foot.planted) {
            return foot.footPitch;
        }
        double fadeOut = 1.0 - AnimMath.smoothstep(0.0, 0.22, foot.swingU);
        double fadeIn = AnimMath.smoothstep(0.78, 1.0, foot.swingU);
        return foot.footPitch * Math.max(fadeOut, fadeIn);
    }

    private void solveArm(SkeletonPose pose, int side, double phi, double mv, double runB, double sprintB,
                          double crouchB, double airB, double landingDip, double breath, double breathSlow, double asym) {
        boolean isLeft = side > 0;
        int clavIdx = isLeft ? HumanoidSkeleton.CLAVICLE_L : HumanoidSkeleton.CLAVICLE_R;
        int upperIdx = isLeft ? HumanoidSkeleton.UPPER_ARM_L : HumanoidSkeleton.UPPER_ARM_R;
        int foreIdx = isLeft ? HumanoidSkeleton.FOREARM_L : HumanoidSkeleton.FOREARM_R;
        int handIdx = isLeft ? HumanoidSkeleton.HAND_L : HumanoidSkeleton.HAND_R;

        double lagPhi = phi - 0.28;
        double armSwing = -side * Math.cos(lagPhi);
        double armVel = side * Math.sin(lagPhi);

        // Exact 1:1 mirror of anim-studio Polygon locomotion.js _solveArm!
        double weakArmScale = (!isLeft && asym > 0.0) ? (1.0 - 0.38 * asym) : 1.0;
        double swingScale = profile.armSwingScale() * weakArmScale * (1.0 - airB * 0.85);

        double airRaise = airB * (-0.38 - 0.22 * AnimMath.clamp(verticalVel / 6.0, -1.0, 1.0));
        double airAbduct = airB * (0.28 + 0.14 * AnimMath.clamp(-verticalVel / 6.0, 0.0, 1.0));
        double landAbduct = AnimMath.clamp(landingDip * 1.15, 0.0, 0.22);

        double clavBreathLift = side * (0.018 * breath);
        double clavProtractYaw = -side * (0.055 + 0.08 * runB) * armSwing * mv * swingScale;
        double clavLift = clavBreathLift + side * ((0.025 * runB + 0.025 * Math.max(0.0, armSwing) * runB) * mv + airB * 0.09);
        pose.setEuler(clavIdx, 0.0, clavProtractYaw, clavLift);

        double idlePitch = -0.055 - 0.018 * breath + (side == idleStanceSide ? -0.025 : 0.015);
        double walkPitch = -armSwing * 0.44 * swingScale - 0.06;
        double runAmp = AnimMath.lerp(0.76, 1.08, sprintB) * swingScale;
        double runPitch = -0.20 - armSwing * runAmp;

        double movePitch = AnimMath.lerp(walkPitch, runPitch, runB) - crouchB * 0.16;
        double upperPitch = AnimMath.lerp(AnimMath.lerp(idlePitch, movePitch, mv), airRaise, airB) - landingDip * 0.75;
        double upperYaw = side * (AnimMath.lerp(0.05, 0.22, runB) + Math.max(0.0, armSwing) * 0.20 * runB) * mv * (1.0 - airB);

        boolean heavySuit = "heavy".equals(profile.id()) || "player_heavy".equals(profile.id());
        double armorClearance = heavySuit ? 0.11 : 0.07;
        double upperRoll = side * (armorClearance + 0.015 * Math.abs(breath)
                + (0.045 + 0.065 * runB) * mv + 0.065 * Math.max(0.0, -armSwing) * runB * mv
                + airAbduct + landAbduct);
        pose.setEuler(upperIdx, upperPitch, upperYaw, upperRoll);

        double idleElbow = -0.23 - 0.02 * breathSlow - crouchB * 0.34;
        double walkElbow = -(0.22 + 0.34 * Math.max(0.0, armSwing) + 0.08 * (1.0 + armSwing) * 0.5) * swingScale - crouchB * 0.34;
        double runElbow = -(AnimMath.lerp(1.42, 1.68, sprintB) + 0.34 * Math.max(0.0, armSwing)
                - 0.16 * Math.max(0.0, -armSwing)) * AnimMath.clamp(swingScale, 0.72, 1.15);
        double airElbow = -(0.62 + 0.24 * Math.max(0.0, verticalVel / 6.0));
        double elbowFlex = AnimMath.clamp(
                AnimMath.lerp(AnimMath.lerp(idleElbow, AnimMath.lerp(walkElbow, runElbow, runB), mv), airElbow, airB)
                        - landingDip * 1.1,
                -2.25, -0.06);
        double forearmTwist = -side * AnimMath.lerp(0.18, 0.32, runB);
        pose.setEuler(foreIdx, elbowFlex, forearmTwist, 0.0);

        double wristPitch = AnimMath.clamp(armVel * AnimMath.lerp(0.07, 0.14, runB) * mv - 0.04 * (1.0 - mv), -0.25, 0.25);
        double wristRoll = -side * (0.04 + 0.05 * runB * mv);
        pose.setEuler(handIdx, wristPitch, 0.0, wristRoll);
    }
}
