package com.raidpack.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.texture.OverlayTexture;

import java.util.ArrayList;
import java.util.List;

/** Cached portion of the neutral skin arm beyond a suit's cuff, with original skin UVs. */
public final class ArmorSkinHand {
    private static final ArmorSkinHand EMPTY = new ArmorSkinHand(List.of());
    private final List<Vertex> vertices;

    private ArmorSkinHand(List<Vertex> vertices) {
        this.vertices = List.copyOf(vertices);
    }

    public static ArmorSkinHand bake(ModelPart arm, ArmorSleeveCuff cuff) {
        if (cuff == null) return EMPTY;
        Collector collector = new Collector();
        arm.render(new PoseStack(), collector, 0, OverlayTexture.NO_OVERLAY);
        if (cuff == ArmorSleeveCuff.BARE_ARM) return new ArmorSkinHand(collector.vertices);
        if (collector.vertices.isEmpty()) return EMPTY;

        float minX = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (Vertex vertex : collector.vertices) {
            minX = Math.min(minX, vertex.x);
            maxX = Math.max(maxX, vertex.x);
            minZ = Math.min(minZ, vertex.z);
            maxZ = Math.max(maxZ, vertex.z);
        }
        float centerX = (minX + maxX) * .5F;
        float centerZ = (minZ + maxZ) * .5F;
        float scaleX = Math.min(1, 2 * cuff.halfWidth() / (maxX - minX));
        float scaleZ = Math.min(1, 2 * cuff.halfDepth() / (maxZ - minZ));
        float startY = cuff.skinStartY();
        float endY = cuff.skinEndY();
        if (endY <= startY) return EMPTY;
        List<Vertex> hand = new ArrayList<>();
        // Center the exposed skin on the sleeve opening and fit within it.
        // Crop upper/lower edges of the skin quads, interpolating the existing UVs.
        for (int i = 0; i < collector.vertices.size(); i += 4) {
            List<Vertex> quad = collector.vertices.subList(i, i + 4);
            float minY = quad.stream().map(Vertex::y).min(Float::compare).orElse(0.0F);
            float maxY = quad.stream().map(Vertex::y).max(Float::compare).orElse(0.0F);
            if (maxY <= startY || minY >= endY) continue;
            for (Vertex vertex : quad) {
                float x = cuff.centerX() + (vertex.x - centerX) * scaleX;
                float z = cuff.centerZ() + (vertex.z - centerZ) * scaleZ;
                if (vertex.y >= startY && vertex.y <= endY) {
                    hand.add(new Vertex(x, vertex.y, z, vertex.u, vertex.v, vertex.nx, vertex.ny, vertex.nz));
                    continue;
                }
                float targetY = vertex.y < startY ? startY : endY;
                float oppositeY = vertex.y < startY ? maxY : minY;
                Vertex opposite = quad.stream().filter(v -> v.y == oppositeY
                        && v.x == vertex.x && v.z == vertex.z).findFirst().orElseThrow();
                float t = (targetY - vertex.y) / (opposite.y - vertex.y);
                hand.add(new Vertex(x, targetY, z,
                        vertex.u + (opposite.u - vertex.u) * t,
                        vertex.v + (opposite.v - vertex.v) * t,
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
