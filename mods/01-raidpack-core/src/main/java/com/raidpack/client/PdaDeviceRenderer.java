package com.raidpack.client;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

import java.util.function.Consumer;

/** Live Modern UI glass and skinned hands in a private, depth-tested perspective scene. */
final class PdaDeviceRenderer implements AutoCloseable {
    // BufferBuilders own native storage; share them across screen instances.
    private static final BufferBuilder QUAD = new BufferBuilder(256);
    private static final MultiBufferSource.BufferSource SCENE = MultiBufferSource.immediate(new BufferBuilder(32768));
    private TextureTarget display, scene;
    private ModelPart skin, slimSkin;
    private PdaDeviceProjection frame;
    private int frameWidth, frameHeight;
    private float screenPower = 1;

    Vector3f mouse(double x, double y) {
        return frame == null ? new Vector3f(-10000, -10000, 0) : frame.mouse(x, y, frameWidth, frameHeight);
    }

    void prepare(int width, int height, PdaDeviceMotion.Pose motion, boolean right, float screenPower) {
        frame = new PdaDeviceProjection(width, height, motion, right);
        frameWidth = width;
        frameHeight = height;
        this.screenPower = Math.max(0, Math.min(1, screenPower));
    }

    void draw(GuiGraphics graphics, Consumer<GuiGraphics> content, LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        graphics.flush();
        try (GuiSceneRenderState ignored = new GuiSceneRenderState()) {
            int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight();
            display = target(display, w, h, true);
            scene = target(scene, w, h, true);
            RenderSystem.getModelViewStack().setIdentity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.disableScissor();
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            RenderSystem.clearDepth(1);
            display.setClearColor(0, 0, 0, 0);
            display.clear(Minecraft.ON_OSX);
            display.bindWrite(true);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, frameWidth, frameHeight, 0, -1000, 1000),
                    VertexSorting.ORTHOGRAPHIC_Z);
            // Full-window capture deliberately keeps Minecraft's scissor
            // conversion (window height / GUI scale) valid, including maps
            // and item icons. The glass samples just the display rectangle.
            GuiGraphics capture = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
            content.accept(capture);
            capture.flush();

            RenderSystem.disableScissor();
            scene.setClearColor(0, 0, 0, 0);
            RenderSystem.depthMask(true);
            scene.clear(Minecraft.ON_OSX);
            scene.bindWrite(true);
            RenderSystem.setProjectionMatrix(frame.projection, VertexSorting.DISTANCE_TO_ORIGIN);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.enableCull();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            Lighting.setupLevel(new Matrix4f());

