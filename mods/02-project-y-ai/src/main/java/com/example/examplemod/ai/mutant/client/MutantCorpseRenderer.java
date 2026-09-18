package com.example.examplemod.ai.mutant.client;

import com.example.examplemod.ai.corpse.CorpsePose;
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
     * Settled corpses keep one skinned snapshot instead of re-skinning every
     * visible frame: the server stops publishing once the ragdoll sleeps, so
     * the interpolated frame is bit-identical and skinning would redo the
     * same 2-38k vertices for nothing. Weak keys release the snapshot with
     * the entity; moving bodies never enter the cache.
     */
    private static final Map<MutantCorpseEntity, CachedCorpse> SETTLED = new WeakHashMap<>();
    private static final class CachedCorpse {
        float[] key;
        float scale;
        float[][] posed;
    }

    public MutantCorpseRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = .5F; }
    @Override public ResourceLocation getTextureLocation(MutantCorpseEntity entity) {
        return FALLBACK_TEXTURE;
    }
    @Override public void render(MutantCorpseEntity entity, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        var frame = entity.interpolatedPose(partial);
        if (frame == null) return;
        MutantModel model = MutantModel.obtain(entity.getKind());
        float scale = entity.corpseScale();
        var origin = entity.renderOrigin(partial);
        pose.pushPose();
        pose.translate(origin.x, origin.y, origin.z);
        pose.scale(scale, scale, scale);
        float[][] posed = settledSnapshot(entity, model, frame, scale);
        if (posed == null) {
            // Moving body (or first sighting): full skin this frame.
            model.skinCorpse(frame, scale);
            model.render(pose, buffers, light, OverlayTexture.NO_OVERLAY);
        } else {
            model.renderSnapshot(pose, buffers, light, OverlayTexture.NO_OVERLAY, posed);
        }
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }

    /**
     * Returns the cached snapshot when the interpolated frame matches the
     * stored key exactly, updates the cache when a moving body settles, or
     * null while the body is still moving (caller skins every frame).
     */
    private static float[][] settledSnapshot(MutantCorpseEntity entity, MutantModel model,
                                             CorpsePose frame, float scale) {
        int bones = frame.positions.length;
        float[] key = new float[bones * 7];
        for (int i = 0; i < bones; i++) {
            var pos = frame.positions[i];
            var rot = frame.rotations[i];
            int o = i * 7;
            key[o] = pos.x; key[o + 1] = pos.y; key[o + 2] = pos.z;
            key[o + 3] = rot.x; key[o + 4] = rot.y; key[o + 5] = rot.z; key[o + 6] = rot.w;
        }
        synchronized (SETTLED) {
            CachedCorpse cached = SETTLED.get(entity);
            if (cached != null && cached.scale == scale && cached.key != null
                    && cached.key.length == key.length && java.util.Arrays.equals(cached.key, key)) {
                if (cached.posed != null) return cached.posed;
                // First repeat of the frame: the body just settled. Skin once
                // more (identical input) and keep the snapshot from now on.
                model.skinCorpse(frame, scale);
                cached.posed = model.snapshot();
                return cached.posed;
            }
            // Moving body or first sighting: skin this frame, snapshot only
            // after the frame proves stable by repeating.
            CachedCorpse entry = cached != null ? cached : new CachedCorpse();
            entry.key = key;
            entry.scale = scale;
            entry.posed = null; // wait for one repeat before snapshotting
            SETTLED.put(entity, entry);
            return null;
        }
    }
}
