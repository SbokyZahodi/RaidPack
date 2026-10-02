package com.example.examplemod.ai.mutant;

/** Offline weld/influence checks. No Minecraft bootstrap. */
public final class MutantMeshOptTest {
    public static void main(String[] args) {
        compactInfluences();
        weldDuplicates();
        emptyWeightsBecomeOne();
        alreadyUniqueStays();
        mergeMeshes();
        loopedFrames();
        System.out.println("Mutant mesh compact checks passed: influences, weld, empty weights, unique identity, merge, loop wrap.");
    }

    private static void compactInfluences() {
        float[] vertices = vertex(0, 1, 0, 0, 1, 0, 0.2F, 0.3F);
        int[] bones = {3, 1, 7, 2};
        float[] weights = {0, 0.25F, 0, 0.75F};
        MutantMeshWeld.Result result = MutantMeshWeld.compact(vertices, bones, weights, new int[] {0, 0, 0});
        require(result.used()[0] == 2, "two non-zero influences");
        require(result.bones()[0] == 1 && result.bones()[1] == 2, "influences packed to the front");
        require(result.weights()[0] == 0.25F && result.weights()[1] == 0.75F, "weights follow packed bones");
        require(result.weights()[2] == 0 && result.weights()[3] == 0, "unused slots cleared");
    }

    private static void weldDuplicates() {
        float[] vertices = concat(
                vertex(0, 0, 0, 0, 1, 0, 0, 0),
                vertex(1, 0, 0, 0, 1, 0, 1, 0),
                vertex(0, 1, 0, 0, 1, 0, 0, 1),
                vertex(0, 0, 0, 0, 1, 0, 0, 0),
                vertex(1, 0, 0, 0, 1, 0, 1, 0),
                vertex(0, 1, 0, 0, 1, 0, 0, 1));
        int[] bones = {0, 0, 0, 0, 1, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 2, 0, 0, 0};
        float[] weights = {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0};
        int[] indices = {0, 1, 2, 3, 4, 5};
        MutantMeshWeld.Result result = MutantMeshWeld.compact(vertices, bones, weights, indices);
        require(result.vertices().length == 3 * 8, "duplicate corners welded: " + result.vertices().length);
        require(result.indices().length == 6, "triangle count kept");
        require(result.indices()[0] == 0 && result.indices()[1] == 1 && result.indices()[2] == 2, "first triangle");
        require(result.indices()[3] == 0 && result.indices()[4] == 1 && result.indices()[5] == 2, "second triangle remapped");
        require(result.used().length == 3 && result.used()[0] == 1, "used length follows unique verts");
    }

    private static void emptyWeightsBecomeOne() {
        float[] vertices = vertex(0, 0, 0, 0, 1, 0, 0, 0);
        int[] bones = {4, 0, 0, 0};
        float[] weights = {0, 0, 0, 0};
        MutantMeshWeld.Result result = MutantMeshWeld.compact(vertices, bones, weights, new int[] {0, 0, 0});
        require(result.used()[0] == 1, "empty weights still skin");
        require(result.weights()[0] == 1, "fallback weight is 1");
    }

    private static void alreadyUniqueStays() {
        float[] vertices = concat(vertex(0, 0, 0, 0, 1, 0, 0, 0), vertex(1, 0, 0, 0, 1, 0, 1, 0),
                vertex(0, 1, 0, 0, 1, 0, 0, 1));
        int[] bones = {0, 0, 0, 0, 1, 0, 0, 0, 2, 0, 0, 0};
        float[] weights = {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0};
        int[] indices = {0, 1, 2};
        MutantMeshWeld.Result result = MutantMeshWeld.compact(vertices, bones, weights, indices);
        require(result.vertices() == vertices, "unique mesh keeps the original buffers");
        require(result.indices() == indices, "unique mesh keeps the original indices");
    }

    private static void mergeMeshes() {
        MutantMeshWeld.Result left = MutantMeshWeld.compact(
                concat(vertex(0, 0, 0, 0, 1, 0, 0, 0), vertex(1, 0, 0, 0, 1, 0, 1, 0),
                        vertex(0, 1, 0, 0, 1, 0, 0, 1)),
                new int[] {0, 0, 0, 0, 1, 0, 0, 0, 2, 0, 0, 0},
                new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0},
                new int[] {0, 1, 2});
        MutantMeshWeld.Result right = MutantMeshWeld.compact(
                concat(vertex(2, 0, 0, 0, 1, 0, 1, 1), vertex(3, 0, 0, 0, 1, 0, 0, 1),
                        vertex(2, 1, 0, 0, 1, 0, 1, 0)),
                new int[] {3, 0, 0, 0, 4, 0, 0, 0, 5, 0, 0, 0},
                new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0},
                new int[] {0, 1, 2});
        MutantMeshWeld.Result merged = MutantMeshWeld.merge(left, right);
        require(merged.vertices().length == 6 * 8, "merged vertex count");
        require(merged.indices().length == 6, "merged triangle count");
        require(merged.indices()[3] == 3 && merged.indices()[4] == 4 && merged.indices()[5] == 5,
                "right-hand indices shifted");
        require(merged.used().length == 6 && merged.bones()[12] == 3, "right-hand bones kept");
    }

    private static void loopedFrames() {
        float rate = 1.0F / 24.0F;
        require(MutantMeshWeld.loopedFrame(-0.33F, rate, 51, true) >= 0, "negative walk time stays in range");
        require(MutantMeshWeld.loopedFrame(-0.33F, rate, 51, true) < 51, "negative walk time wraps below period");
        float wrapped = MutantMeshWeld.loopedFrame(-8.0F * rate, rate, 51, true);
        require(wrapped >= 0 && wrapped < 51, "large negative frame wraps: " + wrapped);
        require(Math.abs(wrapped - 43.0F) < 0.001F, "−8 frames of 51 lands on 43");
        require(MutantMeshWeld.loopedFrame(-1.0F, rate, 40, false) == 0, "one-shot clamps below zero");
        require(MutantMeshWeld.loopedFrame(100.0F, rate, 40, false) == 39, "one-shot clamps past the last frame");
        require(MutantMeshWeld.loopedFrame(Float.NaN, rate, 40, true) == 0, "non-finite time is frame 0");
    }

    private static float[] vertex(float x, float y, float z, float nx, float ny, float nz, float u, float v) {
        return new float[] {x, y, z, nx, ny, nz, u, v};
    }

    private static float[] concat(float[]... parts) {
        int length = 0;
        for (float[] part : parts) length += part.length;
        float[] out = new float[length];
        int offset = 0;
        for (float[] part : parts) {
            System.arraycopy(part, 0, out, offset, part.length);
            offset += part.length;
        }
        return out;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
