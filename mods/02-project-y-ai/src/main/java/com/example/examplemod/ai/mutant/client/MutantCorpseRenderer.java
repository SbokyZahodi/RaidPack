package com.example.examplemod.ai.mutant.client;

import com.example.examplemod.ai.corpse.MutantCorpseEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Imported mesh skinned exclusively from the server's articulated skeleton frame. */
public final class MutantCorpseRenderer extends EntityRenderer<MutantCorpseEntity> {
    public MutantCorpseRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = .5F; }
    @Override public ResourceLocation getTextureLocation(MutantCorpseEntity entity) {
        return new ResourceLocation("projecty_mutants", "textures/boar/boar.png");
    }
    @Override public void render(MutantCorpseEntity entity, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        var frame = entity.interpolatedPose(partial);
        if (frame == null) return;
        MutantModel model = MutantModel.obtain(entity.getKind());
        float scale = entity.corpseScale();
        model.skinCorpse(frame, scale);
        var origin = entity.renderOrigin(partial);
        pose.pushPose();
        pose.translate(origin.x, origin.y, origin.z);
        pose.scale(scale, scale, scale);
        model.render(pose, buffers, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }
}
