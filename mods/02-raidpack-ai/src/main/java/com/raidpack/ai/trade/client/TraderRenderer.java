package com.raidpack.ai.trade.client;

import com.raidpack.ExampleMod;
import com.raidpack.ai.trade.BaseNpcPose;
import com.raidpack.ai.trade.TraderEntity;
import com.raidpack.client.anim.CharacterAnimClient;
import com.raidpack.client.model.LegacyArmorModel;
import com.raidpack.content.LegacyArmorContent;
import com.raidpack.content.LegacyArmorDefinition;
import com.raidpack.trade.TraderTrade;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Draws the trader as its OFT Legacy suit directly — the same full-body OBJ
 * model players wear, driven by a pose-only player model that is never
 * rendered. No Steve skin and no armor-layer equipment are involved, so the
 * broken-skin / missing-armor states cannot occur.
 */
public final class TraderRenderer extends EntityRenderer<TraderEntity> {
    private static final Map<String, LegacyArmorModel> MODELS = new ConcurrentHashMap<>();
    private static final Map<String, ResourceLocation> TEXTURES = new ConcurrentHashMap<>();
    private static final ResourceLocation FALLBACK_TEXTURE = new ResourceLocation(
            ExampleMod.MODID, "textures/models/armor/sc2019_25050/texture.png");
    private final PlayerModel<TraderEntity> poseModel;

    public TraderRenderer(EntityRendererProvider.Context context) {
        super(context);
        poseModel = new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false);
        shadowRadius = 0.5F;
    }

    @Override
    public void render(TraderEntity entity, float entityYaw, float partialTick,
                       PoseStack pose, MultiBufferSource buffers, int packedLight) {
        super.render(entity, entityYaw, partialTick, pose, buffers, packedLight);

        LegacyArmorDefinition definition = LegacyArmorContent.definition(
                TraderTrade.suitIdForTrader(entity.getTraderId()));
        if (definition == null) {
            return;
        }
        if (CharacterAnimClient.tryRenderArticulatedSuitNpc(entity, definition, partialTick, pose, buffers, packedLight)) {
            return;
        }
        LegacyArmorModel model = MODELS.computeIfAbsent(definition.id(),
                id -> new LegacyArmorModel(id, definition.modelResourcePath()));

        // Heavy servo/hose geometry is pointless far away; drop it for LOD.
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        model.setDetailGroupsEnabled(
                entity.getEyePosition().distanceToSqr(camera) <= LegacyArmorModel.DETAIL_DISTANCE_SQR);

        float vanillaBodyRot = Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot);
        float headRot = Mth.rotLerp(partialTick, entity.yHeadRotO, entity.yHeadRot);
        float headPitch = Mth.lerp(partialTick, entity.xRotO, entity.getXRot());
        poseModel.setupAnim(entity,
                entity.walkAnimation.position(partialTick),
                entity.walkAnimation.speed(partialTick),
                entity.tickCount + partialTick,
                Mth.wrapDegrees(headRot - vanillaBodyRot), headPitch);
        BaseNpcPose.Frame frame = BaseNpcAnimator.sample(entity, entity, partialTick);
        BaseNpcAnimator.applyToModel(poseModel, frame);
        float bodyRot = BaseNpcAnimator.resolveBodyYaw(vanillaBodyRot, frame);
        model.setPoseSource(poseModel);

        pose.pushPose();
        // Same base matrix vanilla living renderers use for player-space gear.
        pose.mulPose(Axis.YP.rotationDegrees(180.0F - bodyRot));
        pose.scale(-1.0F, -1.0F, 1.0F);
        pose.translate(0.0D, -1.501F, 0.0D);
        VertexConsumer consumer = buffers.getBuffer(RenderType.armorCutoutNoCull(texture(definition)));
        model.renderToBuffer(pose, consumer, packedLight, OverlayTexture.NO_OVERLAY,
                1.0F, 1.0F, 1.0F, 1.0F);
        pose.popPose();
    }

    /**
     * The full-body suit models are taller and bulkier than the player hitbox,
     * so the vanilla name tag can sit inside a helmet. Raise it above the
     * authored silhouette while keeping the same font and background.
     */
    @Override
    protected void renderNameTag(TraderEntity entity, Component displayName, PoseStack pose,
                                 MultiBufferSource buffers, int packedLight) {
        pose.pushPose();
        pose.translate(0.0D, 0.4D, 0.0D);
        super.renderNameTag(entity, displayName, pose, buffers, packedLight);
        pose.popPose();
    }

    @Override
    public ResourceLocation getTextureLocation(TraderEntity entity) {
        LegacyArmorDefinition definition = LegacyArmorContent.definition(
                TraderTrade.suitIdForTrader(entity.getTraderId()));
        return definition == null ? FALLBACK_TEXTURE : texture(definition);
    }

    private static ResourceLocation texture(LegacyArmorDefinition definition) {
        return TEXTURES.computeIfAbsent(definition.id(),
                id -> new ResourceLocation(ExampleMod.MODID, definition.textureResourcePath()));
    }
}
