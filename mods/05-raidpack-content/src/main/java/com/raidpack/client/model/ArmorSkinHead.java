package com.raidpack.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.texture.OverlayTexture;

import java.util.ArrayList;
import java.util.List;

/**
 * Cached fitted base skin head for open suit headwear (hoods, open helmets, caps, hats).
 *
 * <p>OFT Legacy / Stalcraft 2019 headwear meshes are authored around a compact head cavity
 * (~6.0 px wide/deep, top at ~30.6-31.6 px) rather than Minecraft's full 8x8x8 head cube.
 * Baking the vanilla head into the shared under-hood bounds keeps faces aligned with hoods,
 * goggles, and face wraps without the skull poking through the top/sides or headwear slicing
 * across the face, matching both the 22-bone articulated rig and rigid {@code PlayerModel}
 * renderers (menu, corpses, distant/seated NPCs, and non-articulated player states).</p>
 */
public final class ArmorSkinHead {
    /** Half-width and half-depth (in OBJ/Minecraft pixels) of the fitted under-hood head cube. */
    public static final float UNDER_HOOD_HALF_PX = 2.92F;
    /** Lower Y bound (in OBJ/Minecraft pixels from feet) matching the neck/collar rest line. */
    public static final float UNDER_HOOD_MIN_Y_PX = 24.00F;
    /** Upper Y bound (in OBJ/Minecraft pixels from feet) staying inside all open hoods/helmets/hats. */
    public static final float UNDER_HOOD_MAX_Y_PX = 30.55F;

    private static final ArmorSkinHead EMPTY = new ArmorSkinHead(List.of());
    private final List<Vertex> vertices;

    private ArmorSkinHead(List<Vertex> vertices) {
        this.vertices = List.copyOf(vertices);
    }

    /**
     * Bakes a neutral vanilla {@code PlayerModel.head} into {@link LegacyArmorModel} head-local
     * player space (aligned with {@link LegacyArmorModel#MODEL_Y_OFFSET_PX}), retaining original
     * skin UVs and face normals.
     */
    public static ArmorSkinHead bake(ModelPart head) {
        if (head == null) return EMPTY;
        Collector collector = new Collector();
        head.render(new PoseStack(), collector, 0, OverlayTexture.NO_OVERLAY);
        if (collector.vertices.isEmpty()) return EMPTY;

        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (Vertex vertex : collector.vertices) {
            minX = Math.min(minX, vertex.x);
            maxX = Math.max(maxX, vertex.x);
            minY = Math.min(minY, vertex.y);
            maxY = Math.max(maxY, vertex.y);
            minZ = Math.min(minZ, vertex.z);
            maxZ = Math.max(maxZ, vertex.z);
        }
        float spanX = maxX - minX;
        float spanY = maxY - minY;
        float spanZ = maxZ - minZ;
        if (spanX <= 0.0F || spanY <= 0.0F || spanZ <= 0.0F) return EMPTY;

        float halfX = UNDER_HOOD_HALF_PX / 16.0F;
        float halfZ = UNDER_HOOD_HALF_PX / 16.0F;
        // PlayerModel uses -Y up, while OBJ armor uses +Y up anchored at MODEL_Y_OFFSET_PX.
        float yTop = (LegacyArmorModel.MODEL_Y_OFFSET_PX - UNDER_HOOD_MAX_Y_PX) / 16.0F;
        float yBottom = (LegacyArmorModel.MODEL_Y_OFFSET_PX - UNDER_HOOD_MIN_Y_PX) / 16.0F;

        List<Vertex> fitted = new ArrayList<>(collector.vertices.size());
        for (Vertex vertex : collector.vertices) {
            float tx = (vertex.x - minX) / spanX;
            float ty = (vertex.y - minY) / spanY;
            float tz = (vertex.z - minZ) / spanZ;
            fitted.add(new Vertex(
                    -halfX + tx * (2.0F * halfX),
                    yTop + ty * (yBottom - yTop),
                    -halfZ + tz * (2.0F * halfZ),
                    vertex.u, vertex.v,
                    vertex.nx, vertex.ny, vertex.nz));
        }
        return new ArmorSkinHead(fitted);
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
