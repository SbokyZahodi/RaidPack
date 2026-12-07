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
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.event.TickEvent;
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
    private static final float ATTACK_BLEND_TICKS = 3F;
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
        String gait = !moving ? "idle" : running && model.clips.containsKey("run") ? "run" : "walk";
        float gaitTime = locomotionTime(entity, model, gait, partial);
        entity.noteGait(gait);
        String state = gait;
        float time = gaitTime;
        boolean loop = true;
        float attackBlend = 0;
        var attack = entity.activeAttack();
        if (entity.deathTime > 0) {
            state = "death";
            var clip = model.clips.get(state);
            time = (entity.deathTime + partial) / 20F;
            if (clip != null) time *= (clip.frames() - 1) * clip.rate();
            loop = false;
        } else if (attack != null && model.clips.containsKey(attack.clip())) {
            var timing = attack.timing(kind.id());
            float age = entity.attackAge() + partial;
            if (age < timing.durationTicks()) {
                state = attack.clip();
                time = age * timing.speed() / 20F;
                loop = false;
                attackBlend = Math.min(1F, Math.min(age, timing.durationTicks() - age) / ATTACK_BLEND_TICKS);
            }
        }
        float hz = quantHz(distSqr);
        pose.pushPose();
        float bodyYaw = entity.hasMotionYaw()
                ? entity.motionYaw(partial)
                : Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot);
        bodyYaw = Mth.rotLerp(attackBlend, bodyYaw, Mth.rotLerp(partial, entity.yRotO, entity.getYRot()));
        pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        // MCSA sources are modelled in blocks (the StalCraft 2019 player mesh is
        // 1.95 units tall), so the body is drawn 1:1. The hitbox only drives
        // collisions and must not stretch the mesh.
        pose.translate(0, -model.groundMinY, 0);
        if (entity.deathTime > 0 && !model.clips.containsKey("death"))
            pose.mulPose(Axis.ZP.rotationDegrees(Math.min(90, (entity.deathTime + partial) * 4.5F)));
        int overlay = OverlayTexture.NO_OVERLAY;
        float blend = entity.gaitBlend(partial);
        boolean crossfade = loop && details && blend < .999F && !entity.gaitFrom().equals(state);
        if (crossfade) {
            float fromTime = locomotionTime(entity, model, entity.gaitFrom(), partial);
            model.poseBlend(entity.gaitFrom(), fromTime, state, time, true, blend);
            model.renderSnapshot(pose, buffers, light, overlay, model.workingPosed(), true);
        } else if (loop) {
            if (details) {
                model.pose(state, time, true);
                model.renderSnapshot(pose, buffers, light, overlay, model.workingPosed(), true);
            } else if (!model.drawLooped(pose, light, overlay, state, time, hz, false)) {
                model.renderSnapshot(pose, buffers, light, overlay, model.loopPose(state, time, hz), false);
            }
        } else if (entity.deathTime == 0 && attackBlend < 1F) {
            model.poseBlend(gait, gaitTime, state, time, false, attackBlend);
            model.renderSnapshot(pose, buffers, light, overlay, model.workingPosed(), details);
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

    private static float locomotionTime(MutantEntity entity, MutantModel model, String state, float partial) {
        var clip = model.clips.getOrDefault(state, model.clips.get("idle"));
        if (clip == null || "idle".equals(state) || !model.clips.containsKey(state)) {
            return (entity.tickCount + partial) * .05F;
        }
        // Import-time source contacts give travel per entire clip, including
        // multi-step loops. Model units are blocks and the mesh is drawn 1:1,
        // so the authored travel applies unchanged.
        float stride = "run".equals(state) ? model.runStride : model.walkStride;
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

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
    public static final class Lifecycle {
        @SubscribeEvent public static void endFrame(TickEvent.RenderTickEvent event) {
            if (event.phase == TickEvent.Phase.END) MutantModel.trimIdleCorpsePackets();
        }

        @SubscribeEvent public static void logout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
            MutantModel.invalidateAll();
            MutantCorpseRenderer.invalidateAll();
        }
    }
}
