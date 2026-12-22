package com.raidpack.anim;

import com.raidpack.anim.AnimMath.Quatd;
import com.raidpack.anim.AnimMath.Vec3d;
import com.raidpack.anim.HumanoidSkeleton.SkeletonPose;
import com.raidpack.anim.HumanoidSkeleton.WorldTransforms;

/**
 * Analytical Two-Bone Inverse Kinematics with soft extension damping (anti-knee-pop),
 * configurable anatomical flexion limits, and grounded foot-to-surface alignment.
 */
public final class TwoBoneIk {
    private TwoBoneIk() {
    }

    public record LimbSolution(
            Quatd upperWorldRot,
            Quatd lowerLocalRot,
            Quatd lowerWorldRot,
            Vec3d jointWorldPos,
            Vec3d endWorldPos,
            double bendAngle,
            double stretchRatio) {
    }

    public record LegIkTarget(
            Vec3d anklePos,
            double footYaw,
            Vec3d groundNormal,
            double footPitch,
            double footRoll,
            double maxBendRad) {
    }

    public record LegIkResult(
            Vec3d hipWorldPos,
            Vec3d kneeWorldPos,
            Vec3d ankleWorldPos,
            double kneeBend,
            double stretchRatio) {
    }

    public record ArmIkTarget(
            Vec3d wristPos,
            Vec3d poleDir,
            double maxBendRad,
            double handPitch,
            double handYaw,
            double handRoll) {
    }

    public record ArmIkResult(
            Vec3d shoulderWorldPos,
            Vec3d elbowWorldPos,
            Vec3d wristWorldPos,
            double elbowBend,
            double stretchRatio) {
    }

    private static double softClampReach(double dist, double maxReach, double minComfortable, double softZone) {
        double hardLimit = maxReach * 0.9993;
        double softStart = maxReach * (1.0 - softZone);
        if (dist > softStart) {
            double excess = dist - softStart;
            double span = hardLimit - softStart;
            return softStart + span * (1.0 - Math.exp(-excess / span));
        }
        double lowSoftStart = minComfortable * 1.10;
        if (dist < lowSoftStart) {
            double deficit = lowSoftStart - dist;
            double span = Math.max(0.02, lowSoftStart - minComfortable);
            return lowSoftStart - span * (1.0 - Math.exp(-deficit / span));
        }
        return dist;
    }

    public static LimbSolution solveTwoBoneLimb(Vec3d rootPos, Vec3d targetPos, Vec3d poleDir,
                                                double len1, double len2, int bendSign, double maxBendRad) {
        Vec3d toTarget = targetPos.sub(rootPos);
        double rawDist = toTarget.len();
        double maxReach = len1 + len2;
        double minComfortable = Math.sqrt(len1 * len1 + len2 * len2 - 2.0 * len1 * len2 * Math.cos(Math.PI - maxBendRad));
        double minReach = Math.max(Math.abs(len1 - len2) + 0.02, minComfortable);
        double effDist = AnimMath.clamp(softClampReach(rawDist, maxReach, minReach, 0.008), minReach, maxReach * 0.9993);

        Vec3d dir = rawDist > AnimMath.EPS ? toTarget.scale(1.0 / rawDist) : new Vec3d(0.0, -1.0, 0.0);

        double cosAlpha = AnimMath.clamp((len1 * len1 + effDist * effDist - len2 * len2) / (2.0 * len1 * effDist), -1.0, 1.0);
        double alpha = Math.acos(cosAlpha);

        double cosKneeInner = AnimMath.clamp((len1 * len1 + len2 * len2 - effDist * effDist) / (2.0 * len1 * len2), -1.0, 1.0);
        double kneeBend = Math.PI - Math.acos(cosKneeInner);

        Vec3d poleNorm = poleDir.normalize(Vec3d.FORWARD);
        Vec3d poleOrtho = poleNorm.sub(dir.scale(poleNorm.dot(dir)));
        if (poleOrtho.lenSq() < 1.0e-5) {
            poleOrtho = Vec3d.FORWARD.sub(dir.scale(dir.z()));
            if (poleOrtho.lenSq() < 1.0e-5) {
                poleOrtho = Vec3d.LEFT;
            }
        }
        poleOrtho = poleOrtho.normalize();

        Vec3d upperDown = dir.scale(Math.cos(alpha)).add(poleOrtho.scale(Math.sin(alpha))).normalize();
        Vec3d localY = upperDown.scale(-1.0);
        Vec3d forwardRef = bendSign > 0 ? poleOrtho : poleOrtho.scale(-1.0);
        Vec3d localX = localY.cross(forwardRef).normalize(Vec3d.LEFT);
        Vec3d localZ = localX.cross(localY).normalize();
        Quatd upperWorldRot = Quatd.fromBasis(localX, localY, localZ);

        Quatd lowerLocalRot = Quatd.fromAxisAngle(Vec3d.LEFT, bendSign * kneeBend);
        Vec3d jointWorldPos = rootPos.addScaled(upperDown, len1);
        Quatd lowerWorldRot = upperWorldRot.mul(lowerLocalRot);
        Vec3d lowerDown = lowerWorldRot.rotate(new Vec3d(0.0, -1.0, 0.0));
        Vec3d endWorldPos = jointWorldPos.addScaled(lowerDown, len2);

        return new LimbSolution(upperWorldRot, lowerLocalRot, lowerWorldRot,
                jointWorldPos, endWorldPos, kneeBend, rawDist / maxReach);
    }

