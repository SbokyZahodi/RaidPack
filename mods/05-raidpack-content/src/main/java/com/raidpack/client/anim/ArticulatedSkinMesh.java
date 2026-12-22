package com.raidpack.client.anim;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.raidpack.anim.AnimMath;
import com.raidpack.anim.HumanoidSkeleton;
import com.raidpack.client.model.ArmorSkinHead;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Authentic blocky 64x64 Minecraft player mesh (Classic 4px and Slim 3px arms, plus 2nd
 * overlay layer) subdivided across knees, elbows, waist, and boot toes for smooth
 * 22-bone Dual Quaternion Skinning (DQS) directly into Minecraft's {@link VertexConsumer}.
 *
 * <p>Zero per-frame heap allocations on the render thread; 100% compatible with
 * Oculus / Hysteria / Zone Lite entity shader pipelines.</p>
 */
public final class ArticulatedSkinMesh {
    public static final ArticulatedSkinMesh CLASSIC = new ArticulatedSkinMesh(false);
    public static final ArticulatedSkinMesh SLIM = new ArticulatedSkinMesh(true);

    public final Part headBase;
    public final Part headOverlay;
    public final Part headUnderHood;
    public final Part bodyBase;
    public final Part bodyOverlay;
    public final Part leftArmBase;
    public final Part rightArmBase;
    public final Part leftArmOverlay;
    public final Part rightArmOverlay;
    public final Part leftHandOnly;
    public final Part rightHandOnly;
    public final Part legBase;
    public final Part legOverlay;

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private static final class Scratch {
        float[] pos = new float[2048 * 3];
        float[] norm = new float[2048 * 3];

        void ensure(int vertCount) {
            int needed = vertCount * 3;
            if (pos.length < needed) {
                pos = new float[needed];
                norm = new float[needed];
            }
        }
    }

    public static final class Part {
        final int vertCount;
        final float[] pos;   // 3 per vert
        final float[] norm;  // 3 per vert
        final float[] uv;    // 2 per vert
        final byte[] b0;
        final byte[] b1;
        final float[] w0;
        final float[] w1;

        Part(List<Vert> verts) {
            this.vertCount = verts.size();
            this.pos = new float[vertCount * 3];
            this.norm = new float[vertCount * 3];
            this.uv = new float[vertCount * 2];
            this.b0 = new byte[vertCount];
            this.b1 = new byte[vertCount];
            this.w0 = new float[vertCount];
            this.w1 = new float[vertCount];
            for (int i = 0; i < vertCount; i++) {
                Vert v = verts.get(i);
                pos[i * 3] = v.px; pos[i * 3 + 1] = v.py; pos[i * 3 + 2] = v.pz;
                norm[i * 3] = v.nx; norm[i * 3 + 1] = v.ny; norm[i * 3 + 2] = v.nz;
                uv[i * 2] = v.u; uv[i * 2 + 1] = v.v;
                b0[i] = (byte) v.b0; b1[i] = (byte) v.b1;
                w0[i] = v.w0; w1[i] = v.w1;
            }
        }

        public void render(PoseStack poseStack, VertexConsumer consumer,
                           int packedLight, int packedOverlay,
                           float[] boneReal, float[] boneDual,
                           float red, float green, float blue, float alpha) {
            if (vertCount == 0) {
                return;
            }
            Scratch sc = SCRATCH.get();
            sc.ensure(vertCount);
            float[] sp = sc.pos;
            float[] sn = sc.norm;
            for (int i = 0; i < vertCount; i++) {
                int p3 = i * 3;
                HumanoidSkeleton.skinVertexDqs(
                        pos[p3], pos[p3 + 1], pos[p3 + 2],
                        norm[p3], norm[p3 + 1], norm[p3 + 2],
                        b0[i] & 0xFF, b1[i] & 0xFF, w0[i], w1[i],
                        boneReal, boneDual, sp, p3, sn, p3);
            }
            PoseStack.Pose pose = poseStack.last();
            Matrix4f poseMat = pose.pose();
            Matrix3f normMat = pose.normal();
            for (int i = 0; i < vertCount; i++) {
                int p3 = i * 3;
                int p2 = i * 2;
                consumer.vertex(poseMat, sp[p3], sp[p3 + 1], sp[p3 + 2])
                        .color(red, green, blue, alpha)
                        .uv(uv[p2], uv[p2 + 1])
                        .overlayCoords(packedOverlay)
                        .uv2(packedLight)
                        .normal(normMat, sn[p3], sn[p3 + 1], sn[p3 + 2])
                        .endVertex();
            }
        }
    }

