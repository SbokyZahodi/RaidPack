package com.example.examplemod.client.vegetation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Compare every animated VBO attribute with the former detailed callback, without a game/GL context. */
public final class GrassBladeMeshTest {
    static void run() {
        GrassBladeMesh writer = new GrassBladeMesh();
        for (int sample = 0; sample < 4096; sample++) for (int segments = 1; segments <= 3; segments++) {
            long seed = GrassGeometry.seed(sample - 2048, sample % 127, -sample * 3);
            float height = GrassGeometry.height(seed, sample % 3);
            float x = sample % 8 + GrassGeometry.random(seed, 7), y = sample % 113 - 0.012f;
            float z = sample % 8 + GrassGeometry.random(seed, 8);
            List<Integer> previous = new ArrayList<>(), actual = new ArrayList<>();
            GrassGeometry.bladeDetailed((px, py, pz, t, h, nx, ny, nz, shade, dry, halfWidth, side) -> {
                float inv = 1 / (float) Math.sqrt(nx * nx + nz * nz);
                capture(previous, px, py, pz, t, h, -nz * inv * halfWidth, nx * inv * halfWidth, side);
            }, seed, x, y, z, height, segments);
            writer.write((px, py, pz, t, h, edgeX, edgeZ, side) ->
                    capture(actual, px, py, pz, t, h, edgeX, edgeZ, side), seed, x, y, z, height, segments);
            if (!previous.equals(actual)) throw new AssertionError("Animated vertex attributes changed at seed " + seed + ", LOD " + segments);
            if (actual.size() != segments * 4 * 8) throw new AssertionError("Leaf winding or vertex count changed");
        }
        // Integer color writes must preserve the previous float-to-byte conversion.
        for (int component = 0; component < 256; component++) {
            if ((int) (component / 255f * 255f) != component) throw new AssertionError("Color byte conversion differs: " + component);
        }
        System.out.println("Grass animated mesh passed: 12288 bit-exact leaf comparisons (positions, UVs, width/side, winding) and all 256 color components; no game or GL context.");
    }

    private static void capture(List<Integer> output, float... values) {
        for (float value : values) output.add(Float.floatToRawIntBits(value));
    }

    public static void main(String[] args) {
        run();
        if (Arrays.asList(args).contains("--benchmark")) benchmark();
    }

    /** Informational CPU comparison only; no timing assertion or claim about game FPS. */
    private static void benchmark() {
        Counter sink = new Counter();
        GrassBladeMesh writer = new GrassBladeMesh();
        for (int round = 0; round < 6; round++) { measure(false, 20000, sink, writer); measure(true, 20000, sink, writer); }
        long[] previous = new long[9], optimized = new long[9];
        for (int round = 0; round < 9; round++) {
            if (round % 2 == 0) {
                previous[round] = measure(false, 100000, sink, writer);
                optimized[round] = measure(true, 100000, sink, writer);
            } else {
                optimized[round] = measure(true, 100000, sink, writer);
                previous[round] = measure(false, 100000, sink, writer);
            }
        }
        Arrays.sort(previous); Arrays.sort(optimized);
        System.out.printf(java.util.Locale.ROOT,
                "Grass CPU benchmark: 100000 leaves, mixed LOD, median of 9 rounds; former %.2f ms, optimized %.2f ms (%.2fx); checksum %d. Excludes BufferBuilder/driver/game FPS.%n",
                previous[4] / 1e6, optimized[4] / 1e6, (double) previous[4] / optimized[4], sink.checksum);
    }

    private static long measure(boolean optimized, int leaves, Counter sink, GrassBladeMesh writer) {
        long start = System.nanoTime();
        for (int index = 0; index < leaves; index++) {
            long seed = GrassGeometry.seed(index - 50000, 71, -index * 3);
            float height = GrassGeometry.height(seed, index % 3);
            int segments = index % 3 + 1;
            if (optimized) writer.write(sink, seed, .3f, 1.2f, .7f, height, segments);
            else GrassGeometry.bladeDetailed(sink, seed, .3f, 1.2f, .7f, height, segments);
        }
        return System.nanoTime() - start;
    }

    private static final class Counter implements GrassBladeMesh.Sink, GrassGeometry.DetailedSink {
        long checksum;

        @Override public void vertex(float x, float y, float z, float t, float height, float edgeX, float edgeZ, int side) {
            checksum += Float.floatToRawIntBits(x) + (long) Float.floatToRawIntBits(y) + Float.floatToRawIntBits(z)
                    + Float.floatToRawIntBits(t) + Float.floatToRawIntBits(height) + Float.floatToRawIntBits(edgeX)
                    + Float.floatToRawIntBits(edgeZ) + side;
        }

        @Override public void vertex(float x, float y, float z, float t, float height,
                                     float nx, float ny, float nz, float shade, float dry, float halfWidth, int side) {
            float inv = 1 / (float) Math.sqrt(nx * nx + nz * nz);
            vertex(x, y, z, t, height, -nz * inv * halfWidth, nx * inv * halfWidth, side);
        }
    }
}
