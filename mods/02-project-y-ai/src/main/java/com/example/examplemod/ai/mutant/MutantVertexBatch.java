package com.example.examplemod.ai.mutant;

import java.nio.ByteBuffer;
import java.util.Arrays;
import org.joml.Matrix3f;
import java.nio.ByteOrder;
import java.nio.ReadOnlyBufferException;
import org.lwjgl.system.MemoryUtil;

/** Packs complete triangles for one bulk copy, including Oculus' smooth tangent attributes. */
public final class MutantVertexBatch {
    public static final int ENTITY_STRIDE = 36;
    public static final int OCULUS_STRIDE = 56;
    private final float[] vertices;
    private final int[] indices;
    private final int[] normals;
    /** Two UV derivatives, reciprocal determinant and the UV centre per triangle. */
    private final float[] uv;
    private final Prepared[] prepared;
    private int preparedCursor, preparations;
    private final int packetBudget;
    private ByteBuffer packet;
    private int packetOverlay, packetLight;
    private long packetIds;
    private boolean packetAttributed;
    private record Prepared(float[] pose, float[] tangents) {}

    public MutantVertexBatch(float[] vertices, int[] indices) {
        this(vertices, indices, 2_000_000);
    }

    public MutantVertexBatch(float[] vertices, int[] indices, int cacheBytes) {
        if (vertices.length % 8 != 0 || indices.length % 3 != 0)
            throw new IllegalArgumentException("Invalid triangle mesh");
        this.vertices = vertices;
        this.indices = indices;
        // Keep at most one layout template, bounded independently of mesh size.
        packetBudget = Math.min(1_000_000, Math.max(0, cacheBytes / 8));
        normals = new int[vertices.length / 8];
        uv = new float[indices.length / 3 * 7];
        int bytes = Math.max(1, vertices.length / 8 * 6 * 4 + indices.length * 4 * 4);
        prepared = new Prepared[Math.max(0, Math.min(4, cacheBytes / bytes))];
        for (int triangle = 0; triangle < indices.length; triangle += 3) {
            int a = indices[triangle] * 8, b = indices[triangle + 1] * 8, c = indices[triangle + 2] * 8;
            int o = triangle / 3 * 7;
            float du1 = vertices[b + 6] - vertices[a + 6], dv1 = vertices[b + 7] - vertices[a + 7];
            float du2 = vertices[c + 6] - vertices[a + 6], dv2 = vertices[c + 7] - vertices[a + 7];
            float det = du1 * dv2 - du2 * dv1;
            uv[o] = du1; uv[o + 1] = dv1; uv[o + 2] = du2; uv[o + 3] = dv2;
            uv[o + 4] = det == 0 ? 1 : 1 / det;
            uv[o + 5] = (vertices[a + 6] + vertices[b + 6] + vertices[c + 6]) / 3;
            uv[o + 6] = (vertices[a + 7] + vertices[b + 7] + vertices[c + 7]) / 3;
        }
    }

    public int byteSize(boolean extended) {
        return Math.multiplyExact(indices.length, extended ? OCULUS_STRIDE : ENTITY_STRIDE);
    }

    /** transformed contains XYZ and normal XYZ for each unique vertex. No per-corner objects. */
    public void write(ByteBuffer output, float[] transformed, int overlay, int light,
                      boolean extended, long entityIds) {
        write(output, transformed, overlay, light, extended, entityIds, null, null);
    }

