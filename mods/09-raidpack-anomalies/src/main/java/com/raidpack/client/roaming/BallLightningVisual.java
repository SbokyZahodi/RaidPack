package com.raidpack.client.roaming;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.raidpack.anomalies.roaming.RoamingAnomalyType;
import com.raidpack.anomalies.roaming.RoamingEventKind;
import com.raidpack.anomalies.roaming.RoamingPhase;
import com.raidpack.client.AnomalyBoltMesh;
import com.raidpack.client.AnomalyLightEmitter;
import com.raidpack.client.AnomalyRenderTypes;
import com.raidpack.client.AnomalyRenderView;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side procedural VFX, dynamic 3D cyan-white lighting, ionized particles,
 * and dual-layer moving 3D audio modulation for the Ball Lightning (Шаровая молния)
 * roaming predator anomaly.
 */
public final class BallLightningVisual implements RoamingVisualRenderer {
    private static final int MAX_WAKE_POINTS = 14;

    @Override
    public RoamingAnomalyType type() {
        return RoamingAnomalyType.BALL_LIGHTNING;
    }

    @Override
    public void collectLights(RoamingAnomalyClientStore.ClientRoamingState state,
                              Matrix4f worldView, Vec3 camera, AnomalyRenderView view,
                              double time, float partial, float fade,
                              List<AnomalyLightEmitter.Light> outLights) {
        if (fade <= 0.01F) {
            return;
        }
        Vec3 pos = state.lerpPos(partial);
        double relX = pos.x - camera.x;
        double relY = pos.y - camera.y;
        double relZ = pos.z - camera.z;
        if (relX * relX + relY * relY + relZ * relZ > 48.0D * 48.0D) {
            return;
        }

        RoamingPhase phase = state.phase();
        float intensity = state.lerpIntensity(partial);
        float secondary = state.lerpSecondary(partial);
        double sec = time / 20.0D;
        double seedOff = (state.seed() & 1023L) * 0.019D;

        double hum = 0.88D + 0.12D * Math.sin(sec * 11.5D + seedOff);
        double crack = 0.5D + 0.5D * Math.sin(sec * 27.0D + seedOff * 2.1D)
                * Math.cos(sec * 41.0D - seedOff * 1.4D);
        double surge = Math.pow(crack, 4.0D) * (phase == RoamingPhase.COOLDOWN ? 0.14D : 0.42D);
        float flicker = (float) (hum + surge);

        // Inspect transient STRIKE / DISCHARGE / TELEGRAPH events on this orb for immediate flash boost.
        float eventBoost = 0.0F;
        long nowTick = (long) Math.floor(time);
        for (RoamingAnomalyClientStore.ClientRoamingEvent evt : RoamingAnomalyClientStore.events()) {
            if (evt.anomalyId() != state.id() || evt.type() != RoamingAnomalyType.BALL_LIGHTNING) {
                continue;
            }
            float age = evt.age(nowTick, partial);
            if (age >= 1.0F) {
                continue;
            }
            float rem = 1.0F - age;
            if (evt.kind() == RoamingEventKind.STRIKE) {
                float restrike = (age > 0.22F && age < 0.48F) ? 1.28F : 1.0F;
                eventBoost = Math.max(eventBoost, 2.3F * rem * rem * restrike);
            } else if (evt.kind() == RoamingEventKind.DISCHARGE) {
                eventBoost = Math.max(eventBoost, 1.15F * rem * rem);
            } else if (evt.kind() == RoamingEventKind.TELEGRAPH_PULSE) {
                eventBoost = Math.max(eventBoost, 0.90F * rem);
            }
        }

        float lightRadius;
        float r;
        float g;
        float b;
        float power;
        float scatter;

        switch (phase) {
            case PATROL -> {
                lightRadius = 10.5F;
                r = 0.22F;
                g = 0.64F;
                b = 1.00F;
                power = 1.25F * flicker;
                scatter = 0.011F;
            }
            case TELEGRAPH -> {
                float p = state.phaseProgress();
                lightRadius = 14.5F + 2.5F * p;
                r = 0.40F + 0.20F * p;
                g = 0.78F + 0.14F * p;
                b = 1.00F;
                power = (1.85F + 1.05F * p) * flicker;
                scatter = 0.018F;
            }
            case HUNT -> {
                lightRadius = 14.5F + 3.5F * secondary;
                r = 0.28F + 0.18F * secondary;
                g = 0.72F + 0.14F * secondary;
                b = 1.00F;
                power = (1.95F + 0.80F * secondary) * flicker;
                scatter = 0.017F;
            }
            case STRIKE -> {
                lightRadius = 20.0F;
                r = 0.66F;
                g = 0.90F;
                b = 1.00F;
                power = 3.70F * (0.85F + 0.15F * flicker);
                scatter = 0.026F;
            }
            case SEARCH -> {
                lightRadius = 11.5F;
                r = 0.24F;
                g = 0.64F;
                b = 1.00F;
                power = (0.88F + 0.55F * intensity) * flicker;
                scatter = 0.011F;
            }
            case COOLDOWN -> {
                lightRadius = 7.4F;
                r = 0.14F;
                g = 0.45F;
                b = 0.94F;
                power = 0.52F * flicker;
                scatter = 0.0065F;
            }
            default -> {
                lightRadius = 10.0F;
                r = 0.22F;
                g = 0.64F;
                b = 1.00F;
                power = 1.10F * flicker;
                scatter = 0.010F;
            }
        }

        if (eventBoost > 0.02F) {
            lightRadius = Math.max(lightRadius, 16.0F + eventBoost * 2.2F);
            r = Math.min(1.0F, r + eventBoost * 0.16F);
            g = Math.min(1.0F, g + eventBoost * 0.10F);
            power += eventBoost;
            scatter = Math.max(scatter, 0.022F);
        }

        AnomalyLightEmitter.Spec spec = new AnomalyLightEmitter.Spec(
                0.0D, lightRadius, r, g, b, power * fade, scatter);
        boolean priority = phase == RoamingPhase.TELEGRAPH
                || phase == RoamingPhase.HUNT
                || phase == RoamingPhase.STRIKE
                || eventBoost > 0.25F;
        outLights.add(AnomalyLightEmitter.build(worldView, relX, relY, relZ, spec, priority));
    }

