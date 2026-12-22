package com.raidpack.client.roaming;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.raidpack.anomalies.roaming.KatunBehavior;
import com.raidpack.anomalies.roaming.RoamingAnomalyPhysics;
import com.raidpack.anomalies.roaming.RoamingAnomalyType;
import com.raidpack.anomalies.roaming.RoamingEventKind;
import com.raidpack.anomalies.roaming.RoamingPhase;
import com.raidpack.client.AnomalyBoltMesh;
import com.raidpack.client.AnomalyLightEmitter;
import com.raidpack.client.AnomalyPresentation;
import com.raidpack.client.AnomalyRenderBudget;
import com.raidpack.client.AnomalyRenderTypes;
import com.raidpack.client.AnomalyRenderView;
import com.raidpack.client.AnomalyVolumeParams;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Client presentation for Катун (Katun — Gravitational Bubble):
 * <ul>
 *   <li>Real GPU world-space gravitational air lensing ({@code VolumeKind == 7}) that bends the world behind it.</li>
 *   <li>Visible ground-compression cushion & crushed-turf dust wake beneath its rolling path.</li>
 *   <li>Swirling orbiting gravel, pebbles, dried leaves, and taut air-shear ribbons.</li>
 *   <li>Unmistakable phase silhouettes: tight inward compression + leading aim cue during TELEGRAPH,
 *       fast rolling streaks & shockwave wall-normal sprays on BOUNCE, and visibly dimmed/collapsed
 *       lensing with gently settling debris during safe COOLDOWN.</li>
 * </ul>
 */
public final class KatunVisual implements RoamingVisualRenderer {
    private static final int KATUN_VOLUME_KIND = 7;
    private static final AnomalyVolumeParams.Shape SPHERE_SHAPE =
            new AnomalyVolumeParams.Shape(1.0F, 1.0F, 1.0F, 0.0F, true);

    private static final List<Vec3> SCRATCH_PATH = new ArrayList<>(16);

    @Override
    public RoamingAnomalyType type() {
        return RoamingAnomalyType.KATUN;
    }

    @Override
    public boolean hasVolume(RoamingAnomalyClientStore.ClientRoamingState state) {
        if (state.phase() == RoamingPhase.COOLDOWN) {
            return state.secondaryMetric() > 0.65F || state.intensity() > 0.10F;
        }
        return true;
    }

    @Override
    public void renderVolume(RoamingAnomalyClientStore.ClientRoamingState state,
                             MultiBufferSource.BufferSource buffers, PoseStack poses,
                             Vec3 camera, double time, float partial, float fade) {
        Vec3 pos = state.lerpPos(partial);
        double dist = pos.distanceTo(camera);
        float intensity = state.lerpIntensity(partial);
        float sec = state.lerpSecondary(partial);
        RoamingPhase phase = state.phase();
        double secTime = time / 20.0D;

        float radius = state.radius();
        float scaleXZ = radius * 1.12F;
        float scaleY = radius * 1.04F;
        float strength;
        float chromatic;
        float density;

        switch (phase) {
            case TELEGRAPH -> {
                // Air compresses tightly inward before the surge.
                float squeeze = 1.0F - 0.28F * sec;
                float pulse = 1.0F + 0.05F * (float) Math.sin(secTime * 22.0D);
                scaleXZ = radius * 1.14F * squeeze * pulse;
                scaleY = radius * 1.08F * squeeze * pulse;
                strength = 0.78F + 0.52F * sec;
                chromatic = 0.34F + 0.36F * sec;
                density = 0.64F + 0.24F * sec;
            }
            case HUNT -> {
                float bounceBoost = sec;
                float ripple = 1.0F + 0.06F * (float) Math.sin(secTime * 16.0D + state.id());
                scaleXZ = radius * (1.16F + 0.14F * bounceBoost) * ripple;
                scaleY = radius * (0.98F - 0.08F * bounceBoost) * ripple;
                strength = 1.02F + 0.38F * bounceBoost;
                chromatic = 0.44F + 0.34F * bounceBoost;
                density = 0.70F + 0.18F * bounceBoost;
            }
            case STRIKE, SEARCH -> {
                scaleXZ = radius * (1.10F + 0.12F * sec);
                scaleY = radius * 1.02F;
                strength = 0.68F + 0.32F * sec;
                chromatic = 0.30F + 0.24F * sec;
                density = 0.52F + 0.16F * sec;
            }
            case COOLDOWN -> {
                // Lensing collapses during safe window and smoothly reinflates near wake-up.
                float wake = sec > 0.65F ? (sec - 0.65F) / 0.35F : 0.0F;
                float quiet = Math.max(wake * wake, (intensity - 0.08F) * 2.5F);
                scaleXZ = radius * (0.88F + 0.22F * quiet);
                scaleY = radius * (0.72F + 0.30F * quiet);
                strength = 0.12F + 0.48F * quiet;
                chromatic = 0.06F + 0.20F * quiet;
                density = 0.10F + 0.44F * quiet;
            }
            default -> {
                float breathe = 1.0F + 0.04F * (float) Math.sin(secTime * 3.6D + (state.seed() & 63L));
                scaleXZ = radius * 1.10F * breathe;
                scaleY = radius * 1.02F * breathe;
                strength = 0.58F + 0.16F * intensity;
                chromatic = 0.24F;
                density = 0.52F;
            }
        }

        int alpha = (int) (235.0F * fade * Mth.clamp(density * 1.35F, 0.0F, 1.0F));
        if (alpha < 6) {
            return;
        }

        float nightBright = 0.78F;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            float day = AnomalyPresentation.daylight(mc.level.getDayTime(), partial);
            nightBright = 0.30F + 0.70F * day;
        }