    public static LegIkResult solveLegIk(SkeletonPose pose, WorldTransforms world, int side, LegIkTarget target) {
        boolean isLeft = side > 0;
        int thighIdx = isLeft ? HumanoidSkeleton.THIGH_L : HumanoidSkeleton.THIGH_R;
        int shinIdx = isLeft ? HumanoidSkeleton.SHIN_L : HumanoidSkeleton.SHIN_R;
        int footIdx = isLeft ? HumanoidSkeleton.FOOT_L : HumanoidSkeleton.FOOT_R;
        int toeIdx = isLeft ? HumanoidSkeleton.TOE_L : HumanoidSkeleton.TOE_R;

        Vec3d pelvisPos = world.worldPos[HumanoidSkeleton.PELVIS];
        Quatd pelvisRot = world.worldRot[HumanoidSkeleton.PELVIS];
        Quatd invPelvisRot = pelvisRot.conjugate();

        Vec3d hipLocal = new Vec3d(side * HumanoidSkeleton.HIP_HALF_WIDTH, 0.0, 0.0);
        Vec3d hipWorldPos = pelvisPos.add(pelvisRot.rotate(hipLocal));

        double poleYaw = target.footYaw() + side * 0.06;
        Vec3d poleDir = new Vec3d(Math.sin(poleYaw), 0.0, Math.cos(poleYaw));

        // Anatomical height guard: ankle can never rise near hip socket against sheer walls.
        double ankleY = Math.min(target.anklePos().y(), hipWorldPos.y() - 0.16);
        Vec3d safeAnkle = new Vec3d(target.anklePos().x(), ankleY, target.anklePos().z());

        LimbSolution solved = solveTwoBoneLimb(
                hipWorldPos,
                safeAnkle,
                poleDir,
                HumanoidSkeleton.THIGH_LENGTH,
                HumanoidSkeleton.SHIN_LENGTH,
                +1,
                target.maxBendRad());

        pose.rot[thighIdx] = invPelvisRot.mul(solved.upperWorldRot()).normalize();
        pose.rot[shinIdx] = solved.lowerLocalRot();

        Vec3d normal = (target.groundNormal() != null ? target.groundNormal() : Vec3d.UP).normalize();
        Vec3d rawForward = new Vec3d(Math.sin(target.footYaw()), 0.0, Math.cos(target.footYaw()));
        Vec3d flatForward = rawForward.sub(normal.scale(rawForward.dot(normal))).normalize(rawForward);
        Vec3d footRight = normal.cross(flatForward).normalize(Vec3d.LEFT);
        Vec3d footForward = footRight.cross(normal).normalize();
        Quatd groundRot = Quatd.fromBasis(footRight, normal, footForward);

        Quatd pitchQ = Quatd.fromAxisAngle(Vec3d.LEFT, target.footPitch());
        Quatd rollQ = Quatd.fromAxisAngle(Vec3d.FORWARD, target.footRoll());
        Quatd footWorldRot = groundRot.mul(pitchQ).mul(rollQ).normalize();

        pose.rot[footIdx] = solved.lowerWorldRot().conjugate().mul(footWorldRot).normalize();

        double toeCounter = -Math.max(0.0, target.footPitch()) * 0.85;
        pose.rot[toeIdx] = Quatd.fromAxisAngle(Vec3d.LEFT, AnimMath.clamp(toeCounter, -1.15, 0.35));

        return new LegIkResult(hipWorldPos, solved.jointWorldPos(), solved.endWorldPos(),
                solved.bendAngle(), solved.stretchRatio());
    }

