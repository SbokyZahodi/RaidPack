package com.example.examplemod.compat.tacz;

import com.example.examplemod.compat.render.EntityQuadPacketReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** No game or GL: use the installed Oculus normal/tangent code as the oracle. */
public final class TaczVertexPacketTest {
    private static volatile long blackhole;
    private static final class Oracle extends EntityQuadPacketReference {
        Oracle(Path jar) throws Throwable { super(jar); }
    }

    public static void main(String[] args) throws Throwable {
        try (Oracle oracle = new Oracle(Path.of(args[0]))) {
            if (args.length > 1 && args[1].equals("--benchmark")) { benchmark(oracle); return; }
            Random random = new Random(651113);
            float[] bind = geometry(16);
            TaczVertexPacket packet = new TaczVertexPacket(bind);
            ByteBuffer expected = bytes(bind.length / 8 * 56);
            Matrix4f matrix = new Matrix4f();
            Matrix3f normal = new Matrix3f();
            for (int pose = 0; pose < 1200; pose++) {
                matrix.identity().translate(random.nextFloat() * 20000 - 10000, random.nextFloat() * 80, random.nextFloat() * 20)
                        .rotateXYZ(random.nextFloat() * 6, random.nextFloat() * 6, random.nextFloat() * 6)
                        .scale(pose % 2 == 0 ? -1.2f : .5f, 1.7f, 2.3f);
                if (pose % 5 == 0) matrix.m10(matrix.m10() + .3f); // shear
                if (pose % 7 == 0) matrix.m03(.01f); // TaCZ uses Vector4f, including perspective
                matrix.normal(normal);
                int light = pose * 1337, overlay = pose * 91;
                long ids = 0xFFFFFFFF0000L ^ pose * 1337L;
                for (boolean extended : new boolean[] {true, false, true}) {
                    ByteBuffer actual = packet.pack(matrix, normal, light, overlay, extended, ids);
                    reference(bind, matrix, normal, light, overlay, extended, ids, expected, oracle);
                    equal(expected, actual, "installed Oculus/vanilla byte equivalence, pose " + pose + " extended=" + extended);
                    int updates = packet.positionUpdates();
                    byte[] previous = actual.array().clone();
                    require(packet.pack(new Matrix4f(matrix), new Matrix3f(normal), light, overlay, extended, ids) == actual, "owned packet reused");
                    require(updates == packet.positionUpdates() && Arrays.equals(previous, actual.array()), "exact matrix cache hit, no stale/rebuilt geometry");
                    int newLight = light + 1, newOverlay = overlay - 1;
                    ByteBuffer changed = packet.pack(matrix, normal, newLight, newOverlay, extended, ids ^ 0x12345678L);
                    reference(bind, matrix, normal, newLight, newOverlay, extended, ids ^ 0x12345678L, expected, oracle);
                    equal(expected, changed, "light/overlay/entity IDs refresh without geometry rebuild");
                    require(updates == packet.positionUpdates(), "attribute changes reuse geometry");
                }
            }
            // Caller-owned geometry cannot mutate the retained immutable mesh.
            ByteBuffer before = packet.pack(new Matrix4f(), new Matrix3f(), 0, 0, true, 0);
            byte[] original = before.array().clone();
            bind[0] += 200;
            require(Arrays.equals(original, packet.pack(new Matrix4f(), new Matrix3f(), 0, 0, true, 0).array()), "bind snapshot is owned");
            bufferBuilder();
            budget();
            System.out.println("TaCZ packets: 1200 reflected/nonuniform/sheared/perspective poses, both layouts, installed Oculus normals/tangents, UVs, IDs, lights, exact cache invalidation and bounded admission passed; no game/GL.");
        }
    }

