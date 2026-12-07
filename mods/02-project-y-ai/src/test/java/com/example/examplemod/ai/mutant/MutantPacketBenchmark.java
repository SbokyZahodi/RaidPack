package com.example.examplemod.ai.mutant;

import java.lang.invoke.*;
import java.net.URLClassLoader;
import java.nio.*;
import java.nio.file.Path;
import java.util.*;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Compares identical CPU packet work with a saved pre-change binary. No GL or FPS. */
public final class MutantPacketBenchmark {
    private static volatile long blackhole;

    private static final class Baseline extends URLClassLoader {
        Baseline(Path jar) throws Exception { super(new java.net.URL[] {jar.toUri().toURL()}, MutantPacketBenchmark.class.getClassLoader()); }
        @Override protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!(name.startsWith("com.example.examplemod.ai.mutant.MutantVertexBatch")
                    || name.startsWith("com.example.examplemod.ai.mutant.MutantStaticMesh")
                    || name.startsWith("com.example.examplemod.compat.render.EntityQuadPacket"))) return super.loadClass(name, resolve);
            Class<?> type = findLoadedClass(name);
            if (type == null) type = findClass(name);
            if (resolve) resolveClass(type);
            return type;
        }
    }
    private record Streams(MethodHandle write, MethodHandle pack, AutoCloseable owner) implements AutoCloseable {
        @Override public void close() throws Exception { if (owner != null) owner.close(); }
    }

    public static void main(String[] args) throws Throwable {
        int count = 6000;
        float[] bind = new float[count * 8], posed = new float[count * 6], view = new float[posed.length];
        int[] indices = new int[count * 6];
        Random random = new Random(19854);
        for (int i = 0; i < count; i++) {
            for (int a = 0; a < 3; a++) posed[i * 6 + a] = random.nextFloat() * 2 - 1;
            Vector3f n = new Vector3f(random.nextFloat(), random.nextFloat(), random.nextFloat()).normalize();
            posed[i * 6 + 3] = n.x; posed[i * 6 + 4] = n.y; posed[i * 6 + 5] = n.z;
            bind[i * 8 + 6] = random.nextFloat(); bind[i * 8 + 7] = random.nextFloat();
        }
        for (int i = 0; i < indices.length; i++) indices[i] = random.nextInt(count);
        try (Baseline baseline = new Baseline(Path.of(args[0]));
             Streams old = streams(baseline.loadClass(MutantVertexBatch.class.getName()), bind, indices, posed);
             Streams fast = streams(MutantVertexBatch.class, bind, indices, posed)) {
            ByteBuffer a = ByteBuffer.allocateDirect(indices.length * 56).order(ByteOrder.nativeOrder());
            ByteBuffer b = ByteBuffer.allocateDirect(indices.length * 56).order(ByteOrder.nativeOrder());
            Matrix4f matrix = new Matrix4f(); Matrix3f normal = new Matrix3f();
            for (int sample = 0; sample < 64; sample++) {
                matrix.identity().translate(sample * .4f, -3, -42).rotateXYZ(sample * .017f, sample * .09f, .1f);
                normal.set(matrix); transform(posed, view, matrix, normal);
                for (boolean extended : new boolean[] {false, true}) {
                    old.write.invokeExact(a, view, sample, sample * 65536, extended, (long) sample, posed, normal);
                    fast.write.invokeExact(b, view, sample, sample * 65536, extended, (long) sample, posed, normal);
                    equal(a, b);
                    ByteBuffer x = (ByteBuffer) old.pack.invokeExact(matrix, normal, sample, sample * 65536, extended, (long) sample);
                    ByteBuffer y = (ByteBuffer) fast.pack.invokeExact(matrix, normal, sample, sample * 65536, extended, (long) sample);
                    equal(x, y);
                }
            }
            measure("DYNAMIC_MUTANT", old, fast, posed, view, a, matrix, normal, false);
            measure("SETTLED_MUTANT", old, fast, posed, view, a, matrix, normal, true);
        }
        System.out.println("Pre-change binary and current writer byte-identical for 64 camera poses, both layouts, lights and IDs. Timings are CPU packing only; no mixins, driver, GPU or FPS.");
    }

    private static Streams streams(Class<?> type, float[] bind, int[] indices, float[] pose) throws Throwable {
        Object batch = type.getConstructor(float[].class, int[].class, int.class).newInstance(bind, indices, 8_000_000);
        var lookup = MethodHandles.publicLookup();
        MethodHandle write = lookup.unreflect(type.getMethod("write", ByteBuffer.class, float[].class, int.class, int.class, boolean.class, long.class, float[].class, Matrix3f.class)).bindTo(batch);
        Object mesh = type.getMethod("staticMesh", float[].class).invoke(batch, (Object) pose);
        MethodHandle pack = lookup.unreflect(mesh.getClass().getMethod("pack", Matrix4f.class, Matrix3f.class, int.class, int.class, boolean.class, long.class)).bindTo(mesh);
        return new Streams(write, pack, mesh instanceof AutoCloseable owner ? owner : null);
    }

    private static void measure(String tag, Streams old, Streams fast, float[] pose, float[] view, ByteBuffer output,
                                Matrix4f matrix, Matrix3f normal, boolean settled) throws Throwable {
        double[][] times = new double[2][9];
        for (int round = -5; round < 9; round++) for (int order = 0; order < 2; order++) {
            int mode = (round + order) & 1;
            Streams stream = mode == 0 ? old : fast;
            long start = System.nanoTime();
            for (int draw = 0; draw < 64; draw++) {
                matrix.identity().translate(draw * .19f, -3, -42).rotateXYZ(draw * .013f, draw * .03f, .07f);
                normal.set(matrix);
                if (settled) {
                    ByteBuffer packet = (ByteBuffer) stream.pack.invokeExact(matrix, normal, 0, 0xD00070, true, 7L);
                    blackhole += packet.getInt(0);
                } else {
                    transform(pose, view, matrix, normal);
                    stream.write.invokeExact(output, view, 0, 0xD00070, true, 7L, pose, normal);
                    blackhole += output.getInt(0);
                }
            }
            if (round >= 0) times[mode][round] = (System.nanoTime() - start) / 1e6;
        }
        Arrays.sort(times[0]); Arrays.sort(times[1]);
        System.out.printf(Locale.ROOT, "%s_BENCHMARK original_ms=%.3f optimized_ms=%.3f corners=36000 draws=64 samples=9%n", tag, times[0][4], times[1][4]);
    }
    private static void transform(float[] pose, float[] view, Matrix4f matrix, Matrix3f normal) {
        Vector3f v = new Vector3f();
        for (int i = 0; i < pose.length; i += 6) {
            matrix.transformPosition(v.set(pose[i], pose[i + 1], pose[i + 2]));
            view[i] = v.x; view[i + 1] = v.y; view[i + 2] = v.z;
            normal.transform(v.set(pose[i + 3], pose[i + 4], pose[i + 5]));
            view[i + 3] = v.x; view[i + 4] = v.y; view[i + 5] = v.z;
        }
    }
    private static void equal(ByteBuffer a, ByteBuffer b) {
        if (a.remaining() != b.remaining()) throw new AssertionError("Baseline packet size differs");
        for (int i = 0; i < a.remaining(); i++) if (a.get(i) != b.get(i)) throw new AssertionError("Baseline byte differs at " + i);
    }
}
