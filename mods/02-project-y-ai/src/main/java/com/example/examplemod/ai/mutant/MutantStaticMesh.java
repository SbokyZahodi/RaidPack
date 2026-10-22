package com.example.examplemod.ai.mutant;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Complete CPU packets for an immutable corpse pose, with separate ordinary/shadow views. */
public final class MutantStaticMesh {
    private final float[] bind, posed, tangents, positions;
    private final int[] indices, normals;
    private final View[] views = new View[2];
    private final Vector3f scratch = new Vector3f();
    private int cursor, positionUpdates, normalUpdates;

    MutantStaticMesh(float[] bind, int[] indices, float[] posed, float[] tangents) {
        this.bind = bind;
        this.indices = indices;
        this.posed = posed.clone();
        this.tangents = tangents;
        positions = new float[posed.length / 2];
        normals = new int[posed.length / 6];
    }

    /** Includes both packet slots even before allocation, so the caller can enforce a hard budget. */
    static long retainedBytes(int vertices, int corners) {
        // Include the caller's snapshot retained by the cache key, as well as the owned copy.
        return 1024L + vertices * 64L + corners * (16L + 2L * MutantVertexBatch.OCULUS_STRIDE);
    }

    public static boolean supports(Matrix3f normal) { return MutantVertexBatch.conformalScale(normal) != 0; }

    private static final class View {
        final boolean extended;
        final byte[] data;
        final ByteBuffer bytes;
        final Matrix4f matrix = new Matrix4f();
        final Matrix3f normal = new Matrix3f();
        boolean positioned, normalized, attributed;
        int light, overlay;
        long ids;

        View(boolean extended, int corners) {
            this.extended = extended;
            data = new byte[corners * (extended ? MutantVertexBatch.OCULUS_STRIDE : MutantVertexBatch.ENTITY_STRIDE)];
            bytes = ByteBuffer.wrap(data).order(ByteOrder.nativeOrder());
        }
    }

    /** Returns false for transforms requiring the exact, uncached tangent derivative path. */
    public boolean write(ByteBuffer output, Matrix4f matrix, Matrix3f normal, int overlay, int light,
                         boolean extended, long ids) {
        int stride = extended ? MutantVertexBatch.OCULUS_STRIDE : MutantVertexBatch.ENTITY_STRIDE;
        int size = indices.length * stride;
        if (output.capacity() < size || output.order() != ByteOrder.nativeOrder())
            throw new IllegalArgumentException("Invalid static vertex buffer");
        ByteBuffer packet = pack(matrix, normal, overlay, light, extended, ids);
        if (packet == null) return false;
        output.clear().limit(size);
        output.put(packet);
        packet.position(0);
        output.flip();
        return true;
    }