    @Override
    public void renderBody(ClientLevel level, RoamingAnomalyClientStore.ClientRoamingState state,
                           MultiBufferSource.BufferSource buffers, PoseStack poses,
                           Vec3 camera, double time, long tick, float partial, float fade, float daylight) {
        if (fade <= 0.01F) {
            return;
        }
        Vec3 pos = state.lerpPos(partial);
        RoamingPhase phase = state.phase();
        float intensity = state.lerpIntensity(partial);
        float secondary = state.lerpSecondary(partial);
        float radius = state.radius();

        VertexConsumer energy = buffers.getBuffer(AnomalyRenderTypes.energy());
        poses.pushPose();
        poses.translate(pos.x - camera.x, pos.y - camera.y, pos.z - camera.z);
        Matrix4f pose = poses.last().pose();
        Vec3 localCam = camera.subtract(pos);

        double sec = time / 20.0D;
        double seedPhase = (state.seed() & 1023L) * 0.021D;
        float pulse = (float) (1.0D
                + 0.075D * Math.sin(sec * (phase == RoamingPhase.HUNT ? 16.0D : 8.5D) + seedPhase)
                + 0.045D * Math.sin(sec * 29.0D - seedPhase * 1.7D));

        float phaseScale = switch (phase) {
            case PATROL -> 0.88F;
            case TELEGRAPH -> 0.96F + 0.26F * state.phaseProgress();
            case HUNT -> 0.98F + 0.14F * secondary;
            case STRIKE -> 1.32F;
            case SEARCH -> 0.86F;
            case COOLDOWN -> 0.68F;
        };

        float coreRadius = radius * 0.78F * phaseScale * pulse; // ~0.65-0.95 blocks total core + corona
        float dimFactor = phase == RoamingPhase.COOLDOWN ? 0.56F : 1.0F;
        float bright = fade * dimFactor;

        // 1. Multi-layered pulsing plasma sphere (outer royal-blue corona -> cyan body -> hot white-blue core).
        AnomalyBoltMesh.drawEnergyOrb(energy, pose, localCam, Vec3.ZERO,
                coreRadius * 1.55F,
                42, 128, 255, clamp8((int) ((78 + 70 * intensity) * bright)));
        AnomalyBoltMesh.drawEnergyOrb(energy, pose, localCam, Vec3.ZERO,
                coreRadius * 1.02F,
                114, 206, 255, clamp8((int) ((150 + 80 * intensity) * bright)));
        AnomalyBoltMesh.drawEnergyOrb(energy, pose, localCam, Vec3.ZERO,
                coreRadius * 0.62F,
                214, 242, 255, clamp8((int) ((205 + 48 * intensity) * bright)));
        AnomalyBoltMesh.drawEnergyOrb(energy, pose, localCam, Vec3.ZERO,
                coreRadius * 0.34F,
                255, 255, 255, clamp8((int) ((220 + 35 * intensity) * bright)));

        // 2. Swirling 3D plasma ribbons hugging the sphere so it has unmistakable spherical depth.
        drawSurfacePlasmaRings(energy, pose, localCam, coreRadius * 0.68F, sec, seedPhase, intensity, bright);

        // 3. Flickering electric wake along recent trail points.
        drawElectricWake(energy, pose, localCam, state, pos, time, intensity, bright);

        // 4. Constant snapping micro-arcs & jagged 3-pass radial tendrils.
        int flickerRate = (phase == RoamingPhase.HUNT || phase == RoamingPhase.TELEGRAPH || phase == RoamingPhase.STRIKE)
                ? 11 : (phase == RoamingPhase.COOLDOWN ? 4 : 7);
        long frameStep = (long) Math.floor(sec * flickerRate);
        RandomSource random = RandomSource.create(state.seed() ^ (frameStep * 0x9E3779B97F4A7C15L));

        int tendrilCount = switch (phase) {
            case PATROL -> 4;
            case TELEGRAPH -> 6;
            case HUNT -> 5 + (secondary > 0.45F ? 2 : 0);
            case STRIKE -> 8;
            case SEARCH -> 3;
            case COOLDOWN -> 2;
        };
        float reachScale = switch (phase) {
            case PATROL -> 1.15F;
            case TELEGRAPH -> 1.35F + 0.45F * state.phaseProgress();
            case HUNT -> 1.30F + 0.45F * secondary;
            case STRIKE -> 2.10F;
            case SEARCH -> 1.05F;
            case COOLDOWN -> 0.85F;
        };

        for (int i = 0; i < tendrilCount; i++) {
            double theta = random.nextDouble() * Math.PI * 2.0D;
            double cosPhi = random.nextDouble() * 1.7D - 0.85D;
            double sinPhi = Math.sqrt(Math.max(0.0D, 1.0D - cosPhi * cosPhi));
            double len = radius * (0.72D + random.nextDouble() * 0.65D) * reachScale;
            Vec3 start = new Vec3(
                    Math.cos(theta) * sinPhi * coreRadius * 0.24D,
                    cosPhi * coreRadius * 0.24D,
                    Math.sin(theta) * sinPhi * coreRadius * 0.24D);
            Vec3 end = new Vec3(
                    Math.cos(theta) * sinPhi * len,
                    cosPhi * len,
                    Math.sin(theta) * sinPhi * len);
            int alpha = clamp8((int) ((145 + 95 * intensity) * bright * (0.68F + random.nextFloat() * 0.32F)));
            float width = 0.015F + 0.012F * intensity;
            int branches = (phase == RoamingPhase.COOLDOWN || i >= 3) ? 1 : 2;
            drawLightningBolt(energy, pose, localCam, random, start, end, width, alpha, 3, branches);
            AnomalyBoltMesh.drawEnergyOrb(energy, pose, localCam, end,
                    0.055F + 0.035F * intensity, 160, 228, 255, (int) (alpha * 0.68F));
        }

        // Occasional grounding arc snapping from the floating sphere down to terrain below.
        if (phase != RoamingPhase.COOLDOWN && random.nextFloat() < (phase == RoamingPhase.PATROL ? 0.35F : 0.62F)) {
            double gx = (random.nextDouble() - 0.5D) * 0.95D;
            double gz = (random.nextDouble() - 0.5D) * 0.95D;
            Vec3 groundTip = new Vec3(gx, -1.28D, gz);
            int gAlpha = clamp8((int) ((130 + 95 * intensity) * bright));
            drawLightningBolt(energy, pose, localCam, random, new Vec3(0.0D, -coreRadius * 0.30D, 0.0D),
                    groundTip, 0.017F + 0.008F * intensity, gAlpha, 4, 1);
            AnomalyBoltMesh.drawEnergyOrb(energy, pose, localCam, groundTip,
                    0.095F, 120, 212, 255, (int) (gAlpha * 0.72F));
        }

        // 5. Target-directed forward whip-arcs when locked onto / chasing prey.
        if ((phase == RoamingPhase.HUNT || phase == RoamingPhase.TELEGRAPH || phase == RoamingPhase.STRIKE)
                && (state.targetEntityId() != -1 || state.vel().horizontalDistanceSqr() > 0.0025D)) {
            drawTargetWhipArcs(level, energy, pose, localCam, state, pos, coreRadius, secondary, intensity, bright, random);
        }

        poses.popPose();
    }

