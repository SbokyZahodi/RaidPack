package com.example.examplemod.ai.mutant.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.mutant.MutantContent;
import com.example.examplemod.ai.mutant.MutantEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class MutantRenderer extends EntityRenderer<MutantEntity> {
    public MutantRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = .5F; }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        MutantContent.KINDS.forEach(kind -> event.registerEntityRenderer(kind.type().get(), MutantRenderer::new));
    }
    @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> MutantModel.invalidateAll());
    }
    @Override public ResourceLocation getTextureLocation(MutantEntity entity) {
        return new ResourceLocation("projecty_mutants", "textures/boar/boar.png");
    }
    @Override public void render(MutantEntity entity, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        if (entity.hasCorpse()) return; // the ragdoll corpse took over the body
        var kind = MutantContent.kind(entity.getType());
        shadowRadius = kind.width() * .5F;
        MutantModel model = MutantModel.obtain(kind.id());
        // Looped states share one global clock so every entity of a kind reuses one skinned pose per frame.
        float sharedTime = (float) (((entity.level().getGameTime() & 0x3FFFFFL) + partial) * .05);
        float time = sharedTime;
        String state = "idle"; boolean loop = true;
        if (entity.deathTime > 0) { state = "death"; time = (entity.deathTime + partial) / 20F; loop = false; }
        else if (entity.tickCount - entity.attackAnimationTick < 20) {
            state = "attack"; time = (entity.tickCount - entity.attackAnimationTick + partial) / 20F; loop = false;
        } else if (entity.walkAnimation.speed(partial) > .015F) state = "walk";
        if (!loop && model.clips.containsKey(state)) {
            var clip = model.clips.get(state);
            time *= (clip.frames() - 1) * clip.rate();
        }
        model.pose(state, time, loop);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot)));
        float scale = kind.height() / (model.maxY - model.minY);
        pose.scale(scale, scale, scale); pose.translate(0, -model.minY, 0);
        if (entity.deathTime > 0 && !model.clips.containsKey("death"))
            pose.mulPose(Axis.ZP.rotationDegrees(Math.min(90, (entity.deathTime + partial) * 4.5F)));
        int overlay = OverlayTexture.pack(0, entity.hurtTime > 0 || entity.deathTime > 0);
        model.render(pose, buffers, light, overlay);
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }
}
