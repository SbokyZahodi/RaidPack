package com.example.examplemod.medical.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Separate loose tablet, shared by first-person and player-model rendering. */
final class TabletVisual {
    private static final ResourceLocation TEXTURE =
            new ResourceLocation("examplemod", "textures/item/bandage_gauze.png");
    private static final ModelPart TABLET = createTablet();

    private TabletVisual() {
    }

    private static ModelPart createTablet() {
        MeshDefinition mesh = new MeshDefinition();
        mesh.getRoot().addOrReplaceChild("tablet", CubeListBuilder.create()
                .texOffs(0, 0).addBox(-0.5F, -0.15F, -0.5F, 1.0F, 0.3F, 1.0F)
                .texOffs(4, 0).addBox(-0.35F, -0.22F, -0.35F, 0.7F, 0.44F, 0.7F), PartPose.ZERO);
        return LayerDefinition.create(mesh, 16, 16).bakeRoot();
    }

    static void render(PoseStack pose, MultiBufferSource buffer, int light) {
        TABLET.render(pose, buffer.getBuffer(RenderType.entityCutoutNoCull(TEXTURE)),
                light, OverlayTexture.NO_OVERLAY);
    }
}
