package com.raidpack.ai.mutant;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Load-time mesh compaction: reconstruct missing normals, drop unused bone weights and weld identical vertices. */
public final class MutantMeshWeld {
    /** Smooth across organic faces up to 80 degrees while splitting sharp folds and double-sided fur cards. */
    private static final double CREASE_COS = Math.cos(Math.toRadians(80.0));
    private static final float POSITION_QUANT = 10_000.0F;
    private static final float NORMAL_EPS_SQ = 1.0e-6F;
    private static final double FACE_EPS = 1.0e-10;

    public record Result(float[] vertices, int[] bones, float[] weights, int[] indices, byte[] used) {}

    private MutantMeshWeld() {}

    /**
     * Packs non-zero influences to the front of each vertex, reconstructs smooth
     * outward bind-pose normals when source vertices carry zero/invalid normals,
     * and remaps identical vertices onto a compact buffer. Triangle indices follow.
     */
    public static Result compact(float[] vertices, int[] bones, float[] weights, int[] indices) {
        int verts = vertices.length / 8;
        if (verts == 0 || vertices.length != verts * 8 || bones.length != verts * 4
                || weights.length != verts * 4) {
            throw new IllegalArgumentException("Vertex buffers disagree");
        }
        for (int index : indices) {
            if (index < 0 || index >= verts) throw new IllegalArgumentException("Index out of range");
        }
        byte[] used = new byte[verts];
        for (int i = 0; i < verts; i++) {
            used[i] = packInfluences(bones, weights, i);
        }
        if (needsNormals(vertices, verts) && indices.length >= 3 && indices.length % 3 == 0) {
            return compactWithGeneratedNormals(vertices, bones, weights, used, indices, verts);
        }
        int[] remap = new int[verts];
        Map<Key, Integer> seen = new HashMap<>(verts);
        int unique = 0;
        for (int i = 0; i < verts; i++) {
            Key key = Key.of(vertices, bones, weights, used[i], i);
            Integer existing = seen.get(key);
            if (existing != null) {
                remap[i] = existing;
                continue;
            }
            remap[i] = unique;
            seen.put(key, unique);
            unique++;
        }
        if (unique == verts) {
            return new Result(vertices, bones, weights, indices, used);
        }
        float[] packedVerts = new float[unique * 8];
        int[] packedBones = new int[unique * 4];
        float[] packedWeights = new float[unique * 4];
        byte[] packedUsed = new byte[unique];
        boolean[] filled = new boolean[unique];
        for (int i = 0; i < verts; i++) {
            int dest = remap[i];
            if (filled[dest]) continue;
            filled[dest] = true;
            System.arraycopy(vertices, i * 8, packedVerts, dest * 8, 8);
            System.arraycopy(bones, i * 4, packedBones, dest * 4, 4);
            System.arraycopy(weights, i * 4, packedWeights, dest * 4, 4);
            packedUsed[dest] = used[i];
        }
        int[] packedIndices = new int[indices.length];
        for (int i = 0; i < indices.length; i++) packedIndices[i] = remap[indices[i]];
        return new Result(packedVerts, packedBones, packedWeights, packedIndices, packedUsed);
    }

    private static boolean needsNormals(float[] vertices, int verts) {
        for (int i = 0; i < verts; i++) {
            int o = i * 8;
            float nx = vertices[o + 3], ny = vertices[o + 4], nz = vertices[o + 5];
            float lenSq = nx * nx + ny * ny + nz * nz;
            if (!Float.isFinite(lenSq) || lenSq < NORMAL_EPS_SQ) return true;
        }
        return false;
    }

