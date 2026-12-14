package com.raidpack.ai.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

/** Vented, sewn ripstop dome. Loss of pressure drapes it beside the load; ropes go slack. */
final class AirdropParachute {
    private static final int RINGS = 6;
    private static final int RING_COUNT = RINGS + 1;
    private static final int SECTORS = 24;
    private static final int ROPES = 16;
    private static final int ROPE_SEGMENTS_SLACK = 3;
    private static final int COLOR_LIGHT = 0xffd9d6c7;
    private static final int COLOR_DARK = 0xffc2c4af;

    private static final float[] RADII = new float[RING_COUNT];
    private static final float[] R2 = new float[RING_COUNT];
    private static final float[] NY = new float[RING_COUNT];
    private static final float[] COS = new float[SECTORS];
    private static final float[] SIN = new float[SECTORS];
    private static final float[] RIPPLE = new float[SECTORS];
    private static final float[] SIN_A8 = new float[SECTORS];
    private static final float[] COS_A8 = new float[SECTORS];
    private static final float[] DRAPE = new float[RING_COUNT * SECTORS];
    private static final float[] NX = new float[RING_COUNT * SECTORS];
    private static final float[] NZ = new float[RING_COUNT * SECTORS];
    private static final float[] U = new float[RING_COUNT * SECTORS];
    private static final float[] V = new float[RING_COUNT * SECTORS];
    private static final float[] DEFLATED_POS = new float[RING_COUNT * SECTORS * 3];
    private static final float[] SCRATCH_POS = new float[RING_COUNT * SECTORS * 3];

    private static final float[] ROPE_BX = new float[ROPES];
    private static final float[] ROPE_BZ = new float[ROPES];
    private static final float[] ROPE_COS = new float[ROPES];
    private static final float[] ROPE_SIN = new float[ROPES];
    private static final float[] ROPE_RIPPLE = new float[ROPES];
    private static final float[] ROPE_DRAPE = new float[ROPES];
    private static final float[] ROPE_SIN8 = new float[ROPES];
    private static final float[] ROPE_COS8 = new float[ROPES];
    private static final float[] DEFLATED_ROPE_TOP = new float[ROPES * 3];
    private static final float[] SLACK_SIN = new float[ROPE_SEGMENTS_SLACK + 1];
    private static final float[] SLACK_COS = new float[ROPE_SEGMENTS_SLACK + 1];

