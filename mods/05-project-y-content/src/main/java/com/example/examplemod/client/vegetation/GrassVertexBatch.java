package com.example.examplemod.client.vegetation;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Consumer;

/** Packs the private 56-byte grass format for one bulk copy per batch, rather than per attribute. */
final class GrassVertexBatch implements GrassBladeMesh.Sink {
    static final int STRIDE = 56;
    private final ByteBuffer bytes;
    private final Consumer<ByteBuffer> upload;
    private int color, light, slot;
    private float rootX, rootY, rootZ;

    GrassVertexBatch(int vertices, Consumer<ByteBuffer> upload) {
        if (vertices < 12 || vertices % 4 != 0) throw new IllegalArgumentException("Whole grass quads required");
        bytes = ByteBuffer.allocateDirect(vertices * STRIDE).order(ByteOrder.nativeOrder());
        this.upload = upload;
    }

    void blade(int rgb, int light, float x, float y, float z, int slot) {
        // The largest blade has three quads. Never split a quad between bulk copies.
        if (bytes.remaining() < 12 * STRIDE) flush();
        color = rgb; this.light = light;
        rootX = x; rootY = y; rootZ = z; this.slot = slot;
    }

    @Override
    public void vertex(float x, float y, float z, float t, float height, float edgeX, float edgeZ, int side) {
        bytes.putFloat(x).putFloat(y).putFloat(z);
        bytes.put((byte) (color >>> 16)).put((byte) (color >>> 8)).put((byte) color).put((byte) 255);
        bytes.putFloat(t).putFloat(height);
        bytes.putShort((short) light).putShort((short) (light >>> 16));
        bytes.putFloat(rootX).putFloat(rootY).putFloat(rootZ).putFloat(slot);
        bytes.putFloat(edgeX).putFloat(edgeZ).putFloat(side);
    }

    void flush() {
        if (bytes.position() == 0) return;
        bytes.flip();
        try { upload.accept(bytes); }
        finally { bytes.clear(); }
    }

    void clear() { bytes.clear(); }
}