    /** Pose-local tangents survive camera changes and ordinary/shadow passes.
     * Nonuniform/sheared transforms retain the original exact derivative path. */
    public void write(ByteBuffer output, float[] transformed, int overlay, int light,
                      boolean extended, long entityIds, float[] posed, Matrix3f normalMatrix) {
        if (transformed.length != normals.length * 6 || output.capacity() < byteSize(extended))
            throw new IllegalArgumentException("Invalid vertex buffer");
        if (output.isReadOnly()) throw new ReadOnlyBufferException();
        output.clear().limit(byteSize(extended));
        float inverseScale = extended && posed != null && prepared.length != 0 ? conformalScale(normalMatrix) : 0;
        // Several imported meshes carry zero normals throughout. Skinning and camera
        // rotation preserve zero, so all three corners have the same UV tangent.
        // Check the actual pose: replacements and meshes with smooth normals still
        // need the independent projections, even when they use the same species ID.
        boolean zeroNormals = extended && zeroNormals(transformed) && (inverseScale == 0 || zeroNormals(posed));
        float[] tangentPositions = inverseScale == 0 ? transformed : posed;
        float[] cached = inverseScale == 0 || zeroNormals ? null : tangents(posed);
        boolean templated = preparePacket(output, overlay, light, extended, entityIds);
        // The caller owns and validates the entire staging region before any
        // native stores. Heap and non-native-order callers keep the checked path.
        long address = output.isDirect() && output.order() == ByteOrder.nativeOrder()
                ? MemoryUtil.memAddress(output) : 0;
        int stride = extended ? OCULUS_STRIDE : ENTITY_STRIDE;
        if (!zeroNormals) {
            for (int i = 0; i < normals.length; i++) {
                int o = i * 6;
                normals[i] = pack(transformed[o + 3], transformed[o + 4], transformed[o + 5], 0);
            }
        }
        for (int triangle = 0; triangle < indices.length; triangle += 3) {
            int a = indices[triangle] * 6, b = indices[triangle + 1] * 6, c = indices[triangle + 2] * 6;
            int u = triangle / 3 * 7;
            float tx = 0, ty = 0, tz = 0, bx = 0, by = 0, bz = 0;
            int triangleTangent = 0;
            if (extended && cached == null) {
                float[] positions = zeroNormals ? tangentPositions : transformed;
                float e1x = positions[b] - positions[a], e1y = positions[b + 1] - positions[a + 1];
                float e1z = positions[b + 2] - positions[a + 2];
                float e2x = positions[c] - positions[a], e2y = positions[c + 1] - positions[a + 1];
                float e2z = positions[c + 2] - positions[a + 2];
                float f = uv[u + 4];
                tx = f * (uv[u + 3] * e1x - uv[u + 1] * e2x);
                ty = f * (uv[u + 3] * e1y - uv[u + 1] * e2y);
                tz = f * (uv[u + 3] * e1z - uv[u + 1] * e2z);
                if (zeroNormals) {
                    triangleTangent = zeroNormalTangent(tx, ty, tz, normalMatrix, inverseScale);
                } else {
                    bx = f * (uv[u] * e2x - uv[u + 2] * e1x);
                    by = f * (uv[u] * e2y - uv[u + 2] * e1y);
                    bz = f * (uv[u] * e2z - uv[u + 2] * e1z);
                }
            }
            for (int corner = 0; corner < 3; corner++) {
                int index = indices[triangle + corner], p = index * 6, v = index * 8;
                int normal = zeroNormals ? 0 : normals[index];
                int tangent = triangleTangent;
                if (extended && !zeroNormals) {
                    if (cached == null) tangent = tangent(normal, tx, ty, tz, bx, by, bz);
                    else {
                        int t = (triangle + corner) * 4;
                        float x = cached[t], y = cached[t + 1], z = cached[t + 2];
                        tangent = pack((normalMatrix.m00() * x + normalMatrix.m10() * y + normalMatrix.m20() * z) * inverseScale,
                                (normalMatrix.m01() * x + normalMatrix.m11() * y + normalMatrix.m21() * z) * inverseScale,
                                (normalMatrix.m02() * x + normalMatrix.m12() * y + normalMatrix.m22() * z) * inverseScale,
                                cached[t + 3]);
                    }
                }
                int offset = (triangle + corner) * stride;
                if (address != 0) {
                    long at = address + offset;
                    MemoryUtil.memPutFloat(at, transformed[p]);
                    MemoryUtil.memPutFloat(at + 4, transformed[p + 1]);
                    MemoryUtil.memPutFloat(at + 8, transformed[p + 2]);
                    MemoryUtil.memPutInt(at + 32, normal);
                    if (!templated) {
                        MemoryUtil.memPutInt(at + 12, -1);
                        MemoryUtil.memPutFloat(at + 16, vertices[v + 6]);
                        MemoryUtil.memPutFloat(at + 20, vertices[v + 7]);
                        MemoryUtil.memPutInt(at + 24, overlay);
                        MemoryUtil.memPutInt(at + 28, light);
                    }
                    if (extended) {
                        if (!templated) {
                            MemoryUtil.memPutShort(at + 36, (short) entityIds);
                            MemoryUtil.memPutShort(at + 38, (short) (entityIds >>> 16));
                            MemoryUtil.memPutShort(at + 40, (short) (entityIds >>> 32));
                            MemoryUtil.memPutFloat(at + 42, uv[u + 5]);
                            MemoryUtil.memPutFloat(at + 46, uv[u + 6]);
                        }
                        MemoryUtil.memPutInt(at + 50, tangent);
                        MemoryUtil.memPutShort(at + 54, (short) 0);
                    }
                } else {
                    output.position(offset);
                    output.putFloat(transformed[p]).putFloat(transformed[p + 1]).putFloat(transformed[p + 2]);
                    if (templated) output.position(offset + 32);
                    else output.putInt(-1).putFloat(vertices[v + 6]).putFloat(vertices[v + 7]).putInt(overlay).putInt(light);
                    output.putInt(normal);
                    if (extended) {
                        if (templated) output.position(offset + 50);
                        else output.putShort((short) entityIds).putShort((short) (entityIds >>> 16))
                                .putShort((short) (entityIds >>> 32)).putFloat(uv[u + 5]).putFloat(uv[u + 6]);
                        output.putInt(tangent).putShort((short) 0);
                    }
                }
            }
        }
        java.lang.ref.Reference.reachabilityFence(output);
        output.position(0).limit(byteSize(extended));
    }

