package com.raidpack.anim;

import com.raidpack.anim.AnimMath.Quatd;
import com.raidpack.anim.AnimMath.Vec3d;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Articulated 22-bone Minecraft-proportioned humanoid skeleton for Project Y.
 *
 * <p>Authentic Minecraft PlayerModel proportions ({@code MC_PX = 0.0586 m}, total 32 px = 1.875 m):
 * legs 12 px (thigh 6.0 + shin 4.6 + ankle 1.4), torso 12 px (pelvis 4 + spine 3 + chest 5),
 * head 8 px (neck at Y = 24 px), arms 12 px (upper 5.0 + forearm 3.8 + hand 1.2 + 2 px shoulder cap).</p>
 */
public final class HumanoidSkeleton {
    public static final double MC_PX = 0.0586;

    // Rig metrics matching exact 32-pixel Minecraft PlayerModel scale
    public static final double TOTAL_HEIGHT = 32.0 * MC_PX;
    public static final double PELVIS_HEIGHT = 12.0 * MC_PX;
    public static final double HIP_HALF_WIDTH = 2.0 * MC_PX;
    public static final double THIGH_LENGTH = 6.0 * MC_PX;
    public static final double SHIN_LENGTH = 4.6 * MC_PX;
    public static final double ANKLE_HEIGHT = 1.4 * MC_PX;
    public static final double FOOT_BACK = 2.0 * MC_PX;
    public static final double FOOT_BALL_FORWARD = 1.15 * MC_PX;
    public static final double FOOT_TIP_FORWARD = 2.0 * MC_PX;
    public static final double FOOT_HALF_WIDTH = 2.0 * MC_PX;
    public static final double UPPER_ARM_LENGTH = 5.0 * MC_PX;
    public static final double FOREARM_LENGTH = 3.8 * MC_PX;
    public static final double HAND_LENGTH = 1.2 * MC_PX;
    public static final double SHOULDER_HALF_WIDTH = 6.0 * MC_PX;

    // Topological parent-before-child bone indices
    public static final int ROOT = 0;
    public static final int PELVIS = 1;
    public static final int SPINE = 2;
    public static final int CHEST = 3;
    public static final int NECK = 4;
    public static final int HEAD = 5;
    public static final int CLAVICLE_L = 6;
    public static final int UPPER_ARM_L = 7;
    public static final int FOREARM_L = 8;
    public static final int HAND_L = 9;
    public static final int CLAVICLE_R = 10;
    public static final int UPPER_ARM_R = 11;
    public static final int FOREARM_R = 12;
    public static final int HAND_R = 13;
    public static final int THIGH_L = 14;
    public static final int SHIN_L = 15;
    public static final int FOOT_L = 16;
    public static final int TOE_L = 17;
    public static final int THIGH_R = 18;
    public static final int SHIN_R = 19;
    public static final int FOOT_R = 20;
    public static final int TOE_R = 21;
    public static final int BONE_COUNT = 22;

    public record BoneDef(int index, String id, int parent, Vec3d restPos, double length, Vec3d dir, String group) {
    }

