package com.example.examplemod.client.model;

import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryStack;

/** UV2 and optional Oculus material IDs are constant over every vertex of a suit draw. */
final class ArmorDrawAttributes implements AutoCloseable {
    private static final int STRIDE = 5 * Short.BYTES;
    private final int buffer = GL15C.glGenBuffers();
    private boolean initialized;
    private int light;
    private long ids;

    void update(int packedLight, long materialIds) {
        if (initialized && light == packedLight && ids == materialIds) return;
        // Replace the tiny store so an earlier queued draw can finish with its own values.
        int previous = GL11C.glGetInteger(GL31C.GL_COPY_WRITE_BUFFER);
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, buffer);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, stack.shorts(
                    (short) packedLight, (short) (packedLight >>> 16), (short) materialIds,
                    (short) (materialIds >>> 16), (short) (materialIds >>> 32)), GL15C.GL_STREAM_DRAW);
        } finally {
            GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, previous);
        }
        light = packedLight;
        ids = materialIds;
        initialized = true;
    }

    /** Called once with a newly uploaded, private limb VAO bound. An ordinary
     * indexed draw uses instance zero, so every vertex reads the same record. */
    void attach(int lightSlot, int materialSlot) {
        int previous = GL11C.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, buffer);
        try {
            GL30C.glVertexAttribIPointer(lightSlot, 2, GL11C.GL_SHORT, STRIDE, 0L);
            GL33C.glVertexAttribDivisor(lightSlot, 1);
            if (materialSlot >= 0) {
                GL30C.glVertexAttribIPointer(materialSlot, 3, GL11C.GL_UNSIGNED_SHORT, STRIDE, 2L * Short.BYTES);
                GL33C.glVertexAttribDivisor(materialSlot, 1);
            }
        } finally {
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, previous);
        }
    }

    @Override public void close() {
        GL15C.glDeleteBuffers(buffer);
    }
}
