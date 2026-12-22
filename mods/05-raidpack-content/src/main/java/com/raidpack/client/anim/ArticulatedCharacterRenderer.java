package com.raidpack.client.anim;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.raidpack.ExampleMod;
import com.raidpack.anim.AnimMath.Quatd;
import com.raidpack.anim.AnimMath.Vec3d;
import com.raidpack.anim.CharacterAnimEngine;
import com.raidpack.anim.HumanoidSkeleton;
import com.raidpack.anim.HumanoidSkeleton.WorldTransforms;
import com.raidpack.client.ArmorPlayerSkin;
import com.raidpack.client.PlayerDeathBloodTextures;
import com.raidpack.client.model.LegacyArmorModel;
import com.raidpack.client.watch.ArmorWristMount;
import com.raidpack.client.watch.WristwatchRenderer;
import com.raidpack.content.LegacyArmorDefinition;
import com.raidpack.content.LegacyArmorItem;
import com.tacz.guns.api.item.GunTabType;
import com.tacz.guns.api.item.IGun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Renders any humanoid (third-person Player or NPC) using the 22-bone articulated skeleton,
 * zero-GC CPU Dual Quaternion Skinning for both the blocky Minecraft skin and real
 * Project Y OBJ armor suits (with rigid helmet/gas mask), plus articulated hand & slung
 * back-strap weapon placement.
 */
public final class ArticulatedCharacterRenderer {
    private static final Map<String, ResourceLocation> ARMOR_TEXTURES = new ConcurrentHashMap<>();
    private static final ThreadLocal<DualQuatScratch> DQ_SCRATCH = ThreadLocal.withInitial(DualQuatScratch::new);

    private static final class DualQuatScratch {
        final float[] real = new float[HumanoidSkeleton.BONE_COUNT * 4];
        final float[] dual = new float[HumanoidSkeleton.BONE_COUNT * 4];
    }

    public record PartMask(
            boolean hideHead,
            boolean hideLeftArm,
            boolean hideRightArm,
            boolean hideHeldItems,
            boolean renderWatch) {
        public static final PartMask FULL_PLAYER = new PartMask(false, false, false, false, true);
        public static final PartMask FULL_NPC = new PartMask(false, false, false, false, false);
    }

    private static final float RIG_SCALE = (float) (HumanoidSkeleton.MC_PX / 0.0625);

    private ArticulatedCharacterRenderer() {
    }