    private static boolean zeroNormals(float[] pose) {
        for (int i = 3; i < pose.length; i += 6) {
            if (pose[i] != 0 || pose[i + 1] != 0 || pose[i + 2] != 0) return false;
        }
        return true;
    }

    private static int zeroNormalTangent(float x, float y, float z, Matrix3f matrix, float inverseScale) {
        float squared = x * x + y * y + z * z;
        if (!(squared > 0) || !Float.isFinite(squared)) return pack(0, 0, 0, 1);
        float inv = (float) (1 / Math.sqrt(squared));
        x *= inv;
        y *= inv;
        z *= inv;
        if (inverseScale == 0) return pack(x, y, z, 1);
        return pack((matrix.m00() * x + matrix.m10() * y + matrix.m20() * z) * inverseScale,
                (matrix.m01() * x + matrix.m11() * y + matrix.m21() * z) * inverseScale,
                (matrix.m02() * x + matrix.m12() * y + matrix.m22() * z) * inverseScale, 1);
    }

    /** UVs, colour, light and material IDs are constant over most draws. Copy
     * them as one packet; only animated positions/normals/tangents need packing. */
    private boolean preparePacket(ByteBuffer output, int overlay, int light, boolean extended, long ids) {
        int size = byteSize(extended), stride = extended ? OCULUS_STRIDE : ENTITY_STRIDE;
        if (size > packetBudget) return false;
        if (packet == null || packet.capacity() != size || packet.order() != output.order()) {
            packet = ByteBuffer.allocate(size).order(output.order());
            packetAttributed = false;
            for (int corner = 0; corner < indices.length; corner++) {
                int o = corner * stride, v = indices[corner] * 8, u = corner / 3 * 7;
                packet.putInt(o + 12, -1).putFloat(o + 16, vertices[v + 6]).putFloat(o + 20, vertices[v + 7]);
                if (extended) packet.putFloat(o + 42, uv[u + 5]).putFloat(o + 46, uv[u + 6]);
            }
        }
        if (!packetAttributed || packetOverlay != overlay || packetLight != light || packetIds != ids) {
            for (int corner = 0; corner < indices.length; corner++) {
                int o = corner * stride;
                packet.putInt(o + 24, overlay).putInt(o + 28, light);
                if (extended) packet.putShort(o + 36, (short) ids).putShort(o + 38, (short) (ids >>> 16))
                        .putShort(o + 40, (short) (ids >>> 32));
            }
            packetOverlay = overlay; packetLight = light; packetIds = ids; packetAttributed = true;
        }
        output.put(packet.array());
        output.position(0);
        return true;
    }

    int preparations() { return preparations; }

    /** An owned snapshot for settled bodies; mutable animation buffers keep using write(). */
    public MutantStaticMesh staticMesh(float[] pose) {
        if (pose.length != normals.length * 6) throw new IllegalArgumentException("Invalid static pose");
        boolean triangleTangents = zeroNormals(pose);
        float[] tangents = new float[triangleTangents ? indices.length : indices.length * 4];
        calculateTangents(pose, tangents, triangleTangents);
        return new MutantStaticMesh(vertices, indices, pose, tangents, triangleTangents);
    }

    public long staticMeshBytes() {
        return MutantStaticMesh.retainedBytes(normals.length, indices.length);
    }

    private float[] tangents(float[] pose) {
        for (Prepared entry : prepared) if (entry != null && Arrays.equals(entry.pose, pose)) return entry.tangents;
        Prepared entry = prepared[preparedCursor];
        float[] copy = entry == null ? new float[pose.length] : entry.pose;
        float[] result = entry == null ? new float[indices.length * 4] : entry.tangents;
        System.arraycopy(pose, 0, copy, 0, pose.length);
        calculateTangents(pose, result, false);
        prepared[preparedCursor] = new Prepared(copy, result);
        preparedCursor = (preparedCursor + 1) % prepared.length;
        preparations++;
        return result;
    }

