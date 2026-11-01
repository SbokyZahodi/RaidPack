package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.anomalies.AnomalyInstance;
import com.example.examplemod.anomalies.AnomalyGround;
import com.example.examplemod.anomalies.AnomalyType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;
import net.minecraft.client.multiplayer.ClientLevel;

import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;

/** World-space animated fields, without field-sized camera-facing texture sheets. */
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
                && (screen != null || (!visible.isEmpty()
                    && AnomalyRenderBudget.volumeFade(visible.get(0).distance) > 0))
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
            VertexConsumer mesh = buffers.getBuffer(AnomalyRenderTypes.field());
            AnomalyTerrainSurface terrain = null;
            if (field.type() == AnomalyType.KISSEL || field.type() == AnomalyType.STEAM) {
                terrain = TERRAIN.computeIfAbsent(field.region(), ignored -> new AnomalyTerrainSurface());
                terrain.update(mc.level, field);
            }
            AnomalyTerrainSurface ground = terrain;
            java.util.function.DoubleBinaryOperator offset = ground == null ? (x, z) -> 0
                    : (x, z) -> (ground.height(x, z) + 0.035 - origin.y) / sy;
            drawBody(buffers, mesh, poses, localCamera, field.type(), time + Math.floorMod(seed, 997),
                    tick + Math.floorMod(seed, 97), seed, fade, AnomalyRenderBudget.surfaceSteps(distance),
                    volume && (screen != null || item.volumeDrawn), offset);
            VertexConsumer detail = buffers.getBuffer(AnomalyRenderTypes.field());
            if (ground != null) detail = new AnomalyTerrainMesh(detail, offset);
            AnomalyDetailMesh.idle(detail, poses.last().pose(),
                    localCamera, field.type(), time + Math.floorMod(seed, 997), seed, fade, distance > 40);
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
            if (!trigger.windup() && trigger.type() != AnomalyType.STEAM) {
                AnomalyDetailMesh.burst(buffers.getBuffer(AnomalyRenderTypes.field()), poses.last().pose(),
                        camera.subtract(origin), trigger.type(), age, trigger.expireGameTime(),
                        origin.distanceToSqr(camera) > 40 * 40);
            }
            poses.popPose();
        }
        buffers.endBatch();
        AnomalyRenderTypes.setBrightness(1.0F);
    }

    private static void syncFields(ClientLevel level) {
        List<AnomalyInstance> snapshot = AnomalyClientStore.getInstances();
        if (terrainLevel == level && terrainSnapshot == snapshot) return;
        if (terrainLevel != level) TERRAIN.clear();
        terrainLevel = level;
        terrainSnapshot = snapshot;
        // The store publishes immutable lists. Zone membership only changes on
        // publication, not on each rendered frame (ZoneRegion.hashCode is deep).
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
            // Include the complete plume, soft edges and ellipsoid, not just the region box.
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
            // The ground collision search walks 9+ block columns per field;
            // fields never move, so resolve the base at most every 10 ticks.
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
            // Large authored fields remain visible when their edge is close but the center is far away.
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
        // Select nearest fields first, then composite their transparent volumes far to near.
        List<VisibleField> volumes = new ArrayList<>();
        for (VisibleField item : visible) {
            if (volumes.size() >= AnomalyRenderBudget.MAX_VOLUMES
                    || AnomalyRenderBudget.volumeFade(item.distance) <= 0) break;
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
            int slices = distance > 40 ? 12 : 18;
            int stacks = distance > 40 ? 8 : 12;
            AnomalyBoltMesh.drawVolumeEllipsoid(buffers.getBuffer(AnomalyRenderTypes.volume()),
                    shape, slices, stacks, rgb >> 16, rgb >> 8 & 255, rgb & 255, (int) (220 * fade));
            buffers.endBatch(AnomalyRenderTypes.volume());
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            poses.popPose();
        }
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
        // The contact test walks block collisions for every field; a player
        // cannot enter a field mid-tick, so answer from the tick cache.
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

    private static void drawBody(MultiBufferSource.BufferSource buffers, VertexConsumer mesh, PoseStack poses, Vec3 camera,
                                 AnomalyType type, double time, long tick, long seed,
                                 float fade, int steps, boolean volume,
                                 java.util.function.DoubleBinaryOperator terrainOffset) {
        if (type == AnomalyType.LIGHTER) {
            AnomalyBoltMesh.drawZharkaGround(buffers.getBuffer(AnomalyRenderTypes.ember()),
                    poses.last().pose(), 0.57F, 0.22F, fade, seed);
        }
        int color = color(type);
        if (type == AnomalyType.LIGHTER) {
            AnomalyBoltMesh.drawZharkaIdleFire(
                    buffers.getBuffer(AnomalyRenderTypes.fire()), poses.last().pose(), time, fade, seed);
            AnomalyBoltMesh.drawZharkaIdleSmoke(
                    buffers.getBuffer(AnomalyRenderTypes.field()), poses.last().pose(), time, fade, seed);
            if (!volume) {
                AnomalyBoltMesh.drawHeatHaze(
                        buffers.getBuffer(AnomalyRenderTypes.heat()), poses.last().pose(), time, fade);
            }
            return;
        }
        if (type == AnomalyType.ELECTRA) {
            // Idle: crackling ground-to-air leaders (halo + white core); the
            // leader count and kink depth thin out with distance.
            int leaders = steps >= 40 ? 5 : steps >= 16 ? 4 : 3;
            int depth = steps >= 40 ? 4 : 3;
            for (int i = 0; i < leaders; i++) {
                int phase = (int) Math.floorMod(tick + i * 5, 16);
                if (phase > 8) continue;
                RandomSource random = RandomSource.create(seed + (tick + i * 5) / 16 * 31 + i);
                Vec3 from = new Vec3(random.nextDouble() * 1.4 - 0.7, 0.05,
                        random.nextDouble() * 1.4 - 0.7);
                Vec3 to = new Vec3(random.nextDouble() * 1.2 - 0.6, 0.3 + random.nextDouble() * 0.4,
                        random.nextDouble() * 1.2 - 0.6);
                float life = 1.0F - phase / 9.0F;
                electraBolt(mesh, poses, camera, random, from, to, 0.016F,
                        (int) (200 * fade * life), depth);
            }
            return;
        }
        if (type == AnomalyType.STEAM) {
            AnomalySteamMesh.idle(buffers.getBuffer(AnomalyRenderTypes.steam()), poses.last().pose(),
                    camera, time, seed, fade, terrainOffset);
            return;
        }
        if (type == AnomalyType.KISSEL) {
            AnomalyBoltMesh.drawLiquid(mesh, poses.last().pose(), time, fade, steps, terrainOffset);
            AnomalyBoltMesh.drawKisselFumes(new AnomalyTerrainMesh(mesh, terrainOffset), poses.last().pose(), camera,
                    time, fade, seed, (int) (200 * fade));
            AnomalySteamMesh.kissel(buffers.getBuffer(AnomalyRenderTypes.steam()), poses.last().pose(),
                    camera, time, seed, fade, terrainOffset);
            return;
        }
        if (type == AnomalyType.CAROUSEL) {
            drawCarousel(mesh, poses, camera, time, fade, steps);
            return;
        }
        if (type == AnomalyType.TRAMPOLINE) {
            drawTrampolineIdle(mesh, poses, camera, time, fade, seed, steps);
            return;
        }
        // Travelling fragments: lane count scales down with distance, keeping
        // the near-field silhouette intact while thinning the far vertex load.
        int lanes = steps >= 40 ? 18 : steps >= 24 ? 13 : steps >= 16 ? 10 : 7;
        int segments = steps >= 24 ? 8 : 5;
        for (int lane = 0; lane < lanes; lane++) {
            // Short traveling fragments, not complete geometric springs.
            double head = AnomalyMotion.cycle(time, lane);
            double length = 0.07 + 0.035 * Math.sin(lane * 3.7);
            double start = Math.max(0, head - length);
            double end = head;
            Vec3 previous = point(type, start, time, lane);
            for (int step = 1; step <= segments; step++) {
                double along = step / (double) segments;
                double u = start + (end - start) * along;
                Vec3 next = point(type, u, time, lane);
                float taper = (float) Math.sin(Math.PI * (along - 0.5 / segments));
                float life = (float) Math.sin(Math.PI * head);
                float width = 0.045F * taper;
                int alpha = (int) (fade * taper * life * 125);
                trail(mesh, poses, camera, previous, next, width, color, alpha);
                previous = next;
            }
        }
    }

    /** The Trampoline lies almost still: uneven dust wisps caught in compressed air. */
    private static void drawTrampolineIdle(VertexConsumer mesh, PoseStack poses, Vec3 camera,
                                           double time, float fade, long seed, int steps) {
        RandomSource random = RandomSource.create(seed);
        int lanes = steps >= 40 ? 24 : steps >= 24 ? 16 : steps >= 16 ? 12 : 8;
        for (int lane = 0; lane < lanes; lane++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = Math.sqrt(random.nextDouble()) * 0.82;
            double phase = random.nextDouble();
            double cycle = time / (95.0 + lane % 5 * 17.0) + phase;
            cycle -= Math.floor(cycle);
            double drift = Math.sin(time * 0.035 + lane * 2.1) * 0.035;
            double x = Math.cos(angle) * radius + drift;
            double z = Math.sin(angle) * radius - drift;
            double y = 0.035 + cycle * 0.19;
            int alpha = (int) (fade * Math.sin(Math.PI * cycle) * (lane % 4 == 0 ? 85 : 52));
            Vec3 from = new Vec3(x, y, z);
            Vec3 to = new Vec3(x + 0.025 * Math.sin(angle + time * 0.04),
                    y + 0.05 + random.nextDouble() * 0.045,
                    z + 0.025 * Math.cos(angle - time * 0.04));
            trail(mesh, poses, camera, from, to, 0.025F, 0xB8B4A6, alpha);
        }
    }

    /**
     * Layered dust ribbons for Carousel. The broad, low-alpha pass keeps the
     * field readable against pale terrain; the warm inner pass gives each
     * fragment a visible direction without turning the anomaly into a solid
     * beam. Both passes use the same points, so there is no extra animation
     * state or layout-like popping as the camera moves.
     */
    private static void drawCarousel(VertexConsumer mesh, PoseStack poses, Vec3 camera,
                                     double time, float fade, int steps) {
        int lanes = steps >= 40 ? 20 : steps >= 24 ? 14 : steps >= 16 ? 11 : 8;
        int segments = steps >= 40 ? 10 : steps >= 24 ? 7 : 5;
        for (int lane = 0; lane < lanes; lane++) {
            double head = AnomalyMotion.cycle(time + lane * 1.7, lane);
            double length = 0.09 + 0.035 * Math.sin(lane * 2.3);
            double start = Math.max(0.0, head - length);
            double life = Math.sin(Math.PI * head);
            if (life <= 0.0) {
                continue;
            }
            Vec3 previous = point(AnomalyType.CAROUSEL, start, time, lane);
            for (int step = 1; step <= segments; step++) {
                double along = step / (double) segments;
                double u = start + (head - start) * along;
                Vec3 next = point(AnomalyType.CAROUSEL, u, time, lane);
                float taper = (float) Math.sin(Math.PI * (along - 0.5 / segments));
                int dustAlpha = (int) (fade * taper * life * (lane % 3 == 0 ? 165 : 115));
                float dustWidth = 0.052F + (lane % 4 == 0 ? 0.012F : 0.0F);
                trail(mesh, poses, camera, previous, next, dustWidth,
                        0x887A6B, dustAlpha);
                trail(mesh, poses, camera, previous, next, dustWidth * 0.34F,
                        0xE0C18E, (int) (dustAlpha * 0.82F));
                previous = next;
            }
        }
    }

    private static Vec3 point(AnomalyType type, double u, double time, int lane) {
        AnomalyMotion.Point p = AnomalyMotion.point(type, u, time, lane);
        return new Vec3(p.x(), p.y(), p.z());
    }

    private static void drawDischarge(MultiBufferSource.BufferSource buffers, PoseStack poses, Vec3 camera,
                                      AnomalyClientStore.Trigger trigger, float age, double time) {
        AnomalyType type = trigger.type();
        int color = color(type);
        if (type == AnomalyType.STEAM) {
            AnomalySteamMesh.burst(buffers.getBuffer(AnomalyRenderTypes.steam()), poses.last().pose(),
                    camera, age, trigger.expireGameTime());
            return;
        }
        if (type == AnomalyType.LIGHTER) {
            if (trigger.windup()) {
                // Build-up hiss: low flames and smoke, without a glowing disk.
                AnomalyBoltMesh.drawZharkaWindupFire(
                        buffers.getBuffer(AnomalyRenderTypes.fire()), poses.last().pose(), time, age, 0.9F);
                AnomalyBoltMesh.drawZharkaWindupField(
                        buffers.getBuffer(AnomalyRenderTypes.field()), poses.last().pose(), time, age, 0.9F);
                AnomalyBoltMesh.drawHeatHaze(
                        buffers.getBuffer(AnomalyRenderTypes.heat()), poses.last().pose(), time, 0.7F + 0.3F * age);
            } else {
                // Eruption: turbulent flame column and uneven sideways jets.
                AnomalyBoltMesh.drawZharkaEruptionFire(
                        buffers.getBuffer(AnomalyRenderTypes.fire()), poses.last().pose(), time, age, 1.0F);
                AnomalyBoltMesh.drawZharkaEruptionField(
                        buffers.getBuffer(AnomalyRenderTypes.field()), poses.last().pose(), time, age, 0.95F);
                AnomalyBoltMesh.drawHeatHaze(
                        buffers.getBuffer(AnomalyRenderTypes.heat()), poses.last().pose(), time, 1.0F);
            }
            return;
        }
        VertexConsumer mesh = buffers.getBuffer(AnomalyRenderTypes.field());
        if (type == AnomalyType.KISSEL && !trigger.windup()) {
            AnomalyBoltMesh.drawKisselDischarge(mesh, poses.last().pose(), camera, age, 0.95F);
            return;
        }
        if (trigger.windup()) {
            if (type == AnomalyType.ELECTRA) {
                // Charge-up: converging leaders only, no rings.
                int leaders = 2 + (int) (age * 3.0F);
                RandomSource charge = RandomSource.create(trigger.expireGameTime());
                for (int i = 0; i < leaders; i++) {
                    double angle = charge.nextDouble() * Math.PI * 2.0D;
                    Vec3 rim = new Vec3(Math.cos(angle) * 1.05, 0.1, Math.sin(angle) * 1.05);
                    Vec3 core = new Vec3(0, 0.16, 0);
                    electraBolt(mesh, poses, camera, charge, rim, core,
                            0.012F + 0.014F * age, (int) (90 + 140 * age), 4);
                }
                return;
            }
            if (type == AnomalyType.CAROUSEL) {
                // Spin-up: dust streaks orbit faster and sink toward the eye, no rings.
                RandomSource spin = RandomSource.create(trigger.expireGameTime());
                int streaks = 10;
                for (int i = 0; i < streaks; i++) {
                    double base = spin.nextDouble() * Math.PI * 2.0D;
                    double radius = 1.1F * (1.0F - age * 0.72F);
                    double sweep = base + age * Math.PI * 6.0D;
                    double y = 0.08 + age * 0.25;
                    int streakAlpha = (int) (60 + 150 * age);
                    Vec3 prev = null;
                    for (int step = 0; step <= 6; step++) {
                        double a = sweep + step / 6.0D * 0.7D;
                        Vec3 p = new Vec3(Math.cos(a) * radius, y, Math.sin(a) * radius);
                        if (prev != null) {
                            trail(mesh, poses, camera, prev, p, 0.05F, 0xA79C8B, streakAlpha);
                        }
                        prev = p;
                    }
                }
                return;
            }
            return;
        }
        if (type == AnomalyType.ELECTRA) {
            // Double-stroke: bright attack, brief dip, smaller re-strike bump.
            float base = 1.0F - age;
            float pulse = (age > 0.3F && age < 0.6F) ? 1.35F : 1.0F;
            int strikeAlpha = (int) Math.min(255, 235 * base * base * pulse);
            // Channels hold for ~3 ticks each: crackling instead of per-frame mush.
            RandomSource random = RandomSource.create(trigger.expireGameTime() + (long) (age * 6));
            // Main sky-to-ground channel with halo + white core.
            Vec3 sky = new Vec3((random.nextDouble() - 0.5) * 0.3, 2.8, (random.nextDouble() - 0.5) * 0.3);
            electraBolt(mesh, poses, camera, random, sky, new Vec3(0, 0.06, 0), 0.05F, strikeAlpha, 5);
            // Radial ground web, no rings.
            for (int i = 0; i < 4; i++) {
                double angle = i * Math.PI * 2 / 4 + random.nextDouble() * 0.5;
                double radius = 1.1 + random.nextDouble() * 0.35;
                electraBolt(mesh, poses, camera, random, new Vec3(0, 0.14, 0),
                        new Vec3(Math.cos(angle) * radius, 0.05, Math.sin(angle) * radius),
                        0.03F, (int) (strikeAlpha * 0.85F), 5);
            }
            return;
        }
        if (type == AnomalyType.CAROUSEL) {
            // Eruption: a tall dust column that widens and settles as it ages, no rings.
            float fade = 1.0F - age;
            int columnAlpha = (int) (220 * fade * fade);
            float height = 2.6F * fade + 0.4F;
            float spread = 0.35F + age * 1.3F;
            RandomSource seed = RandomSource.create(trigger.expireGameTime());
            for (int lane = 0; lane < 12; lane++) {
                double phase = seed.nextDouble() * Math.PI * 2.0D;
                Vec3 prev = null;
                for (int step = 0; step <= 8; step++) {
                    double v = step / 8.0D;
                    double a = phase + v * Math.PI * 3.0D + age * 2.0D;
                    double r = spread * (0.55D + 0.45D * v);
                    Vec3 p = new Vec3(Math.cos(a) * r, 0.05 + v * height, Math.sin(a) * r);
                    if (prev != null) {
                        trail(mesh, poses, camera, prev, p, 0.06F * fade + 0.015F, 0xA79C8B, columnAlpha);
                        trail(mesh, poses, camera, prev, p, 0.03F * fade + 0.008F, 0xD8CDB8, columnAlpha / 2);
                    }
                    prev = p;
                }
            }
            return;
        }
        if (type == AnomalyType.TRAMPOLINE) {
            drawTrampolineBurst(mesh, poses, camera, trigger, age);
        } else if (type == AnomalyType.FUNNEL || type == AnomalyType.BLACKHOLE) {
            drawGravityBurst(mesh, poses, camera, trigger, age, color);
        }
    }

    /** A sudden upward shove of air and grit, with no concentric shockwave. */
    private static void drawTrampolineBurst(VertexConsumer mesh, PoseStack poses, Vec3 camera,
                                            AnomalyClientStore.Trigger trigger, float age) {
        float fade = (1.0F - age) * (1.0F - age);
        RandomSource random = RandomSource.create(trigger.expireGameTime());
        for (int lane = 0; lane < 30; lane++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = Math.sqrt(random.nextDouble()) * 0.85;
            double height = 0.8 + random.nextDouble() * 1.8;
            double x = Math.cos(angle) * radius;
            double z = Math.sin(angle) * radius;
            double sway = (random.nextDouble() - 0.5) * 0.28;
            Vec3 from = new Vec3(x, 0.04 + age * height * 0.22, z);
            Vec3 to = new Vec3(x * 1.25 + sway,
                    0.2 + height * (0.55 + age * 0.65), z * 1.25 - sway);
            int alpha = (int) (fade * (75 + random.nextInt(80)));
            trail(mesh, poses, camera, from, to, 0.075F, 0x77756E, alpha);
            trail(mesh, poses, camera, from, to, 0.022F, 0xD3D0C6, alpha / 2);
        }
        for (int lane = 0; lane < 12; lane++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = 0.1 + random.nextDouble() * 0.7;
            Vec3 from = new Vec3(Math.cos(angle) * radius, 0.04,
                    Math.sin(angle) * radius);
            Vec3 to = from.add(Math.cos(angle) * (0.2 + age * 0.7),
                    0.08 + random.nextDouble() * 0.18,
                    Math.sin(angle) * (0.2 + age * 0.7));
            trail(mesh, poses, camera, from, to, 0.038F, 0xA49B87,
                    (int) (fade * 100));
        }
    }

    private static void drawGravityBurst(VertexConsumer mesh, PoseStack poses, Vec3 camera,
                                         AnomalyClientStore.Trigger trigger, float age, int color) {
        RandomSource random = RandomSource.create(trigger.expireGameTime());
        float fade = (1.0F - age) * (1.0F - age);
        for (int lane = 0; lane < 24; lane++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = 0.7 + random.nextDouble() * 1.5;
            double y = random.nextDouble() * 1.3;
            Vec3 from = new Vec3(Math.cos(angle) * radius, y,
                    Math.sin(angle) * radius);
            Vec3 to = new Vec3(Math.cos(angle + age * 0.7) * radius * (0.32 + age * 0.2),
                    y + (random.nextDouble() - 0.5) * 0.5,
                    Math.sin(angle + age * 0.7) * radius * (0.32 + age * 0.2));
            trail(mesh, poses, camera, from, to, 0.045F, color,
                    (int) (fade * (90 + random.nextInt(100))));
        }
    }

    private static void bolt(VertexConsumer mesh, PoseStack poses, Vec3 camera, RandomSource random,
                             Vec3 from, Vec3 to, float width, int color, int alpha) {
        List<AnomalyBoltMesh.Segment> main = AnomalyBoltMesh.generateBolt(random, from, to, 4, 0.6);
        for (AnomalyBoltMesh.Segment s : main) trail(mesh, poses, camera, s.from(), s.to(), width, color, alpha);
        for (AnomalyBoltMesh.Segment s : AnomalyBoltMesh.generateBranches(random, main, 2, 0.4, 0.5)) {
            trail(mesh, poses, camera, s.from(), s.to(), width * 0.5F, color, alpha / 2);
        }
    }

    /**
     * Electra channel in three passes: wide blue halo, light-blue body and a
     * thin white-hot core. The core is what reads as sharp at any distance;
     * depth 4 gives 16 sections for idle flicker, depth 5 gives 32 for the
     * long discharge strike so kinks look detailed instead of polygonal.
     */
    private static void electraBolt(VertexConsumer mesh, PoseStack poses, Vec3 camera, RandomSource random,
                                    Vec3 from, Vec3 to, float width, int alpha, int depth) {
        if (alpha <= 0) {
            return;
        }
        List<AnomalyBoltMesh.Segment> main = AnomalyBoltMesh.generateBolt(random, from, to, depth, 0.55);
        for (AnomalyBoltMesh.Segment s : main) {
            trail(mesh, poses, camera, s.from(), s.to(), width * 2.2F, 0x6FB7FF, alpha / 4);
        }
        for (AnomalyBoltMesh.Segment s : main) {
            trail(mesh, poses, camera, s.from(), s.to(), width * 0.8F, 0xBFE0FF, (alpha * 3) / 4);
        }
        for (AnomalyBoltMesh.Segment s : main) {
            trail(mesh, poses, camera, s.from(), s.to(), width * 0.35F, 0xFFFFFF, Math.min(255, alpha + 30));
        }
        for (AnomalyBoltMesh.Segment s : AnomalyBoltMesh.generateBranches(random, main, 2, 0.45, 0.5)) {
            trail(mesh, poses, camera, s.from(), s.to(), width * 0.55F, 0xBFE0FF, alpha / 2);
        }
    }

    private static void trail(VertexConsumer mesh, PoseStack poses, Vec3 camera, Vec3 from, Vec3 to,
                              float width, int color, int alpha) {
        AnomalyBoltMesh.drawSoftSegment(mesh, poses.last().pose(), camera, from, to, width,
                color >> 16, color >> 8 & 255, color & 255, alpha);
    }

    private static int color(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> 0x9BCFFF;
            case KISSEL -> 0x8CFF2E;
            case CAROUSEL -> 0xA79C8B;
            case TRAMPOLINE -> 0xB9CED2;
            case STEAM -> 0xBAC7CD;
            case FUNNEL -> 0x8DA9B5;
            case LIGHTER -> 0xFF751F;
            case BLACKHOLE -> 0xA588CD;
        };
    }
}
