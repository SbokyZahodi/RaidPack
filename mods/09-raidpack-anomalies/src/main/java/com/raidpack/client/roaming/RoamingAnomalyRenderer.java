package com.raidpack.client.roaming;

import com.mojang.blaze3d.vertex.PoseStack;
import com.raidpack.anomalies.roaming.RoamingAnomalyType;
import com.raidpack.client.AnomalyLightEmitter;
import com.raidpack.client.AnomalyRenderBudget;
import com.raidpack.client.AnomalyRenderTypes;
import com.raidpack.client.AnomalyRenderView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Orchestrates rendering of all roaming predator anomalies inside
 * {@link com.raidpack.client.AnomalyFieldRenderer}'s AFTER_LEVEL pass
 * so they share Oculus compatibility, dynamic colored lighting, and
 * real-time gravitational scene refraction.
 */
public final class RoamingAnomalyRenderer {
    private static final double RANGE = AnomalyRenderBudget.RANGE;
    private static final Map<RoamingAnomalyType, RoamingVisualRenderer> VISUALS =
            new EnumMap<>(RoamingAnomalyType.class);

    static {
        register(new KatunVisual());
        register(new BallLightningVisual());
        register(new MoleVisual());
        register(new VortexVisual());
    }

    private RoamingAnomalyRenderer() {
    }

    private static void register(RoamingVisualRenderer renderer) {
        VISUALS.put(renderer.type(), renderer);
    }

    public static RoamingVisualRenderer visualFor(RoamingAnomalyType type) {
        return type == null ? null : VISUALS.get(type);
    }

    public static boolean hasAnyActive(String dimension) {
        for (RoamingAnomalyClientStore.ClientRoamingState state : RoamingAnomalyClientStore.states()) {
            if (state.dimensionId().equals(dimension)) {
                return true;
            }
        }
        return !RoamingAnomalyClientStore.events().isEmpty();
    }

    public static boolean hasVisibleVolumes(String dimension, Vec3 camera, AnomalyRenderView view, float partial) {
        for (RoamingAnomalyClientStore.ClientRoamingState state : RoamingAnomalyClientStore.states()) {
            if (!state.dimensionId().equals(dimension)) {
                continue;
            }
            RoamingVisualRenderer visual = VISUALS.get(state.type());
            if (visual == null || !visual.hasVolume(state)) {
                continue;
            }
            Vec3 pos = state.lerpPos(partial);
            double dist = pos.distanceTo(camera);
            if (AnomalyRenderBudget.volumeFade(dist) <= 0.0F) {
                continue;
            }
            double r = state.radius() * 2.2D;
            double rx = pos.x - camera.x, ry = pos.y - camera.y, rz = pos.z - camera.z;
            if (view.visible(rx - r, ry - r, rz - r, rx + r, ry + r, rz + r)) {
                return true;
            }
        }
        return false;
    }

    public static void collectLights(String dimension, Vec3 camera, AnomalyRenderView view,
                                     double time, float partial, List<AnomalyLightEmitter.Light> outLights) {
        collectLights(dimension, camera, view, view.worldView(), time, partial, outLights);
    }

    public static void collectLights(String dimension, Vec3 camera, AnomalyRenderView view, Matrix4f worldView,
                                     double time, float partial, List<AnomalyLightEmitter.Light> outLights) {
        for (RoamingAnomalyClientStore.ClientRoamingState state : RoamingAnomalyClientStore.states()) {
            if (!state.dimensionId().equals(dimension)) {
                continue;
            }
            RoamingVisualRenderer visual = VISUALS.get(state.type());
            if (visual == null) {
                continue;
            }
            Vec3 pos = state.lerpPos(partial);
            double dist = pos.distanceTo(camera);
            float fade = (float) Mth.clamp((RANGE - dist) / 24.0D, 0.0D, 1.0D);
            if (fade <= 0.0F) {
                continue;
            }
            visual.collectLights(state, worldView, camera, view, time, partial, fade, outLights);
        }
    }