    private static void drawSurfacePlasmaRings(VertexConsumer energy, Matrix4f pose, Vec3 localCam,
                                               float ringRadius, double sec, double seedPhase,
                                               float intensity, float bright) {
        int ringCount = 3;
        int segments = 14;
        List<Vec3> pts = new ArrayList<>(segments + 1);
        for (int r = 0; r < ringCount; r++) {
            pts.clear();
            double tiltX = (r == 0 ? 0.55D : r == 1 ? -0.95D : 1.35D) + Math.sin(sec * 1.4D + r * 2.1D + seedPhase) * 0.35D;
            double spinY = sec * (2.4D + r * 1.15D) * (r % 2 == 0 ? 1.0D : -1.0D) + seedPhase + r * 1.9D;
            double cosT = Math.cos(tiltX);
            double sinT = Math.sin(tiltX);
            double cosY = Math.cos(spinY);
            double sinY = Math.sin(spinY);

            for (int s = 0; s <= segments; s++) {
                double a = (s / (double) segments) * Math.PI * 2.0D;
                double wobble = 1.0D + 0.14D * Math.sin(a * 4.0D + sec * 14.0D + r * 2.7D);
                double lx = Math.cos(a) * ringRadius * wobble;
                double lz = Math.sin(a) * ringRadius * wobble;
                double ly = 0.0D;
                // Rotate around X by tiltX, then around Y by spinY
                double ry = ly * cosT - lz * sinT;
                double rz1 = ly * sinT + lz * cosT;
                double rx = lx * cosY + rz1 * sinY;
                double rz = -lx * sinY + rz1 * cosY;
                pts.add(new Vec3(rx, ry, rz));
            }
            int outerA = clamp8((int) ((72 + 65 * intensity) * bright));
            int innerA = clamp8((int) ((130 + 95 * intensity) * bright));
            AnomalyBoltMesh.drawRibbonPolyline2Pass(energy, pose, localCam, pts, true, false,
                    0.048F, 72, 168, 255, outerA,
                    0.017F, 224, 246, 255, innerA);
        }
    }

