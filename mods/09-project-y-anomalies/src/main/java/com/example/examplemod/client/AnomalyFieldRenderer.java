package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.anomalies.AnomalyGround;
import com.example.examplemod.anomalies.AnomalyInstance;
import com.example.examplemod.anomalies.AnomalyType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.DoubleBinaryOperator;

/** World-space animated fields using dedicated shaders, additive plasma, and terrain-draped surfaces. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class AnomalyFieldRenderer {
    private static final double RANGE = AnomalyRenderBudget.RANGE;
    // Own the source: Oculus's shared deferred source ignores endBatch(RenderType).
    private static final MultiBufferSource.BufferSource FIELD_BUFFERS =
            MultiBufferSource.immediate(new BufferBuilder(65536));
    private static AnomalyRenderView renderView;
    private static ClientLevel viewLevel;
    private static ClientLevel terrainLevel;
    private static List<AnomalyInstance> terrainSnapshot;
    private static final java.util.Map<com.example.examplemod.region.ZoneRegion, AnomalyTerrainSurface> TERRAIN =
            new java.util.HashMap<>();
    /** Ground origin of a field, resolved from block collisions at most every 10 ticks. */
    private static final java.util.Map<AnomalyInstance, long[]> FIELD_ORIGIN_TICK =
            new java.util.IdentityHashMap<>();
    private static final java.util.Map<AnomalyInstance, Vec3> FIELD_ORIGIN =
            new java.util.IdentityHashMap<>();
    private static long insideTick = Long.MIN_VALUE;
    private static AnomalyType insideCachedType;
    private static String insideCachedDimension;

    private AnomalyFieldRenderer() { }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            // AFTER_LEVEL's stack already includes projection in Forge 1.20.1.
            renderView = new AnomalyRenderView(event.getPoseStack().last().pose(), event.getProjectionMatrix());
            viewLevel = mc.level;
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        AnomalyRenderView view = renderView;
        renderView = null;
        if (mc.level == null || viewLevel != mc.level || view == null) return;
        // After Oculus composition, custom shaders can write color again. LOW
        // lets world geometry (including natural grass) populate depth first.
        try (AnomalyRenderPass ignored = new AnomalyRenderPass(mc, view)) {
            drawFields(event, mc, view);
        }
    }

    private static void drawFields(RenderLevelStageEvent event, Minecraft mc, AnomalyRenderView view) {
        PoseStack poses = view.poses();
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = FIELD_BUFFERS;
        long tick = mc.level.getGameTime();
        float partial = event.getPartialTick();
        double time = (tick % 24000L) + partial;
        AnomalyRenderTypes.setTime((float) (time / 20.0));
        String dimension = mc.level.dimension().location().toString();
        syncFields(mc.level);
        List<VisibleField> visible = visibleFields(dimension, camera, view);
        ScreenEffect screen = screenEffect(mc, dimension, partial);
        boolean volume = AnomalyRenderTypes.volumeReady()
                && (screen != null || hasVisibleWorldVolume(visible))
                && AnomalySceneCapture.capture();
        if (volume) {
            drawVolumes(buffers, poses, camera, visible, screen, tick);
        }
        float brightness = Float.NaN;
        for (VisibleField item : visible) {
            AnomalyInstance field = item.field;
            float nextBrightness = AnomalyRenderTypes.brightness(field.type());
            if (brightness != nextBrightness) {
                buffers.endBatch();
                AnomalyRenderTypes.setBrightness(nextBrightness);
                brightness = nextBrightness;
            }
            double distance = item.distance;
            float fade = item.fade;
            Vec3 origin = item.origin;
            poses.pushPose();
            poses.translate(origin.x - camera.x, origin.y - camera.y, origin.z - camera.z);
            float sx = item.sx, sy = item.sy, sz = item.sz;
            poses.scale(sx, sy, sz);
            Vec3 localCamera = new Vec3((camera.x - origin.x) / sx,
                    (camera.y - origin.y) / sy, (camera.z - origin.z) / sz);
            long seed = field.region().id().hashCode();
            AnomalyTerrainSurface terrain = null;
            if (needsTerrain(field.type())) {
                terrain = TERRAIN.computeIfAbsent(field.region(), ignored -> new AnomalyTerrainSurface());
                terrain.update(mc.level, field);
            }
            AnomalyTerrainSurface ground = terrain;
            DoubleBinaryOperator offset = ground == null ? (x, z) -> 0.0
                    : (x, z) -> (ground.height(x, z) + 0.035 - origin.y) / sy;
            double fieldTime = time + Math.floorMod(seed, 997);
            long fieldTick = tick + Math.floorMod(seed, 97);
            int steps = AnomalyRenderBudget.surfaceSteps(distance);
            drawBody(buffers, poses, localCamera, field.type(), fieldTime, fieldTick, seed,
                    fade, steps, volume && (screen != null || item.volumeDrawn), offset);
            AnomalyDetailMesh.idle(buffers, poses.last().pose(), localCamera, field.type(),
                    fieldTime, seed, fade, distance > 40.0, offset);
            poses.popPose();
        }
        for (AnomalyClientStore.Trigger trigger : AnomalyClientStore.getTriggers()) {
            if (trigger.expireGameTime() <= tick) {
                AnomalyClientStore.removeTrigger(trigger);
                continue;
            }
            Vec3 origin = new Vec3(trigger.x(), trigger.y(), trigger.z());
            if (origin.distanceToSqr(camera) > RANGE * RANGE) continue;
            Vec3 relative = origin.subtract(camera);
            if (!view.visible(relative.x - 4, relative.y - 2, relative.z - 4,
                    relative.x + 4, relative.y + 5, relative.z + 4)) continue;
            float age = Mth.clamp(1 - (trigger.expireGameTime() - tick - partial)
                    / trigger.ttlTicks(), 0, 1);
            poses.pushPose();
            poses.translate(origin.x - camera.x, origin.y - camera.y, origin.z - camera.z);
            float nextBrightness = AnomalyRenderTypes.brightness(trigger.type());
            if (brightness != nextBrightness) {
                buffers.endBatch();
                AnomalyRenderTypes.setBrightness(nextBrightness);
                brightness = nextBrightness;
            }
            drawDischarge(buffers, poses, camera.subtract(origin), trigger, age, time);
            if (!trigger.windup()) {
                AnomalyDetailMesh.burst(buffers, poses.last().pose(),
                        camera.subtract(origin), trigger.type(), age, trigger.expireGameTime(),
                        origin.distanceToSqr(camera) > 40 * 40);
            }
            poses.popPose();
        }
        buffers.endBatch();
        AnomalyRenderTypes.setBrightness(1.0F);
    }

    private static boolean needsTerrain(AnomalyType type) {
        return type == AnomalyType.KISSEL || type == AnomalyType.STEAM
                || type == AnomalyType.LIGHTER || type == AnomalyType.ELECTRA
                || type == AnomalyType.TRAMPOLINE;
    }

    private static void syncFields(ClientLevel level) {
        List<AnomalyInstance> snapshot = AnomalyClientStore.getInstances();
        if (terrainLevel == level && terrainSnapshot == snapshot) return;
        if (terrainLevel != level) TERRAIN.clear();
        terrainLevel = level;
        terrainSnapshot = snapshot;
        java.util.Set<com.example.examplemod.region.ZoneRegion> active = new java.util.HashSet<>();
        for (AnomalyInstance field : snapshot) active.add(field.region());
        TERRAIN.keySet().retainAll(active);
        FIELD_ORIGIN.clear();
        FIELD_ORIGIN_TICK.clear();
        insideTick = Long.MIN_VALUE;
    }

    private static List<VisibleField> visibleFields(String dimension, Vec3 camera, AnomalyRenderView view) {
        List<VisibleField> visible = new ArrayList<>();
        for (AnomalyInstance field : AnomalyClientStore.getInstances()) {
            if (!field.dimensionId().equals(dimension)) continue;
            var region = field.region();
            if (!AnomalyRenderBudget.withinHorizontalRange(camera.x, camera.z,
                    region.min().getX(), region.min().getZ(), region.max().getX(), region.max().getZ())) continue;
            VisibleField item = new VisibleField(field, camera);
            if (item.fade <= 0) continue;
            double x = item.origin.x - camera.x, y = item.origin.y - camera.y, z = item.origin.z - camera.z;
            if (!view.visible(x - item.sx * 1.3, y - item.sy * 0.5 - AnomalyGround.SEARCH, z - item.sz * 1.3,
                    x + item.sx * 1.3, y + item.sy * 2 + AnomalyGround.SEARCH, z + item.sz * 1.3)) continue;
            visible.add(item);
        }
        visible.sort(Comparator.comparingDouble(item -> item.distance));
        return visible;
    }

    private static final class VisibleField {
        final AnomalyInstance field;
        final Vec3 origin;
        final float sx, sy, sz, fade;
        final double distance;
        boolean volumeDrawn;

        VisibleField(AnomalyInstance field, Vec3 camera) {
            this.field = field;
            Vec3 center = field.center();
            long tick = Minecraft.getInstance().level == null ? 0 : Minecraft.getInstance().level.getGameTime();
            Vec3 cachedOrigin = FIELD_ORIGIN.get(field);
            long[] cachedTick = FIELD_ORIGIN_TICK.get(field);
            if (cachedOrigin == null || cachedTick == null || cachedTick[0] == Long.MIN_VALUE
                    || tick - cachedTick[0] >= 10) {
                ClientLevel level = Minecraft.getInstance().level;
                double base = level == null ? field.region().min().getY()
                        : AnomalyGround.surface(level, center.x, center.z, field.region().min().getY());
                cachedOrigin = new Vec3(center.x, base + 0.035, center.z);
                if (FIELD_ORIGIN_TICK.size() > 256) {
                    FIELD_ORIGIN.clear();
                    FIELD_ORIGIN_TICK.clear();
                }
                FIELD_ORIGIN.put(field, cachedOrigin);
                FIELD_ORIGIN_TICK.put(field, new long[]{tick});
            }
            origin = cachedOrigin;
            sx = field.region().sizeX() * 0.5F;
            sy = Math.min(field.region().sizeY(), field.type() == AnomalyType.STEAM ? 3.0F : 5.0F);
            sz = field.region().sizeZ() * 0.5F;
            double dx = Math.max(0, Math.abs(camera.x - origin.x) - sx);
            double dy = Math.max(0, Math.max(origin.y - camera.y, camera.y - (origin.y + sy * 2)));
            double dz = Math.max(0, Math.abs(camera.z - origin.z) - sz);
            distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            fade = (float) Mth.clamp((RANGE - distance) / 24.0, 0.0, 1.0);
        }
    }

    private record ScreenEffect(AnomalyType type, float strength, float density) { }

    private static ScreenEffect screenEffect(Minecraft mc, String dimension, float partial) {
        AnomalyType inside = insideType(mc, dimension);
        AnomalyType reaction = inside;
        float hit = 0;
        if (reaction == null) {
            for (AnomalyType type : AnomalyType.values()) {
                float value = AnomalyOverlayRenderer.impact(type, partial);
                if (value > hit) { hit = value; reaction = type; }
            }
        } else {
            hit = AnomalyOverlayRenderer.impact(reaction, partial);
        }
        float screenScale = mc.options.screenEffectScale().get().floatValue();
        if (reaction != null && screenScale > 0 && (inside != null || hit > 0.04F)) {
            float pressure = inside != null ? AnomalyOverlayRenderer.exposure(reaction, partial) : 0;
            return new ScreenEffect(reaction,
                    AnomalyVolumeParams.warp(reaction) * (pressure * 0.7F + hit * 0.65F) * screenScale,
                    AnomalyVolumeParams.density(reaction) * Math.max(pressure, hit) * screenScale);
        }
        return null;
    }

    private static void drawVolumes(MultiBufferSource.BufferSource buffers, PoseStack poses, Vec3 camera,
                                    List<VisibleField> visible, ScreenEffect screen, long tick) {
        if (screen != null) {
            AnomalyRenderTypes.drawVolumeScreen(screen.type(), screen.strength(), screen.density());
            return;
        }
        PoseStack modelView = RenderSystem.getModelViewStack();
        List<VisibleField> volumes = new ArrayList<>();
        for (VisibleField item : visible) {
            if (volumes.size() >= AnomalyRenderBudget.MAX_VOLUMES
                    || AnomalyRenderBudget.volumeFade(item.distance) <= 0) break;
            if (!AnomalyVolumeParams.hasWorldVolume(item.field.type())) {
                continue;
            }
            if (item.field.type() == AnomalyType.LIGHTER && hasActiveZharkaTrigger(item.field.center(), tick)) {
                continue;
            }
            volumes.add(item);
        }
        for (int i = volumes.size() - 1; i >= 0; i--) {
            VisibleField item = volumes.get(i);
            AnomalyInstance field = item.field;
            item.volumeDrawn = true;
            double distance = item.distance;
            float fade = item.fade * AnomalyRenderBudget.volumeFade(distance);
            Vec3 origin = item.origin;
            float sx = item.sx, sy = item.sy, sz = item.sz;
            Vec3 localCamera = new Vec3((camera.x - origin.x) / sx,
                    (camera.y - origin.y) / sy, (camera.z - origin.z) / sz);
            poses.pushPose();
            poses.translate(origin.x - camera.x, origin.y - camera.y, origin.z - camera.z);
            poses.scale(sx, sy, sz);
            modelView.pushPose();
            modelView.last().pose().set(poses.last().pose());
            RenderSystem.applyModelViewMatrix();
            AnomalyVolumeParams.Shape shape = AnomalyVolumeParams.shape(field.type());
            AnomalyRenderTypes.bindVolume(field.type(), shape, localCamera,
                    AnomalyVolumeParams.warp(field.type()),
                    AnomalyVolumeParams.density(field.type()) * fade, 0.0F);
            int rgb = color(field.type());
            int slices = distance > 40 ? 14 : 20;
            int stacks = distance > 40 ? 9 : 13;
            AnomalyBoltMesh.drawVolumeEllipsoid(buffers.getBuffer(AnomalyRenderTypes.volume()),
                    shape, slices, stacks, rgb >> 16, rgb >> 8 & 255, rgb & 255, (int) (235 * fade));
            buffers.endBatch(AnomalyRenderTypes.volume());
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            poses.popPose();
        }
    }

    private static boolean hasVisibleWorldVolume(List<VisibleField> visible) {
        for (VisibleField item : visible) {
            if (AnomalyRenderBudget.volumeFade(item.distance) <= 0) return false;
            if (AnomalyVolumeParams.hasWorldVolume(item.field.type())) return true;
        }
        return false;
    }

    private static boolean hasActiveZharkaTrigger(Vec3 center, long tick) {
        for (AnomalyClientStore.Trigger trigger : AnomalyClientStore.getTriggers()) {
            if (trigger.type() == AnomalyType.LIGHTER && trigger.expireGameTime() > tick
                    && center.distanceToSqr(trigger.x(), trigger.y(), trigger.z()) < 16.0D) {
                return true;
            }
        }
        return false;
    }

    private static AnomalyType insideType(Minecraft mc, String dimension) {
        if (mc.player == null) {
            return null;
        }
        long tick = mc.level == null ? 0 : mc.level.getGameTime();
        if (dimension.equals(insideCachedDimension) && tick == insideTick) {
            return insideCachedType;
        }
        AnomalyType inside = null;
        double best = Double.MAX_VALUE;
        Vec3 player = mc.player.position();
        for (AnomalyInstance field : AnomalyClientStore.getInstances()) {
            if (!field.dimensionId().equals(dimension)) {
                continue;
            }
            if (!AnomalyGround.touches(field, mc.level, mc.player.getBoundingBox())) {
                continue;
            }
            double distance = field.center().distanceToSqr(player);
            if (distance < best) {
                best = distance;
                inside = field.type();
            }
        }
        insideTick = tick;
        insideCachedType = inside;
        insideCachedDimension = dimension;
        return inside;
    }

    private static void drawBody(MultiBufferSource.BufferSource buffers, PoseStack poses, Vec3 camera,
                                 AnomalyType type, double time, long tick, long seed,
                                 float fade, int steps, boolean volume,
                                 DoubleBinaryOperator terrainOffset) {
        Matrix4fPose poseHolder = new Matrix4fPose(poses);
        switch (type) {
            case LIGHTER -> {
                AnomalyBoltMesh.drawZharkaGround(buffers.getBuffer(AnomalyRenderTypes.ember()),
                        poseHolder.pose, 0.72F, 0.24F, fade, seed, terrainOffset);
                AnomalyBoltMesh.drawZharkaIdleSmoke(
                        buffers.getBuffer(AnomalyRenderTypes.ribbon()), poseHolder.pose, time, fade, seed);
                AnomalyBoltMesh.drawHeatHaze(
                        buffers.getBuffer(AnomalyRenderTypes.heat()), poseHolder.pose, time,
                        volume ? fade * 0.60F : fade);
            }
            case ELECTRA -> drawElectraIdle(buffers, poseHolder.pose, camera, time, tick, seed, fade, steps, terrainOffset);
            case STEAM -> AnomalySteamMesh.idle(buffers.getBuffer(AnomalyRenderTypes.steam()),
                    poseHolder.pose, camera, time, seed, fade, terrainOffset);
            case KISSEL -> {
                AnomalyBoltMesh.drawLiquid(buffers.getBuffer(AnomalyRenderTypes.kissel()),
                        poseHolder.pose, time, fade, steps, terrainOffset);
                AnomalyBoltMesh.drawKisselFumes(
                        new AnomalyTerrainMesh(buffers.getBuffer(AnomalyRenderTypes.ribbon()), terrainOffset),
                        poseHolder.pose, camera, time, fade, seed, (int) (95 * fade));
            }
            case CAROUSEL -> drawCarousel(buffers.getBuffer(AnomalyRenderTypes.ribbon()),
                    poseHolder.pose, camera, time, fade, steps);
            case TRAMPOLINE -> drawTrampolineIdle(buffers, poseHolder.pose, camera, time, fade, seed, steps, terrainOffset);
            case BLACKHOLE -> drawBlackholeIdle(buffers.getBuffer(AnomalyRenderTypes.ribbon()),
                    buffers.getBuffer(AnomalyRenderTypes.energy()),
                    poseHolder.pose, camera, time, fade, steps);
        }
    }

    private static final class Matrix4fPose {
        final org.joml.Matrix4f pose;
        Matrix4fPose(PoseStack stack) { this.pose = stack.last().pose(); }
    }

    private static void drawElectraIdle(MultiBufferSource.BufferSource buffers, org.joml.Matrix4f pose, Vec3 camera,
                                        double time, long tick, long seed, float fade, int steps,
                                        DoubleBinaryOperator terrainOffset) {
        VertexConsumer energy = buffers.getBuffer(AnomalyRenderTypes.energy());
        double t = time * Math.PI / 120.0;
        float glowPulse = 0.72F + 0.28F * (float) Math.sin(t * 7.0 + (seed & 63L));
        AnomalyBoltMesh.drawGroundHalo(energy, pose, 0.85F, 56, 148, 255,
                (int) (fade * 46 * glowPulse), terrainOffset);

        int leaders = steps >= 40 ? 7 : steps >= 16 ? 5 : 4;
        int depth = steps >= 40 ? 4 : 3;
        for (int i = 0; i < leaders; i++) {
            int phase = (int) Math.floorMod(tick + i * 3L, 12L);
            if (phase > 9) continue;
            RandomSource random = RandomSource.create(seed + (tick + i * 3L) / 12L * 37L + i);
            double fx = random.nextDouble() * 1.44 - 0.72;
            double fz = random.nextDouble() * 1.44 - 0.72;
            double groundFrom = terrainOffset.applyAsDouble(fx, fz);
            Vec3 from = new Vec3(fx, groundFrom + 0.04, fz);
            double tx = random.nextDouble() * 1.15 - 0.575;
            double tz = random.nextDouble() * 1.15 - 0.575;
            double groundTo = terrainOffset.applyAsDouble(tx, tz);
            Vec3 to = new Vec3(tx, groundTo + 0.28 + random.nextDouble() * 0.58, tz);
            float life = (float) Math.sin(Math.PI * (phase + 0.5) / 10.0);
            int alpha = (int) (220 * fade * life);
            electraBolt(energy, pose, camera, random, from, to, 0.017F, alpha, depth);
            AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera, from, 0.055F, 130, 212, 255, (int) (alpha * 0.65F));
        }
    }

    /** Trampoline at rest: terrain-draped pressure cushion, rhythmic compression pulse and hovering air wisps. */
    private static void drawTrampolineIdle(MultiBufferSource.BufferSource buffers, org.joml.Matrix4f pose, Vec3 camera,
                                           double time, float fade, long seed, int steps,
                                           DoubleBinaryOperator terrainOffset) {
        VertexConsumer ribbon = buffers.getBuffer(AnomalyRenderTypes.ribbon());
        double t = time * Math.PI / 120.0;
        double beat = Math.pow(Math.max(0.0, Math.sin(t * 2.5)), 6.0);
        // Ground air-compression sheen (subtle, readable on both bright sand and dark grass).
        float haloRadius = 0.78F + 0.14F * (float) beat;
        AnomalyBoltMesh.drawGroundHalo(buffers.getBuffer(AnomalyRenderTypes.energy()), pose,
                haloRadius, 172, 198, 206, (int) (fade * (26 + 34 * beat)), terrainOffset);

        RandomSource random = RandomSource.create(seed);
        int lanes = steps >= 40 ? 22 : steps >= 24 ? 15 : steps >= 16 ? 11 : 7;
        for (int lane = 0; lane < lanes; lane++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = Math.sqrt(random.nextDouble()) * 0.80;
            double phase = random.nextDouble();
            double cycle = time / (96.0 + lane % 5 * 16.0) + phase;
            cycle -= Math.floor(cycle);
            double x = Math.cos(angle) * radius + Math.sin(t * 4.0 + lane * 2.1) * 0.03;
            double z = Math.sin(angle) * radius - Math.cos(t * 3.5 + lane * 1.7) * 0.03;
            double ground = terrainOffset.applyAsDouble(x, z);
            double y = ground + 0.06 + cycle * 0.26 - beat * 0.04;
            int alpha = (int) (fade * Math.sin(Math.PI * cycle) * (lane % 3 == 0 ? 115 : 78));
            Vec3 from = new Vec3(x, y, z);
            Vec3 to = new Vec3(x + 0.04 * Math.sin(angle + t * 4.0),
                    y + 0.11 + random.nextDouble() * 0.06,
                    z + 0.04 * Math.cos(angle - t * 4.0));
            AnomalyBoltMesh.drawRibbonSegment(ribbon, pose, camera, from, to,
                    0.028F, 0.014F, 0.0F, 1.0F, 186, 196, 192, alpha, alpha / 3);
        }
    }

    /** Carousel: subdued earthy dust tornado ribbons + low subtle ground dust skirt. */
    private static void drawCarousel(VertexConsumer ribbon, org.joml.Matrix4f pose, Vec3 camera,
                                     double time, float fade, int steps) {
        int lanes = steps >= 40 ? 18 : steps >= 24 ? 12 : steps >= 16 ? 9 : 6;
        int segments = steps >= 40 ? 10 : steps >= 24 ? 8 : 5;
        List<Vec3> path = new ArrayList<>(segments + 1);
        for (int lane = 0; lane < lanes; lane++) {
            double head = AnomalyMotion.cycle(time + lane * 1.7, lane);
            double length = 0.22 + 0.08 * Math.sin(lane * 2.3);
            double start = Math.max(0.0, head - length);
            double life = Math.sin(Math.PI * head);
            if (life <= 0.02 || head - start < 0.02) continue;
            path.clear();
            for (int step = 0; step <= segments; step++) {
                double u = start + (head - start) * (step / (double) segments);
                path.add(point(AnomalyType.CAROUSEL, u, time, lane));
            }
            int outerAlpha = (int) (fade * life * (lane % 3 == 0 ? 78 : 52));
            float width = 0.048F + (lane % 4 == 0 ? 0.012F : 0.0F);
            AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, path, width,
                    90, 80, 68, outerAlpha, false, true);
            AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, path, width * 0.42F,
                    136, 122, 102, (int) (outerAlpha * 0.65F), false, true);
        }
        double t = time * Math.PI / 120.0;
        int groundBands = steps >= 24 ? 6 : 4;
        List<Vec3> skirt = new ArrayList<>(7);
        for (int band = 0; band < groundBands; band++) {
            double baseA = band * (Math.PI * 2.0 / groundBands) + t * 3.0;
            skirt.clear();
            for (int step = 0; step <= 6; step++) {
                double frac = step / 6.0;
                double a = baseA + frac * 1.25;
                double r = 0.76 - frac * 0.20 + 0.04 * Math.sin(a * 3.0);
                skirt.add(new Vec3(Math.cos(a) * r, 0.045 + frac * 0.08, Math.sin(a) * r));
            }
            AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, skirt, 0.040F,
                    98, 88, 76, (int) (fade * 46), false, true);
        }
    }

    /** Blackhole outer gravitational spiral streams feeding the accretion disk & event horizon. */
    private static void drawBlackholeIdle(VertexConsumer ribbon, VertexConsumer energy, org.joml.Matrix4f pose,
                                          Vec3 camera, double time, float fade, int steps) {
        int lanes = steps >= 40 ? 16 : steps >= 24 ? 12 : 8;
        int segments = steps >= 24 ? 9 : 6;
        List<Vec3> path = new ArrayList<>(segments + 1);
        for (int lane = 0; lane < lanes; lane++) {
            double progress = AnomalyMotion.cycle(time * 1.2, lane);
            double headU = 1.0 - progress * 0.92;
            double tailU = Math.min(1.0, headU + 0.24);
            double life = Math.sin(Math.PI * progress);
            if (life <= 0.02 || tailU - headU < 0.02) continue;
            path.clear();
            for (int step = 0; step <= segments; step++) {
                double u = Mth.lerp(step / (double) segments, tailU, headU);
                path.add(point(AnomalyType.BLACKHOLE, u, time, lane));
            }
            int alpha = (int) (fade * life * 75);
            AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, path, 0.030F,
                    32, 26, 40, alpha, false, true);
        }
    }

    private static Vec3 point(AnomalyType type, double u, double time, int lane) {
        AnomalyMotion.Point p = AnomalyMotion.point(type, u, time, lane);
        return new Vec3(p.x(), p.y(), p.z());
    }

    private static void drawDischarge(MultiBufferSource.BufferSource buffers, PoseStack poses, Vec3 camera,
                                      AnomalyClientStore.Trigger trigger, float age, double time) {
        AnomalyType type = trigger.type();
        org.joml.Matrix4f pose = poses.last().pose();
        if (type == AnomalyType.STEAM) {
            AnomalySteamMesh.burst(buffers.getBuffer(AnomalyRenderTypes.steam()), pose,
                    camera, age, trigger.expireGameTime());
            return;
        }
        if (type == AnomalyType.LIGHTER) {
            if (trigger.windup()) {
                AnomalyBoltMesh.drawZharkaWindupFire(
                        buffers.getBuffer(AnomalyRenderTypes.fire()), pose, time, age, 0.9F);
                AnomalyBoltMesh.drawZharkaWindupField(
                        buffers.getBuffer(AnomalyRenderTypes.ribbon()), pose, time, age, 0.9F);
                AnomalyBoltMesh.drawHeatHaze(
                        buffers.getBuffer(AnomalyRenderTypes.heat()), pose, time, 0.7F + 0.3F * age);
            } else {
                AnomalyBoltMesh.drawZharkaEruptionFire(
                        buffers.getBuffer(AnomalyRenderTypes.fire()), pose, camera, time, age, 1.0F);
                AnomalyBoltMesh.drawZharkaEruptionField(
                        buffers.getBuffer(AnomalyRenderTypes.ribbon()), pose, time, age, 0.95F);
                AnomalyBoltMesh.drawHeatHaze(
                        buffers.getBuffer(AnomalyRenderTypes.heat()), pose, time, 1.0F);
            }
            return;
        }
        VertexConsumer ribbon = buffers.getBuffer(AnomalyRenderTypes.ribbon());
        VertexConsumer energy = buffers.getBuffer(AnomalyRenderTypes.energy());
        if (type == AnomalyType.KISSEL && !trigger.windup()) {
            AnomalyBoltMesh.drawKisselDischarge(ribbon, energy, pose, camera, age, 0.95F);
            return;
        }
        if (trigger.windup()) {
            if (type == AnomalyType.ELECTRA) {
                int leaders = 3 + (int) (age * 4.0F);
                RandomSource charge = RandomSource.create(trigger.expireGameTime());
                for (int i = 0; i < leaders; i++) {
                    double angle = charge.nextDouble() * Math.PI * 2.0D;
                    Vec3 rim = new Vec3(Math.cos(angle) * 1.15, 0.08, Math.sin(angle) * 1.15);
                    Vec3 core = new Vec3(0.0, 0.20, 0.0);
                    electraBolt(energy, pose, camera, charge, rim, core,
                            0.015F + 0.015F * age, (int) (110 + 140 * age), 4);
                }
                AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera, new Vec3(0.0, 0.22, 0.0),
                        0.15F + 0.14F * age, 130, 215, 255, (int) (140 * age));
                return;
            }
            if (type == AnomalyType.CAROUSEL) {
                RandomSource spin = RandomSource.create(trigger.expireGameTime());
                List<Vec3> arc = new ArrayList<>(7);
                for (int i = 0; i < 12; i++) {
                    double base = spin.nextDouble() * Math.PI * 2.0D;
                    double radius = 1.15 * (1.0 - age * 0.72);
                    double sweep = base + age * Math.PI * 7.0;
                    double y = 0.08 + age * 0.35 + (i % 3) * 0.09;
                    int streakAlpha = (int) (85 + 150 * age);
                    arc.clear();
                    for (int step = 0; step <= 6; step++) {
                        double a = sweep + step / 6.0 * 0.95;
                        arc.add(new Vec3(Math.cos(a) * radius, y + step * 0.025, Math.sin(a) * radius));
                    }
                    AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, arc, 0.062F,
                            164, 146, 122, streakAlpha, false, true);
                }
                return;
            }
            return;
        }
        switch (type) {
            case ELECTRA -> drawElectraDischarge(energy, pose, camera, trigger, age);
            case CAROUSEL -> drawCarouselDischarge(ribbon, pose, camera, trigger, age);
            case TRAMPOLINE -> drawTrampolineBurst(ribbon, energy, pose, camera, trigger, age);
            case BLACKHOLE -> drawBlackholeBurst(ribbon, energy, pose, camera, trigger, age);
            default -> {
            }
        }
    }

    private static void drawElectraDischarge(VertexConsumer energy, org.joml.Matrix4f pose, Vec3 camera,
                                             AnomalyClientStore.Trigger trigger, float age) {
        float base = 1.0F - age;
        float pulse = (age > 0.25F && age < 0.55F) ? 1.35F : 1.0F;
        int strikeAlpha = (int) Math.min(255, 245 * base * base * pulse);
        RandomSource random = RandomSource.create(trigger.expireGameTime() + (long) (age * 7));
        // Primary sky-to-ground lightning bolt + forked companion.
        Vec3 sky1 = new Vec3((random.nextDouble() - 0.5) * 0.35, 3.1, (random.nextDouble() - 0.5) * 0.35);
        electraBolt(energy, pose, camera, random, sky1, new Vec3(0.0, 0.05, 0.0), 0.056F, strikeAlpha, 5);
        Vec3 sky2 = new Vec3((random.nextDouble() - 0.5) * 0.9, 2.4, (random.nextDouble() - 0.5) * 0.9);
        electraBolt(energy, pose, camera, random, sky2, new Vec3(0.0, 0.08, 0.0), 0.032F, (int) (strikeAlpha * 0.72F), 4);
        // Central plasma detonation flash orb.
        AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera, new Vec3(0.0, 0.25, 0.0),
                0.55F * (0.4F + 0.6F * base), 150, 222, 255, (int) (strikeAlpha * 0.85F));
        // Radial ground-crawling shock bolts.
        for (int i = 0; i < 6; i++) {
            double angle = i * Math.PI * 2.0 / 6.0 + random.nextDouble() * 0.45;
            double radius = 1.15 + random.nextDouble() * 0.55;
            electraBolt(energy, pose, camera, random, new Vec3(0.0, 0.14, 0.0),
                    new Vec3(Math.cos(angle) * radius, 0.05, Math.sin(angle) * radius),
                    0.030F, (int) (strikeAlpha * 0.88F), 4);
        }
    }

    private static void drawCarouselDischarge(VertexConsumer ribbon, org.joml.Matrix4f pose, Vec3 camera,
                                              AnomalyClientStore.Trigger trigger, float age) {
        float fade = 1.0F - age;
        int columnAlpha = (int) (225 * fade * fade);
        float height = 2.9F * fade + 0.45F;
        float spread = 0.38F + age * 1.45F;
        RandomSource seed = RandomSource.create(trigger.expireGameTime());
        List<Vec3> path = new ArrayList<>(10);
        for (int lane = 0; lane < 14; lane++) {
            double phase = seed.nextDouble() * Math.PI * 2.0D;
            path.clear();
            for (int step = 0; step <= 9; step++) {
                double v = step / 9.0D;
                double a = phase + v * Math.PI * 3.4D + age * 2.5D;
                double r = spread * (0.48D + 0.52D * v);
                path.add(new Vec3(Math.cos(a) * r, 0.05 + v * height, Math.sin(a) * r));
            }
            AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, path, 0.075F * fade + 0.020F,
                    148, 134, 114, columnAlpha, false, true);
            AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, path, 0.036F * fade + 0.010F,
                    224, 206, 174, (int) (columnAlpha * 0.65F), false, true);
        }
    }

    /** Upward air-cannon shockcones + vertical pressure streaks + ground dust kick-up. */
    private static void drawTrampolineBurst(VertexConsumer ribbon, VertexConsumer energy, org.joml.Matrix4f pose,
                                            Vec3 camera, AnomalyClientStore.Trigger trigger, float age) {
        float fade = (1.0F - age) * (1.0F - age);
        RandomSource random = RandomSource.create(trigger.expireGameTime());
        // 3 stacked upward-blasting pressure shockcones.
        List<Vec3> cone = new ArrayList<>(13);
        for (int ring = 0; ring < 3; ring++) {
            double localAge = Mth.clamp(age * 1.35 - ring * 0.16, 0.0, 1.0);
            if (localAge <= 0.0 || localAge >= 1.0) continue;
            double y = 0.08 + localAge * (2.6 - ring * 0.35);
            double rad = 0.32 + localAge * (0.95 + ring * 0.25);
            int ringAlpha = (int) ((1.0 - localAge) * (1.0 - localAge) * 145);
            cone.clear();
            for (int step = 0; step <= 12; step++) {
                double a = step / 12.0 * Math.PI * 2.0 + ring * 0.7;
                cone.add(new Vec3(Math.cos(a) * rad, y + Math.sin(a * 3.0) * 0.04, Math.sin(a) * rad));
            }
            AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, cone, 0.085F * (1.0F - (float) localAge * 0.5F),
                    196, 214, 222, ringAlpha, true, false);
        }
        // High-velocity vertical air & dust jets.
        for (int lane = 0; lane < 26; lane++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = Math.sqrt(random.nextDouble()) * 0.85;
            double height = 0.95 + random.nextDouble() * 1.95;
            double x = Math.cos(angle) * radius;
            double z = Math.sin(angle) * radius;
            Vec3 from = new Vec3(x, 0.05 + age * height * 0.25, z);
            Vec3 to = new Vec3(x * 1.18, 0.22 + height * (0.52 + age * 0.70), z * 1.18);
            int alpha = (int) (fade * (85 + random.nextInt(85)));
            AnomalyBoltMesh.drawRibbonSegment(ribbon, pose, camera, from, to,
                    0.072F, 0.024F, 0.0F, 1.0F, 134, 132, 124, alpha, alpha / 4);
            if (lane % 3 == 0) {
                AnomalyBoltMesh.drawRibbonSegment(energy, pose, camera, from, to,
                        0.022F, 0.008F, 0.0F, 1.0F, 212, 228, 234, alpha / 2, 0);
            }
        }
    }

    /** Gravitational singularity collapse + muted dark pressure shockwave. */
    private static void drawBlackholeBurst(VertexConsumer ribbon, VertexConsumer energy, org.joml.Matrix4f pose,
                                           Vec3 camera, AnomalyClientStore.Trigger trigger, float age) {
        RandomSource random = RandomSource.create(trigger.expireGameTime());
        float fade = (1.0F - age) * (1.0F - age);
        for (int lane = 0; lane < 18; lane++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = 0.68 + random.nextDouble() * 1.25;
            double y = 0.46 + (random.nextDouble() - 0.5) * 0.8;
            Vec3 from = new Vec3(Math.cos(angle) * radius, y, Math.sin(angle) * radius);
            Vec3 to = new Vec3(Math.cos(angle - age * 1.1) * radius * (0.22 + age * 0.12),
                    0.46, Math.sin(angle - age * 1.1) * radius * (0.22 + age * 0.12));
            int alpha = (int) (fade * (85 + random.nextInt(70)));
            AnomalyBoltMesh.drawRibbonSegment(ribbon, pose, camera, from, to,
                    0.028F, 0.008F, 0.0F, 1.0F, 48, 38, 60, alpha, alpha / 3);
        }
        List<Vec3> ring = new ArrayList<>(17);
        double rad = 0.18 + age * 1.30;
        for (int step = 0; step <= 16; step++) {
            double a = step / 16.0 * Math.PI * 2.0;
            ring.add(new Vec3(Math.cos(a) * rad, 0.46 + Math.cos(a) * rad * 0.25, Math.sin(a) * rad));
        }
        AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, ring, 0.085F * fade + 0.018F,
                34, 24, 46, (int) (fade * 140), true, false);
        AnomalyBoltMesh.drawRibbonPolyline(energy, pose, camera, ring, 0.024F * fade + 0.008F,
                92, 68, 120, (int) (fade * 80), true, false);
    }

    /**
     * Three-pass additive Electra lightning channel with mitered polylines:
     * wide royal-blue aura, bright cyan body, razor-sharp white-hot core, plus forked branches.
     */
    private static void electraBolt(VertexConsumer energyMesh, org.joml.Matrix4f pose, Vec3 camera,
                                    RandomSource random, Vec3 from, Vec3 to, float width, int alpha, int depth) {
        if (alpha <= 0) {
            return;
        }
        List<Vec3> main = AnomalyBoltMesh.generateBoltPoints(random, from, to, depth, 0.56);
        AnomalyBoltMesh.drawRibbonPolyline(energyMesh, pose, camera, main, width * 2.8F,
                58, 146, 255, (int) (alpha * 0.42F), true, false);
        AnomalyBoltMesh.drawRibbonPolyline(energyMesh, pose, camera, main, width * 1.2F,
                156, 222, 255, (int) (alpha * 0.85F), true, false);
        AnomalyBoltMesh.drawRibbonPolyline(energyMesh, pose, camera, main, width * 0.48F,
                255, 255, 255, Math.min(255, alpha + 45), true, false);
        for (List<Vec3> branch : AnomalyBoltMesh.generateBranchPolylines(random, main, 2, 0.46, 0.52)) {
            AnomalyBoltMesh.drawRibbonPolyline(energyMesh, pose, camera, branch, width * 1.1F,
                    92, 178, 255, (int) (alpha * 0.48F), true, true);
            AnomalyBoltMesh.drawRibbonPolyline(energyMesh, pose, camera, branch, width * 0.42F,
                    225, 244, 255, (int) (alpha * 0.72F), true, true);
        }
    }

    private static int color(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> 0x9BCFFF;
            case KISSEL -> 0x8CFF2E;
            case CAROUSEL -> 0xA79C8B;
            case TRAMPOLINE -> 0xB9CED2;
            case STEAM -> 0xBAC7CD;
            case LIGHTER -> 0xFF751F;
            case BLACKHOLE -> 0xA588CD;
        };
    }
}                                                                                                                                                                                                                                                                                                                                                                                      
