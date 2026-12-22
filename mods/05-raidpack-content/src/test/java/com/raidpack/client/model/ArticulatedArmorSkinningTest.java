package com.raidpack.client.model;

import com.raidpack.anim.HumanoidSkeleton;
import com.raidpack.content.LegacyArmorBalance;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Offline regression for ArticulatedSuit buckets, tangent precomputation, and fast 1-bone/2-bone DQS skinning. */
public final class ArticulatedArmorSkinningTest {
    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        var parse = LegacyArmorModel.class.getDeclaredMethod("parse", BufferedReader.class);
        parse.setAccessible(true);

        // Build a nontrivial bent pose (walking crouch + twisted torso + raised arms)
        HumanoidSkeleton.SkeletonPose pose = new HumanoidSkeleton.SkeletonPose();
        pose.setEuler(HumanoidSkeleton.PELVIS, 0.15, 0.25, -0.05);
        pose.setEuler(HumanoidSkeleton.SPINE, 0.20, -0.15, 0.08);
        pose.setEuler(HumanoidSkeleton.CHEST, 0.12, 0.18, -0.04);
        pose.setEuler(HumanoidSkeleton.HEAD, -0.25, 0.40, 0.10);
        pose.setEuler(HumanoidSkeleton.UPPER_ARM_L, -0.75, 0.20, 0.30);
        pose.setEuler(HumanoidSkeleton.FOREARM_L, -1.05, 0.0, 0.0);
        pose.setEuler(HumanoidSkeleton.UPPER_ARM_R, -0.60, -0.35, -0.25);
        pose.setEuler(HumanoidSkeleton.FOREARM_R, -0.95, 0.0, 0.0);
        pose.setEuler(HumanoidSkeleton.THIGH_L, -0.65, 0.10, 0.05);
        pose.setEuler(HumanoidSkeleton.SHIN_L, 1.15, 0.0, 0.0);
        pose.setEuler(HumanoidSkeleton.FOOT_L, -0.35, 0.0, 0.0);
        pose.setEuler(HumanoidSkeleton.THIGH_R, 0.45, -0.08, -0.04);
        pose.setEuler(HumanoidSkeleton.SHIN_R, 0.75, 0.0, 0.0);
        HumanoidSkeleton.WorldTransforms world = HumanoidSkeleton.computeWorldTransforms(pose);
        float[] boneReal = new float[HumanoidSkeleton.BONE_COUNT * 4];
        float[] boneDual = new float[HumanoidSkeleton.BONE_COUNT * 4];
        world.fillRelativeDualQuaternions(0.12, -0.05, 0.33, boneReal, boneDual);

        List<String> suitIds = List.of("sc2019_25000", "sc2019_25040", "sc2019_25152", "seva", "zarya");
        int checkedSuits = 0;
        int totalVertsChecked = 0;