    private record Vert(float px, float py, float pz, float nx, float ny, float nz,
                        float u, float v, int b0, int b1, float w0, float w1) {
    }

    @FunctionalInterface
    private interface WeightFn {
        void compute(float x, float y, float z, int[] bones, float[] weights);
    }

    private ArticulatedSkinMesh(boolean slimArms) {
        float P = (float) HumanoidSkeleton.MC_PX;
        int armPxW = slimArms ? 3 : 4;
        float ov = 0.28F * P;

        WeightFn headW = (x, y, z, b, w) -> {
            b[0] = HumanoidSkeleton.HEAD; b[1] = HumanoidSkeleton.HEAD; w[0] = 1.0F; w[1] = 0.0F;
        };
        WeightFn torsoW = (x, y, z, b, w) -> {
            float pelvisTop = 15.8F * P;
            float spineTop = 19.2F * P;
            if (y < pelvisTop) {
                float t = (float) AnimMath.smoothstep(pelvisTop - 1.3F * P, pelvisTop + 0.8F * P, y);
                b[0] = HumanoidSkeleton.PELVIS; b[1] = HumanoidSkeleton.SPINE; w[0] = 1.0F - t; w[1] = t;
            } else if (y < spineTop + 0.9F * P) {
                float t = (float) AnimMath.smoothstep(spineTop - 1.0F * P, spineTop + 0.9F * P, y);
                b[0] = HumanoidSkeleton.SPINE; b[1] = HumanoidSkeleton.CHEST; w[0] = 1.0F - t; w[1] = t;
            } else {
                b[0] = HumanoidSkeleton.CHEST; b[1] = HumanoidSkeleton.CHEST; w[0] = 1.0F; w[1] = 0.0F;
            }
        };
        WeightFn armLeftW = makeArmW(true, P);
        WeightFn armRightW = makeArmW(false, P);
        WeightFn legLeftW = makeLegW(true, P);
        WeightFn legRightW = makeLegW(false, P);

        this.headBase = build(b -> b.addMcBox(-4 * P, 4 * P, 24 * P, 32 * P, -4 * P, 4 * P, 0, 0, 8, 8, 8, 1, 1, headW));
        float hov = 0.42F * P;
        this.headOverlay = build(b -> b.addMcBox(-4 * P - hov, 4 * P + hov, 24 * P - hov, 32 * P + hov,
                -4 * P - hov, 4 * P + hov, 32, 0, 8, 8, 8, 1, 1, headW));
        float hs = ArmorSkinHead.UNDER_HOOD_HALF_PX * P;
        this.headUnderHood = build(b -> b.addMcBox(-hs, hs,
                ArmorSkinHead.UNDER_HOOD_MIN_Y_PX * P, ArmorSkinHead.UNDER_HOOD_MAX_Y_PX * P,
                -hs, hs, 0, 0, 8, 8, 8, 1, 1, headW));

        this.bodyBase = build(b -> b.addMcBox(-4 * P, 4 * P, 12 * P, 24 * P, -2 * P, 2 * P, 16, 16, 8, 12, 4, 12, 1, torsoW));
        this.bodyOverlay = build(b -> b.addMcBox(-4 * P - ov, 4 * P + ov, 12 * P - ov, 24 * P + ov,
                -2 * P - ov, 2 * P + ov, 16, 32, 8, 12, 4, 12, 1, torsoW));

        this.leftArmBase = build(b ->
                b.addMcBox(4 * P, (4 + armPxW) * P, 12 * P, 24 * P, -2 * P, 2 * P, 32, 48, armPxW, 12, 4, 12, 1, armLeftW));
        this.rightArmBase = build(b ->
                b.addMcBox(-(4 + armPxW) * P, -4 * P, 12 * P, 24 * P, -2 * P, 2 * P, 40, 16, armPxW, 12, 4, 12, 1, armRightW));
        this.leftArmOverlay = build(b ->
                b.addMcBox(4 * P - ov, (4 + armPxW) * P + ov, 12 * P - ov, 24 * P + ov,
                        -2 * P - ov, 2 * P + ov, 48, 48, armPxW, 12, 4, 12, 1, armLeftW));
        this.rightArmOverlay = build(b ->
                b.addMcBox(-(4 + armPxW) * P - ov, -4 * P + ov, 12 * P - ov, 24 * P + ov,
                        -2 * P - ov, 2 * P + ov, 40, 32, armPxW, 12, 4, 12, 1, armRightW));

        float cx = (4.0F + armPxW * 0.45F) * P;
        float hw = (armPxW * 0.30F) * P;
        float hd = 1.24F * P;
        this.leftHandOnly = build(b ->
                b.addMcBox(cx - hw, cx + hw, 12.05F * P, 13.55F * P, -hd, hd, 32, 57, armPxW, 2, 4, 2, 1, armLeftW));
        this.rightHandOnly = build(b ->
                b.addMcBox(-cx - hw, -cx + hw, 12.05F * P, 13.55F * P, -hd, hd, 40, 25, armPxW, 2, 4, 2, 1, armRightW));

        this.legBase = build(b -> {
            b.addMcBox(0, 4 * P, 0, 12 * P, -2 * P, 2 * P, 16, 48, 4, 12, 4, 12, 4, legLeftW);
            b.addMcBox(-4 * P, 0, 0, 12 * P, -2 * P, 2 * P, 0, 16, 4, 12, 4, 12, 4, legRightW);
        });
        this.legOverlay = build(b -> {
            b.addMcBox(-ov, 4 * P + ov, -ov * 0.2F, 12 * P + ov, -2 * P - ov, 2 * P + ov, 0, 48, 4, 12, 4, 12, 4, legLeftW);
            b.addMcBox(-4 * P - ov, ov, -ov * 0.2F, 12 * P + ov, -2 * P - ov, 2 * P + ov, 0, 32, 4, 12, 4, 12, 4, legRightW);
        });
    }

