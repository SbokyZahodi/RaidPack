package com.raidpack.ai.mutant.client;

import com.raidpack.ai.corpse.CorpsePose;
import com.raidpack.ai.corpse.CorpseBloodPattern;
import com.raidpack.ai.corpse.MutantCorpseEntity;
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
     * Corpses stay visible across long-range sightlines (144 m) so enemies killed at
     * rifle/sniper distance do not vanish on death, while fur details drop beyond 24 m
     * and settled lying bodies skip the shadow pass and reuse cached GPU snapshots.
     */
    private static final double MAIN_FAR_SQR = 144 * 144;
    private static final double DETAIL_FAR_SQR = 24 * 24;
    /**
     * Settled corpses keep one skinned snapshot instead of re-skinning every
     * visible frame: the server stops publishing once the ragdoll sleeps, so
     * the interpolated frame is bit-identical and skinning would redo the
     * same vertices for nothing. Weak keys release the snapshot with
     * the entity; moving bodies never enter the cache.
     */
    private static final Map<MutantCorpseEntity, CachedCorpse> SETTLED = new WeakHashMap<>();
    private static final java.util.concurrent.atomic.AtomicLong NEXT_POSE_ID = new java.util.concurrent.atomic.AtomicLong(1L);
    private static final class CachedCorpse {
        float[] key;
        float scale;
        float[][] posed;
        long poseId;
        int changedTick;
    }

    public MutantCorpseRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = .5F; }
    static void invalidateAll() { SETTLED.clear(); }
    @Override public ResourceLocation getTextureLocation(MutantCorpseEntity entity) {
        return FALLBACK_TEXTURE;
    }
    @Override public void render(MutantCorpseEntity entity, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        if (com.raidpack.compat.oculus.ShadowPassState.active()) return;
        double distSqr = MutantRenderer.distSqr(entity);
        if (distSqr > MAIN_FAR_SQR) return;
        var frame = entity.interpolatedPose(partial);
        if (frame == null) return;
        MutantModel model = MutantModel.obtain(entity.getKind());
        float scale = entity.corpseScale();
        var origin = entity.renderOrigin(partial);
        boolean details = distSqr <= DETAIL_FAR_SQR;
        pose.pushPose();
        pose.translate(origin.x, origin.y, origin.z);
        pose.scale(scale, scale, scale);
        CachedCorpse settled = settledSnapshot(entity, model, frame, scale);
        int bloodVariant = Math.floorMod(entity.getUUID().hashCode(), CorpseBloodPattern.VARIANTS);
        if (settled == null) {
            model.skinCorpse(frame, scale);
            model.renderCorpseSnapshot(pose, buffers, light, OverlayTexture.NO_OVERLAY,
                    model.workingPosed(), details, false, bloodVariant);
        } else if (!model.drawPosed(pose, light, OverlayTexture.NO_OVERLAY, settled.posed,
                settled.poseId, details, bloodVariant)) {
            model.renderCorpseSnapshot(pose, buffers, light, OverlayTexture.NO_OVERLAY,
                    settled.posed, details, true, bloodVariant);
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
    private static CachedCorpse settledSnapshot(MutantCorpseEntity entity, MutantModel model,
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
                    if (cached.posed != null) return cached;
                    model.skinCorpse(frame, scale);
                    cached.posed = model.snapshot();
                    cached.poseId = NEXT_POSE_ID.getAndIncrement();
                    return cached;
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
            entry.poseId = 0L;
            entry.changedTick = entity.tickCount;
            SETTLED.put(entity, entry);
            return null;
        }
    }
}