    public static final BoneDef[] BONES = {
            new BoneDef(ROOT,        "root",        -1,          new Vec3d(0, 0, 0),                             0.10,          new Vec3d(0, 0, 1),  "root"),
            new BoneDef(PELVIS,      "pelvis",      ROOT,        new Vec3d(0, 12.0 * MC_PX, 0),                  4.0 * MC_PX,   new Vec3d(0, 1, 0),  "pelvis"),
            new BoneDef(SPINE,       "spine",       PELVIS,      new Vec3d(0, 4.0 * MC_PX, 0),                   3.0 * MC_PX,   new Vec3d(0, 1, 0),  "torso"),
            new BoneDef(CHEST,       "chest",       SPINE,       new Vec3d(0, 3.0 * MC_PX, 0),                   5.0 * MC_PX,   new Vec3d(0, 1, 0),  "torso"),
            new BoneDef(NECK,        "neck",        CHEST,       new Vec3d(0, 5.0 * MC_PX, 0),                   0.3 * MC_PX,   new Vec3d(0, 1, 0),  "head"),
            new BoneDef(HEAD,        "head",        NECK,        new Vec3d(0, 0.0, 0),                           8.0 * MC_PX,   new Vec3d(0, 1, 0),  "head"),

            new BoneDef(CLAVICLE_L,  "clavicle_l",  CHEST,       new Vec3d(4.0 * MC_PX, 3.0 * MC_PX, 0),         2.0 * MC_PX,   new Vec3d(1, 0, 0),  "arm_l"),
            new BoneDef(UPPER_ARM_L, "upper_arm_l", CLAVICLE_L,  new Vec3d(2.0 * MC_PX, 0.0, 0),                 5.0 * MC_PX,   new Vec3d(0, -1, 0), "arm_l"),
            new BoneDef(FOREARM_L,   "forearm_l",   UPPER_ARM_L, new Vec3d(0, -5.0 * MC_PX, 0),                  3.8 * MC_PX,   new Vec3d(0, -1, 0), "arm_l"),
            new BoneDef(HAND_L,      "hand_l",      FOREARM_L,   new Vec3d(0, -3.8 * MC_PX, 0),                  1.2 * MC_PX,   new Vec3d(0, -1, 0), "arm_l"),

            new BoneDef(CLAVICLE_R,  "clavicle_r",  CHEST,       new Vec3d(-4.0 * MC_PX, 3.0 * MC_PX, 0),        2.0 * MC_PX,   new Vec3d(-1, 0, 0), "arm_r"),
            new BoneDef(UPPER_ARM_R, "upper_arm_r", CLAVICLE_R,  new Vec3d(-2.0 * MC_PX, 0.0, 0),                5.0 * MC_PX,   new Vec3d(0, -1, 0), "arm_r"),
            new BoneDef(FOREARM_R,   "forearm_r",   UPPER_ARM_R, new Vec3d(0, -5.0 * MC_PX, 0),                  3.8 * MC_PX,   new Vec3d(0, -1, 0), "arm_r"),
            new BoneDef(HAND_R,      "hand_r",      FOREARM_R,   new Vec3d(0, -3.8 * MC_PX, 0),                  1.2 * MC_PX,   new Vec3d(0, -1, 0), "arm_r"),

            new BoneDef(THIGH_L,     "thigh_l",     PELVIS,      new Vec3d(2.0 * MC_PX, 0, 0),                   6.0 * MC_PX,   new Vec3d(0, -1, 0), "leg_l"),
            new BoneDef(SHIN_L,      "shin_l",      THIGH_L,     new Vec3d(0, -6.0 * MC_PX, 0),                  4.6 * MC_PX,   new Vec3d(0, -1, 0), "leg_l"),
            new BoneDef(FOOT_L,      "foot_l",      SHIN_L,      new Vec3d(0, -4.6 * MC_PX, 0),                  1.15 * MC_PX,  new Vec3d(0, 0, 1),  "leg_l"),
            new BoneDef(TOE_L,       "toe_l",       FOOT_L,      new Vec3d(0, -1.4 * MC_PX, 1.15 * MC_PX),       0.85 * MC_PX,  new Vec3d(0, 0, 1),  "leg_l"),

            new BoneDef(THIGH_R,     "thigh_r",     PELVIS,      new Vec3d(-2.0 * MC_PX, 0, 0),                  6.0 * MC_PX,   new Vec3d(0, -1, 0), "leg_r"),
            new BoneDef(SHIN_R,      "shin_r",      THIGH_R,     new Vec3d(0, -6.0 * MC_PX, 0),                  4.6 * MC_PX,   new Vec3d(0, -1, 0), "leg_r"),
            new BoneDef(FOOT_R,      "foot_r",      SHIN_R,      new Vec3d(0, -4.6 * MC_PX, 0),                  1.15 * MC_PX,  new Vec3d(0, 0, 1),  "leg_r"),
            new BoneDef(TOE_R,       "toe_r",       FOOT_R,      new Vec3d(0, -1.4 * MC_PX, 1.15 * MC_PX),       0.85 * MC_PX,  new Vec3d(0, 0, 1),  "leg_r"),
    };

