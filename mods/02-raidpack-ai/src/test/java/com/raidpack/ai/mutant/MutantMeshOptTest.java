package com.raidpack.ai.mutant;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;

/** Offline weld/influence checks. No Minecraft bootstrap. */
public final class MutantMeshOptTest {
    public static void main(String[] args) throws Exception {
        compactInfluences();
        weldDuplicates();
        emptyWeightsBecomeOne();
        alreadyUniqueStays();
        reconstructMissingNormals();
        reconstructPackagedMutantNormals();
        mergeMeshes();
        loopedFrames();
        cachedPoses();
        MutantVertexBatchTest.check();
        System.out.println("Mutant mesh checks passed: influences, weld, normal reconstruction, merge, loop wrap, bounded pose cache and smooth interpolation.");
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

    private static void reconstructMissingNormals() {
        // 1. Two smooth-angled unwelded triangles sharing an edge should average their normals and weld shared corners.
        float[] smoothVerts = concat(
                vertex(0, 0, 0, 0, 0, 0, 0, 0),
                vertex(1, 0, 0, 0, 0, 0, 1, 0),
                vertex(0, 0, -1, 0, 0, 0, 0, 1),
                vertex(0, 0, 0, 0, 0, 0, 0, 0),
                vertex(0, 0, -1, 0, 0, 0, 0, 1),
                vertex(-1, -0.5F, 0, 0, 0, 0, 1, 1));
        int[] smoothBones = new int[6 * 4];
        float[] smoothWeights = new float[6 * 4];
        for (int i = 0; i < 6; i++) smoothWeights[i * 4] = 1.0F;
        MutantMeshWeld.Result smooth = MutantMeshWeld.compact(smoothVerts, smoothBones, smoothWeights,
                new int[] {0, 1, 2, 3, 4, 5});
        require(smooth.vertices().length == 4 * 8, "smooth edge corners weld after normal reconstruction: " + smooth.vertices().length / 8);
        int sharedA = smooth.indices()[0];
        require(sharedA == smooth.indices()[3], "shared vertex welded across unwelded triangles");
        require(smooth.vertices()[sharedA * 8 + 4] > 0.85F && smooth.vertices()[sharedA * 8 + 3] < -0.15F,
                "shared smooth normal blends both adjacent faces");

        // 2. Double-sided shared-vertex fur card (0,1,2) + (0,2,1) must split instead of cancelling to zero.
        float[] cardVerts = concat(
                vertex(0, 0, 0, 0, 0, 0, 0, 0),
                vertex(1, 0, 0, 0, 0, 0, 1, 0),
                vertex(0, 1, 0, 0, 0, 0, 0, 1));
        int[] cardBones = new int[3 * 4];
        float[] cardWeights = new float[3 * 4];
        for (int i = 0; i < 3; i++) cardWeights[i * 4] = 1.0F;
        MutantMeshWeld.Result card = MutantMeshWeld.compact(cardVerts, cardBones, cardWeights,
                new int[] {0, 1, 2, 0, 2, 1});
        require(card.vertices().length == 6 * 8, "double-sided card splits into front and back vertices");
        float frontNz = card.vertices()[card.indices()[0] * 8 + 5];
        float backNz = card.vertices()[card.indices()[3] * 8 + 5];
        require(Math.abs(frontNz - 1.0F) < 1e-4F && Math.abs(backNz + 1.0F) < 1e-4F,
                "double-sided card gets opposite outward unit normals");

        // 3. Isolated degenerate triangle gets a safe finite unit fallback normal.
        float[] degenVerts = concat(
                vertex(0, 0, 0, 0, 0, 0, 0, 0),
                vertex(0, 0, 0, 0, 0, 0, 1, 0),
                vertex(0, 0, 0, 0, 0, 0, 0, 1));
        MutantMeshWeld.Result degen = MutantMeshWeld.compact(degenVerts, cardBones, cardWeights,
                new int[] {0, 1, 2});
        int dv = degen.indices()[0] * 8;
        float dLen = (float) Math.sqrt(degen.vertices()[dv + 3] * degen.vertices()[dv + 3]
                + degen.vertices()[dv + 4] * degen.vertices()[dv + 4]
                + degen.vertices()[dv + 5] * degen.vertices()[dv + 5]);
        require(Math.abs(dLen - 1.0F) < 1e-4F, "degenerate triangle gets unit fallback normal");
    }

    private static void reconstructPackagedMutantNormals() throws IOException {
        String[] kinds = {"boar", "cat", "chimera", "dog", "flesh",
                "krovosos", "pseudodog", "pseudogigant", "snork", "tushkan"};
        for (String kind : kinds) {
            try (InputStream raw = openMutantModel(kind);
                 DataInputStream in = new DataInputStream(new GZIPInputStream(raw))) {
                require(in.readInt() == 0x50594D54 && in.readInt() == 1, "valid PYMT header: " + kind);
                int boneCount = in.readInt();
                for (int b = 0; b < boneCount; b++) {
                    in.readInt();
                    for (int f = 0; f < 16; f++) in.readFloat();
                }
                int meshCount = in.readInt();
                for (int m = 0; m < meshCount; m++) {
                    in.readUTF();
                    int verts = in.readInt();
                    float[] data = new float[verts * 8];
                    float[] weights = new float[verts * 4];
                    int[] bones = new int[verts * 4];
                    for (int i = 0; i < verts; i++) {
                        for (int j = 0; j < 8; j++) data[i * 8 + j] = in.readFloat();
                        for (int j = 0; j < 4; j++) {
                            bones[i * 4 + j] = in.readInt();
                            weights[i * 4 + j] = in.readFloat();
                        }
                    }
                    int idxCount = in.readInt();
                    int[] indices = new int[idxCount];
                    for (int i = 0; i < idxCount; i++) indices[i] = in.readInt();

                    MutantMeshWeld.Result packed = MutantMeshWeld.compact(data, bones, weights, indices);
                    float[] pv = packed.vertices();
                    int[] pi = packed.indices();
                    int pVerts = pv.length / 8;
                    for (int i = 0; i < pVerts; i++) {
                        float nx = pv[i * 8 + 3], ny = pv[i * 8 + 4], nz = pv[i * 8 + 5];
                        double len = Math.sqrt((double) nx * nx + (double) ny * ny + (double) nz * nz);
                        require(Double.isFinite(len) && Math.abs(len - 1.0) < 0.01,
                                kind + " mesh " + m + " non-unit normal at " + i + ": " + len);
                    }
                    // Every generated-normal triangle must face outward with its geometric winding.
                    boolean authored = "dog".equals(kind) || "krovosos".equals(kind) || "pseudogigant".equals(kind);
                    if (!authored) {
                        for (int t = 0; t < pi.length; t += 3) {
                            int a = pi[t] * 8, b = pi[t + 1] * 8, c = pi[t + 2] * 8;
                            double e1x = (double) pv[b] - pv[a], e1y = (double) pv[b + 1] - pv[a + 1], e1z = (double) pv[b + 2] - pv[a + 2];
                            double e2x = (double) pv[c] - pv[a], e2y = (double) pv[c + 1] - pv[a + 1], e2z = (double) pv[c + 2] - pv[a + 2];
                            double fx = e1y * e2z - e1z * e2y, fy = e1z * e2x - e1x * e2z, fz = e1x * e2y - e1y * e2x;
                            double fLen = Math.sqrt(fx * fx + fy * fy + fz * fz);
                            if (fLen <= 1.0e-10) continue;
                            for (int k = 0; k < 3; k++) {
                                int vo = pi[t + k] * 8;
                                double dot = (pv[vo + 3] * fx + pv[vo + 4] * fy + pv[vo + 5] * fz) / fLen;
                                require(dot > 0.05, kind + " mesh " + m + " inverted/grazing normal dot=" + dot);
                            }
                        }
                    }
                }
            }
        }
    }

    private static InputStream openMutantModel(String kind) throws IOException {
        String resource = "/assets/projecty_mutants/models/" + kind + ".pymt";
        InputStream stream = MutantMeshOptTest.class.getResourceAsStream(resource);
        if (stream != null) return stream;
        for (Path base : new Path[] {
                Path.of("mods/05-raidpack-content/src/main/resources/assets/projecty_mutants/models"),
                Path.of("../mods/05-raidpack-content/src/main/resources/assets/projecty_mutants/models")}) {
            Path candidate = base.resolve(kind + ".pymt");
            if (Files.isRegularFile(candidate)) return Files.newInputStream(candidate);
        }
        throw new IOException("Packaged mutant model not found: " + kind);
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

    private static void cachedPoses() {
        MutantPoseCache cache = new MutantPoseCache(8);
        int[] baked = {0};
        java.util.function.IntFunction<float[][]> baker = frame -> {
            baked[0]++;
            return new float[][] {{frame * 2F, 0, 0, frame == 0 ? 1 : 0, frame == 0 ? 0 : 1, 0}};
        };
        float[][] output = {new float[6]};
        // Two hundred renders/passes and a hundred full loops must reuse the same two native frames.
        for (int i = 0; i < 200; i++) {
            cache.sample("walk", .25F + (i / 2) * 2F, .5F, 4, true, baker, output);
            require(Math.abs(output[0][0] - 1) < .0001F, "fractional position is smooth");
            require(Math.abs(output[0][3] - .70710677F) < .0001F, "interpolated normal normalized");
        }
        require(baked[0] == 2, "repeat renders and loop cycles do not reskin: " + baked[0]);
        output[0][0] = -99;
        cache.sample("walk", 0, .5F, 4, true, baker, output);
        require(output[0][0] == 0, "mutable working output cannot corrupt cached frames");
        cache.sample("walk", 1.75F, .5F, 4, true, baker, output);
        require(output[0][0] == 3, "loop seam interpolates the last frame toward frame zero");
        cache.sample("walk", -.25F, .5F, 4, true, baker, output);
        require(output[0][0] == 3, "negative time uses the same loop seam");
        cache.sample("attack", 100, .5F, 4, false, baker, output);
        require(output[0][0] == 6, "one-shot holds the last frame");
        require(baked[0] == 4, "clip names separate otherwise identical frame indices");

        MutantPoseCache small = new MutantPoseCache(2);
        baked[0] = 0;
        for (int frame : new int[] {0, 1, 0, 2, 0, 1})
            small.sample("idle", frame * .5F, .5F, 4, false, baker, output);
        require(baked[0] == 4, "LRU evicts old frames and retains recently used frames");
        small.sample("single", 10, .5F, 1, true, baker, output);
        require(output[0][0] == 0, "single-frame clip is stable");

        var near = MutantPoseCache.loopSample(.5F, .5F, 4, 15);
        var repeated = MutantPoseCache.loopSample(100.5F, .5F, 4, 15);
        require(near.equals(repeated), "GPU sample keys repeat with clip phase");
        var far = MutantPoseCache.loopSample(.5F, .5F, 4, 10);
        require(near.steps() != far.steps(), "different LOD rates cannot alias GPU sample keys");
        var seam = MutantPoseCache.loopSample(1.999F, .5F, 4, 15);
        require(seam.step() == 0 && seam.seconds() == 0, "rounded GPU loop seam wraps to zero");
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