    private static Result compactWithGeneratedNormals(float[] vertices, int[] bones, float[] weights,
                                                      byte[] used, int[] indices, int verts) {
        int tris = indices.length / 3;
        double[] faceW = new double[tris * 3];
        double[] faceU = new double[tris * 3];
        boolean[] faceValid = new boolean[tris];

        PosKey[] posKeys = new PosKey[verts];
        for (int i = 0; i < verts; i++) {
            int o = i * 8;
            posKeys[i] = new PosKey(
                    Math.round(vertices[o] * POSITION_QUANT),
                    Math.round(vertices[o + 1] * POSITION_QUANT),
                    Math.round(vertices[o + 2] * POSITION_QUANT));
        }

        Map<PosKey, IntList> byPos = new HashMap<>(verts);
        for (int t = 0; t < tris; t++) {
            int a = indices[t * 3], b = indices[t * 3 + 1], c = indices[t * 3 + 2];
            int ao = a * 8, bo = b * 8, co = c * 8;
            double e1x = (double) vertices[bo] - vertices[ao];
            double e1y = (double) vertices[bo + 1] - vertices[ao + 1];
            double e1z = (double) vertices[bo + 2] - vertices[ao + 2];
            double e2x = (double) vertices[co] - vertices[ao];
            double e2y = (double) vertices[co + 1] - vertices[ao + 1];
            double e2z = (double) vertices[co + 2] - vertices[ao + 2];
            double fx = e1y * e2z - e1z * e2y;
            double fy = e1z * e2x - e1x * e2z;
            double fz = e1x * e2y - e1y * e2x;
            double len = Math.sqrt(fx * fx + fy * fy + fz * fz);
            if (!(len > FACE_EPS) || !Double.isFinite(len)) continue;
            int fo = t * 3;
            faceW[fo] = fx; faceW[fo + 1] = fy; faceW[fo + 2] = fz;
            faceU[fo] = fx / len; faceU[fo + 1] = fy / len; faceU[fo + 2] = fz / len;
            faceValid[t] = true;
            byPos.computeIfAbsent(posKeys[a], k -> new IntList()).add(t);
            byPos.computeIfAbsent(posKeys[b], k -> new IntList()).add(t);
            byPos.computeIfAbsent(posKeys[c], k -> new IntList()).add(t);
        }

        int capacity = Math.max(16, verts);
        float[] outVerts = new float[capacity * 8];
        int[] outBones = new int[capacity * 4];
        float[] outWeights = new float[capacity * 4];
        byte[] outUsed = new byte[capacity];
        int[] outIndices = new int[indices.length];
        Map<Key, Integer> seen = new HashMap<>(capacity * 2);
        int unique = 0;

        for (int t = 0; t < tris; t++) {
            boolean valid = faceValid[t];
            int fo = t * 3;
            double ux = faceU[fo], uy = faceU[fo + 1], uz = faceU[fo + 2];
            for (int k = 0; k < 3; k++) {
                int corner = t * 3 + k;
                int vi = indices[corner];
                int vo = vi * 8;
                float nx = vertices[vo + 3], ny = vertices[vo + 4], nz = vertices[vo + 5];
                float origLenSq = nx * nx + ny * ny + nz * nz;
                if (!Float.isFinite(origLenSq) || origLenSq < NORMAL_EPS_SQ) {
                    IntList adj = byPos.get(posKeys[vi]);
                    double sx = 0.0, sy = 0.0, sz = 0.0;
                    if (valid && adj != null) {
                        for (int j = 0; j < adj.size; j++) {
                            int tj = adj.data[j];
                            int jo = tj * 3;
                            double dot = ux * faceU[jo] + uy * faceU[jo + 1] + uz * faceU[jo + 2];
                            if (dot >= CREASE_COS) {
                                sx += faceW[jo]; sy += faceW[jo + 1]; sz += faceW[jo + 2];
                            }
                        }
                    } else if (adj != null) {
                        for (int j = 0; j < adj.size; j++) {
                            int jo = adj.data[j] * 3;
                            sx += faceW[jo]; sy += faceW[jo + 1]; sz += faceW[jo + 2];
                        }
                    }
                    double len = Math.sqrt(sx * sx + sy * sy + sz * sz);
                    if (len > 1.0e-12 && Double.isFinite(len)) {
                        nx = (float) (sx / len); ny = (float) (sy / len); nz = (float) (sz / len);
                    } else if (valid) {
                        nx = (float) ux; ny = (float) uy; nz = (float) uz;
                    } else {
                        nx = 0.0F; ny = 1.0F; nz = 0.0F;
                    }
                    if (nx == 0.0F) nx = 0.0F;
                    if (ny == 0.0F) ny = 0.0F;
                    if (nz == 0.0F) nz = 0.0F;
                }
                Key key = Key.ofWithNormal(vertices, bones, weights, used[vi], vi, nx, ny, nz);
                Integer existing = seen.get(key);
                if (existing != null) {
                    outIndices[corner] = existing;
                    continue;
                }
                if (unique == capacity) {
                    capacity = Math.max(capacity + 16, capacity + (capacity >>> 1));
                    outVerts = Arrays.copyOf(outVerts, capacity * 8);
                    outBones = Arrays.copyOf(outBones, capacity * 4);
                    outWeights = Arrays.copyOf(outWeights, capacity * 4);
                    outUsed = Arrays.copyOf(outUsed, capacity);
                }
                int dstV = unique * 8;
                outVerts[dstV] = vertices[vo];
                outVerts[dstV + 1] = vertices[vo + 1];
                outVerts[dstV + 2] = vertices[vo + 2];
                outVerts[dstV + 3] = nx;
                outVerts[dstV + 4] = ny;
                outVerts[dstV + 5] = nz;
                outVerts[dstV + 6] = vertices[vo + 6];
                outVerts[dstV + 7] = vertices[vo + 7];
                System.arraycopy(bones, vi * 4, outBones, unique * 4, 4);
                System.arraycopy(weights, vi * 4, outWeights, unique * 4, 4);
                outUsed[unique] = used[vi];
                seen.put(key, unique);
                outIndices[corner] = unique;
                unique++;
            }
        }
        if (unique < capacity) {
            outVerts = Arrays.copyOf(outVerts, unique * 8);
            outBones = Arrays.copyOf(outBones, unique * 4);
            outWeights = Arrays.copyOf(outWeights, unique * 4);
            outUsed = Arrays.copyOf(outUsed, unique);
        }
        return new Result(outVerts, outBones, outWeights, outIndices, outUsed);
    }

