package com.example.examplemod.compat.render;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Complete QUADS packets. Shader attributes follow Oculus 1.8's entity-quad
 * path, including its geometric normals (not the smooth triangle path). */
public final class EntityQuadPacket {
    public static final int ENTITY_STRIDE = 36, IRIS_STRIDE = 56;
    private final float[] bind;
    private final float[] uvTerms;
    private final int[] colors;
    private final boolean[] uniformNormals;
    private final View[] views = new View[2];
    private final Vector3f normal = new Vector3f();
    private int positionUpdates;

    private static final class View {
        final byte[] data;
        final ByteBuffer bytes;
        final Matrix4f matrix = new Matrix4f();
        final Matrix3f normal = new Matrix3f();
        boolean positioned, normalized, attributed;
        int light, overlay;
        long ids;
        View(int count) {
            data = new byte[count];
            bytes = ByteBuffer.wrap(data).order(ByteOrder.nativeOrder());
        }
    }

    /** Eight floats per corner: position in render units, normal, UV. */
    public EntityQuadPacket(float[] vertices) {
        this(vertices, null);
    }

    /** Optional native-packed RGBA per corner; null retains the white model path. */
    public EntityQuadPacket(float[] vertices, int[] colors) {
        if (vertices.length % 32 != 0) throw new IllegalArgumentException("Incomplete entity quad");
        if (colors != null && colors.length != vertices.length / 8) throw new IllegalArgumentException("Invalid entity colours");
        bind = vertices.clone();
        this.colors = colors == null ? null : colors.clone();
        int quads = vertices.length / 32;
        uniformNormals = new boolean[quads];
        uvTerms = new float[quads * 5];
        for (int q = 0; q < quads; q++) {
            boolean same = true;
            for (int c = 1; c < 4; c++) for (int axis = 3; axis < 6; axis++)
                same &= Float.floatToRawIntBits(bind[q * 32 + axis]) == Float.floatToRawIntBits(bind[q * 32 + c * 8 + axis]);
            uniformNormals[q] = same;
            int qb = q * 32;
            float u0 = bind[qb + 6], v0 = bind[qb + 7];
            float du1 = bind[qb + 14] - u0, dv1 = bind[qb + 15] - v0;
            float du2 = bind[qb + 22] - u0, dv2 = bind[qb + 23] - v0;
            float det = du1 * dv2 - du2 * dv1;
            int ut = q * 5;
            uvTerms[ut] = du1;
            uvTerms[ut + 1] = dv1;
            uvTerms[ut + 2] = du2;
            uvTerms[ut + 3] = dv2;
            uvTerms[ut + 4] = det == 0 ? 1 : 1 / det;
        }
    }

    public int vertices() { return bind.length / 8; }
    public long retainedBytes() { return retainedBytes(vertices()) + (colors == null ? 0 : colors.length * 4L); }
    public static long retainedBytes(int vertices) { return 1024L + vertices * (33L + ENTITY_STRIDE + IRIS_STRIDE); }
    public int positionUpdates() { return positionUpdates; }