    /** Fills the cached packet slot and returns it for direct bulk submission,
     * skipping the intermediate copy; null for transforms requiring the exact derivative path.
     * The returned buffer is owned by this mesh: consume it before the next pack,
     * and rewind its position afterwards. */
    public ByteBuffer pack(Matrix4f matrix, Matrix3f normal, int overlay, int light,
                           boolean extended, long ids) {
        float inverseScale = extended ? MutantVertexBatch.conformalScale(normal) : 0;
        if (extended && inverseScale == 0) return null;
        int stride = extended ? MutantVertexBatch.OCULUS_STRIDE : MutantVertexBatch.ENTITY_STRIDE;
        int size = indices.length * stride;
        View view = view(matrix, normal, extended);
        ByteBuffer bytes = view.bytes;
        if (!view.positioned || !view.matrix.equals(matrix)) {
            for (int i = 0; i < normals.length; i++) {
                int p = i * 6, o = i * 3;
                matrix.transformPosition(scratch.set(posed[p], posed[p + 1], posed[p + 2]));
                positions[o] = scratch.x; positions[o + 1] = scratch.y; positions[o + 2] = scratch.z;
            }
            for (int corner = 0; corner < indices.length; corner++) {
                int p = indices[corner] * 3, o = corner * stride;
                bytes.putFloat(o, positions[p]).putFloat(o + 4, positions[p + 1]).putFloat(o + 8, positions[p + 2]);
            }
            view.matrix.set(matrix);
            view.positioned = true;
            positionUpdates++;
        }
        if (!view.normalized || !view.normal.equals(normal)) {
            for (int i = 0; i < normals.length; i++) {
                int n = i * 6 + 3;
                normal.transform(scratch.set(posed[n], posed[n + 1], posed[n + 2]));
                normals[i] = MutantVertexBatch.pack(scratch.x, scratch.y, scratch.z, 0);
            }
            for (int corner = 0; corner < indices.length; corner++) {
                int o = corner * stride;
                bytes.putInt(o + 32, normals[indices[corner]]);
                if (extended) {
                    int t = corner * 4;
                    float x = tangents[t], y = tangents[t + 1], z = tangents[t + 2];
                    bytes.putInt(o + 50, MutantVertexBatch.pack(
                            (normal.m00() * x + normal.m10() * y + normal.m20() * z) * inverseScale,
                            (normal.m01() * x + normal.m11() * y + normal.m21() * z) * inverseScale,
                            (normal.m02() * x + normal.m12() * y + normal.m22() * z) * inverseScale,
                            tangents[t + 3]));
                }
            }
            view.normal.set(normal);
            view.normalized = true;
            normalUpdates++;
        }
        if (!view.attributed || view.overlay != overlay || view.light != light || view.ids != ids) {
            for (int corner = 0; corner < indices.length; corner++) {
                int o = corner * stride;
                bytes.putInt(o + 24, overlay).putInt(o + 28, light);
                if (extended) bytes.putShort(o + 36, (short) ids).putShort(o + 38, (short) (ids >>> 16))
                        .putShort(o + 40, (short) (ids >>> 32));
            }
            view.overlay = overlay; view.light = light; view.ids = ids;
            view.attributed = true;
        }
        bytes.position(0).limit(size);
        return bytes;
    }

    private View view(Matrix4f matrix, Matrix3f normal, boolean extended) {
        // First retain exact matches for the main and shadow pass; a translation-only
        // camera move can then update positions without recomputing normals/tangents.
        for (View view : views)
            if (view != null && view.extended == extended && view.positioned && view.matrix.equals(matrix) && view.normal.equals(normal)) return view;
        for (int slot = 0; slot < views.length; slot++)
            if (views[slot] == null) { cursor = slot; return newView(extended); }
        for (View view : views)
            if (view != null && view.extended == extended && view.normal.equals(normal)) return view;
        return newView(extended);
    }

    private View newView(boolean extended) {
        int slot = cursor;
        cursor = (cursor + 1) % views.length;
        View view = views[slot];
        if (view == null || view.extended != extended) {
            view = new View(extended, indices.length);
            int stride = extended ? MutantVertexBatch.OCULUS_STRIDE : MutantVertexBatch.ENTITY_STRIDE;
            for (int corner = 0; corner < indices.length; corner++) {
                int v = indices[corner] * 8, o = corner * stride;
                view.bytes.putInt(o + 12, -1).putFloat(o + 16, bind[v + 6]).putFloat(o + 20, bind[v + 7]);
                if (extended) {
                    int triangle = corner / 3 * 3;
                    int a = indices[triangle] * 8, b = indices[triangle + 1] * 8, c = indices[triangle + 2] * 8;
                    view.bytes.putFloat(o + 42, (bind[a + 6] + bind[b + 6] + bind[c + 6]) / 3)
                            .putFloat(o + 46, (bind[a + 7] + bind[b + 7] + bind[c + 7]) / 3);
                }
            }
            views[slot] = view;
        }
        return view;
    }

    int positionUpdates() { return positionUpdates; }
    int normalUpdates() { return normalUpdates; }
}