    private static WeightFn makeArmW(boolean isLeft, float P) {
        int upper = isLeft ? HumanoidSkeleton.UPPER_ARM_L : HumanoidSkeleton.UPPER_ARM_R;
        int fore = isLeft ? HumanoidSkeleton.FOREARM_L : HumanoidSkeleton.FOREARM_R;
        int hand = isLeft ? HumanoidSkeleton.HAND_L : HumanoidSkeleton.HAND_R;
        float shoulderBlendStart = 21.4F * P;
        float elbowY = 17.0F * P;
        float wristY = 13.2F * P;
        return (x, y, z, b, w) -> {
            if (y >= shoulderBlendStart) {
                // Smoothly anchor the top 2px Minecraft shoulder cap into CHEST via DQS so big arm swings
                // stay rounded at the shoulder socket and NEVER jut out as a pointy spike beside the head!
                float wChest = (float) AnimMath.smoothstep(shoulderBlendStart, 24.0F * P, y) * 0.44F;
                b[0] = upper; b[1] = HumanoidSkeleton.CHEST; w[0] = 1.0F - wChest; w[1] = wChest;
            } else if (y >= elbowY - 1.05F * P) {
                float t = (float) AnimMath.smoothstep(elbowY - 1.05F * P, elbowY + 1.05F * P, y);
                b[0] = upper; b[1] = fore; w[0] = t; w[1] = 1.0F - t;
            } else if (y >= wristY - 0.65F * P) {
                float t = (float) AnimMath.smoothstep(wristY - 0.65F * P, wristY + 0.65F * P, y);
                b[0] = fore; b[1] = hand; w[0] = t; w[1] = 1.0F - t;
            } else {
                b[0] = hand; b[1] = hand; w[0] = 1.0F; w[1] = 0.0F;
            }
        };
    }

