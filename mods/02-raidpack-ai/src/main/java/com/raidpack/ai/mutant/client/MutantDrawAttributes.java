package com.raidpack.ai.mutant.client;

import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryStack;

/** Per-draw UV1 (overlay), UV2 (light) and optional Oculus material IDs shared by baked mutant VAOs. */
final class MutantDrawAttributes implements AutoCloseable {
    private static final int STRIDE = 7 * Short.BYTES;
    private final int buffer = GL15C.glGenBuffers();
    private boolean initialized;
    private int overlay;
    private int light;
    private long ids;

    void update(int packedOverlay, int packedLight, long materialIds) {
        if (initialized && overlay == packedOverlay && light == packedLight && ids == materialIds) return;
        int previous = GL11C.glGetInteger(GL31C.GL_COPY_WRITE_BUFFER);
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, buffer);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, stack.shorts(
                    (short) packedOverlay, (short) (packedOverlay >>> 16),
                    (short) packedLight, (short) (packedLight >>> 16),
                    (short) materialIds, (short) (materialIds >>> 16), (short) (materialIds >>> 32)),
                    GL15C.GL_STREAM_DRAW);
        } finally {
            GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, previous);
        }
        overlay = packedOverlay;
        light = packedLight;
        ids = materialIds;
        initialized = true;
    }

    /** Attaches instanced (divisor=1) per-draw attributes to the currently bound VAO. */
    void attach(int overlaySlot, int lightSlot, int materialSlot) {
        int previous = GL11C.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, buffer);
        try {
            if (overlaySlot >= 0) {
                GL30C.glVertexAttribIPointer(overlaySlot, 2, GL11C.GL_SHORT, STRIDE, 0L);
                GL33C.glVertexAttribDivisor(overlaySlot, 1);
            }
            if (lightSlot >= 0) {
                GL30C.glVertexAttribIPointer(lightSlot, 2, GL11C.GL_SHORT, STRIDE, 2L * Short.BYTES);
                GL33C.glVertexAttribDivisor(lightSlot, 1);
            }
            if (materialSlot >= 0) {
                GL30C.glVertexAttribIPointer(materialSlot, 3, GL11C.GL_UNSIGNED_SHORT, STRIDE, 4L * Short.BYTES);
                GL33C.glVertexAttribDivisor(materialSlot, 1);
            }
        } finally {
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, previous);
        }
    }

    @Override
    public void close() {
        GL15C.glDeleteBuffers(buffer);
    }
}
