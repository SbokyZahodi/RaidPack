package com.example.examplemod.ai.corpse.client;

import com.example.examplemod.ai.corpse.CorpsePose;
import com.example.examplemod.ai.corpse.NpcCorpseEntity;
import com.example.examplemod.ai.corpse.NpcCorpseTransform;
import com.example.examplemod.client.ArmorPlayerSkin;
import com.example.examplemod.client.model.LegacyArmorModel;
import com.example.examplemod.content.LegacyArmorContent;
import com.example.examplemod.content.LegacyArmorDefinition;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Vector3f;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Renders a TACZ operator skin with the server's articulated corpse frame.
 * The standard player mesh is used so loadout skins remain recognizable while
 * the physical fall is driven by the same six-bone rig as the offline tests.
 */
public final class NpcCorpseRenderer extends EntityRenderer<NpcCorpseEntity> {
    private static final Map<String, ResourceLocation> ARMOR_TEXTURES = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Boolean> TEXTURE_EXISTS = new ConcurrentHashMap<>();
    /** Same range gating as MutantCorpseRenderer: static bodies leave the
     * per-frame budget at range; the shadow pass cuts off earlier. */
    private static final double MAIN_FAR_SQR = 64 * 64;
    private static final double SHADOW_FAR_SQR = 48 * 48;
    private final PlayerModel<LivingEntity> wide;
    private final PlayerModel<LivingEntity> slim;

    public NpcCorpseRenderer(EntityRendererProvider.Context context) {
        super(context);
        wide = new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false);
        slim = new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        shadowRadius = 0.35F;
    }

    @Override
    public ResourceLocation getTextureLocation(NpcCorpseEntity entity) {
        ResourceLocation skin = entity.getSkin();
        // A missing texture renders as the magenta/black checkerboard. Fall back
        // to a vanilla skin when the operator's location does not resolve so a
        // bad skin id never breaks the whole body.
        return textureExists(skin) ? skin : DefaultPlayerSkin.getDefaultSkin(entity.getUUID());
    }

    private static boolean textureExists(ResourceLocation location) {
        return TEXTURE_EXISTS.computeIfAbsent(location, key ->
                Minecraft.getInstance().getResourceManager().getResource(key).isPresent());
    }

    private static double distSqr(NpcCorpseEntity entity) {
        try {
            var at = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double dx = entity.getX() - at.x, dy = entity.getY() - at.y, dz = entity.getZ() - at.z;
            return dx * dx + dy * dy + dz * dz;
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    @Override
    public void render(NpcCorpseEntity entity, float yaw, float partial, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        double distSqr = distSqr(entity);
        if (distSqr > MAIN_FAR_SQR) return;
        boolean shadowPass = com.example.examplemod.compat.oculus.ShadowPassState.active();
        if (shadowPass && distSqr > SHADOW_FAR_SQR) return;
        CorpsePose frame = entity.interpolatedPose(partial);
        if (frame == null || frame.rotations.length < 6) {
            return;
        }

        PlayerModel<LivingEntity> model = entity.isSlim() ? slim : wide;
        reset(model);

        var parts = new net.minecraft.client.model.geom.ModelPart[]{model.body, model.head,
                model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
        for (int i = 0; i < parts.length; i++) {
            Vector3f pivot = NpcCorpseTransform.pivot(frame.positions[i]);
            parts[i].setPos(pivot.x, pivot.y, pivot.z);
            Vector3f angles = NpcCorpseTransform.angles(frame.rotations[i]);
            parts[i].setRotation(angles.x, angles.y, angles.z);
        }
        // PlayerModel normally copies these in setupAnim, which corpses bypass.
        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);

        var origin = entity.renderOrigin(partial);
        pose.pushPose();
        // Bone pivots already include their world height. No extra standing
        // height or torso rotation belongs on the common matrix.
        pose.translate(origin.x, origin.y, origin.z);
        pose.scale(-1.0F, -1.0F, 1.0F);
        int bloodVariant = Math.floorMod(entity.getUUID().hashCode(),
                com.example.examplemod.ai.corpse.CorpseBloodPattern.VARIANTS);
        ResourceLocation skin = CorpseBloodTextures.texture(getTextureLocation(entity), bloodVariant, true);
        // The articulated suit mesh is the most expensive corpse detail and its
        // shadow contribution at shadow-map resolution is negligible.
        LegacyArmorDefinition definition = shadowPass
                ? null : LegacyArmorContent.definition(entity.getArmorSuit());
        LegacyArmorModel armor = definition == null ? null : ArmorPlayerSkin.model(definition);
        try (var coverage = armor == null ? null : ArmorPlayerSkin.hideCovered(model, armor, definition.profile().breathing())) {
            model.renderToBuffer(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(skin)),
                    light, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
            if (armor != null) {
                ArmorPlayerSkin.renderHands(pose, buffers, light, model, armor, skin, entity.isSlim());
                renderArmor(definition, armor, model, pose, buffers, light, bloodVariant);
            }
        } finally {
            pose.popPose();
        }
        super.render(entity, yaw, partial, pose, buffers, light);
    }

    /** Renders the same custom Legacy suit that the living NPC wore. */
    private static void renderArmor(LegacyArmorDefinition definition, LegacyArmorModel armor, PlayerModel<?> poseModel,
                                    PoseStack pose, MultiBufferSource buffers, int light, int bloodVariant) {
        armor.setPoseSource(poseModel);
        armor.setDetailGroupsEnabled(true);
        ResourceLocation texture = CorpseBloodTextures.texture(
                ARMOR_TEXTURES.computeIfAbsent(definition.id(), id ->
                        new ResourceLocation("examplemod", definition.textureResourcePath())), bloodVariant, false);
        armor.renderToBuffer(pose, buffers.getBuffer(RenderType.armorCutoutNoCull(texture)),
                light, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F, texture);
    }

    private static void reset(PlayerModel<?> model) {
        model.head.xRot = model.head.yRot = model.head.zRot = 0.0F;
        model.body.xRot = model.body.yRot = model.body.zRot = 0.0F;
        model.rightArm.xRot = model.rightArm.yRot = model.rightArm.zRot = 0.0F;
        model.leftArm.xRot = model.leftArm.yRot = model.leftArm.zRot = 0.0F;
        model.rightLeg.xRot = model.rightLeg.yRot = model.rightLeg.zRot = 0.0F;
        model.leftLeg.xRot = model.leftLeg.yRot = model.leftLeg.zRot = 0.0F;
        model.attackTime = 0.0F;
        model.crouching = false;
        model.riding = false;
        model.young = false;
    }
}
