package com.example.examplemod.client.model;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Blocky first-person backpack with a split front panel ("ширинка").
 *
 * <p>The front face of the body sits at {@code z = -3.5} (the vanilla
 * "front" convention, matching the {@code (u + d, v + d)} UV column of the
 * 64x64 texture). The two flaps cover it and the zipper slider rides the
 * vertical seam between them. {@link #setupOpen(float)} is driven by the
 * first-person animator every frame: the slider slides down the seam while
 * the flaps part sideways to reveal the dark interior painted on the body's
 * front face.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class BackpackModel {
    public static final ResourceLocation TEXTURE =
            new ResourceLocation(ExampleMod.MODID, "textures/entity/project_y_backpack.png");

    /** Slider pivot y at the top of the seam (model space is y-down). */
    private static final float SLIDER_TOP_Y = -5.0F;
    /** How far the slider travels down the seam at full open progress. */
    private static final float SLIDER_TRAVEL = 10.0F;
    /** Sideways flap offset in model pixels at full open progress. */
    private static final float FLAP_SEPARATION = 5.5F;

    private final ModelPart root;
    private final ModelPart flapLeft;
    private final ModelPart flapRight;
    private final ModelPart slider;

    public BackpackModel(ModelPart root) {
        this.root = root;
        ModelPart body = root.getChild("body");
        this.flapLeft = body.getChild("flap_left");
        this.flapRight = body.getChild("flap_right");
        this.slider = body.getChild("slider");
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition body = root.addOrReplaceChild("body", CubeListBuilder.create()
                .texOffs(0, 0)
                .addBox(-6.0F, -7.0F, -3.5F, 12.0F, 14.0F, 7.0F),
                PartPose.ZERO);
        body.addOrReplaceChild("flap_left", CubeListBuilder.create()
                .texOffs(0, 24)
                .addBox(-6.0F, -7.0F, -4.5F, 6.0F, 14.0F, 1.0F),
                PartPose.ZERO);
        body.addOrReplaceChild("flap_right", CubeListBuilder.create()
                .texOffs(16, 24)
                .addBox(0.0F, -7.0F, -4.5F, 6.0F, 14.0F, 1.0F),
                PartPose.ZERO);
        body.addOrReplaceChild("slider", CubeListBuilder.create()
                .texOffs(32, 24)
                .addBox(-1.0F, -1.0F, -5.25F, 2.0F, 2.0F, 1.0F),
                PartPose.offset(0.0F, SLIDER_TOP_Y, 0.0F));
        body.addOrReplaceChild("handle", CubeListBuilder.create()
                .texOffs(44, 24)
                .addBox(-2.0F, -9.0F, -1.5F, 4.0F, 2.0F, 2.0F),
                PartPose.ZERO);
        return LayerDefinition.create(mesh, 64, 64);
    }

    /**
     * @param open 0 = fully zipped, 1 = fully open.
     */
    public void setupOpen(float open) {
        flapLeft.x = -open * FLAP_SEPARATION;
        flapRight.x = open * FLAP_SEPARATION;
        flapLeft.zRot = open * 0.10F;
        flapRight.zRot = -open * 0.10F;
        slider.y = SLIDER_TOP_Y + open * SLIDER_TRAVEL;
    }

    public void render(PoseStack poseStack, MultiBufferSource buffers, int packedLight, float open) {
        setupOpen(open);
        VertexConsumer consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        root.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
    }
}
