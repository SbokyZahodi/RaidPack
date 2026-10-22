package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.client.model.LegacyArmorModel;
import com.example.examplemod.content.LegacyArmorBalance;
import com.example.examplemod.content.LegacyArmorDefinition;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Standing player figure for the character grid, using the signed-in skin. */
final class ProjectYMenuFigure {
    private static PlayerModel<?> wide;
    private static PlayerModel<?> slim;
    private static volatile ResourceLocation skin;
    private static volatile boolean slimSkin;
    private static boolean requested;
    private static final Map<String, LegacyArmorModel> ARMOR_MODELS = new ConcurrentHashMap<>();
    private static final Map<String, ResourceLocation> ARMOR_TEXTURES = new ConcurrentHashMap<>();

    private ProjectYMenuFigure() {}

    static void render(GuiGraphics graphics, float x, float feetY, float pixelHeight, float yawDegrees, float time) {
        render(graphics, x, feetY, pixelHeight, yawDegrees, time, null);
    }

    static void render(GuiGraphics graphics, float x, float feetY, float pixelHeight, float yawDegrees,
                       float time, String armorId) {
        if (pixelHeight < 8.0F) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ensureSkin(minecraft);
        PlayerModel<?> model = model(minecraft);
        if (model == null || skin == null) {
            return;
        }
        pose(model, time, yawDegrees);

        PoseStack pose = graphics.pose();
        pose.pushPose();
        try {
            float bob = (float) Math.sin(time * 1.7F) * 1.2F;
            pose.translate(x, feetY + bob, 80.0F);
            float scale = pixelHeight / 1.8F;
            pose.mulPoseMatrix(new Matrix4f().scaling(scale, scale, -scale));
            pose.mulPose(new Quaternionf().rotateZ((float) Math.PI));
            pose.mulPose(new Quaternionf().rotateY((float) Math.toRadians(yawDegrees)));
            pose.scale(-1.0F, -1.0F, 1.0F);
            pose.translate(0.0F, -1.501F, 0.0F);

            Lighting.setupForEntityInInventory();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.clearDepth(1.0);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, false);
            var buffer = minecraft.renderBuffers().bufferSource();
            model.renderToBuffer(pose, buffer.getBuffer(RenderType.entityCutoutNoCull(skin)),
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
            if (armorId != null) {
                renderArmor(pose, buffer, armorId, model);
            }
            buffer.endBatch();
        } finally {
            Lighting.setupFor3DItems();
            RenderSystem.disableDepthTest();
            pose.popPose();
        }
    }

    /** Draws the character's saved suit over the same posed player model. */
    private static void renderArmor(PoseStack pose, MultiBufferSource buffer, String armorId, PlayerModel<?> model) {
        LegacyArmorDefinition definition = LegacyArmorBalance.definition(armorId);
        if (definition == null) {
            return;
        }
        LegacyArmorModel armor = ARMOR_MODELS.computeIfAbsent(armorId,
                id -> new LegacyArmorModel(id, definition.modelResourcePath()));
        armor.setPoseSource(model);
        armor.setDetailGroupsEnabled(true);
        ResourceLocation texture = ARMOR_TEXTURES.computeIfAbsent(armorId,
                id -> new ResourceLocation(ExampleMod.MODID, definition.textureResourcePath()));
        armor.renderToBuffer(pose, buffer.getBuffer(RenderType.armorCutoutNoCull(texture)),
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void ensureSkin(Minecraft minecraft) {
        if (requested) {
            return;
        }
        requested = true;
        var profile = minecraft.getUser().getGameProfile();
        UUID id = profile.getId();
        skin = DefaultPlayerSkin.getDefaultSkin(id);
        slimSkin = "slim".equals(DefaultPlayerSkin.getSkinModelName(id));
        minecraft.getSkinManager().registerSkins(profile, (type, location, texture) -> {
            if (type != MinecraftProfileTexture.Type.SKIN || location == null) {
                return;
            }
            boolean nextSlim = texture != null && "slim".equals(texture.getMetadata("model"));
            minecraft.execute(() -> {
                skin = location;
                slimSkin = nextSlim;
            });
        }, true);
    }

    private static PlayerModel<?> model(Minecraft minecraft) {
        if (wide == null) {
            var models = minecraft.getEntityModels();
            wide = new PlayerModel<>(models.bakeLayer(ModelLayers.PLAYER), false);
            slim = new PlayerModel<>(models.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        }
        return slimSkin ? slim : wide;
    }

    private static void pose(PlayerModel<?> model, float time, float yawDegrees) {
        model.setAllVisible(true);
        model.crouching = false;
        model.young = false;
        model.swimAmount = 0.0F;
        reset(model.head);
        reset(model.hat);
        reset(model.body);
        reset(model.rightArm);
        reset(model.leftArm);
        reset(model.rightLeg);
        reset(model.leftLeg);
        float breathe = (float) Math.sin(time * 1.7F);
        model.head.xRot = breathe * 0.03F;
        model.head.yRot = (float) Math.toRadians(-yawDegrees * 0.2F);
        model.rightArm.xRot = 0.05F + breathe * 0.04F;
        model.leftArm.xRot = 0.05F - breathe * 0.04F;
        model.rightArm.zRot = 0.08F;
        model.leftArm.zRot = -0.08F;
        model.rightLeg.xRot = breathe * 0.015F;
        model.leftLeg.xRot = -breathe * 0.015F;
    }

    private static void reset(ModelPart part) {
        part.xRot = 0.0F;
        part.yRot = 0.0F;
        part.zRot = 0.0F;
    }
}
