package com.example.examplemod.ai.mutant;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.lwjgl.system.MemoryUtil;

/** Complete CPU packets for an immutable corpse pose, with separate ordinary/shadow views. */
public final class MutantStaticMesh implements AutoCloseable {
    private final float[] bind, posed, tangents, positions;
    private final int[] indices, normals;
    private final boolean triangleTangents;
    private final View[] views = new View[2];
    private final Vector3f scratch = new Vector3f();
    private int cursor, positionUpdates, normalUpdates;
    private boolean closed;

    MutantStaticMesh(float[] bind, int[] indices, float[] posed, float[] tangents, boolean triangleTangents) {
        this.bind = bind;
        this.indices = indices;
        this.posed = posed.clone();
        this.tangents = tangents;
        this.triangleTangents = triangleTangents;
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
        final ByteBuffer bytes;
        final long address;
        final Matrix4f matrix = new Matrix4f();
        final Matrix3f normal = new Matrix3f();
        boolean positioned, normalized, attributed;
        int light, overlay;
        long ids;

        View(boolean extended, int corners) {
            this.extended = extended;
            bytes = MemoryUtil.memCalloc(Math.multiplyExact(corners,
                    extended ? MutantVertexBatch.OCULUS_STRIDE : MutantVertexBatch.ENTITY_STRIDE)).order(ByteOrder.nativeOrder());
            address = MemoryUtil.memAddress(bytes);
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
        if (closed) throw new IllegalStateException("Closed mutant packet");
        float inverseScale = extended ? MutantVertexBatch.conformalScale(normal) : 0;
        if (extended && inverseScale == 0) return null;
        int stride = extended ? MutantVertexBatch.OCULUS_STRIDE : MutantVertexBatch.ENTITY_STRIDE;
        int size = indices.length * stride;
        View view = view(matrix, normal, extended);
        long address = view.address;
        boolean positionsChanged = !view.positioned || !view.matrix.equals(matrix);
        boolean normalsChanged = !view.normalized || !view.normal.equals(normal);
        boolean attributesChanged = !view.attributed || view.overlay != overlay || view.light != light || view.ids != ids;
        if (positionsChanged) {
            for (int i = 0; i < normals.length; i++) {
                int p = i * 6, o = i * 3;
                matrix.transformPosition(scratch.set(posed[p], posed[p + 1], posed[p + 2]));
                positions[o] = scratch.x; positions[o + 1] = scratch.y; positions[o + 2] = scratch.z;
            }
            view.matrix.set(matrix);
            view.positioned = true;
            positionUpdates++;
        }
        if (normalsChanged) {
            if (!triangleTangents) {
                for (int i = 0; i < normals.length; i++) {
                    int n = i * 6 + 3;
                    normal.transform(scratch.set(posed[n], posed[n + 1], posed[n + 2]));
                    normals[i] = MutantVertexBatch.pack(scratch.x, scratch.y, scratch.z, 0);
                }
            }
            view.normal.set(normal);
            view.normalized = true;
            normalUpdates++;
        }
        // Scatter changed words together: camera movement otherwise touches
        // every packet cache line in separate position and normal passes.
        if (positionsChanged || normalsChanged || attributesChanged) {
            float m00 = normal.m00(), m10 = normal.m10(), m20 = normal.m20();
            float m01 = normal.m01(), m11 = normal.m11(), m21 = normal.m21();
            float m02 = normal.m02(), m12 = normal.m12(), m22 = normal.m22();
            int packedTangent = 0;
            for (int corner = 0; corner < indices.length; corner++) {
                long at = address + (long) corner * stride;
                int index = indices[corner];
                if (positionsChanged) {
                    int p = index * 3;
                    MemoryUtil.memPutFloat(at, positions[p]);
                    MemoryUtil.memPutFloat(at + 4, positions[p + 1]);
                    MemoryUtil.memPutFloat(at + 8, positions[p + 2]);
                }
                if (normalsChanged) {
                    // A fresh view is zero-filled. Its zero normal never needs a store.
                    if (!triangleTangents) MemoryUtil.memPutInt(at + 32, normals[index]);
                    if (extended) {
                        if (!triangleTangents || corner % 3 == 0) {
                            int t = triangleTangents ? corner : corner * 4;
                            float x = tangents[t], y = tangents[t + 1], z = tangents[t + 2];
                            packedTangent = MutantVertexBatch.pack(
                                    (m00 * x + m10 * y + m20 * z) * inverseScale,
                                    (m01 * x + m11 * y + m21 * z) * inverseScale,
                                    (m02 * x + m12 * y + m22 * z) * inverseScale,
                                    triangleTangents ? 1 : tangents[t + 3]);
                        }
                        MemoryUtil.memPutInt(at + 50, packedTangent);
                    }
                }
                if (attributesChanged) {
                    MemoryUtil.memPutInt(at + 24, overlay);
                    MemoryUtil.memPutInt(at + 28, light);
                    if (extended) {
                        MemoryUtil.memPutShort(at + 36, (short) ids);
                        MemoryUtil.memPutShort(at + 38, (short) (ids >>> 16));
                        MemoryUtil.memPutShort(at + 40, (short) (ids >>> 32));
                    }
                }
            }
        }
        if (attributesChanged) {
            view.overlay = overlay; view.light = light; view.ids = ids;
            view.attributed = true;
        }
        view.bytes.position(0).limit(size);
        return view.bytes;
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
            // Release the superseded layout before allocating its replacement:
            // transient native storage must also fit the two-view reservation.
            if (view != null) {
                views[slot] = null;
                MemoryUtil.memFree(view.bytes);
            }
            view = new View(extended, indices.length);
            try {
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
            } catch (RuntimeException | Error error) {
                MemoryUtil.memFree(view.bytes);
                throw error;
            }
            views[slot] = view;
        }
        return view;
    }

    int positionUpdates() { return positionUpdates; }
    int normalUpdates() { return normalUpdates; }

    /** Both lazily allocated views are charged to the existing global corpse budget. */
    public long nativeBytes() {
        long bytes = 0;
        for (View view : views) if (view != null) bytes += view.bytes.capacity();
        return bytes;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        for (int i = 0; i < views.length; i++) {
            if (views[i] != null) MemoryUtil.memFree(views[i].bytes);
            views[i] = null;
        }
    }
}
