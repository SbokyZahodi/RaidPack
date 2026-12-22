package com.raidpack.ai.trade.client;

import com.raidpack.ExampleMod;
import com.raidpack.ai.trade.BaseNpcPose;
import com.raidpack.ai.trade.FenceEntity;
import com.raidpack.client.anim.CharacterAnimClient;
import com.raidpack.client.model.LegacyArmorModel;
import com.raidpack.content.LegacyArmorContent;
import com.raidpack.content.LegacyArmorDefinition;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Draws the fence in its fixed ОЗК suit, exactly like {@code TraderRenderer}
 * draws the base traders: the full-body OBJ model rendered directly, no
 * Steve skin and no armor-layer equipment involved.
 */
public final class FenceRenderer extends EntityRenderer<FenceEntity> {
    private static final String FENCE_SUIT_ID = "ozk";
    private static final Map<String, LegacyArmorModel> MODELS = new ConcurrentHashMap<>();
    private static final Map<String, ResourceLocation> TEXTURES = new ConcurrentHashMap<>();
    private static final ResourceLocation FALLBACK_TEXTURE = new ResourceLocation(
            ExampleMod.MODID, "textures/models/armor/sc2019_25050/texture.png");
    private final PlayerModel<FenceEntity> poseModel;

    public FenceRenderer(EntityRendererProvider.Context context) {
        super(context);
        poseModel = new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false);
        shadowRadius = 0.5F;
    }

    @Override
    public void render(FenceEntity entity, float entityYaw, float partialTick,
                       PoseStack pose, MultiBufferSource buffers, int packedLight) {
        super.render(entity, entityYaw, partialTick, pose, buffers, packedLight);

        LegacyArmorDefinition definition = LegacyArmorContent.definition(FENCE_SUIT_ID);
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

    @Override
    public ResourceLocation getTextureLocation(FenceEntity entity) {
        LegacyArmorDefinition definition = LegacyArmorContent.definition(FENCE_SUIT_ID);
        return definition == null ? FALLBACK_TEXTURE : texture(definition);
    }

    private static ResourceLocation texture(LegacyArmorDefinition definition) {
        return TEXTURES.computeIfAbsent(definition.id(),
                id -> new ResourceLocation(ExampleMod.MODID, definition.textureResourcePath()));
    }
}
