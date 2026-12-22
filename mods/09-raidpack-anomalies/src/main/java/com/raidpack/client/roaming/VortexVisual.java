package com.raidpack.client.roaming;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.raidpack.anomalies.AnomalyType;
import com.raidpack.anomalies.roaming.RoamingAnomalyType;
import com.raidpack.anomalies.roaming.RoamingEventKind;
import com.raidpack.anomalies.roaming.RoamingPhase;
import com.raidpack.client.AnomalyBoltMesh;
import com.raidpack.client.AnomalyMotion;
import com.raidpack.client.AnomalyRenderBudget;
import com.raidpack.client.AnomalyRenderTypes;
import com.raidpack.client.AnomalyVolumeParams;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side visual and moving-3D-audio presentation for <b>Воронка (Vortex — Mobile Carousel)</b>.
 *
 * <p>Uses the same earthy dust tornado visual language as Project Y's static Carousel
 * (swirling dust ribbons, ground dust skirt, tumbling 3D rock/leaf debris shards, and subtle
 * rotational gravitational refraction {@code VolumeKind == 2}), escalated dynamically by suction
 * tension ({@code secondaryMetric}) plus translucent inward-flowing suction tether streamlines
 * connecting a locked visible player directly into the Vortex core.</p>
 */
public final class VortexVisual implements RoamingVisualRenderer {
    private static final AnomalyVolumeParams.Shape VORTEX_VOLUME_SHAPE =
            new AnomalyVolumeParams.Shape(0.86F, 0.92F, 0.86F, 0.42F, true);

    private final List<Vec3> scratchPath = new ArrayList<>(14);

    @Override
    public RoamingAnomalyType type() {
        return RoamingAnomalyType.VORTEX;
    }

    @Override
    public boolean hasVolume(RoamingAnomalyClientStore.ClientRoamingState state) {
        if (state.phase() == RoamingPhase.COOLDOWN) {
            return false;
        }
        return state.secondaryMetric() > 0.08F
                || state.phase() == RoamingPhase.TELEGRAPH
                || state.phase() == RoamingPhase.STRIKE;
    }

    @Override
    public void renderVolume(RoamingAnomalyClientStore.ClientRoamingState state,
                             MultiBufferSource.BufferSource buffers, PoseStack poses,
                             Vec3 camera, double time, float partial, float fade) {
        float tension = state.lerpSecondary(partial);
        float intensity = state.lerpIntensity(partial);
        float volFactor = state.phase() == RoamingPhase.STRIKE
                ? 1.0F
                : Mth.clamp(tension * 0.92F + (state.phase() == RoamingPhase.TELEGRAPH ? 0.22F : 0.0F), 0.0F, 1.0F);
        if (volFactor <= 0.04F || fade <= 0.01F) {
            return;
        }

        Vec3 pos = state.lerpPos(partial);
        double dist = pos.distanceTo(camera);
        float sx = state.radius() * (1.12F - 0.16F * tension);
        float sy = state.radius() * (1.35F + 0.55F * volFactor);
        float sz = sx;
        Vec3 localCamera = new Vec3(
                (camera.x - pos.x) / sx,
                (camera.y - pos.y) / sy,
                (camera.z - pos.z) / sz);

        PoseStack modelView = RenderSystem.getModelViewStack();
        poses.pushPose();
        poses.translate(pos.x - camera.x, pos.y - camera.y, pos.z - camera.z);
        poses.scale(sx, sy, sz);
        modelView.pushPose();
        modelView.last().pose().set(poses.last().pose());
        RenderSystem.applyModelViewMatrix();

        float strength = (0.28F + 0.52F * volFactor) * (0.70F + 0.30F * intensity);
        float chromatic = 0.08F + 0.12F * volFactor;
        float density = (0.14F + 0.24F * volFactor) * fade;
        // VolumeKind == 2 activates Carousel's rotational gravitational swirl in anomaly_volume.fsh.
        AnomalyRenderTypes.bindCustomVolume(2, VORTEX_VOLUME_SHAPE, localCamera,
                strength, chromatic, density, 1.0F);
        int slices = AnomalyRenderBudget.volumeSlices(dist);
        int stacks = AnomalyRenderBudget.volumeStacks(dist);
        AnomalyBoltMesh.drawVolumeEllipsoid(buffers.getBuffer(AnomalyRenderTypes.volume()),
                VORTEX_VOLUME_SHAPE, slices, stacks, 167, 156, 139, (int) (210 * fade * volFactor));
        buffers.endBatch(AnomalyRenderTypes.volume());

        modelView.popPose();
        RenderSystem.applyModelViewMatrix();
        poses.popPose();
    }

