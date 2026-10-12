package com.example.examplemod.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;
import java.util.function.DoubleBinaryOperator;

/** Offset field-local detail vertices before their pose transform. */
final class AnomalyTerrainMesh implements VertexConsumer {
    private final VertexConsumer mesh;
    private final DoubleBinaryOperator offset;

    AnomalyTerrainMesh(VertexConsumer mesh, DoubleBinaryOperator offset) {
        this.mesh = mesh;
        this.offset = offset;
    }

    @Override public VertexConsumer vertex(Matrix4f pose, float x, float y, float z) {
        mesh.vertex(pose, x, y + (float) offset.applyAsDouble(x, z), z);
        return this;
    }
    @Override public VertexConsumer vertex(double x, double y, double z) { mesh.vertex(x, y, z); return this; }
    @Override public VertexConsumer color(int r, int g, int b, int a) { mesh.color(r, g, b, a); return this; }
    @Override public VertexConsumer uv(float u, float v) { mesh.uv(u, v); return this; }
    @Override public VertexConsumer overlayCoords(int u, int v) { mesh.overlayCoords(u, v); return this; }
    @Override public VertexConsumer uv2(int u, int v) { mesh.uv2(u, v); return this; }
    @Override public VertexConsumer normal(float x, float y, float z) { mesh.normal(x, y, z); return this; }
    @Override public void endVertex() { mesh.endVertex(); }
    @Override public void defaultColor(int r, int g, int b, int a) { mesh.defaultColor(r, g, b, a); }
    @Override public void unsetDefaultColor() { mesh.unsetDefaultColor(); }
}