    /** Owned packet: the caller must copy it before the next pack. Exact matrix
     * equality permits reuse across repeated stencil passes without stale poses. */
    public ByteBuffer pack(Matrix4f matrix, Matrix3f normalMatrix, int light, int overlay, boolean extended, long ids) {
        int slot = extended ? 1 : 0, stride = extended ? IRIS_STRIDE : ENTITY_STRIDE;
        View view = views[slot];
        if (view == null) {
            view = views[slot] = new View(vertices() * stride);
            for (int v = 0; v < vertices(); v++) {
                int o = v * stride, b = v * 8;
                PacketBytes.putInt(view.data, o + 12, colors == null ? -1 : colors[v]);
                PacketBytes.putFloat(view.data, o + 16, bind[b + 6]);
                PacketBytes.putFloat(view.data, o + 20, bind[b + 7]);
            }
            if (extended) for (int q = 0; q < vertices(); q += 4) {
                float u = 0, v = 0;
                for (int c = 0; c < 4; c++) { u += bind[(q + c) * 8 + 6]; v += bind[(q + c) * 8 + 7]; }
                for (int c = 0; c < 4; c++) {
                    PacketBytes.putFloat(view.data, (q + c) * stride + 42, u / 4);
                    PacketBytes.putFloat(view.data, (q + c) * stride + 46, v / 4);
                }
            }
        }
        byte[] out = view.data;
        if (!view.positioned || !view.matrix.equals(matrix)) {
            float m00 = matrix.m00(), m10 = matrix.m10(), m20 = matrix.m20(), m30 = matrix.m30();
            float m01 = matrix.m01(), m11 = matrix.m11(), m21 = matrix.m21(), m31 = matrix.m31();
            float m02 = matrix.m02(), m12 = matrix.m12(), m22 = matrix.m22(), m32 = matrix.m32();
            if (extended) {
                int quads = uniformNormals.length;
                for (int q = 0; q < quads; q++) {
                    int b = q * 32, o = q * (4 * IRIS_STRIDE);
                    float x0 = org.joml.Math.fma(m00, bind[b], org.joml.Math.fma(m10, bind[b + 1], org.joml.Math.fma(m20, bind[b + 2], m30)));
                    float y0 = org.joml.Math.fma(m01, bind[b], org.joml.Math.fma(m11, bind[b + 1], org.joml.Math.fma(m21, bind[b + 2], m31)));
                    float z0 = org.joml.Math.fma(m02, bind[b], org.joml.Math.fma(m12, bind[b + 1], org.joml.Math.fma(m22, bind[b + 2], m32)));
                    float x1 = org.joml.Math.fma(m00, bind[b + 8], org.joml.Math.fma(m10, bind[b + 9], org.joml.Math.fma(m20, bind[b + 10], m30)));
                    float y1 = org.joml.Math.fma(m01, bind[b + 8], org.joml.Math.fma(m11, bind[b + 9], org.joml.Math.fma(m21, bind[b + 10], m31)));
                    float z1 = org.joml.Math.fma(m02, bind[b + 8], org.joml.Math.fma(m12, bind[b + 9], org.joml.Math.fma(m22, bind[b + 10], m32)));
                    float x2 = org.joml.Math.fma(m00, bind[b + 16], org.joml.Math.fma(m10, bind[b + 17], org.joml.Math.fma(m20, bind[b + 18], m30)));
                    float y2 = org.joml.Math.fma(m01, bind[b + 16], org.joml.Math.fma(m11, bind[b + 17], org.joml.Math.fma(m21, bind[b + 18], m31)));
                    float z2 = org.joml.Math.fma(m02, bind[b + 16], org.joml.Math.fma(m12, bind[b + 17], org.joml.Math.fma(m22, bind[b + 18], m32)));
                    float x3 = org.joml.Math.fma(m00, bind[b + 24], org.joml.Math.fma(m10, bind[b + 25], org.joml.Math.fma(m20, bind[b + 26], m30)));
                    float y3 = org.joml.Math.fma(m01, bind[b + 24], org.joml.Math.fma(m11, bind[b + 25], org.joml.Math.fma(m21, bind[b + 26], m31)));
                    float z3 = org.joml.Math.fma(m02, bind[b + 24], org.joml.Math.fma(m12, bind[b + 25], org.joml.Math.fma(m22, bind[b + 26], m32)));
                    PacketBytes.putFloat(out, o, x0);
                    PacketBytes.putFloat(out, o + 4, y0);
                    PacketBytes.putFloat(out, o + 8, z0);
                    PacketBytes.putFloat(out, o + IRIS_STRIDE, x1);
                    PacketBytes.putFloat(out, o + IRIS_STRIDE + 4, y1);
                    PacketBytes.putFloat(out, o + IRIS_STRIDE + 8, z1);
                    PacketBytes.putFloat(out, o + 2 * IRIS_STRIDE, x2);
                    PacketBytes.putFloat(out, o + 2 * IRIS_STRIDE + 4, y2);
                    PacketBytes.putFloat(out, o + 2 * IRIS_STRIDE + 8, z2);
                    PacketBytes.putFloat(out, o + 3 * IRIS_STRIDE, x3);
                    PacketBytes.putFloat(out, o + 3 * IRIS_STRIDE + 4, y3);
                    PacketBytes.putFloat(out, o + 3 * IRIS_STRIDE + 8, z3);
                    shaderQuad(out, o, q * 5, x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3);
                }
            } else {
                for (int v = 0; v < vertices(); v++) {
                    int b = v * 8, o = v * ENTITY_STRIDE;
                    float bx = bind[b], by = bind[b + 1], bz = bind[b + 2];
                    PacketBytes.putFloat(out, o, org.joml.Math.fma(m00, bx, org.joml.Math.fma(m10, by, org.joml.Math.fma(m20, bz, m30))));
                    PacketBytes.putFloat(out, o + 4, org.joml.Math.fma(m01, bx, org.joml.Math.fma(m11, by, org.joml.Math.fma(m21, bz, m31))));
                    PacketBytes.putFloat(out, o + 8, org.joml.Math.fma(m02, bx, org.joml.Math.fma(m12, by, org.joml.Math.fma(m22, bz, m32))));
                }
            }
            view.matrix.set(matrix); view.positioned = true; positionUpdates++;
        }
        if (!extended && (!view.normalized || !view.normal.equals(normalMatrix))) {
            for (int v = 0; v < vertices(); v += 4) {
                int packed = 0;
                for (int c = 0; c < 4; c++) {
                    if (c == 0 || !uniformNormals[v / 4]) {
                        int b = (v + c) * 8;
                        normal.set(bind[b + 3], bind[b + 4], bind[b + 5]).mul(normalMatrix);
                        packed = clamped(normal.x) | clamped(normal.y) << 8 | clamped(normal.z) << 16;
                    }
                    PacketBytes.putInt(out, (v + c) * stride + 32, packed);
                }
            }
            view.normal.set(normalMatrix); view.normalized = true;
        }
        if (!view.attributed || view.light != light || view.overlay != overlay || view.ids != ids) {
            for (int v = 0; v < vertices(); v++) {
                int o = v * stride;
                PacketBytes.putInt(out, o + 24, overlay);
                PacketBytes.putInt(out, o + 28, light);
                if (extended) {
                    PacketBytes.putShort(out, o + 36, (short) ids);
                    PacketBytes.putShort(out, o + 38, (short) (ids >>> 16));
                    PacketBytes.putShort(out, o + 40, (short) (ids >>> 32));
                }
            }
            view.light = light; view.overlay = overlay; view.ids = ids; view.attributed = true;
        }
        return view.bytes.clear();
    }