    static {
        for (int ring = 0; ring < RING_COUNT; ring++) {
            float r = ring == 0 ? .025F : ring / (float) RINGS;
            RADII[ring] = r;
            R2[ring] = r * r;
            NY[ring] = 1.0F / (float) Math.sqrt(1.0F + .74F * r * r);
        }
        for (int s = 0; s < SECTORS; s++) {
            double a = s * (Math.PI * 2.0 / SECTORS);
            COS[s] = (float) Math.cos(a);
            SIN[s] = (float) Math.sin(a);
            RIPPLE[s] = .045F * (float) Math.cos(a * 12.0);
            SIN_A8[s] = (float) Math.sin(a * 8.0);
            COS_A8[s] = (float) Math.cos(a * 8.0);
        }
        for (int ring = 0; ring < RING_COUNT; ring++) {
            float r = RADII[ring];
            float ny = NY[ring];
            for (int s = 0; s < SECTORS; s++) {
                int idx = ring * SECTORS + s;
                double a = s * (Math.PI * 2.0 / SECTORS);
                float cx = COS[s] * r;
                float cz = SIN[s] * r;
                DRAPE[idx] = .07F + .08F * (float) Math.sin(a * 5.0 + r * 12.0);
                NX[idx] = cx * .86F * ny;
                NZ[idx] = cz * .86F * ny;
                U[idx] = .625F + cx * .122F;
                V[idx] = .125F + cz * .122F;
                int p = idx * 3;
                DEFLATED_POS[p] = cx * 2.45F * .62F + 2.55F;
                DEFLATED_POS[p + 1] = Math.max(.025F, DRAPE[idx]);
                DEFLATED_POS[p + 2] = cz * 2.45F * .54F + .7F;
            }
        }
        for (int i = 0; i < ROPES; i++) {
            double a = i * Math.PI / 8.0;
            float cos = (float) Math.cos(a);
            float sin = (float) Math.sin(a);
            ROPE_COS[i] = cos;
            ROPE_SIN[i] = sin;
            ROPE_BX[i] = cos >= 0 ? .43F : -.43F;
            ROPE_BZ[i] = sin >= 0 ? .4F : -.4F;
            ROPE_RIPPLE[i] = .045F * (float) Math.cos(a * 12.0);
            ROPE_DRAPE[i] = .07F + .08F * (float) Math.sin(a * 5.0 + 12.0);
            ROPE_SIN8[i] = (float) Math.sin(a * 8.0);
            ROPE_COS8[i] = (float) Math.cos(a * 8.0);
            int p = i * 3;
            DEFLATED_ROPE_TOP[p] = cos * 2.45F * .62F + 2.55F;
            DEFLATED_ROPE_TOP[p + 1] = Math.max(.025F, ROPE_DRAPE[i]);
            DEFLATED_ROPE_TOP[p + 2] = sin * 2.45F * .54F + .7F;
        }
        for (int j = 0; j <= ROPE_SEGMENTS_SLACK; j++) {
            double t = j / (double) ROPE_SEGMENTS_SLACK;
            SLACK_SIN[j] = (float) Math.sin(t * Math.PI);
            SLACK_COS[j] = (float) Math.cos(t * Math.PI);
        }
    }

    private AirdropParachute() { }

