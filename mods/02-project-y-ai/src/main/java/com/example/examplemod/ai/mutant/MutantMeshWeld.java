package com.example.examplemod.ai.mutant;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Load-time mesh compaction: drop unused bone weights and weld identical vertices. */
public final class MutantMeshWeld {
    public record Result(float[] vertices, int[] bones, float[] weights, int[] indices, byte[] used) {}

    private MutantMeshWeld() {}

    /**
     * Packs non-zero influences to the front of each vertex, then remaps
     * identical vertices onto a compact buffer. Triangle indices follow.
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

        @Override public int hashCode() { return hash; }

        @Override public boolean equals(Object other) {
            return other instanceof Key key && hash == key.hash && Arrays.equals(bits, key.bits);
        }
    }
}
