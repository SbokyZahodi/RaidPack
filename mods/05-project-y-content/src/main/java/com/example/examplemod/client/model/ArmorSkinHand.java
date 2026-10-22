package com.example.examplemod.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.texture.OverlayTexture;

import java.util.ArrayList;
import java.util.List;

/** Cached portion of the neutral skin arm beyond a suit's cuff, with original skin UVs. */
public final class ArmorSkinHand {
    private final List<Vertex> vertices;

    private ArmorSkinHand(List<Vertex> vertices) {
        this.vertices = List.copyOf(vertices);
    }

    public static ArmorSkinHand bake(ModelPart arm, float cuffY) {
        Collector collector = new Collector();
        arm.render(new PoseStack(), collector, 0, OverlayTexture.NO_OVERLAY);
        if (cuffY <= 0.0F) return new ArmorSkinHand(collector.vertices);
        List<Vertex> hand = new ArrayList<>();
        // A neutral vanilla arm consists of axis-aligned quads. Trim their upper
        // edges, interpolating UVs rather than compressing the whole arm texture.
        for (int i = 0; i < collector.vertices.size(); i += 4) {
            List<Vertex> quad = collector.vertices.subList(i, i + 4);
            float maxY = quad.stream().map(Vertex::y).max(Float::compare).orElse(0.0F);
            if (maxY <= cuffY) continue;
            for (Vertex vertex : quad) {
                if (vertex.y >= cuffY) {
                    hand.add(vertex);
                    continue;
                }
                Vertex end = quad.stream().filter(v -> v.y == maxY
                        && v.x == vertex.x && v.z == vertex.z).findFirst().orElseThrow();
                float t = (cuffY - vertex.y) / (end.y - vertex.y);
                hand.add(new Vertex(vertex.x, cuffY, vertex.z,
                        vertex.u + (end.u - vertex.u) * t,
                        vertex.v + (end.v - vertex.v) * t,
                        vertex.nx, vertex.ny, vertex.nz));
            }
        }
        return new ArmorSkinHand(hand);
    }

    public void render(PoseStack poseStack, VertexConsumer consumer, int light) {
        var pose = poseStack.last();
        for (Vertex vertex : vertices) {
            consumer.vertex(pose.pose(), vertex.x, vertex.y, vertex.z)
                    .color(255, 255, 255, 255).uv(vertex.u, vertex.v)
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                    .normal(pose.normal(), vertex.nx, vertex.ny, vertex.nz).endVertex();
        }
    }

    private record Vertex(float x, float y, float z, float u, float v, float nx, float ny, float nz) { }

    private static final class Collector implements VertexConsumer {
        private final List<Vertex> vertices = new ArrayList<>();
        private float x, y, z, u, v, nx, ny, nz;

        @Override public VertexConsumer vertex(double x, double y, double z) {
            this.x = (float) x; this.y = (float) y; this.z = (float) z;
            return this;
        }
        @Override public VertexConsumer uv(float u, float v) { this.u = u; this.v = v; return this; }
        @Override public VertexConsumer normal(float x, float y, float z) {
            nx = x; ny = y; nz = z; return this;
        }
        @Override public void endVertex() { vertices.add(new Vertex(x, y, z, u, v, nx, ny, nz)); }
        @Override public VertexConsumer color(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { return this; }
        @Override public VertexConsumer uv2(int u, int v) { return this; }
        @Override public void defaultColor(int r, int g, int b, int a) { }
        @Override public void unsetDefaultColor() { }
    }
}