    private static int clamped(float v) { return Math.max(-127, Math.min(127, (int) (v * 127))) & 255; }
    private static int packed(float x, float y, float z, float w) {
        return ((int) (x * 127) & 255) | ((int) (y * 127) & 255) << 8
                | ((int) (z * 127) & 255) << 16 | ((int) (w * 127) & 255) << 24;
    }
    private static float rsqrt(float n) { return n == 0 ? 1 : (float) (1 / Math.sqrt(n)); }

    private void shaderQuad(byte[] b, int o, int ut,
                            float x0, float y0, float z0,
                            float x1, float y1, float z1,
                            float x2, float y2, float z2,
                            float x3, float y3, float z3) {
        int s = IRIS_STRIDE;
        float ax = x2 - x0, ay = y2 - y0, az = z2 - z0;
        float bx = x3 - x1, by = y3 - y1, bz = z3 - z1;
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length != 0) { nx /= length; ny /= length; nz /= length; }
        int n = packed(nx, ny, nz, 0);
        float du1 = uvTerms[ut], dv1 = uvTerms[ut + 1], du2 = uvTerms[ut + 2], dv2 = uvTerms[ut + 3], f = uvTerms[ut + 4];
        float e1x = x1 - x0, e1y = y1 - y0, e1z = z1 - z0;
        float e2x = x2 - x0, e2y = y2 - y0, e2z = z2 - z0;
        float tx = f * (dv2 * e1x - dv1 * e2x), ty = f * (dv2 * e1y - dv1 * e2y), tz = f * (dv2 * e1z - dv1 * e2z);
        float inv = rsqrt(tx * tx + ty * ty + tz * tz);
        tx *= inv; ty *= inv; tz *= inv;
        float btx = f * (-du2 * e1x + du1 * e2x), bty = f * (-du2 * e1y + du1 * e2y), btz = f * (-du2 * e1z + du1 * e2z);
        inv = rsqrt(btx * btx + bty * bty + btz * btz);
        btx *= inv; bty *= inv; btz *= inv;
        float cx = ty * nz - tz * ny, cy = tz * nx - tx * nz, cz = tx * ny - ty * nx;
        float handedness = btx * cx + bty * cy + btz * cz;
        int tangent = packed(tx, ty, tz, handedness < 0 ? -1 : 1);
        for (int c = 0; c < 4; c++) {
            PacketBytes.putInt(b, o + c * s + 32, n);
            PacketBytes.putInt(b, o + c * s + 50, tangent);
        }
    }
}