    private void calculateTangents(float[] pose, float[] result, boolean triangleTangents) {
        for (int triangle = 0; triangle < indices.length; triangle += 3) {
            int a = indices[triangle] * 6, b = indices[triangle + 1] * 6, c = indices[triangle + 2] * 6;
            int u = triangle / 3 * 7;
            float e1x = pose[b] - pose[a], e1y = pose[b + 1] - pose[a + 1], e1z = pose[b + 2] - pose[a + 2];
            float e2x = pose[c] - pose[a], e2y = pose[c + 1] - pose[a + 1], e2z = pose[c + 2] - pose[a + 2];
            float f = uv[u + 4];
            float tx = f * (uv[u + 3] * e1x - uv[u + 1] * e2x);
            float ty = f * (uv[u + 3] * e1y - uv[u + 1] * e2y);
            float tz = f * (uv[u + 3] * e1z - uv[u + 1] * e2z);
            if (triangleTangents) {
                float length = tx * tx + ty * ty + tz * tz;
                float inv = length > 0 && Float.isFinite(length) ? (float) (1 / Math.sqrt(length)) : 0;
                result[triangle] = inv == 0 ? 0 : tx * inv;
                result[triangle + 1] = inv == 0 ? 0 : ty * inv;
                result[triangle + 2] = inv == 0 ? 0 : tz * inv;
                continue;
            }
            float bx = f * (uv[u] * e2x - uv[u + 2] * e1x);
            float by = f * (uv[u] * e2y - uv[u + 2] * e1y);
            float bz = f * (uv[u] * e2z - uv[u + 2] * e1z);
            for (int corner = 0; corner < 3; corner++) {
                int n = indices[triangle + corner] * 6 + 3, t = (triangle + corner) * 4;
                float nx = pose[n], ny = pose[n + 1], nz = pose[n + 2];
                float normalLength = nx * nx + ny * ny + nz * nz;
                float dot = normalLength > 0 ? (tx * nx + ty * ny + tz * nz) / normalLength : 0;
                float x = tx - dot * nx, y = ty - dot * ny, z = tz - dot * nz;
                float length = x * x + y * y + z * z;
                float inv = length > 0 && Float.isFinite(length) ? (float) (1 / Math.sqrt(length)) : 0;
                result[t] = inv == 0 ? 0 : x * inv;
                result[t + 1] = inv == 0 ? 0 : y * inv;
                result[t + 2] = inv == 0 ? 0 : z * inv;
                float handedness = bx * (y * nz - z * ny) + by * (z * nx - x * nz) + bz * (x * ny - y * nx);
                result[t + 3] = inv != 0 && handedness < 0 ? -1 : 1;
            }
        }
    }

    static float conformalScale(Matrix3f m) {
        if (m == null || !(m.determinant() > 0)) return 0;
        float x = m.m00() * m.m00() + m.m01() * m.m01() + m.m02() * m.m02();
        float y = m.m10() * m.m10() + m.m11() * m.m11() + m.m12() * m.m12();
        float z = m.m20() * m.m20() + m.m21() * m.m21() + m.m22() * m.m22();
        float tolerance = x * .00001F;
        if (!(x > 0) || Math.abs(x - y) > tolerance || Math.abs(x - z) > tolerance
                || Math.abs(m.m00() * m.m10() + m.m01() * m.m11() + m.m02() * m.m12()) > tolerance
                || Math.abs(m.m00() * m.m20() + m.m01() * m.m21() + m.m02() * m.m22()) > tolerance
                || Math.abs(m.m10() * m.m20() + m.m11() * m.m21() + m.m12() * m.m22()) > tolerance) return 0;
        return (float) (1 / Math.sqrt(x));
    }

    private static int tangent(int packedNormal, float tx, float ty, float tz, float bx, float by, float bz) {
        // Project texture derivatives onto the per-vertex normal plane, as Oculus does for triangles.
        float nx = (byte) packedNormal / 127F, ny = (byte) (packedNormal >>> 8) / 127F;
        float nz = (byte) (packedNormal >>> 16) / 127F;
        float dot = tx * nx + ty * ny + tz * nz;
        tx -= dot * nx; ty -= dot * ny; tz -= dot * nz;
        dot = bx * nx + by * ny + bz * nz;
        bx -= dot * nx; by -= dot * ny; bz -= dot * nz;
        float length = tx * tx + ty * ty + tz * tz;
        if (!(length > 0) || !Float.isFinite(length)) return pack(0, 0, 0, 1);
        float inverse = (float) (1 / Math.sqrt(length));
        tx *= inverse; ty *= inverse; tz *= inverse;
        float handedness = bx * (ty * nz - tz * ny) + by * (tz * nx - tx * nz) + bz * (tx * ny - ty * nx);
        return pack(tx, ty, tz, handedness < 0 ? -1 : 1);
    }

    static int pack(float x, float y, float z, float w) {
        return component(x) | component(y) << 8 | component(z) << 16 | component(w) << 24;
    }

    private static int component(float value) {
        // Truncation is monotone: clamping the converted integer to +/-127
        // is identical to the float clamp, including NaN, infinity and signed
        // zero. Integer min/max avoids float min/max's NaN work per component.
        return Math.max(-127, Math.min(127, (int) (value * 127))) & 255;
    }
}