    private static WeightFn makeLegW(boolean isLeft, float P) {
        int thigh = isLeft ? HumanoidSkeleton.THIGH_L : HumanoidSkeleton.THIGH_R;
        int shin = isLeft ? HumanoidSkeleton.SHIN_L : HumanoidSkeleton.SHIN_R;
        int foot = isLeft ? HumanoidSkeleton.FOOT_L : HumanoidSkeleton.FOOT_R;
        int toe = isLeft ? HumanoidSkeleton.TOE_L : HumanoidSkeleton.TOE_R;
        float kneeY = 6.0F * P;
        float ankleY = 1.4F * P;
        float toeZ = (float) HumanoidSkeleton.FOOT_BALL_FORWARD;
        return (x, y, z, b, w) -> {
            if (y >= 10.85F * P) {
                // Softly stitch the top hip rim toward PELVIS so wide strides never open a V-shaped waist gap.
                float t = (float) AnimMath.smoothstep(10.85F * P, 12.0F * P, y) * 0.36F;
                b[0] = thigh; b[1] = HumanoidSkeleton.PELVIS; w[0] = 1.0F - t; w[1] = t;
            } else if (y >= kneeY - 1.15F * P) {
                float t = (float) AnimMath.smoothstep(kneeY - 1.15F * P, kneeY + 1.15F * P, y);
                b[0] = thigh; b[1] = shin; w[0] = t; w[1] = 1.0F - t;
            } else if (y >= ankleY + 0.55F * P) {
                b[0] = shin; b[1] = shin; w[0] = 1.0F; w[1] = 0.0F;
            } else if (y >= ankleY - 0.45F * P) {
                float t = (float) AnimMath.smoothstep(ankleY - 0.45F * P, ankleY + 0.55F * P, y);
                b[0] = shin; b[1] = foot; w[0] = t; w[1] = 1.0F - t;
            } else if (z > toeZ - 0.35F * P) {
                float wToe = (float) AnimMath.clamp(AnimMath.smoothstep(toeZ - 0.35F * P, toeZ + 0.45F * P, z), 0.0, 1.0);
                b[0] = foot; b[1] = toe; w[0] = 1.0F - wToe; w[1] = wToe;
            } else {
                b[0] = foot; b[1] = foot; w[0] = 1.0F; w[1] = 0.0F;
            }
        };
    }

    private static Part build(java.util.function.Consumer<BoxBuilder> fn) {
        BoxBuilder b = new BoxBuilder();
        fn.accept(b);
        return new Part(b.verts);
    }

    private static final class BoxBuilder {
        final List<Vert> verts = new ArrayList<>();
        final int[] tmpB = new int[2];
        final float[] tmpW = new float[2];

        void push(float px, float py, float pz, float nx, float ny, float nz, float u, float v, WeightFn wf) {
            wf.compute(px, py, pz, tmpB, tmpW);
            verts.add(new Vert(px, py, pz, nx, ny, nz, u, v, tmpB[0], tmpB[1], tmpW[0], tmpW[1]));
        }

        void quad(float x0, float y0, float z0, float u0, float v0,
                  float x1, float y1, float z1, float u1, float v1,
                  float x2, float y2, float z2, float u2, float v2,
                  float x3, float y3, float z3, float u3, float v3,
                  float nx, float ny, float nz, WeightFn wf) {
            push(x0, y0, z0, nx, ny, nz, u0, v0, wf);
            push(x1, y1, z1, nx, ny, nz, u1, v1, wf);
            push(x2, y2, z2, nx, ny, nz, u2, v2, wf);
            push(x3, y3, z3, nx, ny, nz, u3, v3, wf);
        }