    private static final Map<String, Integer> NAME_TO_INDEX = new HashMap<>();
    static {
        for (BoneDef b : BONES) {
            NAME_TO_INDEX.put(b.id(), b.index());
        }
    }

    public static final float[] MASK_FULL_BODY = makeMask(b -> 1.0F);
    public static final float[] MASK_LOWER_BODY = makeMask(b ->
            ("pelvis".equals(b.group()) || "leg_l".equals(b.group()) || "leg_r".equals(b.group())) ? 1.0F : 0.0F);
    public static final float[] MASK_UPPER_BODY = makeMask(b ->
            ("torso".equals(b.group()) || "head".equals(b.group())
                    || "arm_l".equals(b.group()) || "arm_r".equals(b.group())) ? 1.0F : 0.0F);
    public static final float[] MASK_RIGHT_ARM = makeMask(b ->
            "arm_r".equals(b.group()) ? 1.0F : (b.index() == CHEST ? 0.25F : 0.0F));
    public static final float[] MASK_LEFT_ARM_AND_HEAD = makeMask(b -> {
        if ("arm_l".equals(b.group())) return 1.0F;
        if (b.index() == NECK) return 0.45F;
        if (b.index() == HEAD) return 0.70F;
        if (b.index() == CHEST) return 0.20F;
        return 0.0F;
    });

    /** Precomputed rest bind-pose world transforms for Dual Quaternion Skinning. */
    public static final WorldTransforms BIND_WORLD = computeWorldTransforms(new SkeletonPose());

    private HumanoidSkeleton() {
    }

    public static int indexOf(String boneId) {
        return NAME_TO_INDEX.getOrDefault(boneId, -1);
    }

    @FunctionalInterface
    public interface BoneWeightFn {
        float weight(BoneDef bone);
    }

    public static float[] makeMask(BoneWeightFn fn) {
        float[] w = new float[BONE_COUNT];
        for (int i = 0; i < BONE_COUNT; i++) {
            w[i] = (float) AnimMath.clamp(fn.weight(BONES[i]), 0.0, 1.0);
        }
        return w;
    }

    /** Local skeletal pose: per-bone local quaternion and local position offset. */
    public static final class SkeletonPose {
        public final Quatd[] rot = new Quatd[BONE_COUNT];
        public final Vec3d[] posOffset = new Vec3d[BONE_COUNT];

        public SkeletonPose() {
            reset();
        }

        public SkeletonPose reset() {
            Arrays.fill(rot, Quatd.IDENTITY);
            Arrays.fill(posOffset, Vec3d.ZERO);
            return this;
        }

        public SkeletonPose copyFrom(SkeletonPose src) {
            System.arraycopy(src.rot, 0, this.rot, 0, BONE_COUNT);
            System.arraycopy(src.posOffset, 0, this.posOffset, 0, BONE_COUNT);
            return this;
        }

        public SkeletonPose copy() {
            return new SkeletonPose().copyFrom(this);
        }

        public void setRot(int boneIdx, Quatd q) {
            rot[boneIdx] = q;
        }

        public void setEuler(int boneIdx, double pitch, double yaw, double roll) {
            rot[boneIdx] = Quatd.fromEulerYXZ(pitch, yaw, roll);
        }

        public void setOffset(int boneIdx, double x, double y, double z) {
            posOffset[boneIdx] = new Vec3d(x, y, z);
        }

        public void blendOver(SkeletonPose other, double weight, float[] mask) {
            if (weight <= 0.0) {
                return;
            }
            double wGlobal = AnimMath.clamp(weight, 0.0, 1.0);
            for (int i = 0; i < BONE_COUNT; i++) {
                double w = wGlobal * mask[i];
                if (w <= 0.0) {
                    continue;
                }
                rot[i] = Quatd.slerp(rot[i], other.rot[i], w);
                posOffset[i] = posOffset[i].lerpTo(other.posOffset[i], w);
            }
        }

