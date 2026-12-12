package com.raidpack.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Bulk POSITION_COLOR_TEX staging batches for procedural anomaly VFX.
 * Avoids per-vertex BufferBuilder.endVertex() and shader-mod mixin overhead
 * when dense anomaly clusters emit tens of thousands of vertices per frame.
 */
final class AnomalyFastBuffers extends MultiBufferSource.BufferSource {
    private static final int STRIDE = 24;
    private static final int BATCH_VERTS = 1024;
    private static final boolean FORMAT_COMPATIBLE =
            DefaultVertexFormat.POSITION_COLOR_TEX.getVertexSize() == STRIDE;

    private final MultiBufferSource.BufferSource delegate;
    private final Map<RenderType, Batch> batches = new IdentityHashMap<>();

    AnomalyFastBuffers(MultiBufferSource.BufferSource delegate) {
        super(new BufferBuilder(256), Map.of());
        this.delegate = delegate;
    }

    @Override
    public VertexConsumer getBuffer(RenderType renderType) {
        VertexConsumer raw = delegate.getBuffer(renderType);
        if (!FORMAT_COMPATIBLE || renderType.format() != DefaultVertexFormat.POSITION_COLOR_TEX
                || raw.getClass() != BufferBuilder.class) {
            return raw;
        }
        Batch batch = batches.get(renderType);
        if (batch == null) {
            batch = new Batch();
            batches.put(renderType, batch);
        }
        batch.bind((BufferBuilder) raw);
        return batch;
    }

    @Override
    public void endBatch() {
        flushAll();
        delegate.endBatch();
    }

    @Override
    public void endBatch(RenderType renderType) {
        Batch batch = batches.get(renderType);
        if (batch != null) batch.flush();
        delegate.endBatch(renderType);
    }

    @Override
    public void endLastBatch() {
        flushAll();
        delegate.endLastBatch();
    }

    private void flushAll() {
        for (Batch batch : batches.values()) {
            batch.flush();
        }
    }

    static final class Batch implements VertexConsumer {
        private final ByteBuffer bytes = ByteBuffer.allocateDirect(BATCH_VERTS * STRIDE).order(ByteOrder.nativeOrder());
        private BufferBuilder target;
        private float vx, vy, vz, vu, vv;
        private int vr = 255, vg = 255, vb = 255, va = 255;

        void bind(BufferBuilder builder) {
            if (target != builder) {
                flush();
                target = builder;
            }
        }

        void emit(Matrix4f pose, float x, float y, float z,
                  int red, int green, int blue, int alpha, float u, float v) {
            if (bytes.remaining() < STRIDE) flush();
            float tx = org.joml.Math.fma(pose.m00(), x, org.joml.Math.fma(pose.m10(), y, org.joml.Math.fma(pose.m20(), z, pose.m30())));
            float ty = org.joml.Math.fma(pose.m01(), x, org.joml.Math.fma(pose.m11(), y, org.joml.Math.fma(pose.m21(), z, pose.m31())));
            float tz = org.joml.Math.fma(pose.m02(), x, org.joml.Math.fma(pose.m12(), y, org.joml.Math.fma(pose.m22(), z, pose.m32())));
            bytes.putFloat(tx).putFloat(ty).putFloat(tz);
            bytes.put((byte) red).put((byte) green).put((byte) blue).put((byte) alpha);
            bytes.putFloat(u).putFloat(v);
        }

        void emitRaw(float x, float y, float z,
                     int red, int green, int blue, int alpha, float u, float v) {
            if (bytes.remaining() < STRIDE) flush();
            bytes.putFloat(x).putFloat(y).putFloat(z);
            bytes.put((byte) red).put((byte) green).put((byte) blue).put((byte) alpha);
            bytes.putFloat(u).putFloat(v);
        }

        void flush() {
            if (bytes.position() == 0) return;
            bytes.flip();
            try {
                if (target != null && target.building()) {
                    target.putBulkData(bytes);
                }
            } finally {
                bytes.clear();
            }
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            vx = (float) x; vy = (float) y; vz = (float) z;
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            vr = red; vg = green; vb = blue; va = alpha;
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            vu = u; vv = v;
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) { return this; }

        @Override
        public VertexConsumer uv2(int u, int v) { return this; }

        @Override
        public VertexConsumer normal(float x, float y, float z) { return this; }

        @Override
        public void endVertex() {
            emitRaw(vx, vy, vz, vr, vg, vb, va, vu, vv);
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
            vr = red; vg = green; vb = blue; va = alpha;
        }

        @Override
        public void unsetDefaultColor() {
            vr = vg = vb = va = 255;
        }
    }
}
