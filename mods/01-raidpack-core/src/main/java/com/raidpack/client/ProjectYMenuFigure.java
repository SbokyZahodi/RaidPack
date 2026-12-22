package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.client.model.LegacyArmorModel;
import com.raidpack.content.LegacyArmorBalance;
import com.raidpack.content.LegacyArmorDefinition;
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
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Standing player figure for the character grid, using the signed-in skin. */
final class ProjectYMenuFigure {
    /**
     * Tallest menu silhouette in blocks, so {@code pixelHeight} is a hard upper bound and
     * nothing spills past the caller's scissor. The vanilla player model alone spans from
     * the inflated hat layer at -8.5 px to the feet at +24 px (32.5 px); the legacy suit
     * models hang their helmet about 2 px higher (the tallest, albatros_scout, reaches
     * 34.7 px), hence 35 px.
     */
    private static final float MODEL_HEIGHT = 35.0F / 16.0F;
    /** Vanilla models hang 1.5 blocks above their own origin. */
    private static final float FEET_OFFSET = 1.5F;
    private static PlayerModel<?> wide;
    private static PlayerModel<?> slim;
    private static volatile ResourceLocation skin;
    private static volatile boolean slimSkin;
    private static boolean requested;
    private static final Map<String, ResourceLocation> ARMOR_TEXTURES = new ConcurrentHashMap<>();

    private static final float DEFAULT_BRIGHTNESS = 1.32F;
    private static final Vector3f FRONT_KEY_LIGHT = new Vector3f(0.25F, 0.7F, 1.0F).normalize();
    private static final Vector3f FRONT_FILL_LIGHT = new Vector3f(-0.7F, 0.3F, 1.0F).normalize();

    private ProjectYMenuFigure() {}

    static void render(GuiGraphics graphics, float x, float feetY, float pixelHeight, float yawDegrees, float time) {
        render(graphics, x, feetY, pixelHeight, yawDegrees, time, null, DEFAULT_BRIGHTNESS);
    }

    static void render(GuiGraphics graphics, float x, float feetY, float pixelHeight, float yawDegrees,
                       float time, String armorId) {
        render(graphics, x, feetY, pixelHeight, yawDegrees, time, armorId, DEFAULT_BRIGHTNESS);
    }

    static void render(GuiGraphics graphics, float x, float feetY, float pixelHeight, float yawDegrees,
                       float time, String armorId, float brightness) {
        render(graphics, x, feetY, pixelHeight, yawDegrees, time, armorId, brightness, 0.0F, 0.0F);
    }

    static void render(GuiGraphics graphics, float x, float feetY, float pixelHeight, float yawDegrees,
                       float time, String armorId, float brightness, float headLookYawDeg, float headLookPitchDeg) {
        if (pixelHeight < 8.0F) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ensureSkin(minecraft);
        PlayerModel<?> model = model(minecraft);
        if (model == null || skin == null) {
            return;
        }
        pose(model, time, yawDegrees, headLookYawDeg, headLookPitchDeg);

        PoseStack pose = graphics.pose();
        pose.pushPose();
        float[] previousColor = RenderSystem.getShaderColor().clone();
        try {
            float bob = (float) Math.sin(time * 1.7F) * 1.2F;
            pose.translate(x, feetY + bob, 80.0F);
            // pixelHeight bounds the tallest silhouette, so neither the hat layer nor a suit
            // helmet can spill past the caller's scissor as the old 1.8-block fit did.
            float scale = pixelHeight / MODEL_HEIGHT;
            pose.mulPoseMatrix(new Matrix4f().scaling(scale, scale, -scale));
            pose.mulPose(new Quaternionf().rotateZ((float) Math.PI));
            pose.mulPose(new Quaternionf().rotateY((float) Math.toRadians(yawDegrees)));
            pose.scale(-1.0F, -1.0F, 1.0F);
            pose.translate(0.0F, -FEET_OFFSET, 0.0F);

            Lighting.setupForEntityInInventory();
            // Frontal key + fill lights (matching WorkshopArmorFigure) keep dark suits readable instead of silhouetted.
            RenderSystem.setShaderLights(FRONT_KEY_LIGHT, FRONT_FILL_LIGHT);
            RenderSystem.setShaderColor(brightness, brightness, brightness, 1.0F);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.clearDepth(1.0);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, false);
            var buffer = minecraft.renderBuffers().bufferSource();
            LegacyArmorDefinition definition = armorId == null ? null : LegacyArmorBalance.definition(armorId);
            LegacyArmorModel armor = definition == null ? null : ArmorPlayerSkin.model(definition);
            try (var coverage = armor == null ? null : ArmorPlayerSkin.hideCovered(model, armor, definition.profile().breathing())) {
                model.renderToBuffer(pose, buffer.getBuffer(RenderType.entityCutoutNoCull(skin)),
                        LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
                if (armor != null) {
                    ArmorPlayerSkin.renderHands(pose, buffer, LightTexture.FULL_BRIGHT, model, armor, skin, slimSkin);
                    ArmorPlayerSkin.renderHead(pose, buffer, LightTexture.FULL_BRIGHT, model, armor,
                            definition.profile().breathing(), skin);
                    renderArmor(pose, buffer, definition, armor, model);
                }
            }
            buffer.endBatch();
        } finally {
            RenderSystem.setShaderColor(previousColor[0], previousColor[1], previousColor[2], previousColor[3]);
            Lighting.setupFor3DItems();
            RenderSystem.disableDepthTest();
            pose.popPose();
        }
    }

    /** Draws the character's saved suit over the same posed player model. */
    private static void renderArmor(PoseStack pose, MultiBufferSource buffer, LegacyArmorDefinition definition,
                                    LegacyArmorModel armor, PlayerModel<?> model) {
        armor.setPoseSource(model);
        armor.setDetailGroupsEnabled(true);
        ResourceLocation texture = ARMOR_TEXTURES.computeIfAbsent(definition.id(),
                id -> new ResourceLocation(ExampleMod.MODID, definition.textureResourcePath()));
        armor.renderToBuffer(pose, buffer.getBuffer(RenderType.armorCutoutNoCull(texture)),
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * Starts the skin request as early as possible. Nothing else asks for the
     * signed-in skin while the game sits on the main menu, so without this the
     * first grid would draw the default Steve/Alex skin until the lookup lands.
     */
    static void preload(Minecraft minecraft) {
        ensureSkin(minecraft);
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

    private static void pose(PlayerModel<?> model, float time, float yawDegrees,
                             float headLookYawDeg, float headLookPitchDeg) {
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
        model.head.xRot = breathe * 0.03F + (float) Math.toRadians(UiAnim.clamp(headLookPitchDeg, -8.0F, 8.0F));
        model.head.yRot = (float) Math.toRadians(-yawDegrees * 0.2F + UiAnim.clamp(headLookYawDeg, -14.0F, 14.0F));
        model.hat.copyFrom(model.head);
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
