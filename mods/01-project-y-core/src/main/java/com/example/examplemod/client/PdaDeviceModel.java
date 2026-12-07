package com.example.examplemod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Authored field communicator; the live display is rendered separately into its aperture. */
final class PdaDeviceModel {
    private static final PdaDeviceMesh MESH = PdaDeviceMesh.bundled();
    private static final ResourceLocation[] TEXTURES = MESH.materials.stream()
            .map(material -> new ResourceLocation(material.texture())).toArray(ResourceLocation[]::new);

    static void render(PoseStack pose, MultiBufferSource buffers, int light) {
        PoseStack.Pose p = pose.last();
        for (int index = 0; index < MESH.materials.size(); index++) {
            PdaDeviceMesh.Material material = MESH.materials.get(index);
            VertexConsumer out = buffers.getBuffer(RenderType.entityCutout(TEXTURES[index]));
            for (PdaDeviceMesh.Face face : MESH.materialFaces.get(index)) {
                for (PdaDeviceMesh.Vertex vertex : face.vertices()) vertex(p, out, light, material, face, vertex);
                // The shared entity buffer consumes quads; repeat the final
                // vertex for a triangle rather than adding a second draw path.
                if (face.vertices().size() == 3) vertex(p, out, light, material, face, face.vertices().get(2));
            }
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, int light,
                                PdaDeviceMesh.Material material, PdaDeviceMesh.Face face,
                                PdaDeviceMesh.Vertex vertex) {
        out.vertex(pose.pose(), vertex.x(), vertex.y(), vertex.z())
                .color(material.red(), material.green(), material.blue(), 255).uv(vertex.u(), vertex.v())
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                .normal(pose.normal(), face.nx(), face.ny(), face.nz()).endVertex();
    }
}