    public static void drawVolumes(String dimension, MultiBufferSource.BufferSource buffers,
                                   PoseStack poses, Vec3 camera, AnomalyRenderView view,
                                   double time, float partial) {
        for (RoamingAnomalyClientStore.ClientRoamingState state : RoamingAnomalyClientStore.states()) {
            if (!state.dimensionId().equals(dimension)) {
                continue;
            }
            RoamingVisualRenderer visual = VISUALS.get(state.type());
            if (visual == null || !visual.hasVolume(state)) {
                continue;
            }
            Vec3 pos = state.lerpPos(partial);
            double dist = pos.distanceTo(camera);
            float fade = (float) Mth.clamp((RANGE - dist) / 24.0D, 0.0D, 1.0D)
                    * AnomalyRenderBudget.volumeFade(dist);
            if (fade <= 0.01F) {
                continue;
            }
            double r = state.radius() * 2.2D;
            double rx = pos.x - camera.x, ry = pos.y - camera.y, rz = pos.z - camera.z;
            if (!view.visible(rx - r, ry - r, rz - r, rx + r, ry + r, rz + r)) {
                continue;
            }
            visual.renderVolume(state, buffers, poses, camera, time, partial, fade);
        }
    }

    public static void drawBodiesAndEvents(Minecraft mc, String dimension,
                                           MultiBufferSource.BufferSource buffers, PoseStack poses,
                                           Vec3 camera, AnomalyRenderView view,
                                           long tick, float partial, double time, float daylight) {
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }
        float nightDim = 0.22F + 0.78F * daylight * daylight * (3.0F - 2.0F * daylight);
        for (RoamingAnomalyClientStore.ClientRoamingState state : RoamingAnomalyClientStore.states()) {
            if (!state.dimensionId().equals(dimension)) {
                continue;
            }
            RoamingVisualRenderer visual = VISUALS.get(state.type());
            if (visual == null) {
                continue;
            }
            Vec3 pos = state.lerpPos(partial);
            double dist = pos.distanceTo(camera);
            float fade = (float) Mth.clamp((RANGE - dist) / 24.0D, 0.0D, 1.0D);
            if (fade <= 0.01F) {
                continue;
            }
            double r = Math.max(4.5D, state.radius() * 3.0D);
            double rx = pos.x - camera.x, ry = pos.y - camera.y, rz = pos.z - camera.z;
            if (!view.visible(rx - r, ry - 2.5D, rz - r, rx + r, ry + r + 2.0D, rz + r)) {
                continue;
            }
            float bright = state.type() == RoamingAnomalyType.BALL_LIGHTNING ? 1.0F : nightDim;
            AnomalyRenderTypes.setBrightness(bright);
            visual.renderBody(level, state, buffers, poses, camera, time, tick, partial, fade, daylight);
            buffers.endBatch();
        }

        List<RoamingAnomalyClientStore.ClientRoamingEvent> events = RoamingAnomalyClientStore.events();
        if (!events.isEmpty()) {
            for (RoamingAnomalyClientStore.ClientRoamingEvent event : events) {
                if (event.expireTick() <= tick) {
                    continue;
                }
                RoamingVisualRenderer visual = VISUALS.get(event.type());
                if (visual == null) {
                    continue;
                }
                Vec3 pos = event.pos();
                double rx = pos.x - camera.x, ry = pos.y - camera.y, rz = pos.z - camera.z;
                if (rx * rx + ry * ry + rz * rz > RANGE * RANGE) {
                    continue;
                }
                if (!view.visible(rx - 5, ry - 3, rz - 5, rx + 5, ry + 6, rz + 5)) {
                    continue;
                }
                float age = event.age(tick, partial);
                float bright = event.type() == RoamingAnomalyType.BALL_LIGHTNING ? 1.0F : nightDim;
                AnomalyRenderTypes.setBrightness(bright);
                poses.pushPose();
                poses.translate(rx, ry, rz);
                visual.renderEvent(event, buffers, poses, camera.subtract(pos), time, age);
                poses.popPose();
                buffers.endBatch();
            }
        }
        AnomalyRenderTypes.setBrightness(1.0F);
    }
}
