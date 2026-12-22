package com.raidpack.client.roaming;

import com.mojang.blaze3d.vertex.PoseStack;
import com.raidpack.anomalies.roaming.RoamingAnomalyType;
import com.raidpack.client.AnomalyLightEmitter;
import com.raidpack.client.AnomalyRenderView;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.List;

/**
 * Per-predator client presentation contract: visuals, volumetric refraction,
 * dynamic 3D colored lights, transient burst VFX, client particles, and
 * continuous moving-loop audio modulation.
 */
public interface RoamingVisualRenderer {

    RoamingAnomalyType type();

    /** True if this predator currently wants a world-space refractive volume pass (e.g. Katun lens, Vortex swirl). */
    default boolean hasVolume(RoamingAnomalyClientStore.ClientRoamingState state) {
        return false;
    }

    /** Renders the refractive distortion volume inside AnomalyFieldRenderer's scene-capture pass. */
    default void renderVolume(RoamingAnomalyClientStore.ClientRoamingState state,
                              MultiBufferSource.BufferSource buffers, PoseStack poses,
                              Vec3 camera, double time, float partial, float fade) {
    }

    /** Appends dynamic 3D colored point lights to AnomalyFieldRenderer's deferred light pass. */
    default void collectLights(RoamingAnomalyClientStore.ClientRoamingState state,
                               Matrix4f worldView, Vec3 camera, AnomalyRenderView view,
                               double time, float partial, float fade,
                               List<AnomalyLightEmitter.Light> outLights) {
    }

    /** Renders the main procedural 3D meshes in AFTER_LEVEL (Oculus-safe). */
    void renderBody(ClientLevel level, RoamingAnomalyClientStore.ClientRoamingState state,
                    MultiBufferSource.BufferSource buffers, PoseStack poses,
                    Vec3 camera, double time, long tick, float partial, float fade, float daylight);

    /** Renders transient burst geometry for a one-shot event (bounce shockwave, earth wave, lightning arc, throw). */
    default void renderEvent(RoamingAnomalyClientStore.ClientRoamingEvent event,
                             MultiBufferSource.BufferSource buffers, PoseStack poses,
                             Vec3 camera, double time, float age) {
    }

    /** Emits subtle client-side custom particles (dust, sparks, debris, clods) each tick. */
    default void tickParticles(ClientLevel level, RoamingAnomalyClientStore.ClientRoamingState state,
                               RandomSource random) {
    }

    /** Optional hook invoked immediately when a one-shot event arrives on the client. */
    default void onClientEvent(ClientLevel level, RoamingAnomalyClientStore.ClientRoamingEvent event,
                               double distanceToPlayer) {
    }

    /** Target volume [0..1.5] of the primary moving 3D loop sound for this predator's current state. */
    default float primaryLoopVolume(RoamingAnomalyClientStore.ClientRoamingState state) {
        return 0.35F + 0.55F * state.intensity();
    }

    /** Target pitch [0.5..2.0] of the primary moving 3D loop sound for this predator's current state. */
    default float primaryLoopPitch(RoamingAnomalyClientStore.ClientRoamingState state) {
        return 0.90F + 0.25F * state.intensity();
    }

    /** Target volume [0..1.5] of the optional secondary moving 3D loop sound (e.g. chase crackle / pull surge / earth churn). */
    default float secondaryLoopVolume(RoamingAnomalyClientStore.ClientRoamingState state) {
        return 0.0F;
    }

    /** Target pitch [0.5..2.0] of the optional secondary moving 3D loop sound. */
    default float secondaryLoopPitch(RoamingAnomalyClientStore.ClientRoamingState state) {
        return 1.0F;
    }
}