        for (String id : suitIds) {
            var def = LegacyArmorBalance.definition(id);
            if (def == null) continue;
            Object parsed;
            try (var reader = new BufferedReader(new InputStreamReader(
                    ArticulatedArmorSkinningTest.class.getResourceAsStream("/assets/raidpack/" + def.modelResourcePath()),
                    StandardCharsets.UTF_8))) {
                parsed = parse.invoke(null, reader);
            }
            var groupsMethod = parsed.getClass().getDeclaredMethod("groups");
            groupsMethod.setAccessible(true);
            Map<String, ?> groups = (Map<String, ?>) groupsMethod.invoke(parsed);

            @SuppressWarnings("rawtypes")
            LegacyArmorModel.ArticulatedSuit suit = LegacyArmorModel.ArticulatedSuit.build((Map) groups);
            require(suit.uniqueCount > 0 && suit.indices.length > 0 && suit.indices.length % 3 == 0,
                    "Suit must build valid triangles: " + id);

            // 1. Validate bucket boundaries, rigid/blended partition, and index containment.
            int sumVerts = 0;
            int sumIndices = 0;
            for (int b = 0; b < LegacyArmorModel.ArticulatedSuit.BUCKET_COUNT; b++) {
                int vStart = suit.bucketVertStart[b];
                int vCount = suit.bucketVertCount[b];
                int rCount = suit.bucketRigidCount[b];
                int iStart = suit.bucketIndexStart[b];
                int iCount = suit.bucketIndexCount[b];
                require(vStart == sumVerts, "Contiguous bucket vertices expected: " + id);
                require(iStart == sumIndices, "Contiguous bucket indices expected: " + id);
                require(rCount >= 0 && rCount <= vCount, "Valid rigid count: " + id);
                require(iCount % 3 == 0, "Triangles per bucket: " + id);
                for (int i = vStart; i < vStart + rCount; i++) {
                    require(suit.b0[i] == suit.b1[i] || suit.w1[i] <= 1.0e-5F,
                            "Rigid partition must contain only 1-bone vertices: " + id);
                }
                for (int i = iStart; i < iStart + iCount; i++) {
                    int vi = suit.indices[i];
                    require(vi >= vStart && vi < vStart + vCount,
                            "Bucket index must stay within its own vertex range: " + id);
                }
                sumVerts += vCount;
                sumIndices += iCount;
            }
            require(sumVerts == suit.uniqueCount && sumIndices == suit.indices.length, "Bucket sums match suit totals: " + id);

            // 2. Validate bind normals and precomputed tangents are unit-length and orthonormal.
            for (int i = 0; i < suit.uniqueCount; i++) {
                int p3 = i * 3;
                float nx = suit.bindNorm[p3], ny = suit.bindNorm[p3 + 1], nz = suit.bindNorm[p3 + 2];
                float tx = suit.bindTan[p3], ty = suit.bindTan[p3 + 1], tz = suit.bindTan[p3 + 2];
                float nLen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                float tLen = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
                float dot = Math.abs(nx * tx + ny * ty + nz * tz);
                require(Math.abs(nLen - 1.0F) < 1.0e-4F, "Unit bind normal required: " + id);
                require(Math.abs(tLen - 1.0F) < 1.0e-4F, "Unit bind tangent required: " + id);
                require(dot < 1.0e-3F, "Bind tangent must be orthogonal to bind normal: " + id);
                require(suit.bindTanW[i] == 127 || suit.bindTanW[i] == -127, "Handedness must be +-127: " + id);
            }

            // 3. Validate native skinning matches reference HumanoidSkeleton.skinVertexDqs across all vertices.
            int fullMask = suit.activeBucketMask(true, false, false, false);
            int stride = ArticulatedArmorGpu.DYNAMIC_STRIDE_IRIS;
            ByteBuffer nativeBuf = MemoryUtil.memAlloc(suit.uniqueCount * stride);
            try {
                long addr = MemoryUtil.memAddress(nativeBuf);
                suit.skinActiveBucketsToNative(fullMask, boneReal, boneDual, true, addr, stride);
                float[] refPos = new float[3];
                float[] refNorm = new float[3];
                for (int i = 0; i < suit.uniqueCount; i++) {
                    int p3 = i * 3;
                    HumanoidSkeleton.skinVertexDqs(
                            suit.bindPos[p3], suit.bindPos[p3 + 1], suit.bindPos[p3 + 2],
                            suit.bindNorm[p3], suit.bindNorm[p3 + 1], suit.bindNorm[p3 + 2],
                            suit.b0[i] & 0xFF, suit.b1[i] & 0xFF, suit.w0[i], suit.w1[i],
                            boneReal, boneDual, refPos, 0, refNorm, 0);
                    long vAddr = addr + (long) i * stride;
                    float px = MemoryUtil.memGetFloat(vAddr);
                    float py = MemoryUtil.memGetFloat(vAddr + 4);
                    float pz = MemoryUtil.memGetFloat(vAddr + 8);
                    require(Math.abs(px - refPos[0]) < 1.0e-4F
                                    && Math.abs(py - refPos[1]) < 1.0e-4F
                                    && Math.abs(pz - refPos[2]) < 1.0e-4F,
                            "Skinned position mismatch on " + id + " vert " + i);
                    int nPacked = MemoryUtil.memGetInt(vAddr + 12);
                    float nx = ((byte) (nPacked & 0xFF)) / 127.0F;
                    float ny = ((byte) ((nPacked >>> 8) & 0xFF)) / 127.0F;
                    float nz = ((byte) ((nPacked >>> 16) & 0xFF)) / 127.0F;
                    require(Math.abs(nx - refNorm[0]) < 0.02F
                                    && Math.abs(ny - refNorm[1]) < 0.02F
                                    && Math.abs(nz - refNorm[2]) < 0.02F,
                            "Skinned normal mismatch on " + id + " vert " + i);
                    int tPacked = MemoryUtil.memGetInt(vAddr + 16);
                    float tx = ((byte) (tPacked & 0xFF)) / 127.0F;
                    float ty = ((byte) ((tPacked >>> 8) & 0xFF)) / 127.0F;
                    float tz = ((byte) ((tPacked >>> 16) & 0xFF)) / 127.0F;
                    byte tw = (byte) ((tPacked >>> 24) & 0xFF);
                    require(tw == suit.bindTanW[i], "Tangent handedness preserved: " + id);
                    require(Math.abs(nx * tx + ny * ty + nz * tz) < 0.04F,
                            "Skinned tangent must stay orthogonal to skinned normal: " + id);
                }
            } finally {
                MemoryUtil.memFree(nativeBuf);
            }

            // 4. Validate software fallback masking skips hidden head/arms and transforms visible body+legs.
            int bodyOnlyMask = suit.activeBucketMask(false, true, true, true);
            require((bodyOnlyMask & (1 << LegacyArmorModel.ArticulatedSuit.BUCKET_CORE_HEAD)) == 0
                    && (bodyOnlyMask & (1 << LegacyArmorModel.ArticulatedSuit.BUCKET_CORE_ARM_L)) == 0
                    && (bodyOnlyMask & (1 << LegacyArmorModel.ArticulatedSuit.BUCKET_CORE_ARM_R)) == 0,
                    "Hidden slots must be excluded from activeBucketMask: " + id);
            Matrix4f poseMat = new Matrix4f().translation(2.5F, -1.25F, 4.0F).rotateY(0.4F);
            Matrix3f normMat = new Matrix3f().rotateY(0.4F);
            float[] swPos = new float[suit.uniqueCount * 3];
            float[] swNorm = new float[suit.uniqueCount * 3];
            suit.skinActiveBucketsTransformed(bodyOnlyMask, boneReal, boneDual, poseMat, normMat, swPos, swNorm);
            int bodyEnd = suit.bucketVertStart[0] + suit.bucketVertCount[0];
            float[] refPos = new float[3];
            float[] refNorm = new float[3];
            Vector3f tmp = new Vector3f();
            for (int i = 0; i < Math.min(bodyEnd, 64); i++) {
                int p3 = i * 3;
                HumanoidSkeleton.skinVertexDqs(
                        suit.bindPos[p3], suit.bindPos[p3 + 1], suit.bindPos[p3 + 2],
                        suit.bindNorm[p3], suit.bindNorm[p3 + 1], suit.bindNorm[p3 + 2],
                        suit.b0[i] & 0xFF, suit.b1[i] & 0xFF, suit.w0[i], suit.w1[i],
                        boneReal, boneDual, refPos, 0, refNorm, 0);
                poseMat.transformPosition(tmp.set(refPos[0], refPos[1], refPos[2]));
                require(Math.abs(swPos[p3] - tmp.x) < 1.0e-4F
                                && Math.abs(swPos[p3 + 1] - tmp.y) < 1.0e-4F
                                && Math.abs(swPos[p3 + 2] - tmp.z) < 1.0e-4F,
                        "Software transformed position mismatch on " + id);
            }

            checkedSuits++;
            totalVertsChecked += suit.uniqueCount;
        }

        require(checkedSuits >= 4, "Expected at least 4 armor suits validated");
        System.out.println("Articulated armor skinning regression: " + checkedSuits + " suits ("
                + totalVertsChecked + " unique vertices), 8-bucket partition, tangents, 1-bone/2-bone native skinning and fallback passed.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
