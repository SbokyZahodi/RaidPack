package com.example.examplemod.ai.mutant.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.mutant.MutantContent;
import com.example.examplemod.ai.mutant.MutantEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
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
    /** getTextureLocation is unused (meshes carry their own textures); a shared constant avoids per-frame allocation. */
    private static final ResourceLocation FALLBACK_TEXTURE =
            new ResourceLocation("projecty_mutants", "textures/boar/boar.png");
    /** Beyond this the animation updates at 15 Hz, beyond FAR at 10 Hz; the mesh still renders every frame. */
    private static final double LOD_MID_SQR = 24 * 24;
    private static final double LOD_FAR_SQR = 48 * 48;

    public MutantRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = .5F; }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        MutantContent.KINDS.forEach(kind -> event.registerEntityRenderer(kind.type().get(), MutantRenderer::new));
    }
    @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> {
            MutantModel.invalidateAll();
        });
    }
    @Override public ResourceLocation getTextureLocation(MutantEntity entity) {
        return FALLBACK_TEXTURE;
    }
    @Override public void render(MutantEntity entity, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        if (entity.hasCorpse()) return; // the ragdoll corpse took over the body
        if (entity.isInvisible()) return; // bloodsucker stalk: no body, no shadow, no skinning cost
        var kind = MutantContent.kind(entity.getType());
        shadowRadius = kind.width() * .5F;
        MutantModel model = MutantModel.obtain(kind.id());
        float time;
        String state = "idle"; boolean loop = true;
        if (entity.deathTime > 0) { state = "death"; time = (entity.deathTime + partial) / 20F; loop = false; }
        else if (entity.tickCount - entity.attackAnimationTick < 20) {
            state = "attack"; time = (entity.tickCount - entity.attackAnimationTick + partial) / 20F; loop = false;
        } else if (entity.walkAnimation.speed(partial) > .015F) {
            state = "walk";
            time = entity.walkAnimation.position(partial) * .25F;
        } else {
            time = (entity.tickCount + partial) * .05F;
        }
        if (!loop && model.clips.containsKey(state)) {
            var clip = model.clips.get(state);
            time *= (clip.frames() - 1) * clip.rate();
        }
        float[][] looped = null;
        if (loop) {
            looped = model.loopPose(state, time, quantHz(entity));
        } else {
            model.oneShot(state, time);
        }
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot)));
        float scale = kind.height() / (model.groundMaxY - model.groundMinY);
        pose.scale(scale, scale, scale); pose.translate(0, -model.groundMinY, 0);
        if (entity.deathTime > 0 && !model.clips.containsKey("death"))
            pose.mulPose(Axis.ZP.rotationDegrees(Math.min(90, (entity.deathTime + partial) * 4.5F)));
        int overlay = OverlayTexture.pack(0, entity.hurtTime > 0 || entity.deathTime > 0);
        if (looped != null) model.renderSnapshot(pose, buffers, light, overlay, looped);
        else model.render(pose, buffers, light, overlay);
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }

    /** Animation update rate by camera distance: full 30 Hz near, coarser far. */
    private static float quantHz(MutantEntity entity) {
        try {
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            var at = camera.getPosition();
            double dx = entity.getX() - at.x, dy = entity.getY() - at.y, dz = entity.getZ() - at.z;
            double distSqr = dx * dx + dy * dy + dz * dz;
            if (distSqr > LOD_FAR_SQR) return 10;
            if (distSqr > LOD_MID_SQR) return 15;
        } catch (RuntimeException ignored) {
            // Camera unavailable (tests, early init): fall back to full rate.
        }
        return 30;
    }
}