        void addMcBox(float x0, float x1, float y0, float y1, float z0, float z1,
                      float u, float v, float pw, float ph, float pd,
                      int subY, int subZ, WeightFn wf) {
            for (int iy = 0; iy < subY; iy++) {
                float f0 = (float) iy / subY;
                float f1 = (float) (iy + 1) / subY;
                float ya = y0 + (y1 - y0) * f0;
                float yb = y0 + (y1 - y0) * f1;
                float va = (v + pd + ph * (1.0F - f0)) / 64.0F;
                float vb = (v + pd + ph * (1.0F - f1)) / 64.0F;

                // Front (+Z)
                quad(x0, ya, z1, (u + pd) / 64.0F, va,
                     x1, ya, z1, (u + pd + pw) / 64.0F, va,
                     x1, yb, z1, (u + pd + pw) / 64.0F, vb,
                     x0, yb, z1, (u + pd) / 64.0F, vb,
                     0, 0, 1, wf);
                // Back (-Z)
                quad(x1, ya, z0, (u + pd + pw + pd) / 64.0F, va,
                     x0, ya, z0, (u + pd + pw + pd + pw) / 64.0F, va,
                     x0, yb, z0, (u + pd + pw + pd + pw) / 64.0F, vb,
                     x1, yb, z0, (u + pd + pw + pd) / 64.0F, vb,
                     0, 0, -1, wf);

                for (int iz = 0; iz < subZ; iz++) {
                    float g0 = (float) iz / subZ;
                    float g1 = (float) (iz + 1) / subZ;
                    float za = z0 + (z1 - z0) * g0;
                    float zb = z0 + (z1 - z0) * g1;
                    // Right (-X)
                    quad(x0, ya, za, (u + pd * g0) / 64.0F, va,
                         x0, ya, zb, (u + pd * g1) / 64.0F, va,
                         x0, yb, zb, (u + pd * g1) / 64.0F, vb,
                         x0, yb, za, (u + pd * g0) / 64.0F, vb,
                         -1, 0, 0, wf);
                    // Left (+X)
                    quad(x1, ya, zb, (u + pd + pw + pd * (1.0F - g1)) / 64.0F, va,
                         x1, ya, za, (u + pd + pw + pd * (1.0F - g0)) / 64.0F, va,
                         x1, yb, za, (u + pd + pw + pd * (1.0F - g0)) / 64.0F, vb,
                         x1, yb, zb, (u + pd + pw + pd * (1.0F - g1)) / 64.0F, vb,
                         1, 0, 0, wf);
                }
            }
            for (int iz = 0; iz < subZ; iz++) {
                float g0 = (float) iz / subZ;
                float g1 = (float) (iz + 1) / subZ;
                float za = z0 + (z1 - z0) * g0;
                float zb = z0 + (z1 - z0) * g1;
                float vTopA = (v + pd * g0) / 64.0F;
                float vTopB = (v + pd * g1) / 64.0F;
                // Top (+Y)
                quad(x0, y1, zb, (u + pd) / 64.0F, vTopB,
                     x1, y1, zb, (u + pd + pw) / 64.0F, vTopB,
                     x1, y1, za, (u + pd + pw) / 64.0F, vTopA,
                     x0, y1, za, (u + pd) / 64.0F, vTopA,
                     0, 1, 0, wf);
                // Bottom (-Y)
                quad(x0, y0, za, (u + pd + pw) / 64.0F, vTopA,
                     x1, y0, za, (u + pd + pw + pw) / 64.0F, vTopA,
                     x1, y0, zb, (u + pd + pw + pw) / 64.0F, vTopB,
                     x0, y0, zb, (u + pd + pw) / 64.0F, vTopB,
                     0, -1, 0, wf);
            }
        }
    }
}
