package com.example.examplemod.ai.mutant.client;

import com.example.examplemod.ai.corpse.MutantCorpseEntity;
import com.example.examplemod.ai.mutant.MutantContent;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import java.util.HashMap;
import java.util.Map;

/**
 * Draws the ragdoll corpse of a mutant: the same imported PYMT model as the
 * living body, re-posed by {@link MutantRagdoll} bone physics. Physics rigs
 * are keyed by entity id and advanced once per client tick from
 * {@code CorpseClientTick}; they disappear together with their entity.
 */
public final class MutantCorpseRenderer extends EntityRenderer<MutantCorpseEntity> {
    private static final Map<Integer, MutantRagdoll> RIGS = new HashMap<>();

    public MutantCorpseRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = .5F;
    }

    /** Prunes rigs of removed corpses and advances the rest; called per client tick. */
    public static void tickRigs(ClientLevel level) {
        RIGS.keySet().removeIf(id -> !(level.getEntity(id) instanceof MutantCorpseEntity));
        for (MutantRagdoll ragdoll : RIGS.values()) {
            ragdoll.tick(level);
        }
    }

    @Override
    public ResourceLocation getTextureLocation(MutantCorpseEntity entity) {
        return new ResourceLocation("projecty_mutants", "textures/boar/boar.png");
    }

    @Override
    public void render(MutantCorpseEntity entity, float yaw, float partial, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        MutantContent.Kind kind = MutantContent.find("mutant_" + entity.getKind());
        if (kind == null) {
            super.render(entity, yaw, partial, pose, buffers, light);
            return;
        }
        MutantModel model = MutantModel.obtain(kind.id());
        shadowRadius = kind.width() * .5F;
        MutantRagdoll ragdoll = RIGS.computeIfAbsent(entity.getId(),
                id -> new MutantRagdoll(model, entity, kind));
        ragdoll.render(pose, buffers, entity, partial, light, OverlayTexture.NO_OVERLAY);
        super.render(entity, yaw, partial, pose, buffers, light);
    }
}
