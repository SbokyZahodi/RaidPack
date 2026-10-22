package com.example.examplemod.client.vegetation;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Checks the GPU packet contract, including sliced builds, quad boundaries and cancelled work. */
final class GrassVertexBatchTest {
    static void run() {
        require(GrassVertexFormat.FORMAT.getVertexSize() == GrassVertexBatch.STRIDE,
                "Bulk layout differs from the registered shader vertex format");
        GrassBladeMesh leaf = new GrassBladeMesh();
        for (int capacity : new int[] {12, 64, 1024}) {
            ByteArrayOutputStream actual = new ByteArrayOutputStream(), expected = new ByteArrayOutputStream();
            int[] copies = {0};
            GrassVertexBatch batch = new GrassVertexBatch(capacity, packet -> {
                require(packet.position() == 0 && packet.remaining() % (4 * GrassVertexBatch.STRIDE) == 0,
                        "Bulk copy must contain only complete quads at position zero");
                byte[] data = new byte[packet.remaining()];
                packet.get(data); actual.writeBytes(data); copies[0]++;
            });
            for (int sample = 0; sample < 4096; sample++) {
                long seed = GrassGeometry.seed(sample - 2000, sample % 127, -sample * 3);
                int color = (sample * 47989) & 0xFFFFFF, light = (sample % 16 * 16) | ((sample % 11 * 16) << 16);
                float x = sample % 8 + .37F, y = sample % 113 - .012F, z = sample % 8 + .71F;
                int slot = sample * 7, segments = sample % 3 + 1;
                float height = GrassGeometry.height(seed, sample % 3);
                batch.blade(color, light, x, y, z, slot);
                leaf.write(batch, seed, x, y, z, height, segments);
                leaf.write((px, py, pz, t, h, edgeX, edgeZ, side) -> {
                    // Independent format offsets, as declared by GrassVertexFormat.
                    ByteBuffer vertex = ByteBuffer.allocate(56).order(ByteOrder.nativeOrder());
                    vertex.putFloat(0, px); vertex.putFloat(4, py); vertex.putFloat(8, pz);
                    vertex.put(12, (byte) (color >>> 16)); vertex.put(13, (byte) (color >>> 8));
                    vertex.put(14, (byte) color); vertex.put(15, (byte) 255);
                    vertex.putFloat(16, t); vertex.putFloat(20, h);
                    vertex.putShort(24, (short) light); vertex.putShort(26, (short) (light >>> 16));
                    vertex.putFloat(28, x); vertex.putFloat(32, y); vertex.putFloat(36, z); vertex.putFloat(40, slot);
                    vertex.putFloat(44, edgeX); vertex.putFloat(48, edgeZ); vertex.putFloat(52, side);
                    expected.writeBytes(vertex.array());
                }, seed, x, y, z, height, segments);
                if (sample % 17 == 0) batch.flush(); // cooperative frame boundary
            }
            batch.flush();
            require(Arrays.equals(expected.toByteArray(), actual.toByteArray()), "Grass vertex packet changed");
            int completedCopies = copies[0];
            batch.flush();
            require(copies[0] == completedCopies, "Empty flush uploaded stale vertices");
            batch.blade(0, 0, 0, 0, 0, 0);
            leaf.write(batch, 1, 0, 0, 0, 1, 1);
            batch.clear(); batch.flush();
            require(copies[0] == completedCopies, "Cancelled tile leaked vertices into its replacement");
        }
        System.out.println("Grass bulk packets passed: 12288 blades, exact 56-byte attributes, quad/frame boundaries and cancellation; no game or GL context.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