    private static int detailSteps(double distance) {
        return distance <= 12.0D ? 40 : distance <= 24.0D ? 24 : distance <= 44.0D ? 16 : 8;
    }

    @Override
    public void renderBody(ClientLevel level, RoamingAnomalyClientStore.ClientRoamingState state,
                           MultiBufferSource.BufferSource buffers, PoseStack poses,
                           Vec3 camera, double time, long tick, float partial, float fade, float daylight) {
        Vec3 pos = state.lerpPos(partial);
        double dist = pos.distanceTo(camera);
        int steps = detailSteps(dist);
        float tension = state.lerpSecondary(partial);
        float intensity = state.lerpIntensity(partial);
        RoamingPhase phase = state.phase();
        boolean cooldown = phase == RoamingPhase.COOLDOWN;
        boolean strike = phase == RoamingPhase.STRIKE;
        boolean telegraph = phase == RoamingPhase.TELEGRAPH;

        double localTime = time + Math.floorMod(state.seed(), 997L);
        VertexConsumer ribbon = buffers.getBuffer(AnomalyRenderTypes.ribbon());

        // Dynamic funnel profile driven by phase & tension:
        // COOLDOWN: calm low dust swirl; HUNT: tightens, rises taller, spins faster; STRIKE: violent peak funnel.
        float spinRate = cooldown ? 0.38F : strike ? 3.85F : telegraph ? 1.55F : (1.00F + tension * 2.30F);
        float radiusScale = state.radius() * (cooldown ? 0.92F : strike ? 0.78F : (1.06F - tension * 0.26F));
        float heightScale = cooldown ? 1.15F : strike ? 4.10F : telegraph ? 2.65F : (2.30F + tension * 1.65F);
        float alphaMult = cooldown ? 0.42F : strike ? 1.25F : (0.78F + tension * 0.42F);
        double spinTime = localTime * spinRate;

        // 1. Main Carousel-style dust tornado ribbons & ground dust skirt in local Vortex coordinates.
        poses.pushPose();
        poses.translate(pos.x - camera.x, pos.y - camera.y, pos.z - camera.z);
        Matrix4f localPose = poses.last().pose();
        Vec3 localCamera = camera.subtract(pos);

        drawVortexFunnel(ribbon, localPose, localCamera, spinTime, fade * alphaMult,
                radiusScale, heightScale, tension, cooldown, strike, steps);
        drawGroundDustSkirt(ribbon, localPose, localCamera, spinTime, fade * alphaMult,
                state.radius() * (cooldown ? 0.88F : (1.08F + tension * 0.28F)), cooldown, steps);
        drawOrbitingDebris(ribbon, localPose, localTime, spinRate, state.seed(),
                fade, radiusScale, heightScale, tension, cooldown, strike, steps);

        if (telegraph) {
            drawTelegraphIntakeRings(ribbon, localPose, localCamera, localTime, state.phaseProgress(),
                    state.radius(), fade);
        }
        poses.popPose();

        // 2. Subtle trailing ground dust wake behind the moving Vortex.
        if (!cooldown && steps >= 16 && state.trailSize() >= 3) {
            drawMotionWake(ribbon, poses.last().pose(), camera, state, fade, tension);
        }

        // 3. Suction tether streamlines connecting locked visible player -> Vortex core!
        if (!cooldown && state.targetEntityId() != -1 && (tension > 0.10F || strike)) {
            Entity target = level.getEntity(state.targetEntityId());
            if (target != null && target.isAlive()) {
                Vec3 targetPos = target.getPosition(partial);
                if (targetPos.distanceToSqr(pos) <= 22.0D * 22.0D) {
                    drawSuctionTether(ribbon, poses.last().pose(), camera, pos, targetPos,
                            localTime, strike ? 1.0F : tension, fade, state.seed(), steps);
                }
            }
        }
    }

