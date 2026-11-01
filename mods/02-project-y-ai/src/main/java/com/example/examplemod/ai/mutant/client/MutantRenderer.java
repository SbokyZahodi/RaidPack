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
            "chimera", 18F,
            "pseudogigant", 12F,
            "tushkan", 2.5F,
            "cat", 4F
    );
    /** Full source run loops can contain several strides (notably flesh and the apexes). */
    private static final Map<String, Float> RUN_STRIDE = Map.of(
            "boar", 4F, "flesh", 18F, "dog", 3.2F, "pseudodog", 3.5F,
            "snork", 4.5F, "chimera", 20F,
            "pseudogigant", 24F, "tushkan", 1.8F, "cat", 3.5F);

    public MutantRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = .5F; }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        MutantContent.KINDS.forEach(kind -> event.registerEntityRenderer(kind.type().get(), MutantRenderer::new));
    }
    @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> {
            MutantModel.invalidateAll();
            MutantCorpseRenderer.invalidateAll();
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
        // Fur tufts do not read at shadow-map resolution; skipping them halves
        // the shadow-pass skin cost for a mutant standing in the light.
        boolean details = distSqr <= LOD_MID_SQR
                && !com.example.examplemod.compat.oculus.ShadowPassState.active();
        shadowRadius = distSqr > LOD_FAR_SQR ? 0 : kind.width() * .5F;
        MutantModel model = MutantModel.obtain(kind.id());
        float speed = entity.motionSpeed(partial);
        boolean moving = entity.strideMoving() ? speed > .004F : speed > .014F;
        boolean running = entity.strideRunning()
                ? moving && (entity.isRunning() || speed > .10F)
                : moving && (entity.isRunning() || speed > .19F);
        entity.setStride(moving, running);
        float time;
        String state = "idle"; boolean loop = true;
        if (entity.deathTime > 0) { state = "death"; time = (entity.deathTime + partial) / 20F; loop = false; }
        else if (entity.tickCount - entity.attackAnimationTick < 20) {
            state = moving && model.clips.containsKey("attack_move") ? "attack_move" : "attack";
            time = (entity.tickCount - entity.attackAnimationTick + partial) / 20F; loop = false;
        } else if (moving) {
            state = running && model.clips.containsKey("run") ? "run" : "walk";
            time = locomotionTime(entity, model, kind.id(), state, partial);
            entity.noteGait(state);
        } else {
            time = (entity.tickCount + partial) * .05F;
            entity.noteGait("idle");
        }
        float hz = quantHz(distSqr);
        if (!loop && model.clips.containsKey(state)) {
            var clip = model.clips.get(state);
            time *= (clip.frames() - 1) * clip.rate();
        }
        pose.pushPose();
        float bodyYaw = entity.hasMotionYaw()
                ? entity.motionYaw(partial)
                : Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot);
        pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        float scale = kind.height() / (model.groundMaxY - model.groundMinY);
        pose.scale(scale, scale, scale); pose.translate(0, -model.groundMinY, 0);
        if (entity.deathTime > 0 && !model.clips.containsKey("death"))
            pose.mulPose(Axis.ZP.rotationDegrees(Math.min(90, (entity.deathTime + partial) * 4.5F)));
        int overlay = OverlayTexture.NO_OVERLAY;
        float blend = entity.gaitBlend(partial);
        boolean crossfade = loop && details && blend < .999F && !entity.gaitFrom().equals(state);
        if (crossfade) {
            float fromTime = locomotionTime(entity, model, kind.id(), entity.gaitFrom(), partial);
            model.poseBlend(entity.gaitFrom(), fromTime, state, time, blend);
            model.renderSnapshot(pose, buffers, light, overlay, model.workingPosed(), true);
        } else if (loop) {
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
                    MutantModel.poseKey(state, snapped, hz), details, -1)) {
                model.renderSnapshot(pose, buffers, light, overlay, model.workingPosed(), details);
            }
        }
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }

    private static float locomotionTime(MutantEntity entity, MutantModel model, String kind, String state, float partial) {
        var clip = model.clips.getOrDefault(state, model.clips.get("idle"));
        if (clip == null || "idle".equals(state) || !model.clips.containsKey(state)) {
            return (entity.tickCount + partial) * .05F;
        }
        float stride = ("run".equals(state) ? RUN_STRIDE : WALK_STRIDE).getOrDefault(kind, 2F);
        if ("snork".equals(kind)) {
            // Baked contacts cover this distance during 62% of the cycle.
            // Apply the actual model scale so planted hands/feet do not skate.
            stride = ("run".equals(state) ? .65F : .48F) / .62F
                    * MutantContent.kind(entity.getType()).height() / (model.groundMaxY - model.groundMinY);
        } else if ("krovosos".equals(kind)) {
            // Source toe contacts move about .058/.11 model units per frame.
            // A full 31-frame loop covers 1.8/3.4 units before entity scaling.
            stride = ("run".equals(state) ? 3.4F : 1.8F)
                    * MutantContent.kind(entity.getType()).height() / (model.groundMaxY - model.groundMinY);
        }
        return entity.travel(partial) * clip.frames() * clip.rate() / stride;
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