        public void applyAdditive(SkeletonPose additive, double weight, float[] mask) {
            if (weight <= 0.0) {
                return;
            }
            double wGlobal = AnimMath.clamp(weight, 0.0, 1.0);
            for (int i = 0; i < BONE_COUNT; i++) {
                double w = wGlobal * mask[i];
                if (w <= 0.0) {
                    continue;
                }
                Quatd deltaQ = additive.rot[i].scaleAngle(w);
                rot[i] = rot[i].mul(deltaQ).normalize();
                posOffset[i] = posOffset[i].addScaled(additive.posOffset[i], w);
            }
        }
    }

    /** Forward-kinematics world transforms for every bone (double precision). */
    public static final class WorldTransforms {
        public final Vec3d[] worldPos = new Vec3d[BONE_COUNT];
        public final Quatd[] worldRot = new Quatd[BONE_COUNT];

        /**
         * Fill packed Dual Quaternions ({@code real[22*4]}, {@code dual[22*4]}) relative
         * to {@code (originX, originY, originZ)} so CPU DQS remains jitter-free even at
         * extreme world coordinates (e.g. X = +-100,000).
         */
        public void fillRelativeDualQuaternions(double originX, double originY, double originZ,
                                                float[] outReal, float[] outDual) {
            for (int i = 0; i < BONE_COUNT; i++) {
                Quatd q = worldRot[i];
                Vec3d bindP = BIND_WORLD.worldPos[i];
                Vec3d rotNeg = q.rotate(new Vec3d(-bindP.x(), -bindP.y(), -bindP.z()));
                double tx = (worldPos[i].x() - originX) + rotNeg.x();
                double ty = (worldPos[i].y() - originY) + rotNeg.y();
                double tz = (worldPos[i].z() - originZ) + rotNeg.z();

                int o = i * 4;
                float qx = (float) q.x();
                float qy = (float) q.y();
                float qz = (float) q.z();
                float qw = (float) q.w();
                outReal[o] = qx;
                outReal[o + 1] = qy;
                outReal[o + 2] = qz;
                outReal[o + 3] = qw;

                float ftx = (float) tx;
                float fty = (float) ty;
                float ftz = (float) tz;
                // 0.5 * (tx, ty, tz, 0) * (qx, qy, qz, qw)
                outDual[o]     = 0.5F * ( ftx * qw + fty * qz - ftz * qy);
                outDual[o + 1] = 0.5F * (-ftx * qz + fty * qw + ftz * qx);
                outDual[o + 2] = 0.5F * ( ftx * qy - fty * qx + ftz * qw);
                outDual[o + 3] = 0.5F * (-ftx * qx - fty * qy - ftz * qz);
            }
        }
    }

    public static WorldTransforms computeWorldTransforms(SkeletonPose pose) {
        return computeWorldTransforms(pose, new WorldTransforms());
    }

    public static WorldTransforms computeWorldTransforms(SkeletonPose pose, WorldTransforms out) {
        for (int i = 0; i < BONE_COUNT; i++) {
            BoneDef def = BONES[i];
            Vec3d localPos = def.restPos().add(pose.posOffset[i]);
            if (def.parent() < 0) {
                out.worldPos[i] = localPos;
                out.worldRot[i] = pose.rot[i].normalize();
            } else {
                int p = def.parent();
                Vec3d rotated = out.worldRot[p].rotate(localPos);
                out.worldPos[i] = out.worldPos[p].add(rotated);
                out.worldRot[i] = out.worldRot[p].mul(pose.rot[i]).normalize();
            }
        }
        return out;
    }