    private void drawVortexFunnel(VertexConsumer ribbon, Matrix4f pose, Vec3 localCamera,
                                  double spinTime, float fade, float radiusScale, float heightScale,
                                  float tension, boolean cooldown, boolean strike, int steps) {
        int baseLanes = steps >= 40 ? 15 : steps >= 24 ? 10 : steps >= 16 ? 7 : 4;
        int lanes = cooldown ? Math.max(4, baseLanes / 2) : baseLanes + (int) (tension * 4.0F);
        int segments = steps >= 40 ? 9 : steps >= 24 ? 7 : steps >= 16 ? 5 : 4;
        boolean dualPass = steps >= 24;

        int outerR = (int) Mth.lerp(tension, 90.0F, 112.0F);
        int outerG = (int) Mth.lerp(tension, 80.0F, 98.0F);
        int outerB = (int) Mth.lerp(tension, 68.0F, 82.0F);
        int innerR = (int) Mth.lerp(tension, 136.0F, strike ? 196.0F : 172.0F);
        int innerG = (int) Mth.lerp(tension, 122.0F, strike ? 178.0F : 156.0F);
        int innerB = (int) Mth.lerp(tension, 102.0F, strike ? 148.0F : 130.0F);

        for (int lane = 0; lane < lanes; lane++) {
            double head = AnomalyMotion.cycle(spinTime + lane * 1.7, lane);
            double length = 0.22 + 0.09 * Math.sin(lane * 2.3) + tension * 0.08;
            double start = Math.max(0.0, head - length);
            double life = Math.sin(Math.PI * head);
            if (life <= 0.02 || head - start < 0.02) {
                continue;
            }
            scratchPath.clear();
            for (int step = 0; step <= segments; step++) {
                double u = start + (head - start) * (step / (double) segments);
                AnomalyMotion.Point p = AnomalyMotion.point(AnomalyType.CAROUSEL, u, spinTime, lane);
                // Pinch lower core tighter as tension rises while flaring top funnel.
                double pinch = 1.0 - tension * 0.22 * (1.0 - u);
                double wx = p.x() * radiusScale * pinch;
                double wy = p.y() * heightScale;
                double wz = p.z() * radiusScale * pinch;
                scratchPath.add(new Vec3(wx, wy, wz));
            }
            int outerAlpha = Mth.clamp((int) (fade * life * (lane % 3 == 0 ? 84.0F : 56.0F)), 0, 215);
            float width = (0.068F + (lane % 4 == 0 ? 0.018F : 0.0F)) * (0.85F + 0.35F * tension);
            if (dualPass) {
                AnomalyBoltMesh.drawRibbonPolyline2Pass(ribbon, pose, localCamera, scratchPath, false, true,
                        width, outerR, outerG, outerB, outerAlpha,
                        width * 0.44F, innerR, innerG, innerB, (int) (outerAlpha * 0.68F));
            } else {
                AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, localCamera, scratchPath, width,
                        outerR, outerG, outerB, outerAlpha, false, true);
            }
        }
    }

    private void drawGroundDustSkirt(VertexConsumer ribbon, Matrix4f pose, Vec3 localCamera,
                                     double spinTime, float fade, float skirtRadius,
                                     boolean cooldown, int steps) {
        int groundBands = steps >= 40 ? 6 : steps >= 24 ? 4 : steps >= 16 ? 3 : 0;
        if (groundBands == 0) {
            return;
        }
        if (cooldown) {
            groundBands = Math.max(3, groundBands - 2);
        }
        double t = spinTime * Math.PI / 120.0;
        int skirtSteps = steps >= 24 ? 6 : 4;
        int alpha = Mth.clamp((int) (fade * (cooldown ? 36.0F : 58.0F)), 0, 165);
        for (int band = 0; band < groundBands; band++) {
            double baseA = band * (Math.PI * 2.0 / groundBands) + t * 3.0;
            scratchPath.clear();
            for (int step = 0; step <= skirtSteps; step++) {
                double frac = step / (double) skirtSteps;
                double a = baseA + frac * 1.35;
                double r = skirtRadius * (0.95 - frac * 0.28 + 0.05 * Math.sin(a * 3.0));
                scratchPath.add(new Vec3(Math.cos(a) * r, 0.06 + frac * 0.16, Math.sin(a) * r));
            }
            AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, localCamera, scratchPath,
                    cooldown ? 0.060F : 0.085F, 98, 88, 76, alpha, false, true);
        }
    }

    private void drawOrbitingDebris(VertexConsumer ribbon, Matrix4f pose, double localTime, float spinRate,
                                    long seed, float fade, float radiusScale, float heightScale,
                                    float tension, boolean cooldown, boolean strike, int steps) {
        if (steps < 16) {
            return;
        }
        int baseCount = steps >= 40 ? 16 : steps >= 24 ? 11 : 6;
        int count = cooldown ? Math.max(4, baseCount / 3)
                : strike ? baseCount + 12 : baseCount + (int) (tension * 10.0F);
        RandomSource random = RandomSource.create(seed ^ 0x51A7F3C9L);
        double speedFactor = 0.65 + spinRate * 0.55;

        for (int i = 0; i < count; i++) {
            double phase = random.nextDouble();
            double period = (i % 3 == 0 ? 72.0 : 108.0) / speedFactor;
            double cycle = (localTime / period) + phase;
            cycle -= Math.floor(cycle);
            double baseAngle = random.nextDouble() * Math.PI * 2.0;
            double baseRadius = (0.30 + random.nextDouble() * 0.78) * radiusScale;
            double spin = baseAngle + cycle * Math.PI * (5.5 + tension * 3.5);
            double r = baseRadius * (1.0 - cycle * (0.45 + tension * 0.22));
            double y = 0.08 + cycle * heightScale * 0.88 + 0.06 * Math.sin(spin * 2.0);
            float life = (float) Math.sin(cycle * Math.PI);
            float size = (0.042F + (i % 3) * 0.015F) * (cooldown ? 0.72F : (0.95F + 0.25F * tension));
            float yaw = (float) (spin * 1.8 + i);
            float pitch = (float) (localTime * 0.16 * speedFactor + i * 0.9);
            float roll = (float) (localTime * 0.13 * speedFactor - i * 1.3);
            int rgb = switch (i % 4) {
                case 0 -> 0x3A332A;
                case 1 -> 0x564B3D;
                case 2 -> 0x6E604F;
                default -> 0x4E5236; // dry leaf/twig shard
            };
            int alpha = Mth.clamp((int) ((cooldown ? 85.0F : 165.0F + 40.0F * tension) * fade * life), 0, 220);
            AnomalyBoltMesh.drawDebrisShard(ribbon, pose,
                    new Vec3(Math.cos(spin) * r, y, Math.sin(spin) * r),
                    size, yaw, pitch, roll,
                    rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha);
        }
    }

    private void drawTelegraphIntakeRings(VertexConsumer ribbon, Matrix4f pose, Vec3 localCamera,
                                          double localTime, float progress, float radius, float fade) {
        for (int ring = 0; ring < 2; ring++) {
            float p = (progress + ring * 0.45F) % 1.0F;
            double r = radius * (1.75D - p * 1.15D);
            double y = 0.25D + p * 0.95D;
            int alpha = Mth.clamp((int) (fade * Math.sin(Math.PI * p) * 115.0F), 0, 160);
            if (alpha <= 4) {
                continue;
            }
            scratchPath.clear();
            for (int s = 0; s <= 10; s++) {
                double a = (s / 10.0D) * Math.PI * 1.55D + localTime * 0.18D + ring * Math.PI;
                scratchPath.add(new Vec3(Math.cos(a) * r, y + Math.sin(a * 2.0D) * 0.08D, Math.sin(a) * r));
            }
            AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, localCamera, scratchPath,
                    0.065F, 152, 138, 118, alpha, false, true);
        }
    }

    private void drawMotionWake(VertexConsumer ribbon, Matrix4f worldPose, Vec3 camera,
                                RoamingAnomalyClientStore.ClientRoamingState state,
                                float fade, float tension) {
        int count = Math.min(state.trailSize(), 10);
        if (count < 3) {
            return;
        }
        scratchPath.clear();
        int startIdx = state.trailSize() - count;
        for (int i = startIdx; i < state.trailSize(); i++) {
            Vec3 p = state.trailPoint(i);
            scratchPath.add(new Vec3(p.x - camera.x, p.y + 0.12D - camera.y, p.z - camera.z));
        }
        int alpha = Mth.clamp((int) (fade * (32.0F + 28.0F * tension)), 0, 80);
        AnomalyBoltMesh.drawRibbonPolyline(ribbon, worldPose, Vec3.ZERO, scratchPath,
                0.22F + 0.10F * tension, 104, 93, 80, alpha, false, true);
    }

    /**
     * Translucent inward-flowing wind & dust streamlines pulling from around the locked
     * player directly into the Vortex's spinning eye. Snaps cleanly away behind cover.
     */
    private void drawSuctionTether(VertexConsumer ribbon, Matrix4f worldPose, Vec3 camera,
                                   Vec3 vortexPos, Vec3 targetPos, double localTime,
                                   float tension, float fade, long seed, int steps) {
        float strength = Mth.clamp((tension - 0.10F) / 0.90F, 0.0F, 1.0F);
        if (strength <= 0.01F) {
            return;
        }
        int streams = steps >= 40 ? 8 : steps >= 24 ? 6 : 4;
        int segs = steps >= 24 ? 7 : 5;

        Vec3 fromBase = targetPos.add(0.0D, 0.95D, 0.0D);
        Vec3 toCore = vortexPos.add(0.0D, 1.05D + tension * 0.45D, 0.0D);
        Vec3 span = toCore.subtract(fromBase);
        double dist = span.length();
        if (dist < 0.45D) {
            return;
        }
        Vec3 fwd = span.scale(1.0D / dist);
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x);
        double rLen = right.length();
        right = rLen > 1.0E-4D ? right.scale(1.0D / rLen) : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 up = right.cross(fwd).normalize();

        double flowRate = 0.045D + strength * 0.065D;
        int baseAlpha = Mth.clamp((int) (fade * (34.0F + 92.0F * strength)), 0, 145);

        for (int i = 0; i < streams; i++) {
            double phase = (i / (double) streams) * Math.PI * 2.0D + (seed & 31L) * 0.2D;
            double head = (localTime * flowRate + i * 0.37D) % 1.0D;
            double tail = Math.max(0.0D, head - (0.34D + 0.14D * strength));
            double life = Math.sin(Math.PI * head);
            if (life <= 0.04D || head - tail < 0.04D) {
                continue;
            }

            scratchPath.clear();
            for (int s = 0; s <= segs; s++) {
                double u = Mth.lerp(s / (double) segs, tail, head);
                // Spiral starts wide around player body and tightens smoothly into the Vortex core.
                double envelope = Math.sin(Math.PI * u);
                double swirlAngle = phase + u * Math.PI * (2.4D + strength * 1.8D) + localTime * 0.12D;
                double lateralRadius = (0.78D * (1.0D - u * 0.72D) + 0.16D * envelope);
                double offR = Math.cos(swirlAngle) * lateralRadius;
                double offU = Math.sin(swirlAngle) * lateralRadius * 0.65D - 0.12D * (1.0D - u);

                double wx = Mth.lerp(u, fromBase.x, toCore.x) + right.x * offR + up.x * offU;
                double wy = Mth.lerp(u, fromBase.y, toCore.y) + right.y * offR + up.y * offU;
                double wz = Mth.lerp(u, fromBase.z, toCore.z) + right.z * offR + up.z * offU;
                scratchPath.add(new Vec3(wx - camera.x, wy - camera.y, wz - camera.z));
            }
            int alpha = Mth.clamp((int) (baseAlpha * life), 0, 150);
            float width = 0.040F + 0.032F * strength;
            AnomalyBoltMesh.drawRibbonPolyline2Pass(ribbon, worldPose, Vec3.ZERO, scratchPath, false, true,
                    width, 148, 136, 118, alpha,
                    width * 0.42F, 198, 186, 162, (int) (alpha * 0.65F));
        }
    }

    @Override
    public void renderEvent(RoamingAnomalyClientStore.ClientRoamingEvent event,
                            MultiBufferSource.BufferSource buffers, PoseStack poses,
                            Vec3 camera, double time, float age) {
        VertexConsumer ribbon = buffers.getBuffer(AnomalyRenderTypes.ribbon());
        Matrix4f pose = poses.last().pose();
        RoamingEventKind kind = event.kind();

        if (kind == RoamingEventKind.THROW) {
            drawThrowExplosion(ribbon, pose, camera, event, age);
        } else if (kind == RoamingEventKind.TELEGRAPH_PULSE) {
            drawTelegraphPulseEvent(ribbon, pose, camera, age);
        } else if (kind == RoamingEventKind.PHASE_SHIFT) {
            drawCooldownDisperseEvent(ribbon, pose, camera, age);
        }
    }

    private void drawThrowExplosion(VertexConsumer ribbon, Matrix4f pose, Vec3 camera,
                                    RoamingAnomalyClientStore.ClientRoamingEvent event, float age) {
        float fade = 1.0F - age;
        int colAlpha = Mth.clamp((int) (235.0F * fade * fade), 0, 235);
        float height = 3.8F * fade + 0.75F;
        float spread = 0.55F + age * 2.65F;
        RandomSource seed = RandomSource.create(event.createdTick() ^ (event.anomalyId() * 31L));

        // 1. Violent expanding spiral dust column.
        for (int lane = 0; lane < 16; lane++) {
            double phase = seed.nextDouble() * Math.PI * 2.0D;
            scratchPath.clear();
            for (int step = 0; step <= 9; step++) {
                double v = step / 9.0D;
                double a = phase + v * Math.PI * 3.8D + age * 3.4D;
                double r = spread * (0.42D + 0.58D * v);
                scratchPath.add(new Vec3(Math.cos(a) * r, 0.08D + v * height, Math.sin(a) * r));
            }
            AnomalyBoltMesh.drawRibbonPolyline2Pass(ribbon, pose, camera, scratchPath, false, true,
                    0.11F * fade + 0.025F, 142, 128, 108, colAlpha,
                    0.052F * fade + 0.012F, 218, 200, 170, (int) (colAlpha * 0.68F));
        }

        // 2. Expanding ground shock-ring.
        double ringR = 0.75D + age * 3.40D;
        scratchPath.clear();
        for (int s = 0; s <= 14; s++) {
            double a = (s / 14.0D) * Math.PI * 2.0D + age * 1.6D;
            scratchPath.add(new Vec3(Math.cos(a) * ringR, 0.14D + Math.sin(a * 4.0D) * 0.06D, Math.sin(a) * ringR));
        }
        AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, scratchPath,
                0.15F * fade + 0.03F, 152, 138, 118, (int) (colAlpha * 0.72F), true, false);

        // 3. Tumbling 3D rock/leaf debris explosion flying outward & upward.
        int shardAlpha = Mth.clamp((int) (220.0F * fade), 0, 220);
        for (int i = 0; i < 24; i++) {
            double a = seed.nextDouble() * Math.PI * 2.0D + age * 2.2D;
            double speed = 1.4D + seed.nextDouble() * 2.6D;
            double r = 0.25D + speed * age;
            double y = 0.25D + age * (1.6D + seed.nextDouble() * 2.8D) - age * age * 1.1D;
            int rgb = switch (i % 3) {
                case 0 -> 0x453C31;
                case 1 -> 0x625544;
                default -> 0x7A6B56;
            };
            AnomalyBoltMesh.drawDebrisShard(ribbon, pose,
                    new Vec3(Math.cos(a) * r, Math.max(0.06D, y), Math.sin(a) * r),
                    0.068F * (0.55F + 0.45F * fade),
                    (float) (a + age * 7.0D), (float) (age * 10.0D + i), (float) (i * 0.8D),
                    rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, shardAlpha);
        }
    }

    private void drawTelegraphPulseEvent(VertexConsumer ribbon, Matrix4f pose, Vec3 camera, float age) {
        float fade = 1.0F - age;
        double r = 2.6D * (1.0D - age * 0.65D);
        int alpha = Mth.clamp((int) (135.0F * Math.sin(Math.PI * age)), 0, 145);
        if (alpha <= 3) {
            return;
        }
        scratchPath.clear();
        for (int s = 0; s <= 12; s++) {
            double a = (s / 12.0D) * Math.PI * 2.0D + age * 3.0D;
            scratchPath.add(new Vec3(Math.cos(a) * r, 0.35D + age * 0.65D, Math.sin(a) * r));
        }
        AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, scratchPath,
                0.085F * fade + 0.02F, 158, 144, 122, alpha, true, false);
    }

    private void drawCooldownDisperseEvent(VertexConsumer ribbon, Matrix4f pose, Vec3 camera, float age) {
        float fade = 1.0F - age;
        double r = 1.0D + age * 1.8D;
        int alpha = Mth.clamp((int) (75.0F * fade * fade), 0, 85);
        if (alpha <= 3) {
            return;
        }
        scratchPath.clear();
        for (int s = 0; s <= 10; s++) {
            double a = (s / 10.0D) * Math.PI * 2.0D + age * 0.8D;
            scratchPath.add(new Vec3(Math.cos(a) * r, 0.12D, Math.sin(a) * r));
        }
        AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, scratchPath,
                0.095F, 110, 98, 84, alpha, true, false);
    }

    // -------------------------------------------------------------------------
    // Continuous Moving 3D Audio Loop Modulation
    // -------------------------------------------------------------------------

    @Override
    public float primaryLoopVolume(RoamingAnomalyClientStore.ClientRoamingState state) {
        return computePrimaryLoopVolume(state.phase(), state.intensity(), state.secondaryMetric());
    }

    @Override
    public float primaryLoopPitch(RoamingAnomalyClientStore.ClientRoamingState state) {
        return computePrimaryLoopPitch(state.phase(), state.intensity(), state.secondaryMetric());
    }

    @Override
    public float secondaryLoopVolume(RoamingAnomalyClientStore.ClientRoamingState state) {
        return computeSecondaryLoopVolume(state.phase(), state.intensity(), state.secondaryMetric());
    }

    @Override
    public float secondaryLoopPitch(RoamingAnomalyClientStore.ClientRoamingState state) {
        return computeSecondaryLoopPitch(state.phase(), state.intensity(), state.secondaryMetric());
    }

    /** Primary loop ({@code predator_vortex_loop}): mobile swirling air-vortex & deep gravity hum. */
    public static float computePrimaryLoopVolume(RoamingPhase phase, float intensity, float tension) {
        float i = Mth.clamp(intensity, 0.0F, 1.0F);
        float t = Mth.clamp(tension, 0.0F, 1.0F);
        return switch (phase) {
            case COOLDOWN -> 0.18F;
            case PATROL -> 0.44F + 0.14F * i;
            case SEARCH -> 0.42F + 0.24F * t;
            case TELEGRAPH -> 0.66F + 0.18F * i;
            case HUNT -> 0.60F + 0.52F * t;
            case STRIKE -> 1.18F;
        };
    }

    public static float computePrimaryLoopPitch(RoamingPhase phase, float intensity, float tension) {
        float i = Mth.clamp(intensity, 0.0F, 1.0F);
        float t = Mth.clamp(tension, 0.0F, 1.0F);
        return switch (phase) {
            case COOLDOWN -> 0.72F;
            case PATROL -> 0.90F + 0.08F * i;
            case SEARCH -> 0.88F + 0.16F * t;
            case TELEGRAPH -> 1.00F + 0.12F * i;
            case HUNT -> 0.96F + 0.36F * t;
            case STRIKE -> 1.38F;
        };
    }

    /** Secondary loop ({@code predator_vortex_pull}): vacuum-suction pressure rush proportional to tension. */
    public static float computeSecondaryLoopVolume(RoamingPhase phase, float intensity, float tension) {
        float t = Mth.clamp(tension, 0.0F, 1.0F);
        return switch (phase) {
            case PATROL, COOLDOWN -> 0.0F;
            case SEARCH -> t > 0.08F ? t * 0.42F : 0.0F;
            case TELEGRAPH -> 0.18F + 0.28F * t;
            case HUNT -> t <= 0.03F ? 0.0F : 0.12F + 1.04F * t;
            case STRIKE -> 1.18F;
        };
    }

    public static float computeSecondaryLoopPitch(RoamingPhase phase, float intensity, float tension) {
        float t = Mth.clamp(tension, 0.0F, 1.0F);
        return switch (phase) {
            case PATROL, COOLDOWN -> 0.80F;
            case SEARCH -> 0.84F + 0.34F * t;
            case TELEGRAPH -> 0.90F + 0.20F * t;
            case HUNT -> 0.85F + 0.63F * t;
            case STRIKE -> 1.50F;
        };
    }
}
