package com.example.examplemod.ai.mutant.client;

import com.example.examplemod.ai.corpse.CorpsePose;
import com.example.examplemod.ai.corpse.CorpseBloodPattern;
import com.example.examplemod.ai.corpse.MutantCorpseEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.WeakHashMap;

/** Imported mesh skinned exclusively from the server's articulated skeleton frame. */
public final class MutantCorpseRenderer extends EntityRenderer<MutantCorpseEntity> {
    private static final ResourceLocation FALLBACK_TEXTURE =
            new ResourceLocation("projecty_mutants", "textures/boar/boar.png");
    /**
     * Corpses are static props, but the settled packet still re-transforms
     * every vertex against the rotating camera each frame (software skinning
     * under Oculus), so range gating removes most of the per-frame cost of a
     * battlefield: beyond 64 m the body is skipped entirely, and in the
     * shadow pass (low-resolution depth map) already beyond 48 m.
     */
    private static final double MAIN_FAR_SQR = 64 * 64;
    private static final double SHADOW_FAR_SQR = MutantRenderer.LOD_FAR_SQR;
    /**
     * Settled corpses keep one skinned snapshot instead of re-skinning every
     * visible frame: the server stops publishing once the ragdoll sleeps, so
     * the interpolated frame is bit-identical and skinning would redo the
     * same vertices for nothing. Weak keys release the snapshot with
     * the entity; moving bodies never enter the cache.
     */
    private static final Map<MutantCorpseEntity, CachedCorpse> SETTLED = new WeakHashMap<>();
    private static final class CachedCorpse {
        float[] key;
        float scale;
        float[][] posed;
        int changedTick;
    }

    public MutantCorpseRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = .5F; }
    static void invalidateAll() { SETTLED.clear(); }
    @Override public ResourceLocation getTextureLocation(MutantCorpseEntity entity) {
        return FALLBACK_TEXTURE;
    }
    @Override public void render(MutantCorpseEntity entity, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        double distSqr = MutantRenderer.distSqr(entity);
        if (distSqr > MAIN_FAR_SQR) return;
        if (com.example.examplemod.compat.oculus.ShadowPassState.active() && distSqr > SHADOW_FAR_SQR) return;
        var frame = entity.interpolatedPose(partial);
        if (frame == null) return;
        MutantModel model = MutantModel.obtain(entity.getKind());
        float scale = entity.corpseScale();
        var origin = entity.renderOrigin(partial);
        boolean details = distSqr <= MutantRenderer.LOD_MID_SQR;
        pose.pushPose();
        pose.translate(origin.x, origin.y, origin.z);
        pose.scale(scale, scale, scale);
        float[][] posed = settledSnapshot(entity, model, frame, scale);
        int bloodVariant = Math.floorMod(entity.getUUID().hashCode(), CorpseBloodPattern.VARIANTS);
        if (posed == null) {
            model.skinCorpse(frame, scale);
            model.renderCorpseSnapshot(pose, buffers, light, OverlayTexture.NO_OVERLAY,
                    model.workingPosed(), details, false, bloodVariant);
        } else if (!model.drawPosed(pose, light, OverlayTexture.NO_OVERLAY, posed,
                System.identityHashCode(posed), details, bloodVariant)) {
            model.renderCorpseSnapshot(pose, buffers, light, OverlayTexture.NO_OVERLAY,
                    posed, details, true, bloodVariant);
        }
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }

    /**
     * Returns the cached snapshot when the interpolated frame matches the
     * stored key exactly, updates the cache when a moving body settles, or
     * null while the body is still moving (caller skins every frame).
     * The key comparison reads the pose directly without allocating.
     */
    private static float[][] settledSnapshot(MutantCorpseEntity entity, MutantModel model,
                                             CorpsePose frame, float scale) {
        int bones = frame.positions.length;
        synchronized (SETTLED) {
            CachedCorpse cached = SETTLED.get(entity);
            if (cached != null && cached.scale == scale && cached.key != null
                    && cached.key.length == bones * 7) {
                float[] key = cached.key;
                boolean matches = true;
                for (int i = 0; i < bones && matches; i++) {
                    var pos = frame.positions[i];
                    var rot = frame.rotations[i];
                    int o = i * 7;
                    matches = key[o] == pos.x && key[o + 1] == pos.y && key[o + 2] == pos.z
                            && key[o + 3] == rot.x && key[o + 4] == rot.y
                            && key[o + 5] == rot.z && key[o + 6] == rot.w;
                }
                if (matches) {
                    // Ordinary and shadow passes can show the same moving pose within one tick.
                    // Admit only bodies unchanged across ticks, otherwise every frame creates a new packet cache.
                    if (entity.tickCount - cached.changedTick < 2) return null;
                    if (cached.posed != null) return cached.posed;
                    model.skinCorpse(frame, scale);
                    cached.posed = model.snapshot();
                    return cached.posed;
                }
            }
            CachedCorpse entry = cached != null ? cached : new CachedCorpse();
            if (entry.key == null || entry.key.length != bones * 7) entry.key = new float[bones * 7];
            for (int i = 0; i < bones; i++) {
                var pos = frame.positions[i];
                var rot = frame.rotations[i];
                int o = i * 7;
                entry.key[o] = pos.x; entry.key[o + 1] = pos.y; entry.key[o + 2] = pos.z;
                entry.key[o + 3] = rot.x; entry.key[o + 4] = rot.y; entry.key[o + 5] = rot.z;
                entry.key[o + 6] = rot.w;
            }
            entry.scale = scale;
            entry.posed = null;
            entry.changedTick = entity.tickCount;
            SETTLED.put(entity, entry);
            return null;
        }
    }
}