        Vec3 localCamera = new Vec3(
                (camera.x - pos.x) / scaleXZ,
                (camera.y - pos.y) / scaleY,
                (camera.z - pos.z) / scaleXZ);

        PoseStack modelView = RenderSystem.getModelViewStack();
        poses.pushPose();
        poses.translate(pos.x - camera.x, pos.y - camera.y, pos.z - camera.z);
        poses.scale(scaleXZ, scaleY, scaleXZ);
        modelView.pushPose();
        modelView.last().pose().set(poses.last().pose());
        RenderSystem.applyModelViewMatrix();

        AnomalyRenderTypes.bindCustomVolume(
                KATUN_VOLUME_KIND, SPHERE_SHAPE, localCamera,
                strength, chromatic, density * fade, nightBright);
        int slices = AnomalyRenderBudget.volumeSlices(dist);
        int stacks = AnomalyRenderBudget.volumeStacks(dist);
        AnomalyBoltMesh.drawVolumeEllipsoid(
                buffers.getBuffer(AnomalyRenderTypes.volume()),
                SPHERE_SHAPE, slices, stacks, 224, 238, 246, alpha);
        buffers.endBatch(AnomalyRenderTypes.volume());

        modelView.popPose();
        RenderSystem.applyModelViewMatrix();
        poses.popPose();
    }

    @Override
    public void collectLights(RoamingAnomalyClientStore.ClientRoamingState state,
                              Matrix4f worldView, Vec3 camera, AnomalyRenderView view,
                              double time, float partial, float fade,
                              List<AnomalyLightEmitter.Light> outLights) {
        // Katun is a physical gravitational air lens (not a neon orb): only emit a subtle atmospheric
        // glint during peak inward compression or wall ricochet flash.
        RoamingPhase phase = state.phase();
        float sec = state.lerpSecondary(partial);
        float glint = 0.0F;
        if (phase == RoamingPhase.TELEGRAPH) {
            glint = 0.14F + 0.22F * sec;
        } else if (phase == RoamingPhase.HUNT && sec > 0.10F) {
            glint = 0.36F * sec;
        } else if (phase == RoamingPhase.STRIKE) {
            glint = 0.28F * sec;
        }
        if (glint <= 0.02F) {
            return;
        }
        Vec3 pos = state.lerpPos(partial);
        AnomalyLightEmitter.Spec spec = new AnomalyLightEmitter.Spec(
                0.0D, 5.2F + 2.2F * sec, 0.72F, 0.86F, 0.94F, glint * fade, 0.008F);
        outLights.add(AnomalyLightEmitter.build(
                worldView, pos.x - camera.x, pos.y - camera.y, pos.z - camera.z, spec, sec > 0.5F));
    }

    @Override
    public void renderBody(ClientLevel level, RoamingAnomalyClientStore.ClientRoamingState state,
                           MultiBufferSource.BufferSource buffers, PoseStack poses,
                           Vec3 camera, double time, long tick, float partial, float fade, float daylight) {
        Vec3 pos = state.lerpPos(partial);
        double dist = pos.distanceTo(camera);
        int steps = dist <= 14.0D ? 40 : dist <= 26.0D ? 24 : dist <= 44.0D ? 16 : 8;
        float radius = state.radius();
        float intensity = state.lerpIntensity(partial);
        float sec = state.lerpSecondary(partial);
        RoamingPhase phase = state.phase();
        double secTime = time / 20.0D;

        double groundY = RoamingAnomalyPhysics.sampleGround(level, pos.x, pos.z, pos.y - KatunBehavior.HOVER_HEIGHT);
        double heightAboveGround = Math.max(0.18D, pos.y - groundY);

        // 1. Ground compression cushion & flattened-turf imprint beneath the bubble.
        drawGroundImprint(level, state, buffers, poses, camera, pos, groundY, radius, intensity, sec, phase, secTime, fade, steps);

        // 2. Trail dust/pressure wake along recent rolling path.
        if (steps >= 16 && phase != RoamingPhase.COOLDOWN) {
            drawGroundTrailWake(state, buffers.getBuffer(AnomalyRenderTypes.ribbon()), poses, camera,
                    groundY, radius, intensity, fade);
        }

        // 3. Orbiting debris shards (gravel, pebbles, dried leaves) and swirling air-shear ribbons.
        poses.pushPose();
        poses.translate(pos.x - camera.x, pos.y - camera.y, pos.z - camera.z);
        Matrix4f pose = poses.last().pose();
        Vec3 localCam = camera.subtract(pos);

        VertexConsumer ribbon = buffers.getBuffer(AnomalyRenderTypes.ribbon());
        VertexConsumer energy = buffers.getBuffer(AnomalyRenderTypes.energy());

        drawOrbitingDebris(ribbon, pose, state, radius, heightAboveGround, intensity, sec, phase, secTime, fade, steps);
        drawAirShearRibbons(ribbon, energy, pose, localCam, state, level, pos, radius, intensity, sec, phase, secTime, fade, steps);

        poses.popPose();
    }

    private void drawGroundImprint(ClientLevel level, RoamingAnomalyClientStore.ClientRoamingState state,
                                   MultiBufferSource.BufferSource buffers, PoseStack poses,
                                   Vec3 camera, Vec3 pos, double groundY, float radius,
                                   float intensity, float sec, RoamingPhase phase,
                                   double secTime, float fade, int steps) {
        float active = phase == RoamingPhase.COOLDOWN
                ? (sec > 0.72F ? (sec - 0.72F) / 0.28F * 0.35F : 0.06F)
                : Mth.clamp(0.32F + intensity * 0.72F, 0.25F, 1.0F);
        int haloAlpha = (int) (fade * active * (phase == RoamingPhase.TELEGRAPH ? 78.0F : 58.0F));
        if (haloAlpha <= 2) {
            return;
        }

        poses.pushPose();
        poses.translate(pos.x - camera.x, groundY - camera.y, pos.z - camera.z);
        Matrix4f pose = poses.last().pose();
        Vec3 localCam = new Vec3(camera.x - pos.x, camera.y - groundY, camera.z - pos.z);

        float pulse = 1.0F + 0.08F * (float) Math.sin(secTime * (phase == RoamingPhase.HUNT ? 14.0D : 5.0D));
        float haloRadius = radius * (phase == RoamingPhase.TELEGRAPH ? (1.28F - 0.22F * sec) : 1.24F) * pulse;
        double probe = Math.max(0.65D, haloRadius * 0.65D);
        double eastOff = RoamingAnomalyPhysics.sampleGround(level, pos.x + probe, pos.z, groundY) - groundY;
        double westOff = RoamingAnomalyPhysics.sampleGround(level, pos.x - probe, pos.z, groundY) - groundY;
        double southOff = RoamingAnomalyPhysics.sampleGround(level, pos.x, pos.z + probe, groundY) - groundY;
        double northOff = RoamingAnomalyPhysics.sampleGround(level, pos.x, pos.z - probe, groundY) - groundY;
        double invProbe = 1.0D / probe;
        AnomalyBoltMesh.drawGroundHalo(
                buffers.getBuffer(AnomalyRenderTypes.energy()), pose,
                haloRadius, 174, 200, 210, haloAlpha,
                (dx, dz) -> {
                    double ox = dx >= 0.0D ? eastOff * (dx * invProbe) : westOff * (-dx * invProbe);
                    double oz = dz >= 0.0D ? southOff * (dz * invProbe) : northOff * (-dz * invProbe);
                    return Mth.clamp(ox + oz, -1.25D, 1.25D);
                },
                steps);

        // Low radial dust ring hugging the flattened turf directly under the bubble.
        VertexConsumer ribbon = buffers.getBuffer(AnomalyRenderTypes.ribbon());
        int arcs = steps >= 40 ? 6 : steps >= 24 ? 4 : 2;
        double spin = secTime * (phase == RoamingPhase.HUNT ? 4.6D : phase == RoamingPhase.TELEGRAPH ? 3.2D : 1.2D);
        int ringAlpha = (int) (fade * active * 74.0F);
        if (ringAlpha > 3) {
            for (int i = 0; i < arcs; i++) {
                double baseA = spin + i * (Math.PI * 2.0D / arcs) + (state.seed() & 31L) * 0.1D;
                SCRATCH_PATH.clear();
                int segs = steps >= 24 ? 5 : 4;
                for (int s = 0; s <= segs; s++) {
                    double u = s / (double) segs;
                    double a = baseA + u * 0.95D;
                    double r = haloRadius * (0.72D + 0.28D * Math.sin(u * Math.PI));
                    double px = Math.cos(a) * r;
                    double pz = Math.sin(a) * r;
                    double py = 0.05D + 0.05D * Math.sin(u * Math.PI);
                    SCRATCH_PATH.add(new Vec3(px, py, pz));
                }
                AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, localCam, SCRATCH_PATH,
                        0.058F, 128, 120, 106, ringAlpha, false, true);
            }
        }

        poses.popPose();
    }

    private void drawGroundTrailWake(RoamingAnomalyClientStore.ClientRoamingState state,
                                     VertexConsumer ribbon, PoseStack poses, Vec3 camera,
                                     double groundY, float radius, float intensity, float fade) {
        int count = state.trailSize();
        if (count < 3) {
            return;
        }
        int alpha = (int) (fade * (32.0F + 56.0F * intensity));
        if (alpha <= 3) {
            return;
        }
        poses.pushPose();
        poses.translate(-camera.x, -camera.y, -camera.z);
        Matrix4f pose = poses.last().pose();

        int startIdx = Math.max(0, count - 10);
        SCRATCH_PATH.clear();
        for (int i = startIdx; i < count; i++) {
            Vec3 tp = state.trailPoint(i);
            SCRATCH_PATH.add(new Vec3(tp.x, Math.min(tp.y - 0.85D, groundY + 0.10D), tp.z));
        }
        if (SCRATCH_PATH.size() >= 2) {
            AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, SCRATCH_PATH,
                    radius * 0.28F, 124, 118, 108, alpha, false, true);
        }
        poses.popPose();
    }

    private void drawOrbitingDebris(VertexConsumer ribbon, Matrix4f pose,
                                    RoamingAnomalyClientStore.ClientRoamingState state,
                                    float radius, double heightAboveGround,
                                    float intensity, float sec, RoamingPhase phase,
                                    double secTime, float fade, int steps) {
        int count;
        if (phase == RoamingPhase.HUNT) {
            count = steps >= 40 ? 16 : steps >= 24 ? 11 : 6;
        } else if (phase == RoamingPhase.TELEGRAPH) {
            count = steps >= 40 ? 14 : steps >= 24 ? 10 : 6;
        } else if (phase == RoamingPhase.COOLDOWN) {
            count = steps >= 24 ? 10 : 5;
        } else {
            count = steps >= 40 ? 10 : steps >= 24 ? 7 : 4;
        }

        double speedMult = switch (phase) {
            case HUNT -> 5.8D;
            case TELEGRAPH -> 2.8D + 4.0D * sec;
            case STRIKE, SEARCH -> 2.4D;
            case COOLDOWN -> 0.25D + 1.4D * Math.max(0.0F, (sec - 0.72F) / 0.28F);
            default -> 1.65D;
        };

        // During COOLDOWN, debris smoothly drops toward ground level and lifts back up in final 25%.
        float dropFactor = 0.0F;
        if (phase == RoamingPhase.COOLDOWN) {
            if (sec < 0.18F) {
                dropFactor = sec / 0.18F;
            } else if (sec > 0.76F) {
                dropFactor = 1.0F - (sec - 0.76F) / 0.24F;
            } else {
                dropFactor = 1.0F;
            }
        }

        long seed = state.seed();
        for (int i = 0; i < count; i++) {
            double hashA = ((seed * 31L + i * 131L) & 1023L) / 1024.0D;
            double hashB = ((seed * 17L + i * 257L) & 1023L) / 1024.0D;
            double orbitR = radius * (0.92D + 0.44D * hashA);
            if (phase == RoamingPhase.TELEGRAPH) {
                orbitR *= (1.08D - 0.30D * sec);
            } else if (phase == RoamingPhase.HUNT) {
                orbitR *= (1.02D + 0.14D * sec);
            } else if (phase == RoamingPhase.COOLDOWN) {
                orbitR *= (1.0D + 0.18D * dropFactor);
            }

            double dir = (i % 3 == 0) ? -1.0D : 1.0D;
            double ang = hashA * Math.PI * 2.0D + secTime * speedMult * dir * (0.75D + 0.50D * hashB);
            double tilt = (hashB - 0.5D) * 0.95D;
            double ox = Math.cos(ang) * orbitR;
            double oz = Math.sin(ang) * orbitR;
            double activeY = Math.sin(ang * 1.5D + hashB * 6.28D) * radius * 0.58D + tilt * 0.25D;
            double groundLocalY = -heightAboveGround + 0.06D + hashB * 0.05D;
            double oy = Mth.lerp(dropFactor, activeY, groundLocalY);

            float size = (i % 4 == 0 ? 0.095F : i % 2 == 0 ? 0.070F : 0.052F);
            // Alternate gravel stone, dark pebble, and dried Zone leaf palettes.
            int r, g, b;
            if (i % 3 == 0) {
                // Dried autumn/olive leaf
                r = 104; g = 96; b = 56;
            } else if (i % 2 == 0) {
                // Gravel / concrete chip
                r = 114; g = 108; b = 98;
            } else {
                // Dark earth clod / stone
                r = 74; g = 68; b = 60;
            }
            float alphaFactor = phase == RoamingPhase.COOLDOWN ? (0.42F + 0.35F * (1.0F - dropFactor)) : (0.75F + 0.25F * intensity);
            int alpha = (int) (fade * alphaFactor * 225.0F);
            if (alpha <= 4) {
                continue;
            }

            float tumble = (float) (secTime * (phase == RoamingPhase.COOLDOWN ? 0.3D : 4.2D) * dir + i * 1.7D);
            AnomalyBoltMesh.drawDebrisShard(
                    ribbon, pose, new Vec3(ox, oy, oz),
                    size, tumble, tumble * 0.73F, tumble * 0.51F,
                    r, g, b, alpha);
        }
    }

    private void drawAirShearRibbons(VertexConsumer ribbon, VertexConsumer energy, Matrix4f pose,
                                     Vec3 localCam, RoamingAnomalyClientStore.ClientRoamingState state,
                                     ClientLevel level, Vec3 pos, float radius,
                                     float intensity, float sec, RoamingPhase phase,
                                     double secTime, float fade, int steps) {
        if (phase == RoamingPhase.COOLDOWN && sec < 0.75F) {
            return;
        }
        float ribbonStrength = phase == RoamingPhase.COOLDOWN
                ? (sec - 0.75F) / 0.25F * 0.45F
                : Mth.clamp(0.42F + intensity * 0.65F, 0.35F, 1.0F);

        int lanes = switch (phase) {
            case HUNT -> steps >= 40 ? 9 : steps >= 24 ? 6 : 4;
            case TELEGRAPH -> steps >= 40 ? 7 : steps >= 24 ? 5 : 3;
            default -> steps >= 40 ? 5 : steps >= 24 ? 3 : 2;
        };
        int segs = steps >= 24 ? 7 : 5;
        double angularSpeed = phase == RoamingPhase.HUNT ? 6.2D : phase == RoamingPhase.TELEGRAPH ? (3.5D + 4.5D * sec) : 1.8D;

        for (int lane = 0; lane < lanes; lane++) {
            double baseA = lane * (Math.PI * 2.0D / lanes) + secTime * angularSpeed * (lane % 2 == 0 ? 1.0D : -0.82D);
            double pitchBand = ((lane % 5) - 2.0D) * 0.24D;
            double rBase = radius * (phase == RoamingPhase.TELEGRAPH ? (1.18D - 0.36D * sec) : 1.06D);
            SCRATCH_PATH.clear();
            for (int s = 0; s <= segs; s++) {
                double u = s / (double) segs;
                double a = baseA + u * (phase == RoamingPhase.HUNT ? 1.85D : 1.35D);
                double r = rBase * (phase == RoamingPhase.TELEGRAPH ? (1.16D - 0.42D * u) : (0.94D + 0.12D * Math.sin(u * Math.PI)));
                double y = Math.sin(a * 0.9D + lane) * radius * 0.48D + pitchBand * radius;
                SCRATCH_PATH.add(new Vec3(Math.cos(a) * r, y, Math.sin(a) * r));
            }
            int alpha = (int) (fade * ribbonStrength * (phase == RoamingPhase.HUNT ? 105.0F : 76.0F));
            float width = phase == RoamingPhase.HUNT ? 0.044F : 0.034F;
            AnomalyBoltMesh.drawRibbonPolyline2Pass(
                    ribbon, pose, localCam, SCRATCH_PATH, false, true,
                    width, 146, 154, 152, alpha,
                    width * 0.42F, 206, 222, 226, (int) (alpha * 0.65F));
        }

        // TELEGRAPH leading cue: focused forward compression streaks toward locked target.
        if (phase == RoamingPhase.TELEGRAPH) {
            Vec3 aimDir = resolveClientAimDir(level, state, pos);
            Vec3 side = new Vec3(-aimDir.z, 0.0D, aimDir.x);
            int leadAlpha = (int) (fade * (64.0F + 110.0F * sec));
            for (int i = -1; i <= 1; i++) {
                SCRATCH_PATH.clear();
                double lateral = i * radius * 0.32D * (1.0D - 0.45D * sec);
                double yOff = (i == 0 ? 0.14D : -0.10D);
                for (int s = 0; s <= 4; s++) {
                    double u = s / 4.0D;
                    double fwd = radius * (0.45D + u * (1.35D + 0.75D * sec));
                    double pinch = 1.0D - u * 0.55D;
                    SCRATCH_PATH.add(new Vec3(
                            aimDir.x * fwd + side.x * lateral * pinch,
                            yOff * pinch,
                            aimDir.z * fwd + side.z * lateral * pinch));
                }
                AnomalyBoltMesh.drawRibbonPolyline(energy, pose, localCam, SCRATCH_PATH,
                        0.032F + 0.018F * sec, 196, 222, 232, leadAlpha, false, true);
            }
        }

        // HUNT slipstream wake & bounce pressure flash.
        if (phase == RoamingPhase.HUNT) {
            Vec3 vel = state.vel();
            double hLen = Math.hypot(vel.x, vel.z);
            if (hLen > 0.12D) {
                Vec3 back = new Vec3(-vel.x / hLen, 0.0D, -vel.z / hLen);
                Vec3 side = new Vec3(-back.z, 0.0D, back.x);
                int wakeAlpha = (int) (fade * 88.0F);
                for (int i = -1; i <= 1; i++) {
                    SCRATCH_PATH.clear();
                    double lat = i * radius * 0.48D;
                    double yOff = (i == 0 ? 0.25D : -0.18D);
                    for (int s = 0; s <= 5; s++) {
                        double u = s / 5.0D;
                        double d = radius * 0.55D + u * radius * 1.95D;
                        double flutter = Math.sin(secTime * 20.0D + u * 6.0D + i * 2.0D) * 0.08D * u;
                        SCRATCH_PATH.add(new Vec3(
                                back.x * d + side.x * (lat * (1.0D - 0.30D * u) + flutter),
                                yOff * (1.0D - 0.25D * u) + flutter * 0.5D,
                                back.z * d + side.z * (lat * (1.0D - 0.30D * u) + flutter)));
                    }
                    AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, localCam, SCRATCH_PATH,
                            0.052F, 152, 162, 164, wakeAlpha, false, true);
                }
            }
            if (sec > 0.10F) {
                AnomalyBoltMesh.drawEnergyOrb(energy, pose, localCam, Vec3.ZERO,
                        radius * (0.65F + 0.35F * sec), 198, 224, 234, (int) (fade * sec * 74.0F));
            }
        }
    }

    private Vec3 resolveClientAimDir(ClientLevel level, RoamingAnomalyClientStore.ClientRoamingState state, Vec3 pos) {
        if (level != null && state.targetEntityId() >= 0) {
            var entity = level.getEntity(state.targetEntityId());
            if (entity != null) {
                double dx = entity.getX() - pos.x;
                double dz = entity.getZ() - pos.z;
                double len = Math.hypot(dx, dz);
                if (len > 1.0E-4D) {
                    return new Vec3(dx / len, 0.0D, dz / len);
                }
            }
        }
        Vec3 vel = state.vel();
        double vLen = Math.hypot(vel.x, vel.z);
        if (vLen > 1.0E-4D) {
            return new Vec3(vel.x / vLen, 0.0D, vel.z / vLen);
        }
        return new Vec3(1.0D, 0.0D, 0.0D);
    }

    @Override
    public void renderEvent(RoamingAnomalyClientStore.ClientRoamingEvent event,
                            MultiBufferSource.BufferSource buffers, PoseStack poses,
                            Vec3 localCamera, double time, float age) {
        Matrix4f pose = poses.last().pose();
        VertexConsumer ribbon = buffers.getBuffer(AnomalyRenderTypes.ribbon());
        VertexConsumer energy = buffers.getBuffer(AnomalyRenderTypes.energy());
        float power = 1.0F - age;
        if (power <= 0.02F) {
            return;
        }

        switch (event.kind()) {
            case BOUNCE -> drawBounceShockwave(ribbon, energy, pose, localCamera, event.dir(), age, power);
            case STRIKE -> drawStrikeBurst(ribbon, energy, pose, localCamera, age, power);
            case TELEGRAPH_PULSE -> drawTelegraphRing(energy, pose, localCamera, age, power);
            case PHASE_SHIFT -> drawPhaseShiftRing(ribbon, energy, pose, localCamera, age, power);
            default -> {
            }
        }
    }

    /** Expanding wall-normal shockwave ring + gravel/dust spray on billiard ricochet. */
    private void drawBounceShockwave(VertexConsumer ribbon, VertexConsumer energy, Matrix4f pose,
                                     Vec3 localCam, Vec3 rawNormal, float age, float power) {
        Vec3 n = horizontalNormal(rawNormal);
        Vec3 tangent = new Vec3(-n.z, 0.0D, n.x);
        double ringRadius = 0.45D + age * 2.15D;
        int ringAlpha = (int) (power * power * 185.0F);

        SCRATCH_PATH.clear();
        int segs = 16;
        for (int i = 0; i <= segs; i++) {
            double a = i * (Math.PI * 2.0D / segs);
            double c = Math.cos(a) * ringRadius;
            double s = Math.sin(a) * ringRadius;
            SCRATCH_PATH.add(new Vec3(
                    n.x * (0.12D + age * 0.35D) + tangent.x * c,
                    s,
                    n.z * (0.12D + age * 0.35D) + tangent.z * c));
        }
        AnomalyBoltMesh.drawRibbonPolyline2Pass(
                energy, pose, localCam, SCRATCH_PATH, true, false,
                0.11F * power + 0.02F, 174, 206, 220, ringAlpha,
                0.045F * power + 0.01F, 226, 240, 246, (int) (ringAlpha * 0.85F));

        // Gravel & dust shards spraying outward along the wall normal.
        int shards = 12;
        int shardAlpha = (int) (power * 215.0F);
        for (int i = 0; i < shards; i++) {
            double phi = i * 2.399963D;
            double spread = 0.45D + (i % 4) * 0.28D;
            double fwd = (0.30D + (i % 3) * 0.35D) * (0.35D + age * 1.85D);
            double lat = Math.cos(phi) * spread * (0.25D + age * 1.45D);
            double up = Math.sin(phi) * spread * (0.35D + age * 1.15D) - age * age * 0.65D;
            Vec3 shardPos = new Vec3(n.x * fwd + tangent.x * lat, up, n.z * fwd + tangent.z * lat);
            AnomalyBoltMesh.drawDebrisShard(
                    ribbon, pose, shardPos, 0.068F * (0.55F + 0.45F * power),
                    (float) (phi + age * 8.0D), (float) (age * 6.5D + i), (float) (phi * 0.7D),
                    118, 110, 98, shardAlpha);
        }
    }

    private void drawStrikeBurst(VertexConsumer ribbon, VertexConsumer energy, Matrix4f pose,
                                 Vec3 localCam, float age, float power) {
        double r = 0.45D + age * 2.65D;
        int alpha = (int) (power * power * 210.0F);
        SCRATCH_PATH.clear();
        for (int i = 0; i <= 16; i++) {
            double a = i * (Math.PI * 2.0D / 16.0D);
            SCRATCH_PATH.add(new Vec3(Math.cos(a) * r, 0.05D + age * 0.35D, Math.sin(a) * r));
        }
        AnomalyBoltMesh.drawRibbonPolyline2Pass(
                energy, pose, localCam, SCRATCH_PATH, true, false,
                0.14F * power + 0.03F, 184, 214, 228, alpha,
                0.055F * power + 0.01F, 232, 244, 248, (int) (alpha * 0.85F));

        for (int i = 0; i < 14; i++) {
            double ang = i * 2.399963D;
            double dist = (0.40D + (i % 4) * 0.30D) * (0.30D + age * 2.1D);
            double y = (0.15D + (i % 3) * 0.25D) * (1.0D - age * 0.45D) - age * age * 0.55D;
            AnomalyBoltMesh.drawDebrisShard(
                    ribbon, pose, new Vec3(Math.cos(ang) * dist, y, Math.sin(ang) * dist),
                    0.075F * (0.5F + 0.5F * power),
                    (float) (ang + age * 9.0D), (float) (age * 7.0D), (float) i,
                    112, 104, 92, (int) (power * 225.0F));
        }
    }

    private void drawTelegraphRing(VertexConsumer energy, Matrix4f pose, Vec3 localCam, float age, float power) {
        // Inward-collapsing compression ring emphasizing the air-suction lock-on.
        double r = 1.95D * (1.0D - age * 0.72D);
        int alpha = (int) (Math.sin(Math.PI * age) * 145.0D);
        if (alpha <= 3) {
            return;
        }
        SCRATCH_PATH.clear();
        for (int i = 0; i <= 14; i++) {
            double a = i * (Math.PI * 2.0D / 14.0D);
            SCRATCH_PATH.add(new Vec3(Math.cos(a) * r, 0.0D, Math.sin(a) * r));
        }
        AnomalyBoltMesh.drawRibbonPolyline(energy, pose, localCam, SCRATCH_PATH,
                0.065F * power + 0.02F, 186, 214, 224, alpha, true, false);
    }

    private void drawPhaseShiftRing(VertexConsumer ribbon, VertexConsumer energy, Matrix4f pose,
                                    Vec3 localCam, float age, float power) {
        double r = 0.65D + age * 1.75D;
        int alpha = (int) (power * 110.0F);
        SCRATCH_PATH.clear();
        for (int i = 0; i <= 14; i++) {
            double a = i * (Math.PI * 2.0D / 14.0D);
            SCRATCH_PATH.add(new Vec3(Math.cos(a) * r, -0.35D * age, Math.sin(a) * r));
        }
        AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, localCam, SCRATCH_PATH,
                0.08F * power + 0.02F, 146, 152, 148, alpha, true, false);
        AnomalyBoltMesh.drawRibbonPolyline(energy, pose, localCam, SCRATCH_PATH,
                0.035F * power, 184, 206, 214, (int) (alpha * 0.55F), true, false);
    }

    @Override
    public float primaryLoopVolume(RoamingAnomalyClientStore.ClientRoamingState state) {
        return loopVolume(state.phase(), state.intensity(), state.secondaryMetric());
    }

    @Override
    public float primaryLoopPitch(RoamingAnomalyClientStore.ClientRoamingState state) {
        return loopPitch(state.phase(), state.intensity(), state.secondaryMetric());
    }

    /** Pure loop volume mapping [0.0..1.5], verified by KatunBehaviorTest. */
    public static float loopVolume(RoamingPhase phase, float intensity, float secondaryMetric) {
        float inten = Mth.clamp(intensity, 0.0F, 1.0F);
        float sec = Mth.clamp(secondaryMetric, 0.0F, 1.0F);
        float vol = switch (phase == null ? RoamingPhase.PATROL : phase) {
            case PATROL -> 0.38F + 0.18F * inten;
            case TELEGRAPH -> 0.56F + 0.32F * sec;
            case HUNT -> 0.86F + 0.20F * inten + 0.14F * sec;
            case STRIKE, SEARCH -> 0.52F + 0.18F * inten;
            case COOLDOWN -> 0.06F + 0.18F * sec * sec;
        };
        return Mth.clamp(vol, 0.0F, 1.5F);
    }

    /** Pure loop pitch mapping [0.52..1.95], verified by KatunBehaviorTest. */
    public static float loopPitch(RoamingPhase phase, float intensity, float secondaryMetric) {
        float inten = Mth.clamp(intensity, 0.0F, 1.0F);
        float sec = Mth.clamp(secondaryMetric, 0.0F, 1.0F);
        float pitch = switch (phase == null ? RoamingPhase.PATROL : phase) {
            case PATROL -> 0.86F + 0.08F * inten;
            case TELEGRAPH -> 0.94F + 0.24F * sec;
            case HUNT -> 1.08F + 0.12F * inten + 0.10F * sec;
            case STRIKE, SEARCH -> 0.94F + 0.08F * inten;
            case COOLDOWN -> 0.62F + 0.20F * sec;
        };
        return Mth.clamp(pitch, 0.52F, 1.95F);
    }

    private static Vec3 horizontalNormal(Vec3 raw) {
        if (raw != null) {
            double len = Math.hypot(raw.x, raw.z);
            if (len > 1.0E-4D) {
                return new Vec3(raw.x / len, 0.0D, raw.z / len);
            }
        }
        return new Vec3(1.0D, 0.0D, 0.0D);
    }
}
