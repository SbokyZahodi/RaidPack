package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.anomalies.AnomalyGround;
import com.raidpack.anomalies.AnomalyInstance;
import com.raidpack.anomalies.AnomalyType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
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
    private static final int ORIGIN_REFRESH_TICKS = 100;
    private static final double RAD_FIELD_RANGE = 46.0D;
    private static final double RAD_FIELD_FULL_RANGE = 24.0D;
    private static final int MAX_VISIBLE_RAD_POCKETS = 3;
    private static final int RAD_GROUND_REFRESH_TICKS = 200;
    private static final int RAD_GROUND_RETRY_TICKS = 10;
    private static final int RAD_GROUND_GRID = 5;
    private static final double RAD_GROUND_SLOPE_CLAMP = 10.0D;
    // Own the source with per-shader fixed buffers: Oculus ignores endBatch(RenderType)
    // on its deferred source, while a single-buffer source would flush on every layer switch.
    private static final MultiBufferSource.BufferSource FIELD_BUFFERS =
            new AnomalyFastBuffers(AnomalyRenderTypes.newFieldBuffers());
    private static ClientLevel terrainLevel;
    private static List<AnomalyInstance> terrainSnapshot;
    private static List<AnomalyClientStore.DynamicExposure> radExposureSnapshot;
    private static final java.util.Map<FootprintKey, AnomalyTerrainSurface> TERRAIN =
            new java.util.HashMap<>();
    /** Ground origin of a field, keyed by stable world footprint so sync packets never wipe caches. */
    private static final java.util.Map<FootprintKey, CachedOrigin> FIELD_ORIGIN =
            new java.util.HashMap<>();
    private static final java.util.Map<RadPocketKey, CachedRadGround> RAD_POCKET_GROUND =
            new java.util.HashMap<>();
    private static final List<Vec3> SCRATCH_PATH = new ArrayList<>(18);
    private static final List<VisibleField> SCRATCH_VOLUMES = new ArrayList<>(AnomalyRenderBudget.MAX_VOLUMES);
    private static final List<AnomalyClientStore.Trigger> SCRATCH_TRIGGERS = new ArrayList<>(16);
    private static final List<VisibleRadPocket> SCRATCH_RAD_POCKETS = new ArrayList<>(MAX_VISIBLE_RAD_POCKETS + 1);
    private static long insideTick = Long.MIN_VALUE;
    private static AnomalyType insideCachedType;
    private static String insideCachedDimension;
    private static final org.joml.Matrix4f[] LIGHT_PACKS = createLightPacks();
    private static final org.joml.Matrix4f IDENTITY_VIEW = new org.joml.Matrix4f();

    private record RadPocketKey(String dimensionId, int centerX, int centerZ, int radius, int minY, int maxY) { }

    private static final class CachedRadGround {
        final double[] gridY = new double[RAD_GROUND_GRID * RAD_GROUND_GRID];
        double centerY;
        double minY, maxY;
        long updatedTick;
        boolean hasValid;
        boolean complete;

        double offsetAt(double dx, double dz, float radius) {
            double step = Math.max(2.0D, radius * 0.45D);
            double gx = Mth.clamp(dx / step + 2.0D, 0.0D, RAD_GROUND_GRID - 1.0D);
            double gz = Mth.clamp(dz / step + 2.0D, 0.0D, RAD_GROUND_GRID - 1.0D);
            int nearestX = (int) Math.round(gx);
            int nearestZ = (int) Math.round(gz);
            if (!Double.isFinite(gridY[nearestZ * RAD_GROUND_GRID + nearestX])) {
                return Double.NaN;
            }
            int x0 = Math.min(RAD_GROUND_GRID - 2, (int) Math.floor(gx));
            int z0 = Math.min(RAD_GROUND_GRID - 2, (int) Math.floor(gz));
            double tx = gx - x0;
            double tz = gz - z0;
            double w00 = (1.0D - tx) * (1.0D - tz);
            double w10 = tx * (1.0D - tz);
            double w01 = (1.0D - tx) * tz;
            double w11 = tx * tz;
            double sum = 0.0D;
            double weightSum = 0.0D;
            double y00 = gridY[z0 * RAD_GROUND_GRID + x0];
            if (Double.isFinite(y00)) { sum += y00 * w00; weightSum += w00; }
            double y10 = gridY[z0 * RAD_GROUND_GRID + x0 + 1];
            if (Double.isFinite(y10)) { sum += y10 * w10; weightSum += w10; }
            double y01 = gridY[(z0 + 1) * RAD_GROUND_GRID + x0];
            if (Double.isFinite(y01)) { sum += y01 * w01; weightSum += w01; }
            double y11 = gridY[(z0 + 1) * RAD_GROUND_GRID + x0 + 1];
            if (Double.isFinite(y11)) { sum += y11 * w11; weightSum += w11; }
            if (weightSum <= 1.0E-6D) {
                return Double.NaN;
            }
            return (sum / weightSum) - centerY;
        }
    }

    private record VisibleRadPocket(AnomalyClientStore.DynamicExposure pocket, CachedRadGround ground,
                                    float fade, double distanceSqr, long seed) { }

    private record FootprintKey(String dimensionId, int minX, int minY, int minZ,
                                int maxX, int maxY, int maxZ) {
        static FootprintKey of(com.raidpack.region.ZoneRegion region) {
            var min = region.min();
            var max = region.max();
            return new FootprintKey(region.dimensionId(),
                    min.getX(), min.getY(), min.getZ(),
                    max.getX(), max.getY(), max.getZ());
        }
    }

    private static final class CachedOrigin {
        Vec3 origin;
        long updatedTick;

        CachedOrigin(Vec3 origin, long updatedTick) {
            this.origin = origin;
            this.updatedTick = updatedTick;
        }
    }

    private static org.joml.Matrix4f[] createLightPacks() {
        org.joml.Matrix4f[] packs = new org.joml.Matrix4f[AnomalyLightEmitter.PACK_COUNT];
        for (int i = 0; i < packs.length; i++) {
            packs[i] = new org.joml.Matrix4f();
        }
        return packs;
    }

    private AnomalyFieldRenderer() { }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ClientSetup {
        private ClientSetup() { }

        @SubscribeEvent
        public static void onClientSetup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                com.raidpack.client.CompletedWorldRender.register(AnomalyFieldRenderer::renderCompletedWorld);
                com.raidpack.compat.oculus.OculusAnomalyLightUniforms.setProvider(
                        AnomalyFieldRenderer::fillSceneLightsForOculus);
            });
        }
    }

    /**
     * Runs after Oculus has composited the world and before the hand clears depth.
     * Drawing these late passes at AFTER_LEVEL injects them into the shader-pack
     * pipeline and corrupts its low-resolution buffers.
     */
    public static void renderCompletedWorld(Minecraft mc, float partial, PoseStack worldPose,
                                            org.joml.Matrix4f worldProjection) {
        if (mc.level == null || mc.player == null) return;
        AnomalyRenderView view = new AnomalyRenderView(worldPose.last().pose(), worldProjection);
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        long tick = mc.level.getGameTime();
        double time = (tick % 24000L) + partial;
        String dimension = mc.level.dimension().location().toString();
        syncFields(mc.level);
        List<VisibleField> visible = visibleFields(mc.level, dimension, camera, view);
        ScreenEffect screen = screenEffect(mc, dimension, partial);
        List<AnomalyLightEmitter.Light> lights = AnomalyRenderTypes.lightReady()
                ? collectLights(mc.level, dimension, camera, view, time, tick, partial)
                : List.of();
        collectVisibleTriggers(camera, view, tick);
        collectVisibleRadPockets(mc.level, dimension, camera, view, tick);
        boolean hasPlayerReactions = AnomalyReactionClient.hasAnyActive();
        boolean hasRoaming = com.raidpack.client.roaming.RoamingAnomalyRenderer.hasAnyActive(dimension);
        if (visible.isEmpty() && screen == null && lights.isEmpty() && SCRATCH_TRIGGERS.isEmpty()
                && SCRATCH_RAD_POCKETS.isEmpty() && !hasPlayerReactions && !hasRoaming) {
            return;
        }
        try (AnomalyRenderPass ignored = new AnomalyRenderPass(mc, view)) {
            drawFields(mc, view, camera, tick, partial, time, visible, screen, lights);
        }
    }

    private static void collectVisibleTriggers(Vec3 camera, AnomalyRenderView view, long tick) {
        SCRATCH_TRIGGERS.clear();
        for (AnomalyClientStore.Trigger trigger : AnomalyClientStore.getTriggers()) {
            if (trigger.expireGameTime() <= tick) {
                AnomalyClientStore.removeTrigger(trigger);
                continue;
            }
            double rx = trigger.x() - camera.x;
            double ry = trigger.y() - camera.y;
            double rz = trigger.z() - camera.z;
            if (rx * rx + ry * ry + rz * rz > RANGE * RANGE) continue;
            if (!view.visible(rx - 4, ry - 2, rz - 4, rx + 4, ry + 5, rz + 4)) continue;
            SCRATCH_TRIGGERS.add(trigger);
        }
    }

    private static void drawFields(Minecraft mc, AnomalyRenderView view, Vec3 camera,
                                   long tick, float partial, double time,
                                   List<VisibleField> visible, ScreenEffect screen,
                                   List<AnomalyLightEmitter.Light> lights) {
        PoseStack poses = view.poses();
        MultiBufferSource.BufferSource buffers = FIELD_BUFFERS;
        AnomalyRenderTypes.setTime((float) (time / 20.0));
        boolean needLight = !lights.isEmpty();
        String dimension = mc.level.dimension().location().toString();
        boolean hasRoamingVolumes = com.raidpack.client.roaming.RoamingAnomalyRenderer
                .hasVisibleVolumes(dimension, camera, view, partial);
        boolean needVolume = AnomalyRenderTypes.volumeReady()
                && (screen != null || hasVisibleWorldVolume(visible) || hasRoamingVolumes);
        boolean needHaze = needsHaze(visible)
                || com.raidpack.client.roaming.RoamingAnomalyRenderer.hasAnyActive(dimension);
        boolean captured = (needLight || needVolume || needHaze)
                && AnomalySceneCapture.capture(needLight || needHaze);
        if (needHaze) {
            AnomalyRenderTypes.configureHaze(view.projection());
        }
        boolean volume = false;
        float daylight = AnomalyPresentation.daylight(mc.level.getDayTime(), partial);
        if (captured && needLight && AnomalySceneCapture.hasDepth()) {
            int lightCount = AnomalyLightEmitter.pack(lights, LIGHT_PACKS);
            if (lightCount > 0) {
                org.joml.Matrix4f proj = view.projection();
                org.joml.Matrix4f invProj = new org.joml.Matrix4f(proj).invert();
                boolean airOnly = com.raidpack.compat.oculus.OculusAnomalyLightUniforms.isNativeShaderConsuming();
                AnomalyRenderTypes.drawLights(proj, invProj, daylight, LIGHT_PACKS, lightCount, airOnly);
                if (needVolume) {
                    AnomalySceneCapture.captureColorOnly();
                }
            }
        }
        if (captured && needVolume) {
            volume = true;
            drawVolumes(buffers, poses, camera, visible, screen, tick);
            if (screen == null && hasRoamingVolumes) {
                com.raidpack.client.roaming.RoamingAnomalyRenderer.drawVolumes(
                        dimension, buffers, poses, camera, view, time, partial);
            }
        }
        // Prepare adaptive crowd LOD and budgeted terrain refreshes (closest fields first).
        int totalVisible = visible.size();
        int terrainUpdates = 0;
        for (int rank = 0; rank < totalVisible; rank++) {
            VisibleField item = visible.get(rank);
            double effDist = AnomalyRenderBudget.effectiveDistance(item.distance, rank, totalVisible);
            item.effectiveDistance = effDist;
            item.steps = AnomalyRenderBudget.surfaceSteps(effDist);
            if (needsTerrain(item.field.type())) {
                AnomalyTerrainSurface terrain = TERRAIN.computeIfAbsent(item.key,
                        ignored -> new AnomalyTerrainSurface(item.field.region().sizeX(), item.field.region().sizeZ()));
                int stagger = (int) Math.floorMod(item.seed, 37L);
                if (terrain.needsUpdate(tick, stagger)
                        && terrainUpdates < AnomalyRenderBudget.MAX_TERRAIN_UPDATES_PER_FRAME) {
                    terrain.update(mc.level, item.field);
                    terrainUpdates++;
                }
                if (terrain.isPopulated()) {
                    item.terrain = terrain;
                }
            }
        }
        // Group fields by NightBrightness (at most 2 batches: dimmed non-emissive, then emissive)
        // and draw back-to-front so translucent layers stack naturally without per-quad CPU sorting.
        float dimmedBrightness = AnomalyPresentation.nightBrightness(AnomalyType.STEAM, daylight);
        boolean uniformDay = Math.abs(dimmedBrightness - 1.0F) < 0.001F;
        if (uniformDay) {
            AnomalyRenderTypes.setBrightness(1.0F);
            for (int i = totalVisible - 1; i >= 0; i--) {
                drawFieldItem(buffers, poses, camera, visible.get(i), time, tick, volume, screen != null);
            }
            drawRadPocketsAsh(buffers, poses, camera, time);
            drawRadPocketsIonization(buffers, poses, camera, time);
            buffers.endBatch();
        } else {
            boolean drewDimmed = false;
            AnomalyRenderTypes.setBrightness(dimmedBrightness);
            for (int i = totalVisible - 1; i >= 0; i--) {
                VisibleField item = visible.get(i);
                AnomalyType type = item.field.type();
                if (type == AnomalyType.ELECTRA || type == AnomalyType.KISSEL) continue;
                drawFieldItem(buffers, poses, camera, item, time, tick, volume, screen != null);
                drewDimmed = true;
            }
            if (!SCRATCH_RAD_POCKETS.isEmpty()) {
                drawRadPocketsAsh(buffers, poses, camera, time);
                drewDimmed = true;
            }
            if (drewDimmed) {
                buffers.endBatch();
            }
            boolean drewEmissive = false;
            AnomalyRenderTypes.setBrightness(1.0F);
            for (int i = totalVisible - 1; i >= 0; i--) {
                VisibleField item = visible.get(i);
                AnomalyType type = item.field.type();
                if (type != AnomalyType.ELECTRA && type != AnomalyType.KISSEL) continue;
                drawFieldItem(buffers, poses, camera, item, time, tick, volume, screen != null);
                drewEmissive = true;
            }
            if (!SCRATCH_RAD_POCKETS.isEmpty()) {
                drawRadPocketsIonization(buffers, poses, camera, time);
                drewEmissive = true;
            }
            if (drewEmissive) {
                buffers.endBatch();
            }
        }
        if (!SCRATCH_TRIGGERS.isEmpty()) {
            float brightness = Float.NaN;
            for (AnomalyClientStore.Trigger trigger : SCRATCH_TRIGGERS) {
                Vec3 origin = new Vec3(trigger.x(), trigger.y(), trigger.z());
                float age = Mth.clamp(1 - (trigger.expireGameTime() - tick - partial)
                        / trigger.ttlTicks(), 0, 1);
                poses.pushPose();
                poses.translate(origin.x - camera.x, origin.y - camera.y, origin.z - camera.z);
                float nextBrightness = AnomalyPresentation.nightBrightness(trigger.type(), daylight);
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
        }
        com.raidpack.client.roaming.RoamingAnomalyRenderer.drawBodiesAndEvents(
                mc, dimension, buffers, poses, camera, view, tick, partial, time, daylight);
        AnomalyPlayerVfxRenderer.renderAll(mc, buffers, poses, camera, partial, time);
        AnomalyRenderTypes.setBrightness(1.0F);
    }

    private static boolean needsHaze(List<VisibleField> visible) {
        if (!SCRATCH_TRIGGERS.isEmpty()) {
            return true;
        }
        for (VisibleField item : visible) {
            AnomalyType type = item.field.type();
            if (type == AnomalyType.STEAM || type == AnomalyType.LIGHTER || type == AnomalyType.KISSEL) {
                return true;
            }
        }
        return false;
    }

    private static void drawFieldItem(MultiBufferSource.BufferSource buffers, PoseStack poses, Vec3 camera,
                                      VisibleField item, double time, long tick,
                                      boolean volume, boolean hasScreenEffect) {
        AnomalyInstance field = item.field;
        float fade = item.fade;
        Vec3 origin = item.origin;
        poses.pushPose();
        poses.translate(origin.x - camera.x, origin.y - camera.y, origin.z - camera.z);
        float sx = item.sx, sy = item.sy, sz = item.sz;
        poses.scale(sx, sy, sz);
        Vec3 localCamera = new Vec3((camera.x - origin.x) / sx,
                (camera.y - origin.y) / sy, (camera.z - origin.z) / sz);
        long seed = item.seed;
        AnomalyTerrainSurface ground = item.terrain;
        DoubleBinaryOperator offset = ground == null ? (x, z) -> 0.0
                : (x, z) -> (ground.height(x, z) + 0.035 - origin.y) / sy;
        double fieldTime = time + Math.floorMod(seed, 997);
        long fieldTick = tick + Math.floorMod(seed, 97);
        int steps = item.steps;
        drawBody(buffers, poses, localCamera, field.type(), fieldTime, fieldTick, seed,
                fade, steps, volume && (hasScreenEffect || item.volumeDrawn), offset);
        if (field.type() == AnomalyType.BLACKHOLE
                || AnomalyRenderBudget.showSecondaryDetail(item.effectiveDistance)) {
            AnomalyDetailMesh.idle(buffers, poses.last().pose(), localCamera, field.type(),
                    fieldTime, seed, fade, steps, offset, new Vec3(sx, sy, sz));
        }
        poses.popPose();
    }

    private static boolean needsTerrain(AnomalyType type) {
        return type == AnomalyType.KISSEL || type == AnomalyType.STEAM
                || type == AnomalyType.LIGHTER || type == AnomalyType.ELECTRA
                || type == AnomalyType.TRAMPOLINE;
    }

    private static void syncFields(ClientLevel level) {
        List<AnomalyInstance> snapshot = AnomalyClientStore.getInstances();
        List<AnomalyClientStore.DynamicExposure> dynamicSnapshot = AnomalyClientStore.getDynamicExposures();
        if (terrainLevel == level && terrainSnapshot == snapshot && radExposureSnapshot == dynamicSnapshot) return;
        if (terrainLevel != level) {
            TERRAIN.clear();
            FIELD_ORIGIN.clear();
            RAD_POCKET_GROUND.clear();
        }
        terrainLevel = level;
        if (terrainSnapshot != snapshot) {
            terrainSnapshot = snapshot;
            java.util.Set<FootprintKey> active = new java.util.HashSet<>(snapshot.size() * 2);
            for (AnomalyInstance field : snapshot) {
                active.add(FootprintKey.of(field.region()));
            }
            TERRAIN.keySet().retainAll(active);
            FIELD_ORIGIN.keySet().retainAll(active);
        }
        if (radExposureSnapshot != dynamicSnapshot) {
            radExposureSnapshot = dynamicSnapshot;
            java.util.Set<RadPocketKey> activePockets = new java.util.HashSet<>(dynamicSnapshot.size() * 2);
            for (AnomalyClientStore.DynamicExposure exposure : dynamicSnapshot) {
                if (exposure.isRadiationPocket()) {
                    activePockets.add(new RadPocketKey(exposure.dimensionId(),
                            exposure.centerX(), exposure.centerZ(), exposure.radius(),
                            exposure.minY(), exposure.maxY()));
                }
            }
            RAD_POCKET_GROUND.keySet().retainAll(activePockets);
        }
        insideTick = Long.MIN_VALUE;
    }

    private static void collectVisibleRadPockets(ClientLevel level, String dimension, Vec3 camera,
                                                 AnomalyRenderView view, long tick) {
        SCRATCH_RAD_POCKETS.clear();
        List<AnomalyClientStore.DynamicExposure> exposures = AnomalyClientStore.getDynamicExposures();
        if (exposures.isEmpty()) {
            return;
        }
        for (int i = 0, size = exposures.size(); i < size; i++) {
            AnomalyClientStore.DynamicExposure exposure = exposures.get(i);
            if (!exposure.isRadiationPocket() || !exposure.dimensionId().equals(dimension)) {
                continue;
            }
            if (exposure.hasVerticalBounds()
                    && (camera.y < exposure.minY() - 14.0D || camera.y > exposure.maxY() + 26.0D)) {
                continue;
            }
            double cx = exposure.centerX() + 0.5D;
            double cz = exposure.centerZ() + 0.5D;
            double dx = cx - camera.x;
            double dz = cz - camera.z;
            double distSqr = dx * dx + dz * dz;
            double maxCenterDist = exposure.radius() + RAD_FIELD_RANGE;
            if (distSqr > maxCenterDist * maxCenterDist) {
                continue;
            }
            double edgeDist = Math.max(0.0D, Math.sqrt(distSqr) - exposure.radius());
            if (edgeDist >= RAD_FIELD_RANGE) {
                continue;
            }
            CachedRadGround ground = cachedRadGround(level, exposure, tick);
            if (!ground.hasValid) {
                continue;
            }
            double r = exposure.radius() + 4.0D;
            if (!view.visible(dx - r, ground.minY - camera.y - 2.0D, dz - r,
                    dx + r, ground.maxY - camera.y + 6.0D, dz + r)) {
                continue;
            }
            float fade = edgeDist <= RAD_FIELD_FULL_RANGE
                    ? 1.0F
                    : (float) ((RAD_FIELD_RANGE - edgeDist) / (RAD_FIELD_RANGE - RAD_FIELD_FULL_RANGE));
            long seed = (exposure.centerX() * 73428767L) ^ (exposure.centerZ() * 912931L) ^ exposure.radius();
            SCRATCH_RAD_POCKETS.add(new VisibleRadPocket(exposure, ground, fade, distSqr, seed));
        }
        if (SCRATCH_RAD_POCKETS.size() > 1) {
            SCRATCH_RAD_POCKETS.sort(Comparator.comparingDouble(VisibleRadPocket::distanceSqr));
            while (SCRATCH_RAD_POCKETS.size() > MAX_VISIBLE_RAD_POCKETS) {
                SCRATCH_RAD_POCKETS.remove(SCRATCH_RAD_POCKETS.size() - 1);
            }
        }
    }

    private static CachedRadGround cachedRadGround(ClientLevel level,
                                                   AnomalyClientStore.DynamicExposure exposure, long tick) {
        RadPocketKey key = new RadPocketKey(exposure.dimensionId(),
                exposure.centerX(), exposure.centerZ(), exposure.radius(),
                exposure.minY(), exposure.maxY());
        CachedRadGround cached = RAD_POCKET_GROUND.get(key);
        if (cached != null && tick >= cached.updatedTick) {
            long refreshWindow = cached.complete ? RAD_GROUND_REFRESH_TICKS : RAD_GROUND_RETRY_TICKS;
            if (tick - cached.updatedTick < refreshWindow) {
                return cached;
            }
        }
        if (cached == null) {
            cached = new CachedRadGround();
            RAD_POCKET_GROUND.put(key, cached);
        }
        int cx = exposure.centerX();
        int cz = exposure.centerZ();
        int step = Math.max(2, (int) Math.round(exposure.radius() * 0.45D));
        double centerRaw = AnomalyGround.openGroundInSlice(level, cx, cz, exposure.minY(), exposure.maxY());
        cached.updatedTick = tick;

        boolean allChunksLoaded = true;
        int validCount = 0;
        double sumY = 0.0D;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (int gz = 0; gz < RAD_GROUND_GRID; gz++) {
            int sz = cz + (gz - 2) * step;
            for (int gx = 0; gx < RAD_GROUND_GRID; gx++) {
                int sx = cx + (gx - 2) * step;
                if (level.getChunk(sx >> 4, sz >> 4, net.minecraft.world.level.chunk.ChunkStatus.FULL, false) == null) {
                    allChunksLoaded = false;
                }
                double raw = (gx == 2 && gz == 2)
                        ? centerRaw
                        : AnomalyGround.openGroundInSlice(level, sx, sz, exposure.minY(), exposure.maxY());
                cached.gridY[gz * RAD_GROUND_GRID + gx] = raw;
                if (Double.isFinite(raw)) {
                    validCount++;
                    sumY += raw;
                }
            }
        }
        if (validCount == 0) {
            cached.hasValid = false;
            cached.complete = allChunksLoaded;
            return cached;
        }
        double refY = Double.isFinite(centerRaw) ? centerRaw : (sumY / validCount);
        for (int i = 0; i < cached.gridY.length; i++) {
            double v = cached.gridY[i];
            if (Double.isFinite(v)) {
                double clamped = refY + Mth.clamp(v - refY, -RAD_GROUND_SLOPE_CLAMP, RAD_GROUND_SLOPE_CLAMP);
                cached.gridY[i] = clamped;
                if (clamped < minY) minY = clamped;
                if (clamped > maxY) maxY = clamped;
            }
        }
        cached.centerY = refY;
        cached.minY = minY;
        cached.maxY = maxY;
        cached.hasValid = true;
        cached.complete = allChunksLoaded;
        return cached;
    }

    private static void drawRadPocketsAsh(MultiBufferSource.BufferSource buffers, PoseStack poses,
                                          Vec3 camera, double time) {
        if (SCRATCH_RAD_POCKETS.isEmpty()) {
            return;
        }
        VertexConsumer ribbonBuffer = buffers.getBuffer(AnomalyRenderTypes.ribbon());
        for (int i = SCRATCH_RAD_POCKETS.size() - 1; i >= 0; i--) {
            VisibleRadPocket visible = SCRATCH_RAD_POCKETS.get(i);
            AnomalyClientStore.DynamicExposure pocket = visible.pocket();
            double ox = pocket.centerX() + 0.5D;
            double oy = visible.ground().centerY;
            double oz = pocket.centerZ() + 0.5D;
            poses.pushPose();
            poses.translate(ox - camera.x, oy - camera.y, oz - camera.z);
            float radius = pocket.radius();
            CachedRadGround ground = visible.ground();
            AnomalyRadiationMesh.emitAsh(ribbonBuffer, poses.last().pose(),
                    time, visible.seed(), visible.fade(), radius, pocket.isStrong(),
                    (dx, dz) -> ground.offsetAt(dx, dz, radius));
            poses.popPose();
        }
    }

    private static void drawRadPocketsIonization(MultiBufferSource.BufferSource buffers, PoseStack poses,
                                                 Vec3 camera, double time) {
        if (SCRATCH_RAD_POCKETS.isEmpty()) {
            return;
        }
        VertexConsumer energyBuffer = buffers.getBuffer(AnomalyRenderTypes.energy());
        for (int i = SCRATCH_RAD_POCKETS.size() - 1; i >= 0; i--) {
            VisibleRadPocket visible = SCRATCH_RAD_POCKETS.get(i);
            AnomalyClientStore.DynamicExposure pocket = visible.pocket();
            double ox = pocket.centerX() + 0.5D;
            double oy = visible.ground().centerY;
            double oz = pocket.centerZ() + 0.5D;
            poses.pushPose();
            poses.translate(ox - camera.x, oy - camera.y, oz - camera.z);
            Vec3 localCamera = new Vec3(camera.x - ox, camera.y - oy, camera.z - oz);
            float radius = pocket.radius();
            CachedRadGround ground = visible.ground();
            AnomalyRadiationMesh.emitIonization(energyBuffer, poses.last().pose(), localCamera,
                    time, visible.seed(), visible.fade(), radius, pocket.isStrong(),
                    (dx, dz) -> ground.offsetAt(dx, dz, radius));
            poses.popPose();
        }
    }

    private static List<VisibleField> visibleFields(ClientLevel level, String dimension, Vec3 camera, AnomalyRenderView view) {
        List<VisibleField> visible = new ArrayList<>();
        for (AnomalyInstance field : AnomalyClientStore.getInstances()) {
            if (!field.dimensionId().equals(dimension)) continue;
            var region = field.region();
            if (!AnomalyRenderBudget.withinHorizontalRange(camera.x, camera.z,
                    region.min().getX(), region.min().getZ(), region.max().getX(), region.max().getZ())) continue;
            // Conservative frustum rejection before any block collision sampling.
            float sx = region.sizeX() * 0.5F;
            float sz = region.sizeZ() * 0.5F;
            float sy = fieldHeightScale(field.type(), region.sizeY(), sx, sz);
            double roughX = region.min().getX() + sx - camera.x;
            double roughY = region.min().getY() - camera.y;
            double roughZ = region.min().getZ() + sz - camera.z;
            if (!view.visible(roughX - sx * 1.3, roughY - sy * 0.5 - AnomalyGround.SEARCH * 2, roughZ - sz * 1.3,
                    roughX + sx * 1.3, roughY + sy * 2 + AnomalyGround.SEARCH * 2 + 2.0, roughZ + sz * 1.3)) {
                continue;
            }
            FootprintKey key = FootprintKey.of(region);
            Vec3 origin = fieldOrigin(level, field, key);
            VisibleField item = new VisibleField(field, key, origin, sx, sy, sz, camera);
            if (item.fade <= 0) continue;
            double x = origin.x - camera.x, y = origin.y - camera.y, z = origin.z - camera.z;
            if (!view.visible(x - sx * 1.3, y - sy * 0.5 - AnomalyGround.SEARCH, z - sz * 1.3,
                    x + sx * 1.3, y + sy * 2 + AnomalyGround.SEARCH, z + sz * 1.3)) continue;
            visible.add(item);
        }
        visible.sort(Comparator.comparingDouble(item -> item.distance));
        return visible;
    }

    private static final class VisibleField {
        final AnomalyInstance field;
        final FootprintKey key;
        final Vec3 origin;
        final float sx, sy, sz, fade;
        final double distance;
        final long seed;
        double effectiveDistance;
        int steps;
        AnomalyTerrainSurface terrain;
        boolean volumeDrawn;

        VisibleField(AnomalyInstance field, FootprintKey key, Vec3 origin,
                     float sx, float sy, float sz, Vec3 camera) {
            this.field = field;
            this.key = key;
            this.origin = origin;
            this.sx = sx;
            this.sy = sy;
            this.sz = sz;
            this.seed = key.hashCode() * 31L + field.type().ordinal();
            double dx = Math.max(0, Math.abs(camera.x - origin.x) - sx);
            double dy = Math.max(0, Math.max(origin.y - camera.y, camera.y - (origin.y + sy * 2)));
            double dz = Math.max(0, Math.abs(camera.z - origin.z) - sz);
            distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            fade = (float) Mth.clamp((RANGE - distance) / 24.0, 0.0, 1.0);
        }
    }

    private static Vec3 fieldOrigin(ClientLevel level, AnomalyInstance field, FootprintKey key) {
        long tick = level == null ? 0 : level.getGameTime();
        CachedOrigin cached = FIELD_ORIGIN.get(key);
        int stagger = Math.floorMod(key.hashCode(), 31);
        if (cached == null || tick < cached.updatedTick
                || tick - cached.updatedTick >= ORIGIN_REFRESH_TICKS + stagger) {
            Vec3 center = field.center();
            double base = level == null ? field.region().min().getY()
                    : AnomalyGround.surface(level, center.x, center.z, field.region().min().getY());
            Vec3 resolved = new Vec3(center.x, base + 0.035, center.z);
            if (cached == null) {
                if (FIELD_ORIGIN.size() > 2048) {
                    FIELD_ORIGIN.clear();
                }
                FIELD_ORIGIN.put(key, new CachedOrigin(resolved, tick));
            } else {
                cached.origin = resolved;
                cached.updatedTick = tick;
            }
            return resolved;
        }
        return cached.origin;
    }

    /**
     * Gathers dynamic colored point lights from all in-range anomalies and active
     * discharges whose light sphere intersects the camera frustum — including
     * offscreen or behind-camera fields whose light still spills onto visible surfaces.
     */
    /**
     * Collects dynamic anomaly point lights directly in scene space (world-relative-to-camera)
     * for Oculus shaderpacks (Hysteria, Zone Lite) so surface illumination uses true G-buffer albedo.
     */
    private static int fillSceneLightsForOculus(Minecraft mc, float partial, org.joml.Matrix4f[] packs) {
        if (mc.level == null || mc.player == null) {
            return 0;
        }
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        long tick = mc.level.getGameTime();
        double time = (tick % 24000L) + partial;
        String dimension = mc.level.dimension().location().toString();
        syncFields(mc.level);
        List<AnomalyLightEmitter.Light> lights = collectLights(
                mc.level, dimension, camera, null, IDENTITY_VIEW, time, tick, partial);
        return AnomalyLightEmitter.pack(lights, packs);
    }

    private static List<AnomalyLightEmitter.Light> collectLights(
            ClientLevel level, String dimension, Vec3 camera, AnomalyRenderView view,
            double time, long tick, float partial) {
        return collectLights(level, dimension, camera, view, view.worldView(), time, tick, partial);
    }

    private static List<AnomalyLightEmitter.Light> collectLights(
            ClientLevel level, String dimension, Vec3 camera, AnomalyRenderView view,
            org.joml.Matrix4f worldView, double time, long tick, float partial) {
        List<AnomalyLightEmitter.Light> result = new ArrayList<>();
        for (AnomalyInstance field : AnomalyClientStore.getInstances()) {
            AnomalyType type = field.type();
            if (type == AnomalyType.STEAM || type == AnomalyType.CAROUSEL || type == AnomalyType.TRAMPOLINE) {
                continue;
            }
            if (!field.dimensionId().equals(dimension)) continue;
            var region = field.region();
            if (!AnomalyRenderBudget.withinHorizontalRange(camera.x, camera.z,
                    region.min().getX(), region.min().getZ(), region.max().getX(), region.max().getZ())) continue;
            float sx = region.sizeX() * 0.5F;
            float sz = region.sizeZ() * 0.5F;
            if (type == AnomalyType.LIGHTER || type == AnomalyType.BLACKHOLE) {
                double cdx = Math.max(0, Math.abs(camera.x - (region.min().getX() + sx)) - sx);
                double cdz = Math.max(0, Math.abs(camera.z - (region.min().getZ() + sz)) - sz);
                if (cdx * cdx + cdz * cdz > 56.0 * 56.0) continue;
            }
            FootprintKey key = FootprintKey.of(region);
            Vec3 origin = fieldOrigin(level, field, key);
            float sy = fieldHeightScale(type, region.sizeY(), sx, sz);
            double dx = Math.max(0, Math.abs(camera.x - origin.x) - sx);
            double dy = Math.max(0, Math.max(origin.y - camera.y, camera.y - (origin.y + sy * 2)));
            double dz = Math.max(0, Math.abs(camera.z - origin.z) - sz);
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            float fade = (float) Mth.clamp((RANGE - distance) / 24.0, 0.0, 1.0);
            if (fade <= 0.0F) continue;
            long seed = key.hashCode() * 31L + type.ordinal();
            double fieldTime = time + Math.floorMod(seed, 997);
            AnomalyLightEmitter.Spec spec = AnomalyLightEmitter.idle(type, sx, sz, fieldTime, seed, fade);
            if (spec == null) continue;
            double rx = origin.x - camera.x;
            double ry = origin.y + spec.heightOffset() - camera.y;
            double rz = origin.z - camera.z;
            double r = spec.radius();
            if (view != null && !view.visible(rx - r, ry - r, rz - r, rx + r, ry + r, rz + r)) continue;
            result.add(AnomalyLightEmitter.build(worldView, rx, ry, rz, spec, false));
        }
        double triggerRange = RANGE + 20.0;
        for (AnomalyClientStore.Trigger trigger : AnomalyClientStore.getTriggers()) {
            if (trigger.expireGameTime() <= tick) continue;
            double tx = trigger.x() - camera.x;
            double ty = trigger.y() - camera.y;
            double tz = trigger.z() - camera.z;
            if (tx * tx + ty * ty + tz * tz > triggerRange * triggerRange) continue;
            float age = Mth.clamp(1.0F - (trigger.expireGameTime() - tick - partial)
                    / trigger.ttlTicks(), 0.0F, 1.0F);
            AnomalyLightEmitter.Spec spec = AnomalyLightEmitter.trigger(
                    trigger.type(), trigger.windup(), age, time);
            if (spec == null || spec.intensity() <= 0.02F) continue;
            double ry = ty + spec.heightOffset();
            double r = spec.radius();
            if (view != null && !view.visible(tx - r, ry - r, tz - r, tx + r, ry + r, tz + r)) continue;
            result.add(AnomalyLightEmitter.build(worldView, tx, ry, tz, spec, true));
        }
        com.raidpack.client.roaming.RoamingAnomalyRenderer.collectLights(
                dimension, camera, view, worldView, time, partial, result);
        return result;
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
        SCRATCH_VOLUMES.clear();
        int maxVolumes = AnomalyRenderBudget.maxVolumes(visible.size());
        for (VisibleField item : visible) {
            if (SCRATCH_VOLUMES.size() >= maxVolumes
                    || AnomalyRenderBudget.volumeFade(item.distance) <= 0) break;
            if (!AnomalyVolumeParams.hasWorldVolume(item.field.type())) {
                continue;
            }
            double zharkaRange = Math.max(4.0D, Math.max(item.sx, item.sz) + 1.0D);
            if (item.field.type() == AnomalyType.LIGHTER
                    && hasActiveZharkaTrigger(item.field.center(), tick, zharkaRange * zharkaRange)) {
                continue;
            }
            SCRATCH_VOLUMES.add(item);
        }
        for (int i = SCRATCH_VOLUMES.size() - 1; i >= 0; i--) {
            VisibleField item = SCRATCH_VOLUMES.get(i);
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
            int slices = AnomalyRenderBudget.volumeSlices(distance);
            int stacks = AnomalyRenderBudget.volumeStacks(distance);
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

    static float fieldHeightScale(AnomalyType type, int sizeY, float sx, float sz) {
        float footprint = Math.max(sx, sz);
        float maxY = type == AnomalyType.STEAM
                ? Math.max(3.0F, footprint)
                : Math.max(5.0F, footprint * 1.5F);
        return Math.min(sizeY, maxY);
    }

    private static boolean hasActiveZharkaTrigger(Vec3 center, long tick, double maxDistanceSqr) {
        for (AnomalyClientStore.Trigger trigger : AnomalyClientStore.getTriggers()) {
            if (trigger.type() == AnomalyType.LIGHTER && trigger.expireGameTime() > tick
                    && center.distanceToSqr(trigger.x(), trigger.y(), trigger.z()) < maxDistanceSqr) {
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
        org.joml.Matrix4f pose = poses.last().pose();
        switch (type) {
            case LIGHTER -> {
                AnomalyBoltMesh.drawZharkaGround(buffers.getBuffer(AnomalyRenderTypes.ember()),
                        pose, 0.72F, 0.24F, fade, seed, terrainOffset, steps);
                AnomalyBoltMesh.drawZharkaIdleSmoke(
                        buffers.getBuffer(AnomalyRenderTypes.ribbon()), pose, time, fade, seed, steps);
                AnomalySteamMesh.zharkaIdle(buffers.getBuffer(AnomalyRenderTypes.haze()),
                        pose, camera, time, seed, fade, terrainOffset, steps);
                AnomalyBoltMesh.drawHeatHaze(
                        buffers.getBuffer(AnomalyRenderTypes.heat()), pose, time,
                        volume ? fade * 0.60F : fade, steps);
            }
            case ELECTRA -> drawElectraIdle(buffers, pose, camera, time, tick, seed, fade, steps, terrainOffset);
            case STEAM -> AnomalySteamMesh.idle(buffers.getBuffer(AnomalyRenderTypes.haze()),
                    pose, camera, time, seed, fade, terrainOffset, steps);
            case KISSEL -> {
                AnomalyBoltMesh.drawLiquid(buffers.getBuffer(AnomalyRenderTypes.kissel()),
                        pose, time, fade, steps, terrainOffset);
                if (steps >= 16) {
                    AnomalySteamMesh.kissel(buffers.getBuffer(AnomalyRenderTypes.haze()),
                            pose, camera, time, seed, fade, terrainOffset);
                    AnomalyBoltMesh.drawKisselFumes(
                            new AnomalyTerrainMesh(buffers.getBuffer(AnomalyRenderTypes.ribbon()), terrainOffset),
                            pose, camera, time, fade, seed, (int) (95 * fade), steps);
                }
            }
            case CAROUSEL -> drawCarousel(buffers.getBuffer(AnomalyRenderTypes.ribbon()),
                    pose, camera, time, fade, steps);
            case TRAMPOLINE -> drawTrampolineIdle(buffers, pose, camera, time, fade, seed, steps, terrainOffset);
            case BLACKHOLE -> drawBlackholeIdle(buffers.getBuffer(AnomalyRenderTypes.ribbon()),
                    pose, camera, time, fade, steps);
        }
    }

    private static void drawElectraIdle(MultiBufferSource.BufferSource buffers, org.joml.Matrix4f pose, Vec3 camera,
                                        double time, long tick, long seed, float fade, int steps,
                                        DoubleBinaryOperator terrainOffset) {
        VertexConsumer energy = buffers.getBuffer(AnomalyRenderTypes.energy());
        double t = time * Math.PI / 120.0;
        float glowPulse = 0.76F + 0.24F * (float) Math.sin(t * 7.0 + (seed & 63L));
        AnomalyBoltMesh.drawGroundHalo(energy, pose, 0.96F, 48, 148, 255,
                (int) (fade * 36 * glowPulse), terrainOffset, steps);

        int leaders = steps >= 40 ? 7 : steps >= 24 ? 5 : steps >= 16 ? 3 : 2;
        int depth = steps >= 40 ? 4 : steps >= 24 ? 3 : 2;
        int branches = steps >= 40 ? 2 : steps >= 16 ? 1 : 0;
        int passes = steps >= 40 ? 3 : steps >= 16 ? 2 : 1;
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
            electraBolt(energy, pose, camera, random, from, to, 0.017F, alpha, depth, branches, passes);
            if (steps >= 16) {
                AnomalyBoltMesh.drawEnergyOrb(energy, pose, camera.x, camera.y, camera.z,
                        fx, groundFrom + 0.04, fz, 0.055F, 130, 212, 255, (int) (alpha * 0.65F));
            }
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
                haloRadius, 172, 198, 206, (int) (fade * (26 + 34 * beat)), terrainOffset, steps);

        RandomSource random = RandomSource.create(seed);
        int lanes = steps >= 40 ? 20 : steps >= 24 ? 13 : steps >= 16 ? 8 : 4;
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
            double toX = x + 0.04 * Math.sin(angle + t * 4.0);
            double toY = y + 0.11 + random.nextDouble() * 0.06;
            double toZ = z + 0.04 * Math.cos(angle - t * 4.0);
            AnomalyBoltMesh.drawRibbonSegment(ribbon, pose, camera.x, camera.y, camera.z,
                    x, y, z, toX, toY, toZ,
                    0.028F, 0.014F, 0.0F, 1.0F, 186, 196, 192, alpha, alpha / 3);
        }
    }

    /** Carousel: subdued earthy dust tornado ribbons + low subtle ground dust skirt. */
    private static void drawCarousel(VertexConsumer ribbon, org.joml.Matrix4f pose, Vec3 camera,
                                     double time, float fade, int steps) {
        int lanes = steps >= 40 ? 16 : steps >= 24 ? 10 : steps >= 16 ? 7 : 4;
        int segments = steps >= 40 ? 9 : steps >= 24 ? 7 : steps >= 16 ? 5 : 4;
        boolean dualPass = steps >= 24;
        for (int lane = 0; lane < lanes; lane++) {
            double head = AnomalyMotion.cycle(time + lane * 1.7, lane);
            double length = 0.22 + 0.08 * Math.sin(lane * 2.3);
            double start = Math.max(0.0, head - length);
            double life = Math.sin(Math.PI * head);
            if (life <= 0.02 || head - start < 0.02) continue;
            SCRATCH_PATH.clear();
            for (int step = 0; step <= segments; step++) {
                double u = start + (head - start) * (step / (double) segments);
                SCRATCH_PATH.add(point(AnomalyType.CAROUSEL, u, time, lane));
            }
            int outerAlpha = (int) (fade * life * (lane % 3 == 0 ? 78 : 52));
            float width = 0.048F + (lane % 4 == 0 ? 0.012F : 0.0F);
            if (dualPass) {
                AnomalyBoltMesh.drawRibbonPolyline2Pass(ribbon, pose, camera, SCRATCH_PATH, false, true,
                        width, 90, 80, 68, outerAlpha,
                        width * 0.42F, 136, 122, 102, (int) (outerAlpha * 0.65F));
            } else {
                AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, SCRATCH_PATH, width,
                        104, 92, 78, outerAlpha, false, true);
            }
        }
        int groundBands = steps >= 40 ? 6 : steps >= 24 ? 4 : steps >= 16 ? 3 : 0;
        if (groundBands == 0) {
            return;
        }
        double t = time * Math.PI / 120.0;
        int skirtSteps = steps >= 24 ? 6 : 4;
        for (int band = 0; band < groundBands; band++) {
            double baseA = band * (Math.PI * 2.0 / groundBands) + t * 3.0;
            SCRATCH_PATH.clear();
            for (int step = 0; step <= skirtSteps; step++) {
                double frac = step / (double) skirtSteps;
                double a = baseA + frac * 1.25;
                double r = 0.76 - frac * 0.20 + 0.04 * Math.sin(a * 3.0);
                SCRATCH_PATH.add(new Vec3(Math.cos(a) * r, 0.045 + frac * 0.08, Math.sin(a) * r));
            }
            AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, SCRATCH_PATH, 0.040F,
                    98, 88, 76, (int) (fade * 46), false, true);
        }
    }

    /** Blackhole outer gravitational spiral streams feeding the accretion disk & event horizon. */
    private static void drawBlackholeIdle(VertexConsumer ribbon, org.joml.Matrix4f pose,
                                          Vec3 camera, double time, float fade, int steps) {
        int lanes = steps >= 40 ? 14 : steps >= 24 ? 10 : steps >= 16 ? 6 : 4;
        int segments = steps >= 40 ? 8 : steps >= 24 ? 6 : steps >= 16 ? 5 : 4;
        for (int lane = 0; lane < lanes; lane++) {
            double progress = AnomalyMotion.cycle(time * 1.2, lane);
            double headU = 1.0 - progress * 0.92;
            double tailU = Math.min(1.0, headU + 0.24);
            double life = Math.sin(Math.PI * progress);
            if (life <= 0.02 || tailU - headU < 0.02) continue;
            SCRATCH_PATH.clear();
            for (int step = 0; step <= segments; step++) {
                double u = Mth.lerp(step / (double) segments, tailU, headU);
                SCRATCH_PATH.add(point(AnomalyType.BLACKHOLE, u, time, lane));
            }
            int alpha = (int) (fade * life * 48);
            AnomalyBoltMesh.drawRibbonPolyline(ribbon, pose, camera, SCRATCH_PATH, 0.020F,
                    14, 11, 20, alpha, false, true);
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
            AnomalySteamMesh.burst(buffers.getBuffer(AnomalyRenderTypes.haze()), pose,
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
                AnomalySteamMesh.zharkaBurst(
                        buffers.getBuffer(AnomalyRenderTypes.haze()), pose, camera, age, trigger.expireGameTime());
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
        electraBolt(energyMesh, pose, camera, random, from, to, width, alpha, depth, 2, 3);
    }

    private static void electraBolt(VertexConsumer energyMesh, org.joml.Matrix4f pose, Vec3 camera,
                                    RandomSource random, Vec3 from, Vec3 to, float width, int alpha,
                                    int depth, int branchCount, int passes) {
        if (alpha <= 0) {
            return;
        }
        List<Vec3> main = AnomalyBoltMesh.generateBoltPoints(random, from, to, depth, 0.56);
        if (passes >= 3) {
            AnomalyBoltMesh.drawRibbonPolyline3Pass(energyMesh, pose, camera, main, true, false,
                    width * 2.8F, 58, 146, 255, (int) (alpha * 0.42F),
                    width * 1.2F, 156, 222, 255, (int) (alpha * 0.85F),
                    width * 0.48F, 255, 255, 255, Math.min(255, alpha + 45));
        } else if (passes == 2) {
            AnomalyBoltMesh.drawRibbonPolyline2Pass(energyMesh, pose, camera, main, true, false,
                    width * 2.5F, 82, 168, 255, (int) (alpha * 0.55F),
                    width * 0.65F, 245, 250, 255, Math.min(255, alpha + 35));
        } else {
            AnomalyBoltMesh.drawRibbonPolyline(energyMesh, pose, camera, main, width * 1.5F,
                    160, 224, 255, alpha, true, false);
        }
        if (branchCount <= 0) {
            return;
        }
        for (List<Vec3> branch : AnomalyBoltMesh.generateBranchPolylines(random, main, branchCount, 0.46, 0.52)) {
            if (passes >= 3) {
                AnomalyBoltMesh.drawRibbonPolyline2Pass(energyMesh, pose, camera, branch, true, true,
                        width * 1.1F, 92, 178, 255, (int) (alpha * 0.48F),
                        width * 0.42F, 225, 244, 255, (int) (alpha * 0.72F));
            } else {
                AnomalyBoltMesh.drawRibbonPolyline(energyMesh, pose, camera, branch, width * 0.78F,
                        150, 215, 255, (int) (alpha * 0.62F), true, true);
            }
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