    static void render(PoseStack pose, MultiBufferSource buffers, int light, float inflation, float time, boolean drawLines) {
        VertexConsumer cloth = buffers.getBuffer(RenderType.entityCutoutNoCull(EventEquipmentMesh.ATLAS));
        var transform = pose.last();
        boolean deflated = inflation <= .0005F;
        float[] pos;
        float sinPhase = 0.0F, cosPhase = 1.0F;
        if (deflated) {
            pos = DEFLATED_POS;
        } else {
            pos = SCRATCH_POS;
            float flat = 1.0F - inflation;
            float scaleX = 2.45F * (.62F + .38F * inflation);
            float scaleZ = 2.45F * (.54F + .46F * inflation);
            float offX = flat * 2.55F;
            float offZ = flat * .7F;
            double phase = time * .16;
            sinPhase = (float) Math.sin(phase);
            cosPhase = (float) Math.cos(phase);
            for (int ring = 0; ring < RING_COUNT; ring++) {
                float r = RADII[ring];
                float r2 = R2[ring];
                float domeBase = 4.9F - 1.05F * r2;
                float flutterScale = .018F * r2 * inflation;
                float rx = r * scaleX;
                float rz = r * scaleZ;
                int row = ring * SECTORS;
                for (int s = 0; s < SECTORS; s++) {
                    int idx = row + s;
                    int p = idx * 3;
                    pos[p] = COS[s] * rx + offX;
                    float flutter = (SIN_A8[s] * cosPhase + COS_A8[s] * sinPhase) * flutterScale;
                    float y = DRAPE[idx] * flat + (domeBase + RIPPLE[s] * r2 + flutter) * inflation;
                    pos[p + 1] = Math.max(.025F, y);
                    pos[p + 2] = SIN[s] * rz + offZ;
                }
            }
        }

        for (int ring = 0; ring < RINGS; ring++) {
            int row0 = ring * SECTORS;
            int row1 = (ring + 1) * SECTORS;
            float ny0 = NY[ring];
            float ny1 = NY[ring + 1];
            for (int s = 0; s < SECTORS; s++) {
                int sNext = s + 1 == SECTORS ? 0 : s + 1;
                int tint = (s & 3) < 2 ? COLOR_LIGHT : COLOR_DARK;
                int i00 = row0 + s;
                int i10 = row1 + s;
                int i11 = row1 + sNext;
                int i01 = row0 + sNext;
                emit(cloth, transform, pos, i00, ny0, light, tint);
                emit(cloth, transform, pos, i10, ny1, light, tint);
                emit(cloth, transform, pos, i11, ny1, light, tint);
                emit(cloth, transform, pos, i01, ny0, light, tint);
            }
        }

        if (!drawLines) return;
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        float flat = 1.0F - inflation;
        boolean straight = inflation >= .999F;
        int segments = straight ? 1 : ROPE_SEGMENTS_SLACK;
        float scaleX = 2.45F * (.62F + .38F * inflation);
        float scaleZ = 2.45F * (.54F + .46F * inflation);
        float offX = flat * 2.55F;
        float offZ = flat * .7F;
        float flutterScale = .018F * inflation;
        for (int i = 0; i < ROPES; i++) {
            float tx, ty, tz;
            if (deflated) {
                int p = i * 3;
                tx = DEFLATED_ROPE_TOP[p];
                ty = DEFLATED_ROPE_TOP[p + 1];
                tz = DEFLATED_ROPE_TOP[p + 2];
            } else {
                tx = ROPE_COS[i] * scaleX + offX;
                float flutter = (ROPE_SIN8[i] * cosPhase + ROPE_COS8[i] * sinPhase) * flutterScale;
                ty = Math.max(.025F, ROPE_DRAPE[i] * flat + (3.85F + ROPE_RIPPLE[i] + flutter) * inflation);
                tz = ROPE_SIN[i] * scaleZ + offZ;
            }
            float bx = ROPE_BX[i];
            float bz = ROPE_BZ[i];
            if (straight) {
                ropeVertex(lines, transform, bx, 1.04F, bz, tx - bx, ty - 1.04F, tz - bz);
                ropeVertex(lines, transform, tx, ty, tz, tx - bx, ty - 1.04F, tz - bz);
            } else {
                float dx = tx - bx;
                float dy = ty - 1.04F;
                float dz = tz - bz;
                float sag = flat * .5F;
                float sagDeriv = sag * (float) Math.PI;
                for (int j = 0; j < segments; j++) {
                    float t0 = j / (float) segments;
                    float t1 = (j + 1) / (float) segments;
                    float y0 = Math.max(.045F, 1.04F + dy * t0 - sag * SLACK_SIN[j]);
                    float y1 = Math.max(.045F, 1.04F + dy * t1 - sag * SLACK_SIN[j + 1]);
                    ropeVertex(lines, transform, bx + dx * t0, y0, bz + dz * t0,
                            dx, dy - sagDeriv * SLACK_COS[j], dz);
                    ropeVertex(lines, transform, bx + dx * t1, y1, bz + dz * t1,
                            dx, dy - sagDeriv * SLACK_COS[j + 1], dz);
                }
            }
        }
    }

    private static void emit(VertexConsumer out, PoseStack.Pose pose, float[] pos,
                             int idx, float ny, int light, int color) {
        int p = idx * 3;
        EventEquipmentMesh.vertex(out, pose, pos[p], pos[p + 1], pos[p + 2],
                U[idx], V[idx], color, light, NX[idx], ny, NZ[idx]);
    }

    private static void ropeVertex(VertexConsumer out, PoseStack.Pose pose,
                                   float x, float y, float z, float nx, float ny, float nz) {
        float invLen = 1.0F / Math.max(1.0E-6F, (float) Math.sqrt(nx * nx + ny * ny + nz * nz));
        out.vertex(pose.pose(), x, y, z).color(153, 151, 131, 255)
                .normal(pose.normal(), nx * invLen, ny * invLen, nz * invLen).endVertex();
    }
}