    private static void drawElectricWake(VertexConsumer energy, Matrix4f pose, Vec3 localCam,
                                         RoamingAnomalyClientStore.ClientRoamingState state,
                                         Vec3 currentPos, double time, float intensity, float bright) {
        int total = state.trailSize();
        if (total < 2) {
            return;
        }
        int take = Math.min(MAX_WAKE_POINTS, total);
        int startIdx = total - take;
        List<Vec3> wake = new ArrayList<>(take + 1);
        double jitterFreq = time * 0.85D;
        for (int i = 0; i < take; i++) {
            Vec3 worldPt = state.trailPoint(startIdx + i);
            Vec3 rel = worldPt.subtract(currentPos);
            if (rel.lengthSqr() > 36.0D) {
                continue;
            }
            float frac = i / (float) Math.max(1, take - 1); // 0 = oldest, 1 = newest
            double jitter = (1.0D - frac * 0.65D) * (0.06D + 0.10D * intensity);
            double jx = Math.sin(jitterFreq + i * 2.7D + state.seed() * 0.01D) * jitter;
            double jy = Math.cos(jitterFreq * 1.3D + i * 3.1D) * jitter * 0.7D;
            double jz = Math.sin(jitterFreq * 0.9D - i * 2.3D) * jitter;
            wake.add(new Vec3(rel.x + jx, rel.y + jy, rel.z + jz));
        }
        wake.add(Vec3.ZERO);
        if (wake.size() < 2) {
            return;
        }

        int outerA = clamp8((int) ((58 + 75 * intensity) * bright));
        int coreA = clamp8((int) ((115 + 105 * intensity) * bright));
        AnomalyBoltMesh.drawRibbonPolyline2Pass(energy, pose, localCam, wake, false, true,
                0.052F + 0.028F * intensity, 64, 154, 255, outerA,
                0.018F + 0.012F * intensity, 215, 244, 255, coreA);

        // Residual ionized afterglow orbs every few wake points.
        for (int i = 1; i < wake.size() - 1; i += 3) {
            float frac = i / (float) (wake.size() - 1);
            int orbA = clamp8((int) (110 * frac * bright * (0.5F + 0.5F * intensity)));
            AnomalyBoltMesh.drawEnergyOrb(energy, pose, localCam, wake.get(i),
                    0.055F + 0.055F * frac, 128, 214, 255, orbA);
        }
    }

