package com.example.examplemod.ai.corpse.client;

import com.example.examplemod.ai.corpse.CorpseRig;
import com.example.examplemod.ai.corpse.NpcCorpseEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.HashMap;
import java.util.Map;

/**
 * Ragdoll corpse of a raid NPC: a vanilla player model wearing the dying
 * operator's skin and equipment, driven by the shared {@link CorpseRig}.
 * While the dying entity is still tracked, the corpse stays hidden; the
 * rig only starts simulating on its first visible frame, continuing the
 * vanilla death fall physically.
 */
public final class NpcCorpseRenderer extends MobRenderer<NpcCorpseEntity, PlayerModel<NpcCorpseEntity>> {
    private static final Map<Integer, CorpseRig> RIGS = new HashMap<>();
    /** Body pivot above the feet: the centre the tumble rotates around. */
    private static final float PIVOT_Y = 0.9F;

    private final PlayerModel<NpcCorpseEntity> wide;
    private final PlayerModel<NpcCorpseEntity> slim;

    public NpcCorpseRenderer(EntityRendererProvider.Context context) {
        super(context, new CorpsePlayerModel(context.bakeLayer(ModelLayers.PLAYER)), 0.5F);
        wide = this.model;
        slim = new CorpsePlayerModel(context.bakeLayer(ModelLayers.PLAYER_SLIM));
        addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
        addLayer(new ItemInHandLayer<>(this, context.getItemInHandRenderer()));
    }

    /** Prunes rigs of removed corpses and advances the rest; called per client tick. */
    public static void tickRigs(ClientLevel level) {
        RIGS.keySet().removeIf(id -> !(level.getEntity(id) instanceof NpcCorpseEntity));
        for (CorpseRig rig : RIGS.values()) {
            if (!rig.asleep()) {
                rig.tick(level);
            }
        }
    }

    @Override
    public void render(NpcCorpseEntity entity, float entityYaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight) {
        if (entity.getParentId() != 0
                && entity.level().getEntity(entity.getParentId()) != null) {
            return; // the vanilla death animation still owns the frame
        }
        RIGS.computeIfAbsent(entity.getId(), id -> CorpseRig.forNpc(entity, PIVOT_Y));
        this.model = entity.isSlim() ? slim : wide;
        super.render(entity, entityYaw, partialTick, pose, buffers, packedLight);
        this.model = wide;
    }

    @Override
    protected void setupRotations(NpcCorpseEntity entity, PoseStack pose, float bob,
                                  float yawOffset, float partialTick) {
        CorpseRig rig = RIGS.get(entity.getId());
        if (rig == null) {
            super.setupRotations(entity, pose, bob, yawOffset, partialTick);
            return;
        }
        Vector3f centre = rig.renderPos(partialTick, new Vector3f());
        // Rigid rotation about the body centre, offset by the ragdoll slide.
        float dx = centre.x - (float) entity.getX();
        float dy = centre.y - (float) entity.getY() - PIVOT_Y;
        float dz = centre.z - (float) entity.getZ();
        pose.translate(dx, dy, dz);
        pose.translate(0.0F, PIVOT_Y, 0.0F);
        pose.mulPose(Axis.YP.rotationDegrees(180.0F - yawOffset));
        pose.mulPose(rig.renderRot(partialTick, new Quaternionf()));
        pose.translate(0.0F, -PIVOT_Y, 0.0F);
    }

    @Override
    public ResourceLocation getTextureLocation(NpcCorpseEntity entity) {
        String skin = entity.getSkin();
        if (!skin.isEmpty()) {
            ResourceLocation parsed = ResourceLocation.tryParse(skin);
            if (parsed != null) {
                return parsed;
            }
        }
        return DefaultPlayerSkin.getDefaultSkin(entity.getUUID());
    }
}