    /**
     * Skin a single bind-space vertex and normal with 2-bone Dual Quaternion Skinning
     * (Kavan et al. 2008), preserving 100% joint volume at deep knee/elbow bends.
     */
    public static void skinVertexDqs(float px, float py, float pz,
                                     float nx, float ny, float nz,
                                     int b0, int b1, float w0, float w1,
                                     float[] real, float[] dual,
                                     float[] outPos, int posOffset,
                                     float[] outNorm, int normOffset) {
        int o0 = b0 * 4;
        float r0x = real[o0], r0y = real[o0 + 1], r0z = real[o0 + 2], r0w = real[o0 + 3];
        float d0x = dual[o0], d0y = dual[o0 + 1], d0z = dual[o0 + 2], d0w = dual[o0 + 3];

        float rx, ry, rz, rw, dx, dy, dz, dw;
        if (b0 == b1 || w1 <= 1.0e-5F) {
            rx = r0x; ry = r0y; rz = r0z; rw = r0w;
            dx = d0x; dy = d0y; dz = d0z; dw = d0w;
        } else {
            int o1 = b1 * 4;
            float r1x = real[o1], r1y = real[o1 + 1], r1z = real[o1 + 2], r1w = real[o1 + 3];
            float d1x = dual[o1], d1y = dual[o1 + 1], d1z = dual[o1 + 2], d1w = dual[o1 + 3];
            if (r0x * r1x + r0y * r1y + r0z * r1z + r0w * r1w < 0.0F) {
                r1x = -r1x; r1y = -r1y; r1z = -r1z; r1w = -r1w;
                d1x = -d1x; d1y = -d1y; d1z = -d1z; d1w = -d1w;
            }
            rx = r0x * w0 + r1x * w1;
            ry = r0y * w0 + r1y * w1;
            rz = r0z * w0 + r1z * w1;
            rw = r0w * w0 + r1w * w1;
            dx = d0x * w0 + d1x * w1;
            dy = d0y * w0 + d1y * w1;
            dz = d0z * w0 + d1z * w1;
            dw = d0w * w0 + d1w * w1;
            float invLen = (float) (1.0 / Math.max(Math.sqrt(rx * rx + ry * ry + rz * rz + rw * rw), 1.0e-6));
            rx *= invLen; ry *= invLen; rz *= invLen; rw *= invLen;
            dx *= invLen; dy *= invLen; dz *= invLen; dw *= invLen;
        }

        // Translation: t = 2 * (d * conj(r)).xyz
        float tx = 2.0F * (rw * dx - dw * rx + ry * dz - rz * dy);
        float ty = 2.0F * (rw * dy - dw * ry + rz * dx - rx * dz);
        float tz = 2.0F * (rw * dz - dw * rz + rx * dy - ry * dx);

        // Rotate position: p' = qrot(r, p) + t
        float cx = 2.0F * (ry * pz - rz * py);
        float cy = 2.0F * (rz * px - rx * pz);
        float cz = 2.0F * (rx * py - ry * px);
        outPos[posOffset]     = px + rw * cx + (ry * cz - rz * cy) + tx;
        outPos[posOffset + 1] = py + rw * cy + (rz * cx - rx * cz) + ty;
        outPos[posOffset + 2] = pz + rw * cz + (rx * cy - ry * cx) + tz;

        // Rotate normal: n' = qrot(r, n)
        float ncx = 2.0F * (ry * nz - rz * ny);
        float ncy = 2.0F * (rz * nx - rx * nz);
        float ncz = 2.0F * (rx * ny - ry * nx);
        float onx = nx + rw * ncx + (ry * ncz - rz * ncy);
        float ony = ny + rw * ncy + (rz * ncx - rx * ncz);
        float onz = nz + rw * ncz + (rx * ncy - ry * ncx);
        float nLen = (float) Math.sqrt(onx * onx + ony * ony + onz * onz);
        if (nLen > 1.0e-6F) {
            onx /= nLen; ony /= nLen; onz /= nLen;
        }
        outNorm[normOffset]     = onx;
        outNorm[normOffset + 1] = ony;
        outNorm[normOffset + 2] = onz;
    }
}
