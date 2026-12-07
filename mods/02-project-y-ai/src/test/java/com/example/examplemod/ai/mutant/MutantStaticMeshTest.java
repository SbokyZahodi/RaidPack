package com.example.examplemod.ai.mutant;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Random;

/** Offline comparisons of complete corpse packets, without Minecraft or a GL context. */
public final class MutantStaticMeshTest {
    private static volatile long checksum;

    public static void main(String[] args) {
        check();
        if (args.length == 1 && "--benchmark".equals(args[0])) benchmark();
    }

    static void check() {
        Random random = new Random(19854);
        float[] bind = new float[6 * 8], posed = new float[6 * 6];
        for (int i = 0; i < 6; i++) {
            vector(posed, i * 6, new Vector3f(random.nextFloat(), random.nextFloat(), random.nextFloat()));
            vector(posed, i * 6 + 3, new Vector3f(random.nextFloat() - .5F, random.nextFloat() - .5F, random.nextFloat() - .5F).normalize());
            bind[i * 8 + 6] = random.nextFloat() * 2 - 1;
            bind[i * 8 + 7] = random.nextFloat() * 2 - 1;
        }
        int[] indices = {2, 0, 1, 5, 3, 4, 0, 1, 2};
        MutantVertexBatch batch = new MutantVertexBatch(bind, indices);
        MutantStaticMesh mesh = batch.staticMesh(posed);
        ByteBuffer actual = bytes(indices.length * 56), expected = bytes(indices.length * 56);
        float[] transformed = new float[posed.length];
        for (int sample = 0; sample < 1000; sample++) {
            float scale = .2F + random.nextFloat() * 4;
            Matrix4f matrix = new Matrix4f().translation(random.nextFloat() * 40, -3, random.nextFloat() * 40)
                    .rotateXYZ(random.nextFloat() * 6, random.nextFloat() * 6, random.nextFloat() * 6).scale(scale);
            Matrix3f normal = new Matrix3f(matrix).scale(1 / (scale * scale));
            int overlay = random.nextInt(), light = random.nextInt();
            long ids = random.nextLong();
            for (boolean extended : new boolean[] {true, false}) {
                reference(batch, posed, transformed, matrix, normal, expected, overlay, light, extended, ids);
                require(mesh.write(actual, matrix, normal, overlay, light, extended, ids), "Supported transform rejected");
                same(actual, expected);
            }
        }
        // Two persistent passes must reuse their complete packets, including when lighting changes.
        mesh.close();
        require(mesh.nativeBytes() == 0, "Replaced snapshot retained native storage");
        mesh = batch.staticMesh(posed);
        Matrix4f camera = new Matrix4f().translation(4, 5, 6).rotateY(.4F);
        Matrix4f shadow = new Matrix4f().translation(-6, 1, 3).rotateX(1.2F);
        Matrix3f cameraNormal = new Matrix3f(camera), shadowNormal = new Matrix3f(shadow);
        for (int sample = 0; sample < 100; sample++) {
            reference(batch, posed, transformed, camera, cameraNormal, expected, sample, sample * 65536, true, sample);
            mesh.write(actual, camera, cameraNormal, sample, sample * 65536, true, sample);
            same(actual, expected);
            reference(batch, posed, transformed, shadow, shadowNormal, expected, 0, 0, true, 7);
            mesh.write(actual, shadow, shadowNormal, 0, 0, true, 7);
            same(actual, expected);
        }
        require(mesh.positionUpdates() == 2 && mesh.normalUpdates() == 2, "Main/shadow views repeatedly rebuilt");
        camera.translate(1, 2, 3);
        mesh.write(actual, camera, cameraNormal, 0, 0, true, 0);
        reference(batch, posed, transformed, camera, cameraNormal, expected, 0, 0, true, 0);
        same(actual, expected);
        require(mesh.positionUpdates() == 3 && mesh.normalUpdates() == 2, "Translation rebuilt normals/tangents");
        for (Matrix3f unsupported : new Matrix3f[] {new Matrix3f().scale(2, 1, 1), new Matrix3f().scale(-1, 1, 1), new Matrix3f().zero()}) {
            byte[] before = new byte[actual.remaining()]; actual.duplicate().get(before);
            require(!mesh.write(actual, camera, unsupported, 0, 0, true, 0), "Unsupported normal transform accepted");
            byte[] after = new byte[actual.remaining()]; actual.duplicate().get(after);
            require(Arrays.equals(before, after), "Rejected packet modified output");
        }
        // A snapshot owns its geometry; changing the caller's array cannot mutate a retained packet.
        float[] saved = posed.clone();
        posed[0] += 10;
        mesh.write(actual, camera, cameraNormal, 0, 0, true, 0);
        reference(batch, saved, transformed, camera, cameraNormal, expected, 0, 0, true, 0);
        same(actual, expected);
        MutantStaticMesh collapsed = batch.staticMesh(new float[posed.length]);
        collapsed.write(actual, new Matrix4f(), new Matrix3f(), 0, 0, true, 0);
        require(actual.getInt(50) == 0x7F000000, "Degenerate cached tangent");
        require(batch.staticMeshBytes() >= indices.length * 56L * 2 + posed.length * 4L, "Packet memory budget excludes views");
        require(mesh.nativeBytes() <= batch.staticMeshBytes(), "Native views exceed the admitted cache budget");
        collapsed.close(); mesh.close(); mesh.close();
        require(mesh.nativeBytes() == 0 && collapsed.nativeBytes() == 0, "Native corpse packets were not freed");
        try {
            mesh.pack(camera, cameraNormal, 0, 0, true, 0);
            throw new AssertionError("Closed packet can be used");
        } catch (IllegalStateException expectedClosed) { }
        System.out.println("Static corpse packets: 1000 transforms, both layouts, exact light/IDs, two passes, translation reuse, owned geometry and fallback passed.");
    }

