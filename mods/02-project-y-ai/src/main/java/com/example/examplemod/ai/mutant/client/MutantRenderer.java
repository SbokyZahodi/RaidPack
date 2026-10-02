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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import java.util.Map;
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
    /** Beyond this the animation updates less often and fur is dropped. */
    static final double LOD_MID_SQR = 24 * 24;
    static final double LOD_FAR_SQR = 48 * 48;
    /** Meters covered by one full walk clip, including clips with several repeated steps. */
    private static final Map<String, Float> WALK_STRIDE = Map.of(
            "boar", 8F,
            "flesh", 8F,
            "dog", 5F,
            "pseudodog", 5.5F,
            "snork", 5F,
            "krovosos", 5.5F,
            "chimera", 18F,
            "pseudogigant", 12F,
            "tushkan", 2.5F,
            "cat", 4F
    );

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
        if (entity.hasCorpse()) return;
        if (entity.isInvisible()) return;
        var kind = MutantContent.kind(entity.getType());
        double distSqr = distSqr(entity);
        boolean details = distSqr <= LOD_MID_SQR;
        shadowRadius = distSqr > LOD_FAR_SQR ? 0 : kind.width() * .5F;
        MutantModel model = MutantModel.obtain(kind.id());
        float time;
        String state = "idle"; boolean loop = true;
        if (entity.deathTime > 0) { state = "death"; time = (entity.deathTime + partial) / 20F; loop = false; }
        else if (entity.tickCount - entity.attackAnimationTick < 20) {
            state = "attack"; time = (entity.tickCount - entity.attackAnimationTick + partial) / 20F; loop = false;
        } else if (entity.walkAnimation.speed(partial) > .015F) {
            state = "walk";
            var walk = model.clips.getOrDefault("walk", model.clips.get("idle"));
            // Vanilla walkAnimation advances about four units per block travelled.
            // Convert it to distance before mapping distance onto the baked clip.
            time = entity.walkAnimation.position(partial) * walk.frames() * walk.rate()
                    / (4F * WALK_STRIDE.getOrDefault(kind.id(), 2F));
        } else {
            time = (entity.tickCount + partial) * .05F;
        }
        float hz = quantHz(distSqr);
        if (!loop && model.clips.containsKey(state)) {
            var clip = model.clips.get(state);
            time *= (clip.frames() - 1) * clip.rate();
        }
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot)));
        float scale = kind.height() / (model.groundMaxY - model.groundMinY);
        pose.scale(scale, scale, scale); pose.translate(0, -model.groundMinY, 0);
        if (entity.deathTime > 0 && !model.clips.containsKey("death"))
            pose.mulPose(Axis.ZP.rotationDegrees(Math.min(90, (entity.deathTime + partial) * 4.5F)));
        int overlay = OverlayTexture.pack(0, entity.hurtTime > 0 || entity.deathTime > 0);
        if (loop) {
            if (details) {
                model.pose(state, time, true);
                model.renderSnapshot(pose, buffers, light, overlay, model.workingPosed(), true);
            } else if (!model.drawLooped(pose, light, overlay, state, time, hz, false)) {
                model.renderSnapshot(pose, buffers, light, overlay, model.loopPose(state, time, hz), false);
            }
        } else {
            float snapped = details ? time : Math.round(time * hz) / hz;
            model.oneShot(state, snapped);
            if (details || !model.drawPosed(pose, light, overlay, model.workingPosed(),
                    MutantModel.poseKey(state, snapped, hz), details)) {
                model.renderSnapshot(pose, buffers, light, overlay, model.workingPosed(), details);
            }
        }
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }

    static double distSqr(Entity entity) {
        try {
            Vec3 at = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double dx = entity.getX() - at.x, dy = entity.getY() - at.y, dz = entity.getZ() - at.z;
            return dx * dx + dy * dy + dz * dz;
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    /** Animation update rate for distant cached poses; nearby poses use exact render time. */
    static float quantHz(double distSqr) {
        if (distSqr > LOD_FAR_SQR) return 10;
        return 15;
    }
}
