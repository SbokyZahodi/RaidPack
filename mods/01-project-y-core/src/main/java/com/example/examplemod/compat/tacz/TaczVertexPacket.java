package com.example.examplemod.compat.tacz;

import com.example.examplemod.compat.render.EntityQuadPacket;
import java.nio.ByteBuffer;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/** TaCZ-facing adapter; the verified entity-quad writer is shared with static props. */
public final class TaczVertexPacket {
    public static final int ENTITY_STRIDE = EntityQuadPacket.ENTITY_STRIDE, IRIS_STRIDE = EntityQuadPacket.IRIS_STRIDE;
    private final EntityQuadPacket packet;
    public TaczVertexPacket(float[] vertices) { packet = new EntityQuadPacket(vertices); }
    public int vertices() { return packet.vertices(); }
    public long retainedBytes() { return packet.retainedBytes(); }
    public static long retainedBytes(int vertices) { return EntityQuadPacket.retainedBytes(vertices); }
    int positionUpdates() { return packet.positionUpdates(); }
    public ByteBuffer pack(Matrix4f matrix, Matrix3f normal, int light, int overlay, boolean extended, long ids) {
        return packet.pack(matrix, normal, light, overlay, extended, ids);
    }
}