    private static void reference(MutantVertexBatch batch, float[] posed, float[] transformed,
                                  Matrix4f matrix, Matrix3f normal, ByteBuffer output,
                                  int overlay, int light, boolean extended, long ids) {
        Vector3f scratch = new Vector3f();
        for (int i = 0; i < posed.length; i += 6) {
            matrix.transformPosition(scratch.set(posed[i], posed[i + 1], posed[i + 2]));
            vector(transformed, i, scratch);
            normal.transform(scratch.set(posed[i + 3], posed[i + 4], posed[i + 5]));
            vector(transformed, i + 3, scratch);
        }
        batch.write(output, transformed, overlay, light, extended, ids, posed, normal);
    }

    private static void same(ByteBuffer actual, ByteBuffer expected) {
        require(actual.position() == 0 && actual.remaining() == expected.remaining(), "Packet length/position changed");
        for (int i = 0; i < expected.remaining(); i++)
            require(actual.get(i) == expected.get(i), "Static packet differs at byte " + i);
    }

    private static void vector(float[] output, int offset, Vector3f v) {
        output[offset] = v.x; output[offset + 1] = v.y; output[offset + 2] = v.z;
    }

    private static ByteBuffer bytes(int count) { return ByteBuffer.allocateDirect(count).order(ByteOrder.nativeOrder()); }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }

    /** Timing is informational; no environment-dependent performance threshold is a test assertion. */
    private static void benchmark() {
        int count = 6000;
        float[] bind = new float[count * 8], posed = new float[count * 6], transformed = new float[posed.length];
        int[] indices = new int[count * 6];
        Random random = new Random(7845);
        for (int i = 0; i < count; i++) {
            vector(posed, i * 6, new Vector3f(random.nextFloat(), random.nextFloat(), random.nextFloat()));
            vector(posed, i * 6 + 3, new Vector3f(0, 0, 1));
            bind[i * 8 + 6] = random.nextFloat(); bind[i * 8 + 7] = random.nextFloat();
        }
        for (int i = 0; i < indices.length; i++) indices[i] = i % count;
        MutantVertexBatch batch = new MutantVertexBatch(bind, indices, 8_000_000);
        ByteBuffer output = bytes(indices.length * 56);
        for (int mode = 0; mode < 3; mode++) {
            MutantStaticMesh mesh = batch.staticMesh(posed);
            long[] oldTimes = new long[5], cachedTimes = new long[5];
            for (int round = -2; round < 5; round++) {
                long old = timed(batch, mesh, posed, transformed, output, mode, false);
                long cached = timed(batch, mesh, posed, transformed, output, mode, true);
                if (round >= 0) { oldTimes[round] = old; cachedTimes[round] = cached; }
            }
            Arrays.sort(oldTimes); Arrays.sort(cachedTimes);
            System.out.printf("Offline %s, %,d corners: original %.3f ms/draw, cached %.3f ms/draw (%.2fx).%n",
                    new String[] {"stationary", "camera translation", "camera rotation"}[mode], indices.length,
                    oldTimes[2] / 100_000_000D, cachedTimes[2] / 100_000_000D, (double) oldTimes[2] / cachedTimes[2]);
            mesh.close();
        }
    }

    private static long timed(MutantVertexBatch batch, MutantStaticMesh mesh, float[] posed, float[] transformed,
                              ByteBuffer output, int mode, boolean cached) {
        Matrix4f matrix = new Matrix4f();
        Matrix3f normal = new Matrix3f();
        long start = System.nanoTime();
        for (int i = 0; i < 100; i++) {
            matrix.identity().rotateY(i % 2 == 0 ? .2F : 1.4F);
            if (mode == 2) matrix.rotateX(i * .013F);
            if (mode != 0) matrix.translate(i * .07F, 0, 0);
            normal.set(matrix);
            if (cached) mesh.write(output, matrix, normal, 0, 0xD00070, true, 7);
            else reference(batch, posed, transformed, matrix, normal, output, 0, 0xD00070, true, 7);
            checksum += output.getInt(0);
        }
        return System.nanoTime() - start;
    }
}