            PoseStack pose = new PoseStack();
            pose.mulPoseMatrix(frame.model);
            // mulPoseMatrix changes positions only. Remove the uniform scene
            // scale so buffered case/skin normals stay unit-length like baked armor.
            frame.model.get3x3(pose.last().normal()).scale(1.0F / frame.scale);
            int worldLight = LevelRenderer.getLightColor(player.level(), player.blockPosition());
            float glowCurve = screenPower * screenPower * (3 - 2 * screenPower);
            int caseGlow = Math.round(4 * glowCurve);
            int armGlow = Math.round(2 * glowCurve);
            int caseLight = LightTexture.pack(Math.max(caseGlow, LightTexture.block(worldLight)), LightTexture.sky(worldLight));
            int armLight = LightTexture.pack(Math.max(armGlow, LightTexture.block(worldLight)), LightTexture.sky(worldLight));
            PdaDeviceModel.render(pose, SCENE, caseLight);
            renderArm(pose, player, true, armLight);
            renderArm(pose, player, false, armLight);
            SCENE.endBatch();
            drawGlass(pose);
        }
        // Composite only after the actual caller framebuffer is restored.
        try (GuiSceneRenderState ignored = new GuiSceneRenderState()) {
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            // The scene's transparent edges already contain coverage alpha.
            RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.setShaderTexture(0, scene.getColorTextureId());
            quad(graphics.pose().last().pose(), 0, frameHeight, frameWidth, 0, 0, 0, 0, 1, 1);
        }
    }

    private void drawGlass(PoseStack pose) {
        PdaScreenLayout layout = PdaScreenLayout.compute(frameWidth, frameHeight);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        // Keep the opaque alpha already written by the watertight case backplate
        // so translucent UI passes inside display can never bleed the world through.
        RenderSystem.colorMask(true, true, true, false);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.setShaderTexture(0, display.getColorTextureId());
        try {
            quad(pose.last().pose(), -PdaDeviceProjection.HALF_WIDTH, -PdaDeviceProjection.HALF_HEIGHT,
                    PdaDeviceProjection.HALF_WIDTH, PdaDeviceProjection.HALF_HEIGHT, PdaDeviceProjection.GLASS_Z,
                    layout.displayLeft() / frameWidth, 1 - layout.displayBottom() / frameHeight,
                    layout.displayRight() / frameWidth, 1 - layout.displayTop() / frameHeight);
        } finally {
            RenderSystem.colorMask(true, true, true, true);
        }
    }

    private void renderArm(PoseStack pose, LocalPlayer player, boolean right, int light) {
        if (player.isInvisible()) return;
        Minecraft mc = Minecraft.getInstance();
        boolean slim = "slim".equals(player.getModelName());
        HumanoidArm armSide = right ? HumanoidArm.RIGHT : HumanoidArm.LEFT;
        // Skin model pixels: wrist at the distal end of the arm cube. Both
        // forearms inherit the SAME shell transform, so contact cannot drift.
        pose.pushPose();
        try {
            PdaDeviceGrip.apply(pose, right, slim);
            if (LegacyArmorFirstPersonRenderer.renderPdaArm(pose, SCENE, light, player, armSide)) {
                return;
            }
            // PdaDeviceGrip composes the bare arm-local space. Cancel the
            // limb pivot baked into the skin ModelPart without mutating the
            // cached part, and keep the grip's sleeve visibility rules.
            pose.translate((right ? 5.0F : -5.0F) / 16.0F, -2.0F / 16.0F, 0);
            if (slim && slimSkin == null) slimSkin = mc.getEntityModels().bakeLayer(ModelLayers.PLAYER_SLIM);
            if (!slim && skin == null) skin = mc.getEntityModels().bakeLayer(ModelLayers.PLAYER);
            ModelPart root = slim ? slimSkin : skin;
            ModelPart arm = root.getChild(right ? "right_arm" : "left_arm");
            arm.render(pose, SCENE.getBuffer(RenderType.entityCutout(player.getSkinTextureLocation())),
                    light, OverlayTexture.NO_OVERLAY);
            if (player.isModelPartShown(right ? net.minecraft.world.entity.player.PlayerModelPart.RIGHT_SLEEVE
                    : net.minecraft.world.entity.player.PlayerModelPart.LEFT_SLEEVE)) {
                ModelPart sleeve = root.getChild(right ? "right_sleeve" : "left_sleeve");
                sleeve.render(pose, SCENE.getBuffer(RenderType.entityCutout(player.getSkinTextureLocation())),
                        light, OverlayTexture.NO_OVERLAY);
            }
        } finally { pose.popPose(); }
    }

    private static TextureTarget target(TextureTarget target, int width, int height, boolean depth) {
        if (target == null) {
            target = new TextureTarget(width, height, depth, Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
        } else if (target.width != width || target.height != height) {
            target.resize(width, height, Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
        }
        return target;
    }

    private static void quad(Matrix4f pose, float left, float bottom, float right, float top, float z,
                             float u0, float v0, float u1, float v1) {
        QUAD.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        QUAD.vertex(pose, left, bottom, z).uv(u0, v0).endVertex();
        QUAD.vertex(pose, right, bottom, z).uv(u1, v0).endVertex();
        QUAD.vertex(pose, right, top, z).uv(u1, v1).endVertex();
        QUAD.vertex(pose, left, top, z).uv(u0, v1).endVertex();
        BufferUploader.drawWithShader(QUAD.end());
    }

    @Override public void close() {
        if (display != null) { display.destroyBuffers(); display = null; }
        if (scene != null) { scene.destroyBuffers(); scene = null; }
        skin = slimSkin = null;
        frame = null;
    }
}