    private static void drawTargetWhipArcs(ClientLevel level, VertexConsumer energy, Matrix4f pose, Vec3 localCam,
                                           RoamingAnomalyClientStore.ClientRoamingState state, Vec3 orbPos,
                                           float coreRadius, float secondary, float intensity, float bright,
                                           RandomSource random) {
        Vec3 aimDir = null;
        double maxReach = 1.45D + 1.85D * secondary;

        if (state.targetEntityId() != -1) {
            Entity target = level.getEntity(state.targetEntityId());
            if (target != null && target.isAlive()) {
                Vec3 toChest = new Vec3(
                        target.getX() - orbPos.x,
                        (target.getY() + target.getBbHeight() * 0.55D) - orbPos.y,
                        target.getZ() - orbPos.z);
                double dist = toChest.length();
                if (dist > 0.35D && dist < 24.0D) {
                    aimDir = toChest.scale(1.0D / dist);
                    maxReach = Math.min(dist - 0.25D, 1.55D + 2.35D * secondary);
                }
            }
        }
        if (aimDir == null) {
            Vec3 vel = state.vel();
            double hLen = Math.hypot(vel.x, vel.z);
            if (hLen > 0.04D) {
                aimDir = new Vec3(vel.x / hLen, 0.0D, vel.z / hLen);
            }
        }
        if (aimDir == null || maxReach < 0.45D) {
            return;
        }

        // Build perpendicular basis for slight whip cone spread.
        Vec3 upRef = Math.abs(aimDir.y) < 0.88D ? new Vec3(0.0D, 1.0D, 0.0D) : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 right = aimDir.cross(upRef).normalize();
        Vec3 up = right.cross(aimDir).normalize();

        int whipCount = (state.phase() == RoamingPhase.STRIKE || secondary > 0.55F) ? 3 : 2;
        for (int i = 0; i < whipCount; i++) {
            double reach = maxReach * (0.68D + random.nextDouble() * 0.32D);
            double spreadR = (random.nextDouble() - 0.5D) * 0.55D;
            double spreadU = (random.nextDouble() - 0.5D) * 0.42D;
            Vec3 start = aimDir.scale(coreRadius * 0.35D);
            Vec3 tip = aimDir.scale(reach).add(right.scale(spreadR)).add(up.scale(spreadU));
            int alpha = clamp8((int) ((185 + 65 * intensity) * bright));
            drawLightningBolt(energy, pose, localCam, random, start, tip,
                    0.022F + 0.012F * secondary, alpha, 4, 2);
            AnomalyBoltMesh.drawEnergyOrb(energy, pose, localCam, tip,
                    0.085F + 0.045F * secondary, 200, 240, 255, (int) (alpha * 0.85F));
        }
    }