    /**
     * Concatenates two compacted meshes and shifts the right-hand indices.
     * Used so a model with several chunks of the same texture becomes one draw.
     */
    public static Result merge(Result left, Result right) {
        int leftVerts = left.vertices().length / 8;
        int rightVerts = right.vertices().length / 8;
        if (left.used().length != leftVerts || right.used().length != rightVerts) {
            throw new IllegalArgumentException("Used-count disagrees with vertices");
        }
        float[] vertices = new float[(leftVerts + rightVerts) * 8];
        int[] bones = new int[(leftVerts + rightVerts) * 4];
        float[] weights = new float[(leftVerts + rightVerts) * 4];
        byte[] used = new byte[leftVerts + rightVerts];
        System.arraycopy(left.vertices(), 0, vertices, 0, left.vertices().length);
        System.arraycopy(right.vertices(), 0, vertices, left.vertices().length, right.vertices().length);
        System.arraycopy(left.bones(), 0, bones, 0, left.bones().length);
        System.arraycopy(right.bones(), 0, bones, left.bones().length, right.bones().length);
        System.arraycopy(left.weights(), 0, weights, 0, left.weights().length);
        System.arraycopy(right.weights(), 0, weights, left.weights().length, right.weights().length);
        System.arraycopy(left.used(), 0, used, 0, left.used().length);
        System.arraycopy(right.used(), 0, used, left.used().length, right.used().length);
        int[] indices = new int[left.indices().length + right.indices().length];
        System.arraycopy(left.indices(), 0, indices, 0, left.indices().length);
        for (int i = 0; i < right.indices().length; i++) {
            int index = right.indices()[i];
            if (index < 0 || index >= rightVerts) throw new IllegalArgumentException("Index out of range");
            indices[left.indices().length + i] = index + leftVerts;
        }
        return new Result(vertices, bones, weights, indices, used);
    }

    public static float loopedFrame(float seconds, float rate, int frames, boolean loop) {
        if (frames <= 1 || !(rate > 0) || !Float.isFinite(seconds) || !Float.isFinite(rate)) return 0;
        float frame = seconds / rate;
        if (!loop) {
            if (frame <= 0) return 0;
            float last = frames - 1;
            return frame >= last ? last : frame;
        }
        float wrapped = frame % frames;
        if (wrapped < 0) wrapped += frames;
        if (wrapped >= frames) wrapped = 0;
        return wrapped;
    }

    private static byte packInfluences(int[] bones, float[] weights, int vertex) {
        int offset = vertex * 4;
        int count = 0;
        for (int j = 0; j < 4; j++) {
            float weight = weights[offset + j];
            if (weight == 0) continue;
            if (count != j) {
                bones[offset + count] = bones[offset + j];
                weights[offset + count] = weight;
                bones[offset + j] = 0;
                weights[offset + j] = 0;
            }
            count++;
        }
        if (count == 0) {
            weights[offset] = 1;
            count = 1;
        }
        return (byte) count;
    }

    private static final class Key {
        private final int[] bits;
        private final int hash;

        private Key(int[] bits) {
            this.bits = bits;
            this.hash = Arrays.hashCode(bits);
        }

        static Key of(float[] vertices, int[] bones, float[] weights, byte used, int vertex) {
            int v = vertex * 8, b = vertex * 4;
            int[] bits = new int[8 + used * 2];
            for (int i = 0; i < 8; i++) bits[i] = Float.floatToIntBits(vertices[v + i]);
            for (int i = 0; i < used; i++) {
                bits[8 + i * 2] = bones[b + i];
                bits[9 + i * 2] = Float.floatToIntBits(weights[b + i]);
            }
            return new Key(bits);
        }

        static Key ofWithNormal(float[] vertices, int[] bones, float[] weights, byte used,
                                int vertex, float nx, float ny, float nz) {
            int v = vertex * 8, b = vertex * 4;
            int[] bits = new int[8 + used * 2];
            bits[0] = Float.floatToIntBits(vertices[v]);
            bits[1] = Float.floatToIntBits(vertices[v + 1]);
            bits[2] = Float.floatToIntBits(vertices[v + 2]);
            bits[3] = Float.floatToIntBits(nx);
            bits[4] = Float.floatToIntBits(ny);
            bits[5] = Float.floatToIntBits(nz);
            bits[6] = Float.floatToIntBits(vertices[v + 6]);
            bits[7] = Float.floatToIntBits(vertices[v + 7]);
            for (int i = 0; i < used; i++) {
                bits[8 + i * 2] = bones[b + i];
                bits[9 + i * 2] = Float.floatToIntBits(weights[b + i]);
            }
            return new Key(bits);
        }

        @Override public int hashCode() { return hash; }

        @Override public boolean equals(Object other) {
            return other instanceof Key key && hash == key.hash && Arrays.equals(bits, key.bits);
        }
    }

    private record PosKey(int x, int y, int z) {}

    private static final class IntList {
        int[] data = new int[8];
        int size;

        void add(int value) {
            if (size == data.length) data = Arrays.copyOf(data, data.length << 1);
            data[size++] = value;
        }
    }
}
