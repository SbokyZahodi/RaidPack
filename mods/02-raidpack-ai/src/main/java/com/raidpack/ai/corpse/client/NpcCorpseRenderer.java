package com.raidpack.ai.corpse.client;

import com.raidpack.ai.corpse.CorpsePose;
import com.raidpack.ai.corpse.NpcCorpseEntity;
import com.raidpack.ai.corpse.NpcCorpseTransform;
import com.raidpack.client.ArmorPlayerSkin;
import com.raidpack.client.model.LegacyArmorModel;
import com.raidpack.content.LegacyArmorContent;
import com.raidpack.content.LegacyArmorDefinition;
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
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Renders a TACZ operator skin with the server's articulated corpse frame.
 * The standard player mesh is used so loadout skins remain recognizable while
 * the physical fall is driven by the same six-bone rig as the offline tests.
 */
public final class NpcCorpseRenderer extends EntityRenderer<NpcCorpseEntity> {
    private static final Map<String, ResourceLocation> ARMOR_TEXTURES = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Boolean> TEXTURE_EXISTS = new ConcurrentHashMap<>();
    /** Static lying bodies skip the shadow pass and remain visible across long-range sightlines. */
    private static final double MAIN_FAR_SQR = 144 * 144;
    private static final double DETAIL_FAR_SQR = 32 * 32;
    private static final Map<NpcCorpseEntity, CachedAngles> SETTLED_ANGLES = new WeakHashMap<>();

    private static final class CachedAngles {
        final float[] key = new float[6 * 7];
        final float[] values = new float[6 * 6];
        boolean valid;
    }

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
        if (com.raidpack.compat.oculus.ShadowPassState.active()) return;
        double distSqr = distSqr(entity);
        if (distSqr > MAIN_FAR_SQR) return;
        CorpsePose frame = entity.interpolatedPose(partial);
        if (frame == null || frame.rotations.length < 6) {
            return;
        }

        PlayerModel<LivingEntity> model = entity.isSlim() ? slim : wide;
        reset(model);
        applyBoneTransforms(entity, frame, model);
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
                com.raidpack.ai.corpse.CorpseBloodPattern.VARIANTS);
        ResourceLocation skin = CorpseBloodTextures.texture(getTextureLocation(entity), bloodVariant, true);
        LegacyArmorDefinition definition = LegacyArmorContent.definition(entity.getArmorSuit());
        LegacyArmorModel armor = definition == null ? null : ArmorPlayerSkin.model(definition);
        try (var coverage = armor == null ? null : ArmorPlayerSkin.hideCovered(model, armor, definition.profile().breathing())) {
            model.renderToBuffer(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(skin)),
                    light, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
            if (armor != null) {
                ArmorPlayerSkin.renderHands(pose, buffers, light, model, armor, skin, entity.isSlim());
                ArmorPlayerSkin.renderHead(pose, buffers, light, model, armor, definition.profile().breathing(), skin);
                renderArmor(definition, armor, model, pose, buffers, light, bloodVariant, distSqr <= DETAIL_FAR_SQR);
            }
        } finally {
            pose.popPose();
        }
        super.render(entity, yaw, partial, pose, buffers, light);
    }

    /** Caches the six Euler bone transforms so settled corpses skip trig work every frame. */
    private static void applyBoneTransforms(NpcCorpseEntity entity, CorpsePose frame, PlayerModel<LivingEntity> model) {
        CachedAngles cached;
        synchronized (SETTLED_ANGLES) {
            cached = SETTLED_ANGLES.computeIfAbsent(entity, ignored -> new CachedAngles());
        }
        boolean matches = cached.valid;
        for (int i = 0; i < 6 && matches; i++) {
            var pos = frame.positions[i];
            var rot = frame.rotations[i];
            int k = i * 7;
            matches = cached.key[k] == pos.x && cached.key[k + 1] == pos.y && cached.key[k + 2] == pos.z
                    && cached.key[k + 3] == rot.x && cached.key[k + 4] == rot.y
                    && cached.key[k + 5] == rot.z && cached.key[k + 6] == rot.w;
        }
        if (!matches) {
            for (int i = 0; i < 6; i++) {
                var pos = frame.positions[i];
                var rot = frame.rotations[i];
                int k = i * 7;
                cached.key[k] = pos.x; cached.key[k + 1] = pos.y; cached.key[k + 2] = pos.z;
                cached.key[k + 3] = rot.x; cached.key[k + 4] = rot.y; cached.key[k + 5] = rot.z; cached.key[k + 6] = rot.w;
                Vector3f pivot = NpcCorpseTransform.pivot(pos);
                Vector3f angles = NpcCorpseTransform.angles(rot);
                int v = i * 6;
                cached.values[v] = pivot.x; cached.values[v + 1] = pivot.y; cached.values[v + 2] = pivot.z;
                cached.values[v + 3] = angles.x; cached.values[v + 4] = angles.y; cached.values[v + 5] = angles.z;
            }
            cached.valid = true;
        }
        float[] v = cached.values;
        applyPart(model.body, v, 0);
        applyPart(model.head, v, 6);
        applyPart(model.rightArm, v, 12);
        applyPart(model.leftArm, v, 18);
        applyPart(model.rightLeg, v, 24);
        applyPart(model.leftLeg, v, 30);
    }

    private static void applyPart(net.minecraft.client.model.geom.ModelPart part, float[] values, int offset) {
        part.setPos(values[offset], values[offset + 1], values[offset + 2]);
        part.setRotation(values[offset + 3], values[offset + 4], values[offset + 5]);
    }

    /** Renders the same custom Legacy suit that the living NPC wore. */
    private static void renderArmor(LegacyArmorDefinition definition, LegacyArmorModel armor, PlayerModel<?> poseModel,
                                    PoseStack pose, MultiBufferSource buffers, int light, int bloodVariant,
                                    boolean detailGroups) {
        armor.setPoseSource(poseModel);
        armor.setDetailGroupsEnabled(detailGroups);
        ResourceLocation texture = CorpseBloodTextures.texture(
                ARMOR_TEXTURES.computeIfAbsent(definition.id(), id ->
                        new ResourceLocation("raidpack", definition.textureResourcePath())), bloodVariant, false);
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