    @Override
    public void renderEvent(RoamingAnomalyClientStore.ClientRoamingEvent event,
                            MultiBufferSource.BufferSource buffers, PoseStack poses,
                            Vec3 camera, double time, float age) {
        if (age >= 1.0F) {
            return;
        }
        VertexConsumer energy = buffers.getBuffer(AnomalyRenderTypes.energy());
        Matrix4f pose = poses.last().pose();
        float rem = 1.0F - age;
        RandomSource random = RandomSource.create(
                event.createdTick() * 31L + event.anomalyId() * 131L + (long) (age * 6.0F));

        switch (event.kind()) {
            case STRIKE -> {
                float restrike = (age > 0.22F && age < 0.48F) ? 1.32F : 1.0F;
                int strikeAlpha = clamp8((int) (255.0F * rem * rem * restrike));
                // Glowing plasma corona flash detonation.
                AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera, Vec3.ZERO,
                        1.45F * (0.35F + 0.85F * age), 72, 168, 255, (int) (strikeAlpha * 0.65F));
                AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera, Vec3.ZERO,
                        0.85F * (0.45F + 0.55F * rem), 232, 248, 255, strikeAlpha);

                Vec3 aim = event.dir().lengthSqr() > 1.0E-4D ? event.dir().normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                // 3 heavy forward-forked bolts blasting toward the victim + 6 radial lightning forks.
                for (int i = 0; i < 9; i++) {
                    Vec3 dir;
                    double reach;
                    if (i < 3) {
                        dir = aim.add(
                                (random.nextDouble() - 0.5D) * 0.55D,
                                (random.nextDouble() - 0.5D) * 0.45D,
                                (random.nextDouble() - 0.5D) * 0.55D).normalize();
                        reach = 2.1D + random.nextDouble() * 1.35D;
                    } else {
                        double ang = (i - 3) * (Math.PI * 2.0D / 6.0D) + random.nextDouble() * 0.45D;
                        double elev = (random.nextDouble() - 0.55D) * 1.15D;
                        dir = new Vec3(Math.cos(ang), elev, Math.sin(ang)).normalize();
                        reach = 1.65D + random.nextDouble() * 1.45D;
                    }
                    Vec3 tip = dir.scale(reach * (0.55D + 0.55D * age));
                    drawLightningBolt(energy, pose, camera, random, Vec3.ZERO, tip,
                            i < 3 ? 0.042F : 0.028F, strikeAlpha, 4, 2);
                    AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera, tip,
                            0.11F * rem, 180, 232, 255, (int) (strikeAlpha * 0.78F));
                }