    /**
     * Exact 1:1 port of anim-studio {@code solveArmIK}: solves 2-Bone IK for an arm chain
     * ({@code upper_arm -> forearm -> hand}) given evaluated clavicle world transforms.
     */
    public static ArmIkResult solveArmIk(SkeletonPose pose, WorldTransforms world, int side, ArmIkTarget target) {
        boolean isLeft = side > 0;
        int clavIdx = isLeft ? HumanoidSkeleton.CLAVICLE_L : HumanoidSkeleton.CLAVICLE_R;
        int upperIdx = isLeft ? HumanoidSkeleton.UPPER_ARM_L : HumanoidSkeleton.UPPER_ARM_R;
        int foreIdx = isLeft ? HumanoidSkeleton.FOREARM_L : HumanoidSkeleton.FOREARM_R;
        int handIdx = isLeft ? HumanoidSkeleton.HAND_L : HumanoidSkeleton.HAND_R;

        Vec3d clavPos = world.worldPos[clavIdx];
        Quatd clavRot = world.worldRot[clavIdx];
        Quatd invClavRot = clavRot.conjugate();

        Vec3d shoulderLocal = new Vec3d(side * 2.0 * HumanoidSkeleton.MC_PX, 0.0, 0.0);
        Vec3d shoulderWorldPos = clavPos.add(clavRot.rotate(shoulderLocal));

        Vec3d poleDir = target.poleDir() != null ? target.poleDir() : new Vec3d(side * 0.52, -0.42, -0.74);
        LimbSolution solved = solveTwoBoneLimb(
                shoulderWorldPos,
                target.wristPos(),
                poleDir,
                HumanoidSkeleton.UPPER_ARM_LENGTH,
                HumanoidSkeleton.FOREARM_LENGTH,
                -1,
                target.maxBendRad());

        pose.rot[upperIdx] = invClavRot.mul(solved.upperWorldRot()).normalize();
        pose.rot[foreIdx] = solved.lowerLocalRot();
        pose.rot[handIdx] = Quatd.fromEulerYXZ(target.handPitch(), target.handYaw(), target.handRoll());

        return new ArmIkResult(
                shoulderWorldPos,
                solved.jointWorldPos(),
                solved.endWorldPos(),
                solved.bendAngle(),
                solved.stretchRatio());
    }

    /**
     * Compute exact world ankle position so heel or ball of boot remains flush with the ground
     * across any heel-strike / flat / toe-off pitch without sinking or hovering.
     */
    public static Vec3d computeAnklePosForGroundContact(Vec3d groundPos, Vec3d groundNormal,
                                                        double footYaw, double footPitch, double footLift) {
        Vec3d n = (groundNormal != null ? groundNormal : Vec3d.UP).normalize();
        Vec3d rawFwd = new Vec3d(Math.sin(footYaw), 0.0, Math.cos(footYaw));
        Vec3d fwd = rawFwd.sub(n.scale(rawFwd.dot(n))).normalize(rawFwd);

        double h = HumanoidSkeleton.ANKLE_HEIGHT;
        double ballZ = HumanoidSkeleton.FOOT_BALL_FORWARD;
        double heelZ = HumanoidSkeleton.FOOT_BACK;

        double c = Math.cos(footPitch);
        double s = Math.sin(footPitch);
        double dy;
        double dz;
        if (footPitch >= 0.0) {
            dy = h * c + ballZ * s;
            dz = ballZ + (h * s - ballZ * c);
        } else {
            dy = h * c - heelZ * s;
            dz = -heelZ + (h * s + heelZ * c);
        }
        return groundPos.addScaled(n, dy + footLift).addScaled(fwd, dz);
    }
}