    private static void bufferBuilder() {
        float[] bind = geometry(5);
        TaczVertexPacket mesh = new TaczVertexPacket(bind);
        var scalar = new com.mojang.blaze3d.vertex.BufferBuilder(4096);
        var bulk = new com.mojang.blaze3d.vertex.BufferBuilder(4096);
        scalar.begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.NEW_ENTITY);
        bulk.begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.NEW_ENTITY);
        for (int i = 0; i < 3; i++) {
            Matrix4f matrix = new Matrix4f().translate(i, 2, -3).rotateXYZ(.1f, .2f, .3f);
            Matrix3f normal = matrix.normal(new Matrix3f());
            Vector4f p = new Vector4f(); Vector3f n = new Vector3f();
            for (int v = 0; v < bind.length / 8; v++) {
                int b = v * 8;
                p.set(bind[b], bind[b + 1], bind[b + 2], 1).mul(matrix);
                n.set(bind[b + 3], bind[b + 4], bind[b + 5]).mul(normal);
                scalar.vertex(p.x, p.y, p.z, 1, 1, 1, 1, bind[b + 6], bind[b + 7], 29, 47, n.x, n.y, n.z);
            }
            ByteBuffer packet = mesh.pack(matrix, normal, 47, 29, false, 0);
            bulk.putBulkData(packet); packet.rewind();
        }
        var original = scalar.end(); var patched = bulk.end();
        ByteBuffer expected = original.vertexBuffer(), actual = patched.vertexBuffer();
        require(expected.remaining() == actual.remaining() && actual.remaining() == 3 * 20 * 36, "real BufferBuilder append counts/positions");
        for (int b = 0; b < actual.remaining(); b++) if (b % 36 != 35)
            require(expected.get(b) == actual.get(b), "real BufferBuilder consumer/bulk byte equivalence at " + b);
        original.release(); patched.release();
    }

    private static void budget() {
        TaczMeshCache<Integer, String> cache = new TaczMeshCache<>(100, 2);
        int[] allocations = {0};
        require(cache.admit(1, 60, 0, () -> { allocations[0]++; return "one"; }).equals("one"), "admission");
        require(cache.admit(2, 60, 1, () -> { allocations[0]++; return "two"; }) == null, "active scene cannot churn");
        require(allocations[0] == 1 && cache.bytes() == 60, "no allocation on declined admission");
        require(cache.get(1, 900_000_000L).equals("one"), "touch");
        require(cache.admit(2, 60, 1_100_000_000L, () -> "two") == null, "recently touched mesh pinned");
        require(cache.admit(2, 60, 2_000_000_000L, () -> "two").equals("two"), "old mesh evicted");
        require(cache.get(1, 2_000_000_001L) == null && cache.bytes() == 60, "accounting after eviction");
        require(cache.admit(3, 101, 3_000_000_000L, () -> { throw new AssertionError(); }) == null, "oversized mesh rejected before allocation");
        cache.remove(2); require(cache.bytes() == 0, "removal accounting");
        TaczMeshCache<Integer, String> capped = new TaczMeshCache<>(100, 2);
        capped.admit(1, 10, 0, () -> "a");
        require(capped.canAdmit(1), "free entry slot allows admission check");
        capped.admit(2, 10, 1, () -> "b");
        require(!capped.canAdmit(2), "full entry cap blocks new admissions within pin window");
        require(capped.canAdmit(1_000_000_000L), "expired pin allows admission");
        require(capped.admit(3, 10, 1_000_000_000L, () -> "c").equals("c"), "eviction on full entry cap");
        TaczMeshCache<Integer, Integer> large = new TaczMeshCache<>(48L << 20, 4096);
        for (int i = 0; i < 2048; i++) {
            int key = i;
            require(large.admit(key, 4096, i, () -> key) != null, "multi-attachment mesh budget holds >512 parts");
        }
        require(large.bytes() == 2048L * 4096, "large mesh byte accounting");
    }

    private static float[] geometry(int quads) {
        float[] bind = new float[quads * 32];
        Random random = new Random(47814);
        for (int q = 0; q < quads; q++) {
            Vector3f n = new Vector3f(random.nextFloat(), random.nextFloat(), random.nextFloat()).normalize();
            float x = random.nextFloat() * 2, y = random.nextFloat() * 2, z = random.nextFloat();
            for (int c = 0; c < 4; c++) {
                int b = q * 32 + c * 8;
                bind[b] = q % 7 == 0 ? x : x + (c == 1 || c == 2 ? .25f : 0);
                bind[b + 1] = q % 7 == 0 ? y : y + (c >= 2 ? .5f : 0);
                bind[b + 2] = z;
                bind[b + 3] = n.x; bind[b + 4] = n.y; bind[b + 5] = n.z;
                bind[b + 6] = q % 5 == 0 ? 0 : random.nextFloat();
                bind[b + 7] = q % 5 == 0 ? 0 : random.nextFloat();
            }
        }
        return bind;
    }
    private static ByteBuffer bytes(int count) { return ByteBuffer.allocate(count).order(ByteOrder.nativeOrder()); }
    private static int component(float v) { return (int) (Math.max(-1, Math.min(1, v)) * 127) & 255; }
    private static void reference(float[] bind, Matrix4f matrix, Matrix3f normal, int light, int overlay,
                                  boolean extended, long ids, ByteBuffer out, Oracle oracle) throws Throwable {
        int stride = extended ? 56 : 36;
        out.clear().limit(bind.length / 8 * stride);
        Vector4f p = new Vector4f(); Vector3f n = new Vector3f();
        for (int v = 0; v < bind.length / 8; v++) {
            int b = v * 8, o = v * stride;
            if (v % 4 == 0) n.set(bind[b + 3], bind[b + 4], bind[b + 5]).mul(normal);
            p.set(bind[b], bind[b + 1], bind[b + 2], 1).mul(matrix);
            out.putFloat(o, p.x).putFloat(o + 4, p.y).putFloat(o + 8, p.z).putInt(o + 12, -1)
                    .putFloat(o + 16, bind[b + 6]).putFloat(o + 20, bind[b + 7]).putInt(o + 24, overlay).putInt(o + 28, light)
                    .putInt(o + 32, component(n.x) | component(n.y) << 8 | component(n.z) << 16);
            if (extended) {
                out.putShort(o + 36, (short) ids).putShort(o + 38, (short) (ids >>> 16)).putShort(o + 40, (short) (ids >>> 32));
                out.putShort(o + 54, (short) 0);
                if (v % 4 == 3) oracle.finish(out, v - 3);
            }
        }
    }
    private static void equal(ByteBuffer expected, ByteBuffer actual, String message) {
        require(expected.limit() == actual.limit(), "packet size");
        for (int i = 0; i < actual.limit(); i++) if (expected.get(i) != actual.get(i))
            throw new AssertionError(message + " offset=" + i + " expected=" + expected.get(i) + " actual=" + actual.get(i));
    }

    private static void benchmark(Oracle oracle) throws Throwable {
        float[] bind = geometry(512);
        TaczVertexPacket packet = new TaczVertexPacket(bind);
        Matrix4f[] poses = new Matrix4f[32]; Matrix3f[] normals = new Matrix3f[32];
        for (int i = 0; i < poses.length; i++) {
            poses[i] = new Matrix4f().translate(.2f, .3f, .4f).rotateXYZ(i*.03f, i*.02f, .2f);
            normals[i] = poses[i].normal(new Matrix3f());
        }
        ByteBuffer work = bytes(bind.length / 8 * 56), submitted = bytes(work.capacity());
        for (int passes : new int[] {1, 2}) {
        double[][] times = new double[2][9];
        for (int sample = -4; sample < 9; sample++) for (int order = 0; order < 2; order++) {
            boolean optimized = ((sample + order) & 1) == 0;
            long start = System.nanoTime();
            for (int i = 0; i < 96; i++) for (int pass = 0; pass < passes; pass++) {
                int p = i % poses.length;
                ByteBuffer source;
                if (optimized) source = packet.pack(poses[p], normals[p], 0xF000F0, 0, true, 7);
                else { reference(bind, poses[p], normals[p], 0xF000F0, 0, true, 7, work, oracle); source = work; }
                submitted.clear().put(source); source.rewind();
                blackhole += submitted.getInt(0);
            }
            if (sample >= 0) times[optimized ? 1 : 0][sample] = (System.nanoTime() - start) / 1_000_000.0;
        }
        Arrays.sort(times[0]); Arrays.sort(times[1]);
        System.out.printf(java.util.Locale.ROOT, "TACZ_PACKET_BENCHMARK passes=%d reference_ms=%.3f packets_ms=%.3f ratio=%.3f quads_per_sample=%d samples=9%n",
                passes, times[0][4], times[1][4], times[0][4] / times[1][4], 512 * 96 * passes);
        }
        System.out.println("CPU preparation and packet copy only; installed Oculus oracle, 32 changing poses, one/two stencil passes per pose; not FPS or GPU timing.");
    }
    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