                // Expanding shockwave arc ring.
                List<Vec3> ring = new ArrayList<>(17);
                double rad = 0.45D + age * 2.35D;
                for (int s = 0; s <= 16; s++) {
                    double a = (s / 16.0D) * Math.PI * 2.0D;
                    double j = 0.08D * Math.sin(a * 5.0D + age * 14.0D);
                    ring.add(new Vec3(Math.cos(a) * rad, j, Math.sin(a) * rad));
                }
                AnomalyBoltMesh.drawRibbonPolyline2Pass(energy, pose, camera, ring, true, false,
                        0.095F * rem + 0.015F, 72, 168, 255, (int) (strikeAlpha * 0.58F),
                        0.028F * rem + 0.008F, 235, 248, 255, (int) (strikeAlpha * 0.85F));
            }
            case DISCHARGE -> {
                int alpha = clamp8((int) (235.0F * rem * rem));
                Vec3 dir = event.dir().lengthSqr() > 1.0E-4D ? event.dir().normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                Vec3 tip = dir.scale(1.85D + 0.90D * age);
                AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera, Vec3.ZERO,
                        0.72F * rem + 0.18F, 140, 220, 255, (int) (alpha * 0.78F));
                drawLightningBolt(energy, pose, camera, random, Vec3.ZERO, tip, 0.032F, alpha, 4, 2);
                for (int i = 0; i < 3; i++) {
                    double ang = random.nextDouble() * Math.PI * 2.0D;
                    Vec3 sideTip = new Vec3(
                            Math.cos(ang) * (1.05D + random.nextDouble() * 0.65D),
                            (random.nextDouble() - 0.5D) * 0.95D,
                            Math.sin(ang) * (1.05D + random.nextDouble() * 0.65D));
                    drawLightningBolt(energy, pose, camera, random, Vec3.ZERO, sideTip,
                            0.020F, (int) (alpha * 0.82F), 3, 1);
                }
            }
            case TELEGRAPH_PULSE -> {
                int alpha = clamp8((int) (220.0F * rem));
                // Gathering charge ring + crisp forward snap warning toward target.
                AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera, Vec3.ZERO,
                        0.95F * (0.40F + 0.60F * rem), 110, 204, 255, (int) (alpha * 0.75F));
                for (int i = 0; i < 5; i++) {
                    double ang = i * (Math.PI * 2.0D / 5.0D) + age * 2.2D;
                    double rOuter = 1.65D * (1.0D - age * 0.45D);
                    Vec3 outer = new Vec3(Math.cos(ang) * rOuter, (random.nextDouble() - 0.5D) * 0.65D, Math.sin(ang) * rOuter);
                    drawLightningBolt(energy, pose, camera, random, outer, Vec3.ZERO,
                            0.020F, (int) (alpha * 0.85F), 3, 1);
                }
                if (event.dir().lengthSqr() > 1.0E-4D) {
                    Vec3 snapTip = event.dir().normalize().scale(1.65D);
                    drawLightningBolt(energy, pose, camera, random, Vec3.ZERO, snapTip,
                            0.026F, alpha, 4, 1);
                }
            }
            default -> {
            }
        }
    }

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

    /** Pure audio modulation helper for primary plasma hum loop (`loop.ogg`). */
    public static float computePrimaryLoopVolume(RoamingPhase phase, float intensity, float secondaryMetric) {
        float i = clamp01(intensity);
        float s = clamp01(secondaryMetric);
        return switch (phase) {
            case PATROL -> 0.44F + 0.20F * i;
            case TELEGRAPH -> 0.78F + 0.30F * i;
            case HUNT -> 0.88F + 0.24F * i + 0.14F * s;
            case STRIKE -> 1.25F;
            case SEARCH -> 0.42F + 0.26F * i;
            case COOLDOWN -> 0.22F + 0.12F * i;
        };
    }

    /** Pure audio modulation helper for primary plasma hum pitch. */
    public static float computePrimaryLoopPitch(RoamingPhase phase, float intensity, float secondaryMetric) {
        float i = clamp01(intensity);
        float s = clamp01(secondaryMetric);
        return switch (phase) {
            case PATROL -> 0.92F + 0.10F * i;
            case TELEGRAPH -> 1.06F + 0.24F * i;
            case HUNT -> 1.08F + 0.18F * i + 0.14F * s;
            case STRIKE -> 1.38F;
            case SEARCH -> 0.88F + 0.14F * i;
            case COOLDOWN -> 0.72F + 0.12F * i;
        };
    }

    /** Pure audio modulation helper for intense corona crackle layer (`crackle.ogg`). */
    public static float computeSecondaryLoopVolume(RoamingPhase phase, float intensity, float secondaryMetric) {
        float i = clamp01(intensity);
        float s = clamp01(secondaryMetric);
        return switch (phase) {
            case PATROL -> 0.10F + 0.08F * i;
            case TELEGRAPH -> 0.62F + 0.42F * i;
            case HUNT -> 0.56F + 0.24F * i + 0.38F * s;
            case STRIKE -> 1.20F;
            case SEARCH -> 0.16F + 0.22F * i;
            case COOLDOWN -> 0.0F;
        };
    }

    /** Pure audio modulation helper for intense corona crackle pitch. */
    public static float computeSecondaryLoopPitch(RoamingPhase phase, float intensity, float secondaryMetric) {
        float i = clamp01(intensity);
        float s = clamp01(secondaryMetric);
        return switch (phase) {
            case PATROL -> 0.90F;
            case TELEGRAPH -> 1.05F + 0.22F * i;
            case HUNT -> 1.02F + 0.16F * i + 0.22F * s;
            case STRIKE -> 1.32F;
            case SEARCH -> 0.92F + 0.10F * i;
            case COOLDOWN -> 0.75F;
        };
    }

    private static void drawLightningBolt(VertexConsumer energy, Matrix4f pose, Vec3 localCam,
                                          RandomSource random, Vec3 from, Vec3 to,
                                          float width, int alpha, int depth, int branchCount) {
        if (alpha <= 2) {
            return;
        }
        List<Vec3> main = AnomalyBoltMesh.generateBoltPoints(random, from, to, depth, 0.52D);
        AnomalyBoltMesh.drawRibbonPolyline3Pass(energy, pose, localCam, main, true, false,
                width * 2.9F, 52, 144, 255, (int) (alpha * 0.44F),
                width * 1.25F, 152, 222, 255, (int) (alpha * 0.86F),
                width * 0.48F, 255, 255, 255, Math.min(255, alpha + 45));
        if (branchCount <= 0) {
            return;
        }
        for (List<Vec3> branch : AnomalyBoltMesh.generateBranchPolylines(random, main, branchCount, 0.44D, 0.50D)) {
            AnomalyBoltMesh.drawRibbonPolyline2Pass(energy, pose, localCam, branch, true, true,
                    width * 1.15F, 88, 178, 255, (int) (alpha * 0.48F),
                    width * 0.42F, 230, 246, 255, (int) (alpha * 0.76F));
        }
    }

    private static float clamp01(float v) {
        return v < 0.0F ? 0.0F : Math.min(1.0F, v);
    }

    private static int clamp8(int v) {
        return v < 0 ? 0 : Math.min(255, v);
    }
}
