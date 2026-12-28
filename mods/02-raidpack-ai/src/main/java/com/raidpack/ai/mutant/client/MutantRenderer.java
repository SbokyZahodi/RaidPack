package com.raidpack.ai.mutant.client;

import com.raidpack.ExampleMod;
import com.raidpack.ai.compat.render.MutantBufferCompat;
import com.raidpack.ai.mutant.BloodsuckerRules;
import com.raidpack.ai.mutant.ChimeraRules;
import com.raidpack.ai.mutant.MutantContent;
import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.ai.mutant.PackMutantRules;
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
    private static final double SHADOW_FAR_SQR = 32 * 32;
    private static final double MAIN_FAR_SQR = 96 * 96;
    private static final float ATTACK_BLEND_TICKS = 3F;
    public MutantRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = .5F; }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        MutantContent.KINDS.forEach(kind -> event.registerEntityRenderer(kind.type().get(), MutantRenderer::new));
    }
    @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> {
            MutantModel.invalidateAll();
            MutantCorpseRenderer.invalidateAll();
            BloodsuckerCloakRenderer.invalidateAll();
        });
    }
    @Override public ResourceLocation getTextureLocation(MutantEntity entity) {
        return FALLBACK_TEXTURE;
    }
    @Override public void render(MutantEntity entity, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        if (entity.hasCorpse()) return;
        var kind = MutantContent.kind(entity.getType());
        boolean bloodsucker = "krovosos".equals(kind.id());
        boolean chimera = "chimera".equals(kind.id());
        boolean snork = "snork".equals(kind.id());
        boolean leapAnimated = chimera || snork;
        if (!bloodsucker && entity.isInvisible()) return;
        double distSqr = distSqr(entity);
        boolean shadowPass = com.raidpack.compat.oculus.ShadowPassState.active();
        if (distSqr > (shadowPass ? SHADOW_FAR_SQR : MAIN_FAR_SQR)) return;
        float cloak = bloodsucker && entity.deathTime == 0 ? entity.cloakAmount(partial) : 0.0F;
        float glitch = bloodsucker && entity.deathTime == 0 ? entity.cloakGlitch(partial) : 0.0F;
        boolean fullyInvisible = bloodsucker && entity.deathTime == 0 && BloodsuckerRules.isFullyInvisible(cloak, glitch);
        if (bloodsucker && shadowPass && (fullyInvisible || !BloodsuckerRules.castsShadow(cloak))) return;
        boolean transitioning = bloodsucker && entity.deathTime == 0 && BloodsuckerRules.isTransitioning(cloak, glitch);
        // Fur tufts do not read at shadow-map resolution or at range; skipping them
        // halves the shadow-pass skin cost without quantizing the animation itself.
        boolean fur = distSqr <= LOD_MID_SQR && !shadowPass;
        boolean smooth = distSqr <= LOD_FAR_SQR;
        shadowRadius = (distSqr > LOD_FAR_SQR || fullyInvisible) ? 0
                : kind.width() * .5F * (bloodsucker ? BloodsuckerRules.shadowScale(cloak) : 1.0F);
        MutantModel model = MutantModel.obtain(kind.id());
        entity.advanceLocomotion(model.walkClipSpeed, model.walkDuration, model.runClipSpeed, model.runDuration);
        float speed = entity.motionSpeed(partial);
        float strideSpeed = entity.effectiveMotionSpeed(partial);
        boolean moving = entity.strideMoving() ? strideSpeed > .003F : strideSpeed > .008F;
        boolean running = entity.strideRunning()
                ? moving && (entity.isRunning() && speed > .008F || speed > .12F)
                : moving && (entity.isRunning() && speed > .014F || speed > .17F);
        entity.setStride(moving, running);
        String gait = !moving ? "idle" : running && model.clips.containsKey("run") ? "run" : "walk";
        float gaitTime = locomotionTime(entity, model, gait, partial);
        entity.noteGait(gait);
        // Fully cloaked bloodsuckers are 100% invisible (zero pixels, zero shadows, zero particles).
        if (fullyInvisible) {
            if (!shadowPass && entity.consumeWakeCapture() && BloodsuckerCloakRenderer.isReady()) {
                float wakeYaw = entity.hasMotionYaw()
                        ? entity.motionYaw(partial)
                        : Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot);
                model.pose(gait, gaitTime, true);
                BloodsuckerCloakRenderer.captureWakeOnly(entity, model, partial, wakeYaw);
            }
            return;
        }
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
        } else if (attack != null) {
            String clipName = model.clips.containsKey(attack.clip()) ? attack.clip()
                    : (attack == com.raidpack.ai.mutant.MutantAttack.MELEE_MOVE && model.clips.containsKey("attack")
                    ? "attack" : null);
            if (clipName != null) {
                var timing = attack.timing(kind.id());
                float age = entity.clientAttackAge(partial);
                if (age < timing.durationTicks()) {
                    state = clipName;
                    time = age * timing.speed() / 20F;
                    loop = false;
                    attackBlend = Math.min(1F, Math.min(age, timing.durationTicks() - age) / ATTACK_BLEND_TICKS);
                }
            }
        }
        float hz = quantHz(distSqr);
        float bodyYaw = entity.hasMotionYaw()
                ? entity.motionYaw(partial)
                : Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot);
        bodyYaw = Mth.rotLerp(attackBlend, bodyYaw, Mth.rotLerp(partial, entity.yRotO, entity.getYRot()));
        float blend = entity.gaitBlend(partial);
        boolean crossfade = loop && smooth && blend < .999F && !entity.gaitFrom().equals(state);

        // During cloak-in / ambush-reveal / gunfire disruption: dissolve solid triangles inside
        // the native entity pass (full Hysteria/Oculus lighting & fog), and overlay only the brief
        // optical-refraction frontier in CompletedWorldRender.
        if (transitioning) {
            poseForCloak(entity, model, gait, gaitTime, state, time, loop, attackBlend, blend, crossfade, partial);
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
            pose.translate(0, -model.groundMinY, 0);
            float dissolveDir = entity.cloakState() == BloodsuckerRules.CLOAK_AMBUSH ? -1.0F : 1.0F;
            float timeSeconds = (entity.tickCount + partial) * 0.05F;
            model.renderDissolvedSnapshot(pose, buffers, light, OverlayTexture.NO_OVERLAY,
                    model.workingPosed(), fur, cloak, dissolveDir, glitch, timeSeconds);
            pose.popPose();
            if (!shadowPass && BloodsuckerCloakRenderer.isReady()) {
                BloodsuckerCloakRenderer.enqueue(entity, model, partial, bodyYaw, cloak, glitch,
                        distSqr, entity.consumeWakeCapture());
            }
            return;
        }

        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        // MCSA sources are modelled in blocks (the StalCraft 2019 player mesh is
        // 1.95 units tall), so the body is drawn 1:1. The hitbox only drives
        // collisions and must not stretch the mesh.
        pose.translate(0, -model.groundMinY, 0);
        if (leapAnimated && entity.deathTime == 0) {
            float chPitch = entity.chimeraPitch(partial);
            float chRoll = entity.chimeraRoll(partial);
            if (Math.abs(chPitch) + Math.abs(chRoll) > 0.05F) {
                float pivotY = snork ? 0.45F : 0.65F;
                pose.translate(0.0F, pivotY, 0.0F);
                if (Math.abs(chPitch) > 0.05F) pose.mulPose(Axis.XP.rotationDegrees(chPitch));
                if (Math.abs(chRoll) > 0.05F) pose.mulPose(Axis.ZP.rotationDegrees(chRoll));
                pose.translate(0.0F, -pivotY, 0.0F);
            }
        }
        if (entity.deathTime > 0 && !model.clips.containsKey("death"))
            pose.mulPose(Axis.ZP.rotationDegrees(Math.min(90, (entity.deathTime + partial) * 4.5F)));
        int overlay = OverlayTexture.NO_OVERLAY;
        boolean wakeCaptured = false;
        float chSpecialW = leapAnimated && entity.deathTime == 0 && attack == null
                ? entity.chimeraSpecialWeight(partial) : 0.0F;
        if (chSpecialW > 0.005F) {
            renderLeapSpecialPose(entity, model, snork, gait, gaitTime, chSpecialW, partial);
            model.renderSnapshot(pose, buffers, light, overlay, model.workingPosed(), fur);
            wakeCaptured = true;
        } else if (crossfade) {
            float fromTime = locomotionTime(entity, model, entity.gaitFrom(), partial);
            model.poseBlend(entity.gaitFrom(), fromTime, state, time, true, blend);
            model.renderSnapshot(pose, buffers, light, overlay, model.workingPosed(), fur);
            wakeCaptured = true;
        } else if (loop) {
            if (smooth || shadowPass) {
                model.pose(state, time, true);
                model.renderSnapshot(pose, buffers, light, overlay, model.workingPosed(), fur);
                wakeCaptured = true;
            } else if (!model.drawLooped(pose, light, overlay, state, time, hz, false)) {
                model.pose(state, time, true);
                model.renderSnapshot(pose, buffers, light, overlay, model.workingPosed(), false);
                wakeCaptured = true;
            }
        } else if (entity.deathTime == 0 && attackBlend < 1F) {
            model.poseBlend(gait, gaitTime, state, time, false, attackBlend);
            model.renderSnapshot(pose, buffers, light, overlay, model.workingPosed(), fur);
            wakeCaptured = true;
        } else {
            model.oneShot(state, time);
            wakeCaptured = true;
            if (smooth || shadowPass || !model.drawPosed(pose, light, overlay, model.workingPosed(),
                    MutantModel.poseKey(state, time, hz), fur, -1)) {
                model.renderSnapshot(pose, buffers, light, overlay, model.workingPosed(), fur);
            }
        }
        if (bloodsucker && !shadowPass && entity.deathTime == 0 && entity.consumeWakeCapture()
                && BloodsuckerCloakRenderer.isReady()) {
            if (!wakeCaptured) {
                poseForCloak(entity, model, gait, gaitTime, state, time, loop, attackBlend, blend, crossfade, partial);
            }
            BloodsuckerCloakRenderer.captureWakeOnly(entity, model, partial, bodyYaw);
        }
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }

    private static void renderLeapSpecialPose(MutantEntity entity, MutantModel model, boolean snork,
                                              String gait, float gaitTime, float specialWeight, float partial) {
        byte poseCode = entity.chimeraClientPose();
        float age = entity.chimeraPoseAge(partial);
        String specialClip;
        float specialTime;
        if (!snork && poseCode == ChimeraRules.POSE_COIL) {
            specialClip = "attack";
            specialTime = ChimeraRules.coilClipTime(age);
        } else if (poseCode == ChimeraRules.POSE_LEAP) {
            specialClip = snork ? "attack_move" : "attack";
            specialTime = snork
                    ? PackMutantRules.snorkLeapClipTime(age, entity.chimeraClientVy())
                    : ChimeraRules.leapClipTime(age, entity.chimeraClientVy());
        } else if (poseCode == ChimeraRules.POSE_LAND) {
            specialClip = snork ? "attack_move" : "attack";
            specialTime = snork
                    ? PackMutantRules.snorkLandClipTime(age)
                    : ChimeraRules.landClipTime(age);
        } else {
            specialClip = entity.chimeraLastSpecialClip();
            specialTime = entity.chimeraLastSpecialTime();
        }
        float crossWeight = entity.chimeraCrossWeight(partial);
        if (!snork && crossWeight < 0.995F && entity.chimeraClientPrevPose() == ChimeraRules.POSE_COIL
                && poseCode == ChimeraRules.POSE_LEAP) {
            model.poseBlend("attack", ChimeraRules.COIL_END_SEC, "attack", specialTime, false, crossWeight);
        } else if (specialWeight < 0.995F) {
            model.poseBlend(gait, gaitTime, specialClip, specialTime, false, specialWeight);
        } else {
            model.oneShot(specialClip, specialTime);
        }
    }

    private static void poseForCloak(MutantEntity entity, MutantModel model, String gait, float gaitTime,
                                     String state, float time, boolean loop, float attackBlend,
                                     float blend, boolean crossfade, float partial) {
        if (crossfade) {
            float fromTime = locomotionTime(entity, model, entity.gaitFrom(), partial);
            model.poseBlend(entity.gaitFrom(), fromTime, state, time, true, blend);
        } else if (loop) {
            model.pose(state, time, true);
        } else if (entity.deathTime == 0 && attackBlend < 1F) {
            model.poseBlend(gait, gaitTime, state, time, false, attackBlend);
        } else {
            model.oneShot(state, time);
        }
    }

    private static float locomotionTime(MutantEntity entity, MutantModel model, String state, float partial) {
        if ("idle".equals(state) || !model.clips.containsKey(state)) {
            return (entity.tickCount + partial) * .05F;
        }
        return "run".equals(state) ? entity.runTime(partial) : entity.walkTime(partial);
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

    /** Animation update rate for distant vanilla GPU-cached poses; nearby and shader paths use exact render time. */
    static float quantHz(double distSqr) {
        return 24;
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
    public static final class Lifecycle {
        @SubscribeEvent public static void endFrame(TickEvent.RenderTickEvent event) {
            if (event.phase == TickEvent.Phase.END) MutantModel.trimIdleCorpsePackets();
        }

        @SubscribeEvent public static void logout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
            MutantModel.invalidateAll();
            MutantCorpseRenderer.invalidateAll();
            BloodsuckerCloakRenderer.invalidateAll();
        }
    }
}