    public static void render(LivingEntity entity,
                              CharacterAnimEngine.RenderState renderState,
                              double renderX, double renderY, double renderZ,
                              ResourceLocation skinTexture,
                              boolean slimArms,
                              @Nullable LegacyArmorItem armorItem,
                              boolean detailArmorGroups,
                              boolean bloodied,
                              int bloodVariant,
                              ItemStack mainHand,
                              ItemStack offHand,
                              boolean forceStowMainGun,
                              boolean suppressHurtOverlay,
                              PartMask mask,
                              PoseStack poseStack,
                              MultiBufferSource buffers,
                              int packedLight) {
        WorldTransforms world = renderState.world();
        DualQuatScratch dq = DQ_SCRATCH.get();
        world.fillRelativeDualQuaternions(renderX, renderY, renderZ, dq.real, dq.dual);

        int overlay = suppressHurtOverlay
                ? OverlayTexture.NO_OVERLAY
                : OverlayTexture.pack(OverlayTexture.u(0.0F),
                        OverlayTexture.v(entity.hurtTime > 0 || entity.deathTime > 0));

        ArticulatedSkinMesh skinMesh = slimArms ? ArticulatedSkinMesh.SLIM : ArticulatedSkinMesh.CLASSIC;
        LegacyArmorModel armorModel = armorItem != null ? ArmorPlayerSkin.model(armorItem) : null;

        if (armorItem == null) {
            VertexConsumer baseConsumer = buffers.getBuffer(RenderType.entityCutoutNoCull(skinTexture));
            if (!mask.hideHead()) {
                skinMesh.headBase.render(poseStack, baseConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
            }
            skinMesh.bodyBase.render(poseStack, baseConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
            if (!mask.hideLeftArm()) {
                skinMesh.leftArmBase.render(poseStack, baseConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
            }
            if (!mask.hideRightArm()) {
                skinMesh.rightArmBase.render(poseStack, baseConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
            }
            skinMesh.legBase.render(poseStack, baseConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);

            VertexConsumer ovConsumer = buffers.getBuffer(RenderType.entityTranslucent(skinTexture));
            if (!mask.hideHead()) {
                skinMesh.headOverlay.render(poseStack, ovConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
            }
            skinMesh.bodyOverlay.render(poseStack, ovConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
            if (!mask.hideLeftArm()) {
                skinMesh.leftArmOverlay.render(poseStack, ovConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
            }
            if (!mask.hideRightArm()) {
                skinMesh.rightArmOverlay.render(poseStack, ovConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
            }
            skinMesh.legOverlay.render(poseStack, ovConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);

            if (bloodied) {
                ResourceLocation bloodTex = PlayerDeathBloodTextures.skinOverlay(bloodVariant);
                VertexConsumer bloodConsumer = buffers.getBuffer(RenderType.entityTranslucent(bloodTex));
                if (!mask.hideHead()) {
                    skinMesh.headBase.render(poseStack, bloodConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
                }
                skinMesh.bodyBase.render(poseStack, bloodConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
                if (!mask.hideLeftArm()) {
                    skinMesh.leftArmBase.render(poseStack, bloodConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
                }
                if (!mask.hideRightArm()) {
                    skinMesh.rightArmBase.render(poseStack, bloodConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
                }
                skinMesh.legBase.render(poseStack, bloodConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
            }
        } else {
            armorModel.setDetailGroupsEnabled(detailArmorGroups);

            boolean hasHead = armorModel.hasBodyGroup("head");
            boolean drawHeadBase = !mask.hideHead() && !hasHead;
            boolean drawHeadUnder = !mask.hideHead()
                    && ArmorPlayerSkin.showsFittedHead(armorModel, armorItem.definition().profile().breathing());
            boolean hasBody = armorModel.hasBodyGroup("body");
            boolean hasLeftArm = armorModel.hasFirstPersonArm(HumanoidArm.LEFT);
            boolean hasRightArm = armorModel.hasFirstPersonArm(HumanoidArm.RIGHT);
            boolean hasLegs = armorModel.hasBodyGroup("leg_r") || armorModel.hasBodyGroup("leg_l");

            boolean drawLeftFull = !mask.hideLeftArm() && !hasLeftArm;
            boolean drawLeftHand = !mask.hideLeftArm() && hasLeftArm && armorModel.handCuff(HumanoidArm.LEFT) != null;
            boolean drawRightFull = !mask.hideRightArm() && !hasRightArm;
            boolean drawRightHand = !mask.hideRightArm() && hasRightArm && armorModel.handCuff(HumanoidArm.RIGHT) != null;

            boolean needBaseSkin = drawHeadBase || drawHeadUnder || !hasBody
                    || drawLeftFull || drawLeftHand || drawRightFull || drawRightHand || !hasLegs;
            if (needBaseSkin) {
                VertexConsumer baseConsumer = buffers.getBuffer(RenderType.entityCutoutNoCull(skinTexture));
                if (drawHeadBase) {
                    skinMesh.headBase.render(poseStack, baseConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
                } else if (drawHeadUnder) {
                    skinMesh.headUnderHood.render(poseStack, baseConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
                }
                if (!hasBody) {
                    skinMesh.bodyBase.render(poseStack, baseConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
                }
                if (drawLeftFull) {
                    skinMesh.leftArmBase.render(poseStack, baseConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
                } else if (drawLeftHand) {
                    skinMesh.leftHandOnly.render(poseStack, baseConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
                }
                if (drawRightFull) {
                    skinMesh.rightArmBase.render(poseStack, baseConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
                } else if (drawRightHand) {
                    skinMesh.rightHandOnly.render(poseStack, baseConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
                }
                if (!hasLegs) {
                    skinMesh.legBase.render(poseStack, baseConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
                }
                if (drawHeadBase) {
                    VertexConsumer ovConsumer = buffers.getBuffer(RenderType.entityTranslucent(skinTexture));
                    skinMesh.headOverlay.render(poseStack, ovConsumer, packedLight, overlay, dq.real, dq.dual, 1, 1, 1, 1);
                }
            }

            ResourceLocation armorTex = ARMOR_TEXTURES.computeIfAbsent(armorItem.definition().id(),
                    id -> new ResourceLocation(ExampleMod.MODID, armorItem.definition().textureResourcePath()));
            if (bloodied) {
                armorTex = PlayerDeathBloodTextures.armorTexture(armorTex, bloodVariant);
            }
            armorModel.renderArticulated(poseStack, buffers, armorTex, packedLight, overlay,
                    dq.real, dq.dual,
                    mask.hideHead(), mask.hideLeftArm(), mask.hideRightArm(),
                    1.0F, 1.0F, 1.0F, 1.0F);
        }

        // Physical wristwatch mounted directly on the articulated 22-bone left forearm!
        if (mask.renderWatch() && !mask.hideLeftArm()) {
            ArmorWristMount mount = armorModel != null ? armorModel.leftWristMount() : null;
            renderWristwatch(entity, world, renderX, renderY, renderZ, slimArms, mount, poseStack, buffers, packedLight);
        }

        // Held items / two-handed firearms / slung back-strap weapon during corpse looting & patrol
        if (!mask.hideHeldItems()) {
            renderEquipment(entity, renderState, renderX, renderY, renderZ,
                    armorItem != null, mainHand, offHand, forceStowMainGun, poseStack, buffers, packedLight);
        }
    }

    /**
     * Renders a full-body OFT Legacy suit NPC (Traders, Fence, Hub Workers, Informants)
     * directly with 22-bone Dual Quaternion Skinning and plane-sliced joints, with no
     * underlying player skin.
     */
    public static void renderSuitOnly(CharacterAnimEngine.RenderState renderState,
                                      double renderX, double renderY, double renderZ,
                                      LegacyArmorDefinition definition,
                                      boolean detailArmorGroups,
                                      PoseStack poseStack,
                                      MultiBufferSource buffers,
                                      int packedLight) {
        WorldTransforms world = renderState.world();
        DualQuatScratch dq = DQ_SCRATCH.get();
        world.fillRelativeDualQuaternions(renderX, renderY, renderZ, dq.real, dq.dual);

        LegacyArmorModel armorModel = ArmorPlayerSkin.model(definition);
        armorModel.setDetailGroupsEnabled(detailArmorGroups);

        ResourceLocation armorTex = ARMOR_TEXTURES.computeIfAbsent(definition.id(),
                id -> new ResourceLocation(ExampleMod.MODID, definition.textureResourcePath()));
        armorModel.renderArticulated(poseStack, buffers, armorTex, packedLight, OverlayTexture.NO_OVERLAY,
                dq.real, dq.dual, false, false, false,
                1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void renderWristwatch(LivingEntity entity, WorldTransforms world,
                                         double renderX, double renderY, double renderZ,
                                         boolean slimArms, @Nullable ArmorWristMount mount,
                                         PoseStack poseStack, MultiBufferSource buffers, int packedLight) {
        Vec3d forePos = world.worldPos[HumanoidSkeleton.FOREARM_L];
        Quatd foreRot = world.worldRot[HumanoidSkeleton.FOREARM_L];
        float P = (float) HumanoidSkeleton.MC_PX;

        float localX = slimArms ? -0.5F * P : 0.0F;
        float localY = -3.0F * P; // 8px below shoulder (Y=22px -> Y=14px), matching WatchMount.apply!
        float localZ = 0.0F;
        if (mount != null) {
            // Convert player-space armor wrist mount into FOREARM_L local space (shoulder X=+6px, elbow Y=17px)
            float rigY = (24.2F / 16.0F - mount.y()) * RIG_SCALE;
            localX = mount.x() * RIG_SCALE - 6.0F * P;
            localY = Math.max(-3.6F * P, Math.min(-0.6F * P, rigY - 17.0F * P));
            localZ = -mount.z() * RIG_SCALE;
        }

        poseStack.pushPose();
        try {
            poseStack.translate(
                    (float) (forePos.x() - renderX),
                    (float) (forePos.y() - renderY),
                    (float) (forePos.z() - renderZ));
            poseStack.mulPose(toJoml(foreRot));
            poseStack.translate(localX, localY, localZ);
            // Convert articulated forearm space (+Y up, +Z front/face) to WristwatchRenderer space (-Y up, -Z face)
            poseStack.mulPose(Axis.XP.rotationDegrees(180.0F));
            poseStack.scale(RIG_SCALE, RIG_SCALE, RIG_SCALE);
            boolean local = entity == Minecraft.getInstance().player;
            WristwatchRenderer.renderOnArticulatedForearm(poseStack, buffers, packedLight, slimArms, local, mount);
        } finally {
            poseStack.popPose();
        }
    }

    private static void renderEquipment(LivingEntity entity,
                                        CharacterAnimEngine.RenderState renderState,
                                        double renderX, double renderY, double renderZ,
                                        boolean wearingArmor,
                                        ItemStack mainHand,
                                        ItemStack offHand,
                                        boolean forceStowMainGun,
                                        PoseStack poseStack,
                                        MultiBufferSource buffers,
                                        int packedLight) {
        boolean mainIsGun = !mainHand.isEmpty() && IGun.getIGunOrNull(mainHand) != null;
        boolean stowGun = mainIsGun && (forceStowMainGun || renderState.rifleSlung() || renderState.isLooting());

        WorldTransforms world = renderState.world();

        if (stowGun) {
            renderSlungWeapon(entity, mainHand, world, renderX, renderY, renderZ, wearingArmor, poseStack, buffers, packedLight);
        } else if (!mainHand.isEmpty()) {
            if (mainIsGun && renderState.hasRifle() && renderState.watchWeight() < 0.08) {
                renderTwoHandedGun(entity, mainHand, world, renderX, renderY, renderZ, poseStack, buffers, packedLight);
            } else {
                renderHandItem(entity, mainHand, false, world, HumanoidSkeleton.HAND_R,
                        renderX, renderY, renderZ, poseStack, buffers, packedLight);
            }
        }

        if (!offHand.isEmpty() && !(mainIsGun && renderState.hasRifle() && !stowGun) && !renderState.isLooting()) {
            renderHandItem(entity, offHand, true, world, HumanoidSkeleton.HAND_L,
                    renderX, renderY, renderZ, poseStack, buffers, packedLight);
        }
    }

    /**
     * Slings a TaCZ rifle diagonally across the back (or pistol on hip) anchored to CHEST,
     * keeping both hands completely free for corpse looting and relaxed patrols.
     */
    private static void renderSlungWeapon(LivingEntity entity, ItemStack weapon, WorldTransforms world,
                                          double renderX, double renderY, double renderZ, boolean wearingArmor,
                                          PoseStack poseStack, MultiBufferSource buffers, int packedLight) {
        Vec3d chestPos = world.worldPos[HumanoidSkeleton.CHEST];
        Quatd chestRot = world.worldRot[HumanoidSkeleton.CHEST];
        IGun gun = IGun.getIGunOrNull(weapon);
        boolean isPistol = false;
        if (gun != null) {
            var gunId = gun.getGunId(weapon);
            if (gunId != null) {
                var idx = com.tacz.guns.api.TimelessAPI.getCommonGunIndex(gunId);
                if (idx.isPresent() && GunTabType.PISTOL.name().equalsIgnoreCase(idx.get().getType())) {
                    isPistol = true;
                }
            }
        }

        poseStack.pushPose();
        poseStack.translate(
                (float) (chestPos.x() - renderX),
                (float) (chestPos.y() - renderY),
                (float) (chestPos.z() - renderZ));
        poseStack.mulPose(toJoml(chestRot));
        if (isPistol) {
            poseStack.translate(-0.26F, -0.22F, -0.02F);
            poseStack.mulPose(Axis.XP.rotationDegrees(90.0F));
            poseStack.scale(0.65F, 0.65F, 0.65F);
        } else {
            float backZ = wearingArmor ? -0.305F : -0.255F;
            poseStack.translate(-0.02F, 0.01F, backZ);
            poseStack.mulPose(Axis.ZP.rotationDegrees(-44.0F));
            poseStack.mulPose(Axis.XP.rotationDegrees(96.0F));
            poseStack.scale(0.80F, 0.80F, 0.80F);
        }
        Minecraft.getInstance().getItemRenderer().renderStatic(
                entity, weapon, ItemDisplayContext.GROUND, false,
                poseStack, buffers, entity.level(), packedLight, OverlayTexture.NO_OVERLAY, entity.getId());
        poseStack.popPose();
    }

    /**
     * Aligns a two-handed TaCZ firearm directly along the line from right grip hand to
     * left support hand so low-ready, tac-sprint, ADS, and recoil stay visually locked to hands.
     */
    private static void renderTwoHandedGun(LivingEntity entity, ItemStack weapon, WorldTransforms world,
                                           double renderX, double renderY, double renderZ,
                                           PoseStack poseStack, MultiBufferSource buffers, int packedLight) {
        Vec3d handRPos = world.worldPos[HumanoidSkeleton.HAND_R];
        Quatd handRRot = world.worldRot[HumanoidSkeleton.HAND_R];
        Vec3d handLPos = world.worldPos[HumanoidSkeleton.HAND_L];
        Quatd handLRot = world.worldRot[HumanoidSkeleton.HAND_L];

        Vec3d gripPos = handRPos.add(handRRot.rotate(new Vec3d(0.005, -0.050, 0.032)));
        Vec3d supportPos = handLPos.add(handLRot.rotate(new Vec3d(-0.010, -0.045, 0.028)));

        Vec3d barrelDir = supportPos.sub(gripPos).normalize(Vec3d.FORWARD);
        // THIRD_PERSON_RIGHT_HAND aims down -Z, with +Y up and +X to the character's right.
        Vec3d zItem = barrelDir.scale(-1.0);
        Vec3d chestUp = world.worldRot[HumanoidSkeleton.CHEST].rotate(Vec3d.UP);
        Vec3d xItem = chestUp.cross(zItem).normalize(Vec3d.LEFT);
        Vec3d yItem = zItem.cross(xItem).normalize();
        Quatd gunRot = Quatd.fromBasis(xItem, yItem, zItem);

        poseStack.pushPose();
        poseStack.translate(
                (float) (gripPos.x() - renderX),
                (float) (gripPos.y() - renderY),
                (float) (gripPos.z() - renderZ));
        poseStack.mulPose(toJoml(gunRot));
        Minecraft.getInstance().getEntityRenderDispatcher().getItemInHandRenderer().renderItem(
                entity, weapon, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, false,
                poseStack, buffers, packedLight);
        poseStack.popPose();
    }

    private static void renderHandItem(LivingEntity entity, ItemStack stack, boolean leftHand,
                                       WorldTransforms world, int handBoneIdx,
                                       double renderX, double renderY, double renderZ,
                                       PoseStack poseStack, MultiBufferSource buffers, int packedLight) {
        Vec3d handPos = world.worldPos[handBoneIdx];
        Quatd handRot = world.worldRot[handBoneIdx];
        Vec3d gripPos = handPos.add(handRot.rotate(new Vec3d(0.0, -0.055, 0.045)));

        poseStack.pushPose();
        poseStack.translate(
                (float) (gripPos.x() - renderX),
                (float) (gripPos.y() - renderY),
                (float) (gripPos.z() - renderZ));
        poseStack.mulPose(toJoml(handRot));
        // Convert articulated hand local frame (-Y=fingers, +Z=forward/up) to ItemDisplayContext (-Z=forward, +Y=up)
        poseStack.mulPose(Axis.XP.rotationDegrees(90.0F));
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
        Minecraft.getInstance().getEntityRenderDispatcher().getItemInHandRenderer().renderItem(
                entity, stack,
                leftHand ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                leftHand, poseStack, buffers, packedLight);
        poseStack.popPose();
    }

    private static Quaternionf toJoml(Quatd q) {
        return new Quaternionf((float) q.x(), (float) q.y(), (float) q.z(), (float) q.w());
    }
}
