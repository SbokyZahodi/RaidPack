package com.example.examplemod.client.model;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.compat.render.EntityQuadBufferCompat;
import com.example.examplemod.content.LegacyArmorContent;
import com.example.examplemod.content.LegacyArmorDefinition;
import com.example.examplemod.client.watch.ArmorWristMount;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import com.mojang.blaze3d.shaders.Uniform;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL;
import org.slf4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight OBJ renderer for humanoid armor. The source meshes are authored
 * in world-sized coordinates and split into the same body-part groups used by
 * the OFT Legacy renderer.
 *
 * <p>Large OFT meshes (12k-25k faces) are far too expensive to re-emit through
 * a {@link VertexConsumer} every frame for every visible entity, which was
 * collapsing the frame rate whenever an armored NPC squad entered the view.
 * Each group is therefore baked once into a GPU-side {@link VertexBuffer}
 * (TRIANGLES mode, so the legacy degenerate-quad trick is no longer needed)
 * and drawn directly with the limb matrix as the model-view matrix. Lighting
 * stays exact because the baked normals are limb-local: the light direction
 * uniforms are counter-rotated by each limb's inverse normal matrix per draw,
 * which yields the same dot products vanilla computes per vertex.</p>
 *
 * <p>A software emission path is kept as a fallback in case GL baking is
 * unavailable or fails, so rendering never breaks outright.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class LegacyArmorModel extends Model {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final float MODEL_SCALE = 1.0F / 16.0F;
    private static final float MODEL_Y_OFFSET = 24.2F * MODEL_SCALE;
    private static final Map<String, ParsedModel> CACHE = new ConcurrentHashMap<>();
    /** Servo/hose detail groups are skipped beyond this distance from the camera. */
    public static final float DETAIL_DISTANCE_SQR = 48.0F * 48.0F;
    /** GPU geometry is shared by all wearers of the same suit. */
    private static final Map<String, BakedSuit> BAKED = new ConcurrentHashMap<>();
    /** Compatibility path for drivers/layouts without per-instance attributes. */
    private static final int MAX_BAKED_LIGHT_STATES = 4;

    private final String modelId;
    private final String modelResourcePath;
    private HumanoidModel<?> poseSource;
    private volatile boolean detailGroups = true;

    public LegacyArmorModel(String modelId, String modelResourcePath) {
        super(RenderType::armorCutoutNoCull);
        this.modelId = modelId;
        this.modelResourcePath = modelResourcePath;
    }

    @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources -> {
            BAKED.values().forEach(BakedSuit::disable);
            BAKED.clear();
            CACHE.clear();
        });
    }

    public void setPoseSource(HumanoidModel<?> poseSource) {
        this.poseSource = poseSource;
    }

    /** Toggles servo/hose detail groups for LOD; renderers disable them at range. */
    public void setDetailGroupsEnabled(boolean enabled) {
        this.detailGroups = enabled;
    }

    /**
     * Whether the suit mesh contains an authored arm for the given side. Suits
     * without arm groups (sleeveless vests) keep the player's skin arm visible
     * instead of replacing it with nothing.
     */
    public boolean hasFirstPersonArm(HumanoidArm arm) {
        ParsedModel model = CACHE.computeIfAbsent(modelId, ignored -> loadModel(modelResourcePath));
        String suffix = arm == HumanoidArm.RIGHT ? "_r" : "_l";
        return hasVertices(model.groups.get("arm" + suffix))
                || hasVertices(model.groups.get("servo" + suffix));
    }

    private static boolean hasVertices(MeshGroup group) {
        return group != null && !group.vertices.isEmpty();
    }

    /** True only when the imported suit actually supplies this body part. */
    public boolean hasBodyGroup(String group) {
        ParsedModel model = CACHE.computeIfAbsent(modelId, ignored -> loadModel(modelResourcePath));
        return hasVertices(model.groups.get(group));
    }

    public boolean coversFace() {
        return CACHE.computeIfAbsent(modelId, ignored -> loadModel(modelResourcePath)).coversFace;
    }

    private static boolean coversFace(MeshGroup head) {
        if (!hasVertices(head)) return false;
        // A full mask covers the central face from chin to brow. A hood,
        // hat or half mask leaves at least one of these points open.
        for (float height : new float[]{1.3F, 2.8F, 4.3F, 5.8F}) {
            float y = MODEL_Y_OFFSET + height * MODEL_SCALE;
            for (float across : new float[]{-2.5F, 0, 2.5F}) {
                if (!coversFacePoint(head, across * MODEL_SCALE, y)) return false;
            }
        }
        return true;
    }

    private static boolean coversFacePoint(MeshGroup head, float x, float y) {
        for (int i = 0; i < head.vertices.size(); i += 3) {
            MeshVertex a = head.vertices.get(i);
            MeshVertex b = head.vertices.get(i + 1);
            MeshVertex c = head.vertices.get(i + 2);
            if (Math.max(a.z, Math.max(b.z, c.z)) <= 0) continue;
            float abX = b.x - a.x, abY = b.y - a.y;
            float acX = c.x - a.x, acY = c.y - a.y;
            float area = abX * acY - abY * acX;
            if (Math.abs(area) < 1.0E-8F) continue;
            float dx = x - a.x, dy = y - a.y;
            float u = (dx * acY - dy * acX) / area;
            float v = (abX * dy - abY * dx) / area;
            if (u >= -1.0E-5F && v >= -1.0E-5F && u + v <= 1.0F + 1.0E-5F
                    && a.z + u * (b.z - a.z) + v * (c.z - a.z) > 0) return true;
        }
        return false;
    }

    /** Where to render exposed skin, or null when the authored arm is closed. */
    public ArmorSleeveCuff handCuff(HumanoidArm arm) {
        ParsedModel model = CACHE.computeIfAbsent(modelId, ignored -> loadModel(modelResourcePath));
        return arm == HumanoidArm.RIGHT ? model.rightCuff : model.leftCuff;
    }

    /** Cached fit uses the authored triangles in the same player space as the rendered sleeve. */
    public ArmorWristMount leftWristMount() {
        return leftWristMount(modelId, modelResourcePath);
    }

    public static ArmorWristMount leftWristMount(String modelId, String resourcePath) {
        return CACHE.computeIfAbsent(modelId, ignored -> loadModel(resourcePath)).leftWrist;
    }

    private static float[] playerSpaceTriangles(MeshGroup... groups) {
        int count = 0;
        for (MeshGroup group : groups) {
            if (group != null) count += group.vertices.size();
        }
        float[] triangles = new float[count * 3];
        int offset = 0;
        for (MeshGroup group : groups) {
            if (group == null) continue;
            for (MeshVertex vertex : group.vertices) {
                // Identical to the constant transform baked into BakedSuit's arm buffers.
                triangles[offset++] = vertex.x;
                triangles[offset++] = MODEL_Y_OFFSET - vertex.y;
                triangles[offset++] = -vertex.z;
            }
        }
        return triangles;
    }

    /** Renders one authored arm into Forge's already-positioned first-person arm matrix. */
    public void renderFirstPersonArm(PoseStack poseStack, VertexConsumer consumer, int packedLight,
                                     HumanoidArm arm) {
        ParsedModel model = CACHE.computeIfAbsent(modelId, ignored -> loadModel(modelResourcePath));
        String suffix = arm == HumanoidArm.RIGHT ? "_r" : "_l";
        if (renderArmBaked(model, poseStack, packedLight, suffix)) {
            return;
        }

        MeshGroup armGroup = model.groups.get("arm" + suffix);
        MeshGroup servoGroup = model.groups.get("servo" + suffix);
        if (!hasVertices(armGroup) && !hasVertices(servoGroup)) {
            return;
        }

        poseStack.pushPose();
        // RenderArmEvent carries the same matrix that vanilla passes to the
        // player arm ModelPart. OFT arm vertices are already authored in the
        // complete player coordinate space, so no third-person limb pivot is
        // applied here.
        applyLegacyModelTransform(poseStack);
        int overlay = net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
        if (armGroup != null && !armGroup.vertices.isEmpty()) {
            emitGroup(poseStack, consumer, packedLight, overlay,
                    armGroup, 1.0F, 1.0F, 1.0F, 1.0F);
        }
        if (servoGroup != null && !servoGroup.vertices.isEmpty()) {
            emitGroup(poseStack, consumer, packedLight, overlay,
                    servoGroup, 1.0F, 1.0F, 1.0F, 1.0F);
        }
        poseStack.popPose();
    }

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer consumer, int packedLight,
                               int packedOverlay, float red, float green, float blue, float alpha) {
        renderToBuffer(poseStack, consumer, packedLight, packedOverlay, red, green, blue, alpha, null);
    }

    /** Explicit texture override also applies to GPU bakes, whose geometry is shared with living NPCs. */
    public void renderToBuffer(PoseStack poseStack, VertexConsumer consumer, int packedLight,
                               int packedOverlay, float red, float green, float blue, float alpha,
                               ResourceLocation textureOverride) {
        renderToBuffer(poseStack, consumer, packedLight, packedOverlay, red, green, blue, alpha, textureOverride, true);
    }

    /** GUI previews use vanilla buffered lighting, independent of cached world shader uniforms. */
    public void renderPreview(PoseStack poseStack, VertexConsumer consumer, int packedLight, int packedOverlay) {
        renderToBuffer(poseStack, consumer, packedLight, packedOverlay, 1, 1, 1, 1, null, false);
    }

    private void renderToBuffer(PoseStack poseStack, VertexConsumer consumer, int packedLight,
                               int packedOverlay, float red, float green, float blue, float alpha,
                               ResourceLocation textureOverride, boolean baked) {
        HumanoidModel<?> humanoid = poseSource;
        if (humanoid == null) {
            return;
        }

        ParsedModel model = CACHE.computeIfAbsent(modelId, ignored -> loadModel(modelResourcePath));
        if (model.groups.isEmpty()) {
            return;
        }

        if (baked && renderBaked(model, humanoid, poseStack, packedLight, textureOverride)) {
            return;
        }

        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.head,
                model.groups.get("head"), 0.0F, 0.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.body,
                model.groups.get("body"), 0.0F, 0.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.rightArm,
                model.groups.get("arm_r"), -5.0F, 2.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.leftArm,
                model.groups.get("arm_l"), 5.0F, 2.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.rightLeg,
                model.groups.get("leg_r"), -1.9F, 12.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.leftLeg,
                model.groups.get("leg_l"), 1.9F, 12.0F, 0.0F, red, green, blue, alpha);

        // The old renderer deforms these groups with physics. Their neutral
        // pose is already authored in player/world space, so keeping the same
        // part pivots here restores the visible shoulder, leg and hose pieces
        // without the double translation that caused the original breakage.
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.rightArm,
                model.groups.get("servo_r"), -5.0F, 2.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.leftArm,
                model.groups.get("servo_l"), 5.0F, 2.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.rightLeg,
                model.groups.get("servo_leg_r"), -1.9F, 12.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.leftLeg,
                model.groups.get("servo_leg_l"), 1.9F, 12.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.body,
                model.groups.get("servo"), 0.0F, 0.0F, 0.0F, red, green, blue, alpha);
        renderGroup(poseStack, consumer, packedLight, packedOverlay, humanoid.body,
                model.groups.get("hoses"), 0.0F, 0.0F, 0.0F, red, green, blue, alpha);
    }

    /** Baked GPU path: one draw call per group, zero per-vertex CPU emission. */
    private boolean renderBaked(ParsedModel model, HumanoidModel<?> humanoid,
                                PoseStack poseStack, int packedLight, ResourceLocation textureOverride) {
        BakedSuit suit = BAKED.computeIfAbsent(modelId, id -> new BakedSuit(id, model));
        if (suit.disabled) {
            return false;
        }
        try {
            if (!suit.prepare(packedLight)) {
                suit.disable();
                return false;
            }
            RenderType renderType = textureOverride == null ? suit.renderType()
                    : RenderType.armorCutoutNoCull(textureOverride);
            if (renderType == null) {
                suit.disable();
                return false;
            }
            renderType.setupRenderState();
            try {
                ShaderInstance shader = RenderSystem.getShader();
                if (shader == null) {
                    return false;
                }
                Matrix4f projection = RenderSystem.getProjectionMatrix();
                // The base matrix mirrors what the buffered pipeline would use
                // as MODEL_VIEW (camera rotation, view-offset z layering).
                Matrix4f base = new Matrix4f(RenderSystem.getModelViewMatrix());
                Vector3f light0 = readUniform(shader.LIGHT0_DIRECTION);
                Vector3f light1 = readUniform(shader.LIGHT1_DIRECTION);

                drawGroup(suit, "head", humanoid.head, poseStack,
                        0.0F, 0.0F, 0.0F, base, shader, projection, light0, light1);
                drawGroup(suit, "body", humanoid.body, poseStack,
                        0.0F, 0.0F, 0.0F, base, shader, projection, light0, light1);
                drawGroup(suit, "arm_r", humanoid.rightArm, poseStack,
                        -5.0F, 2.0F, 0.0F, base, shader, projection, light0, light1);
                drawGroup(suit, "arm_l", humanoid.leftArm, poseStack,
                        5.0F, 2.0F, 0.0F, base, shader, projection, light0, light1);
                drawGroup(suit, "leg_r", humanoid.rightLeg, poseStack,
                        -1.9F, 12.0F, 0.0F, base, shader, projection, light0, light1);
                drawGroup(suit, "leg_l", humanoid.leftLeg, poseStack,
                        1.9F, 12.0F, 0.0F, base, shader, projection, light0, light1);
                if (detailGroups) {
                    drawGroup(suit, "servo_r", humanoid.rightArm, poseStack,
                            -5.0F, 2.0F, 0.0F, base, shader, projection, light0, light1);
                    drawGroup(suit, "servo_l", humanoid.leftArm, poseStack,
                            5.0F, 2.0F, 0.0F, base, shader, projection, light0, light1);
                    drawGroup(suit, "servo_leg_r", humanoid.rightLeg, poseStack,
                            -1.9F, 12.0F, 0.0F, base, shader, projection, light0, light1);
                    drawGroup(suit, "servo_leg_l", humanoid.leftLeg, poseStack,
                            1.9F, 12.0F, 0.0F, base, shader, projection, light0, light1);
                    drawGroup(suit, "servo", humanoid.body, poseStack,
                            0.0F, 0.0F, 0.0F, base, shader, projection, light0, light1);
                    drawGroup(suit, "hoses", humanoid.body, poseStack,
                            0.0F, 0.0F, 0.0F, base, shader, projection, light0, light1);
                }
            } finally {
                renderType.clearRenderState();
            }
            return true;
        } catch (Throwable error) {
            suit.disable();
            LOGGER.warn("OFT Legacy armor GPU rendering disabled for {}, using software path", modelId, error);
            return false;
        }
    }

    private boolean renderArmBaked(ParsedModel model, PoseStack poseStack, int packedLight, String suffix) {
        BakedSuit suit = BAKED.computeIfAbsent(modelId, id -> new BakedSuit(id, model));
        if (suit.disabled) {
            return false;
        }
        try {
            if (!suit.prepare(packedLight)) {
                suit.disable();
                return false;
            }
            RenderType renderType = suit.renderType();
            if (renderType == null) {
                suit.disable();
                return false;
            }
            VertexBuffer armBuffer = suit.buffer("arm" + suffix);
            VertexBuffer servoBuffer = suit.buffer("servo" + suffix);
            if (armBuffer == null && servoBuffer == null) {
                return true;
            }
            renderType.setupRenderState();
            try {
                ShaderInstance shader = RenderSystem.getShader();
                if (shader == null) {
                    return false;
                }
                Matrix4f base = new Matrix4f(RenderSystem.getModelViewMatrix());
                Matrix4f modelView = new Matrix4f(base).mul(poseStack.last().pose());
                Matrix3f rotInv = new Matrix3f(poseStack.last().normal()).transpose();
                Matrix4f projection = RenderSystem.getProjectionMatrix();
                Vector3f light0 = readUniform(shader.LIGHT0_DIRECTION);
                Vector3f light1 = readUniform(shader.LIGHT1_DIRECTION);
                if (armBuffer != null) {
                    drawBaked(armBuffer, shader, modelView, rotInv, projection, light0, light1);
                }
                if (servoBuffer != null) {
                    drawBaked(servoBuffer, shader, modelView, rotInv, projection, light0, light1);
                }
            } finally {
                renderType.clearRenderState();
            }
            return true;
        } catch (Throwable error) {
            suit.disable();
            LOGGER.warn("OFT Legacy armor GPU rendering disabled for {}, using software path", modelId, error);
            return false;
        }
    }

    private void drawGroup(BakedSuit suit, String name, ModelPart part, PoseStack poseStack,
                           float offsetX, float offsetY, float offsetZ,
                           Matrix4f base, ShaderInstance shader, Matrix4f projection,
                           Vector3f light0, Vector3f light1) {
        VertexBuffer vbo = suit.buffer(name);
        if (vbo == null) {
            return;
        }
        poseStack.pushPose();
        // OBJ vertices are already authored in the common player coordinate
        // space. ModelPart supplies the actual limb pivot; the legacy offset
        // is only the inverse pivot translation used after its rotation.
        if (part != null) {
            part.translateAndRotate(poseStack);
        }
        poseStack.translate(-offsetX * MODEL_SCALE, -offsetY * MODEL_SCALE, -offsetZ * MODEL_SCALE);
        Matrix4f modelView = new Matrix4f(base).mul(poseStack.last().pose());
        Matrix3f rotInverse = new Matrix3f(poseStack.last().normal()).transpose();
        drawBaked(vbo, shader, modelView, rotInverse, projection, light0, light1);
        poseStack.popPose();
    }

    /**
     * Mirrors {@code VertexBuffer._drawWithShader} so the draw is indistinguishable
     * from a buffered entity draw, then counter-rotates the light directions by
     * the limb's inverse normal matrix so the baked limb-local normals light
     * exactly as vanilla's per-vertex emitted normals would.
     */
    private static void drawBaked(VertexBuffer vbo, ShaderInstance shader, Matrix4f modelView,
                                  Matrix3f rotInverse, Matrix4f projection,
                                  Vector3f light0, Vector3f light1) {
        shader.setSampler("Sampler0", RenderSystem.getShaderTexture(0));
        shader.setSampler("Sampler1", RenderSystem.getShaderTexture(1));
        shader.setSampler("Sampler2", RenderSystem.getShaderTexture(2));
        if (shader.MODEL_VIEW_MATRIX != null) {
            shader.MODEL_VIEW_MATRIX.set(modelView);
        }
        if (shader.PROJECTION_MATRIX != null) {
            shader.PROJECTION_MATRIX.set(projection);
        }
        if (shader.INVERSE_VIEW_ROTATION_MATRIX != null) {
            shader.INVERSE_VIEW_ROTATION_MATRIX.set(RenderSystem.getInverseViewRotationMatrix());
        }
        if (shader.COLOR_MODULATOR != null) {
            shader.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
        }
        if (shader.GLINT_ALPHA != null) {
            shader.GLINT_ALPHA.set(RenderSystem.getShaderGlintAlpha());
        }
        if (shader.FOG_START != null) {
            shader.FOG_START.set(RenderSystem.getShaderFogStart());
        }
        if (shader.FOG_END != null) {
            shader.FOG_END.set(RenderSystem.getShaderFogEnd());
        }
        if (shader.FOG_COLOR != null) {
            shader.FOG_COLOR.set(RenderSystem.getShaderFogColor());
        }
        if (shader.FOG_SHAPE != null) {
            shader.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
        }
        if (shader.TEXTURE_MATRIX != null) {
            shader.TEXTURE_MATRIX.set(RenderSystem.getTextureMatrix());
        }
        if (shader.GAME_TIME != null) {
            shader.GAME_TIME.set(RenderSystem.getShaderGameTime());
        }
        if (shader.LIGHT0_DIRECTION != null && light0 != null) {
            shader.LIGHT0_DIRECTION.set(counterRotate(rotInverse, light0));
        }
        if (shader.LIGHT1_DIRECTION != null && light1 != null) {
            shader.LIGHT1_DIRECTION.set(counterRotate(rotInverse, light1));
        }
        shader.apply();
        vbo.bind();
        vbo.draw();
        VertexBuffer.unbind();
    }

    /** Last view-space direction uploaded by the vanilla lighting setup. */
    private static Vector3f readUniform(Uniform uniform) {
        if (uniform == null) {
            return new Vector3f(0.0F, 1.0F, 0.0F);
        }
        FloatBuffer values = uniform.getFloatBuffer();
        if (values == null || values.capacity() < 3) {
            return new Vector3f(0.0F, 1.0F, 0.0F);
        }
        return new Vector3f(values.get(0), values.get(1), values.get(2));
    }

    private static Vector3f counterRotate(Matrix3f rotInverse, Vector3f light) {
        Vector3f out = new Vector3f(light);
        rotInverse.transform(out);
        out.normalize();
        return out;
    }

    /**
     * GPU-resident copy of one suit. Each parsed group is baked into its own
     * buffer with the constant legacy transform pre-applied, in TRIANGLES mode
     * so no degenerate quads are needed. On GL 3.3 each limb reads light and
     * material IDs from the same per-draw record, independently of the mesh.
     */
    private static final class BakedSuit {
        private final String modelId;
        private final ParsedModel model;
        private final LinkedHashMap<Integer, Map<String, VertexBuffer>> byLight =
                new LinkedHashMap<>(8, 0.75F, true);
        private volatile RenderType renderType;
        private volatile boolean disabled;
        private Map<String, VertexBuffer> active;
        private VertexFormat drawFormat;
        private ArmorDrawAttributes attributes;

        private BakedSuit(String modelId, ParsedModel model) {
            this.modelId = modelId;
            this.model = model;
        }

        /** Permanently switches this suit to the software path after a GL failure. */
        private void disable() {
            this.disabled = true;
            clearBuffers();
            if (attributes != null) {
                attributes.close();
                attributes = null;
            }
        }

        private void clearBuffers() {
            byLight.values().forEach(groups -> groups.values().forEach(LegacyArmorModel::closeQuietly));
            byLight.clear();
            active = null;
        }

        private RenderType renderType() {
            LegacyArmorDefinition definition = LegacyArmorContent.definition(modelId);
            if (definition == null) {
                return null;
            }
            RenderType renderType = this.renderType;
            if (renderType == null) {
                renderType = RenderType.armorCutoutNoCull(new ResourceLocation(
                        ExampleMod.MODID, definition.textureResourcePath()));
                this.renderType = renderType;
            }
            return renderType;
        }

        private boolean prepare(int packedLight) {
            VertexFormat format = GL.getCapabilities().OpenGL33 ? EntityQuadBufferCompat.currentEntityFormat() : null;
            if (format != drawFormat) {
                clearBuffers();
                drawFormat = format;
            }
            int key = packedLight;
            if (drawFormat != null) {
                if (attributes == null) attributes = new ArmorDrawAttributes();
                attributes.update(packedLight, format == DefaultVertexFormat.NEW_ENTITY ? 0 : EntityQuadBufferCompat.ids());
                if (active != null) return true;
                key = 0;
            }
            Map<String, VertexBuffer> buffers = byLight.get(key);
            if (buffers != null) {
                active = buffers;
                return true;
            }
            Map<String, VertexBuffer> baked = bake(packedLight);
            if (baked == null) {
                return false;
            }
            byLight.put(key, baked);
            while (byLight.size() > MAX_BAKED_LIGHT_STATES) {
                Iterator<Map.Entry<Integer, Map<String, VertexBuffer>>> iterator =
                        byLight.entrySet().iterator();
                Map.Entry<Integer, Map<String, VertexBuffer>> eldest = iterator.next();
                eldest.getValue().values().forEach(LegacyArmorModel::closeQuietly);
                iterator.remove();
            }
            active = baked;
            return true;
        }

        private VertexBuffer buffer(String name) {
            return active == null ? null : active.get(name);
        }

        private Map<String, VertexBuffer> bake(int packedLight) {
            BufferBuilder builder = new BufferBuilder(1 << 16);
            Map<String, VertexBuffer> out = new HashMap<>();
            try {
                for (Map.Entry<String, MeshGroup> entry : model.groups.entrySet()) {
                    MeshGroup group = entry.getValue();
                    if (group.vertices.isEmpty()) {
                        continue;
                    }
                    builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.NEW_ENTITY);
                    // Bake the rotation around X and the vertical offset into
                    // the vertices. The per-draw matrix carries the limb pose.
                    for (int index = 0; index + 2 < group.vertices.size(); index += 3) {
                        for (int corner = 0; corner < 3; corner++) {
                            MeshVertex vertex = group.vertices.get(index + corner);
                            builder.vertex(vertex.x, MODEL_Y_OFFSET - vertex.y, -vertex.z)
                                    .color(255, 255, 255, 255)
                                    .uv(vertex.u, vertex.v)
                                    .overlayCoords(OverlayTexture.NO_OVERLAY)
                                    .uv2(lightLow(packedLight), lightHigh(packedLight))
                                    .normal(vertex.nx, -vertex.ny, -vertex.nz)
                                    .endVertex();
                        }
                    }
                    BufferBuilder.RenderedBuffer rendered = builder.end();
                    VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
                    out.put(entry.getKey(), vbo);
                    vbo.bind();
                    try {
                        vbo.upload(rendered);
                        if (drawFormat != null) {
                            if (vbo.getFormat() != drawFormat) throw new IllegalStateException("Unexpected armor vertex format");
                            var names = drawFormat.getElementAttributeNames();
                            attributes.attach(names.indexOf("UV2"), names.indexOf("iris_Entity"));
                        }
                    } finally {
                        VertexBuffer.unbind();
                    }
                }
                return out;
            } catch (Throwable error) {
                LOGGER.error("Could not bake OFT Legacy armor model {}", modelId, error);
                out.values().forEach(LegacyArmorModel::closeQuietly);
                return null;
            }
        }
    }

    /** Splits the packed light into the two ushort components the attribute expects. */
    private static int lightLow(int packedLight) {
        return packedLight & 0xFFFF;
    }

    private static int lightHigh(int packedLight) {
        return (packedLight >>> 16) & 0xFFFF;
    }

    private static void closeQuietly(VertexBuffer vbo) {
        try {
            vbo.close();
        } catch (Throwable ignored) {
        }
    }

    private static void renderGroup(PoseStack poseStack, VertexConsumer consumer, int packedLight,
                                    int packedOverlay, ModelPart part, MeshGroup group,
                                    float offsetX, float offsetY, float offsetZ,
                                    float red, float green, float blue, float alpha) {
        if (part == null || group == null || group.vertices.isEmpty()) {
            return;
        }

        poseStack.pushPose();
        // OBJ vertices are already authored in the common player coordinate
        // space. ModelPart supplies the actual limb pivot; the legacy offset
        // is only the inverse pivot translation used after its rotation.
        part.translateAndRotate(poseStack);
        poseStack.translate(-offsetX * MODEL_SCALE, -offsetY * MODEL_SCALE, -offsetZ * MODEL_SCALE);
        applyLegacyModelTransform(poseStack);
        emitGroup(poseStack, consumer, packedLight, packedOverlay, group, red, green, blue, alpha);
        poseStack.popPose();
    }

    private static void applyLegacyModelTransform(PoseStack poseStack) {
        poseStack.mulPose(Axis.XP.rotationDegrees(180.0F));
        poseStack.translate(0.0D, -MODEL_Y_OFFSET, 0.0D);
    }

    private static void emitGroup(PoseStack poseStack, VertexConsumer consumer, int packedLight,
                                  int packedOverlay, MeshGroup group,
                                  float red, float green, float blue, float alpha) {
        PoseStack.Pose pose = poseStack.last();
        Matrix4f poseMatrix = pose.pose();
        Matrix3f normalMatrix = pose.normal();
        // armorCutoutNoCull is backed by a QUADS buffer, while OFT OBJ meshes
        // contain triangles. Sending a raw stream of three vertices makes the
        // buffer join every fourth vertex to the next source triangle, which
        // produces the large random triangular holes seen in game. Repeat the
        // last corner so every OBJ triangle occupies exactly one degenerate
        // quad and is triangulated without crossing face boundaries.
        for (int index = 0; index + 2 < group.vertices.size(); index += 3) {
            emitVertex(consumer, poseMatrix, normalMatrix, group.vertices.get(index),
                    packedLight, packedOverlay, red, green, blue, alpha);
            emitVertex(consumer, poseMatrix, normalMatrix, group.vertices.get(index + 1),
                    packedLight, packedOverlay, red, green, blue, alpha);
            emitVertex(consumer, poseMatrix, normalMatrix, group.vertices.get(index + 2),
                    packedLight, packedOverlay, red, green, blue, alpha);
            emitVertex(consumer, poseMatrix, normalMatrix, group.vertices.get(index + 2),
                    packedLight, packedOverlay, red, green, blue, alpha);
        }
    }

    private static void emitVertex(VertexConsumer consumer, Matrix4f poseMatrix, Matrix3f normalMatrix,
                                   MeshVertex vertex, int packedLight, int packedOverlay,
                                   float red, float green, float blue, float alpha) {
        consumer.vertex(poseMatrix, vertex.x, vertex.y, vertex.z)
                .color(red, green, blue, alpha)
                .uv(vertex.u, vertex.v)
                .overlayCoords(packedOverlay)
                .uv2(packedLight)
                .normal(normalMatrix, vertex.nx, vertex.ny, vertex.nz)
                .endVertex();
    }

    private static ParsedModel loadModel(String resourcePath) {
        ResourceLocation resourceLocation = new ResourceLocation("examplemod", resourcePath);
        try {
            Optional<Resource> resource = net.minecraft.client.Minecraft.getInstance()
                    .getResourceManager().getResource(resourceLocation);
            if (resource.isEmpty()) {
                return ParsedModel.EMPTY;
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    resource.get().open(), StandardCharsets.UTF_8))) {
                ParsedModel model = parse(reader);
                LOGGER.debug("Loaded OFT Legacy armor model {} with groups {}", resourceLocation,
                        model.groups.keySet());
                return model;
            }
        } catch (Exception exception) {
            LOGGER.error("Could not load OFT Legacy armor model {}", resourceLocation, exception);
            return ParsedModel.EMPTY;
        }
    }

    private static ParsedModel parse(BufferedReader reader) throws IOException {
        List<float[]> positions = new ArrayList<>();
        List<float[]> texCoords = new ArrayList<>();
        List<float[]> normals = new ArrayList<>();
        Map<String, MeshGroup> groups = new HashMap<>();
        String currentGroup = "default";
        groups.put(currentGroup, new MeshGroup());

        String line;
        while ((line = reader.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] tokens = line.split("\\s+");
            switch (tokens[0]) {
                case "v" -> {
                    if (tokens.length >= 4) {
                        positions.add(new float[]{parseFloat(tokens[1]), parseFloat(tokens[2]), parseFloat(tokens[3])});
                    }
                }
                case "vt" -> {
                    if (tokens.length >= 3) {
                        texCoords.add(new float[]{parseFloat(tokens[1]), 1.0F - parseFloat(tokens[2])});
                    }
                }
                case "vn" -> {
                    if (tokens.length >= 4) {
                        normals.add(new float[]{parseFloat(tokens[1]), parseFloat(tokens[2]), parseFloat(tokens[3])});
                    }
                }
                case "o", "g" -> {
                    if (tokens.length >= 2) {
                        currentGroup = normalizeGroupName(tokens[1]);
                        groups.computeIfAbsent(currentGroup, ignored -> new MeshGroup());
                    }
                }
                case "f" -> {
                    if (tokens.length >= 4) {
                        MeshGroup group = groups.computeIfAbsent(currentGroup, ignored -> new MeshGroup());
                        FaceVertex first = parseFaceVertex(tokens[1], positions, texCoords, normals);
                        for (int i = 2; i + 1 < tokens.length; i++) {
                            FaceVertex second = parseFaceVertex(tokens[i], positions, texCoords, normals);
                            FaceVertex third = parseFaceVertex(tokens[i + 1], positions, texCoords, normals);
                            if (first != null && second != null && third != null) {
                                addTriangle(group, first, second, third);
                            }
                        }
                    }
                }
                default -> {
                    // mtllib/usemtl/smoothing and exporter metadata are not
                    // needed because HumanoidArmorLayer supplies the texture.
                }
            }
        }

        groups.remove("default");
        groups.values().removeIf(group -> group.vertices.isEmpty());
        return new ParsedModel(groups);
    }

    private static void addTriangle(MeshGroup group, FaceVertex first, FaceVertex second, FaceVertex third) {
        float[] normal = first.normal != null ? first.normal : faceNormal(first.position, second.position, third.position);
        group.vertices.add(first.toMeshVertex(normal));
        group.vertices.add(second.toMeshVertex(normal));
        group.vertices.add(third.toMeshVertex(normal));
    }

    private static FaceVertex parseFaceVertex(String token, List<float[]> positions,
                                              List<float[]> texCoords,
                                              List<float[]> normals) {
        String[] indices = token.split("/", -1);
        int positionIndex = resolveIndex(indices[0], positions.size());
        if (positionIndex < 0 || positionIndex >= positions.size()) {
            return null;
        }
        int texCoordIndex = indices.length > 1 && !indices[1].isEmpty()
                ? resolveIndex(indices[1], texCoords.size()) : -1;
        int normalIndex = indices.length > 2 && !indices[2].isEmpty()
                ? resolveIndex(indices[2], normals.size()) : -1;
        float[] uv = texCoordIndex >= 0 && texCoordIndex < texCoords.size()
                ? texCoords.get(texCoordIndex) : new float[]{0.5F, 0.5F};
        float[] normal = normalIndex >= 0 && normalIndex < normals.size() ? normals.get(normalIndex) : null;
        return new FaceVertex(positions.get(positionIndex), uv, normal);
    }

    private static int resolveIndex(String token, int size) {
        try {
            int index = Integer.parseInt(token);
            return index < 0 ? size + index : index - 1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static float[] faceNormal(float[] first, float[] second, float[] third) {
        float ax = second[0] - first[0];
        float ay = second[1] - first[1];
        float az = second[2] - first[2];
        float bx = third[0] - first[0];
        float by = third[1] - first[1];
        float bz = third[2] - first[2];
        float nx = ay * bz - az * by;
        float ny = az * bx - ax * bz;
        float nz = ax * by - ay * bx;
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        return length > 1.0E-6F ? new float[]{nx / length, ny / length, nz / length}
                : new float[]{0.0F, 1.0F, 0.0F};
    }

    private static float parseFloat(String value) {
        return Float.parseFloat(value);
    }

    private static String normalizeGroupName(String name) {
        String normalized = name.toLowerCase(Locale.ROOT).trim();
        int dot = normalized.lastIndexOf('.');
        if (dot > 0 && normalized.substring(dot + 1).chars().allMatch(Character::isDigit)) {
            normalized = normalized.substring(0, dot);
        }
        return normalized;
    }

    private record ParsedModel(Map<String, MeshGroup> groups, ArmorWristMount leftWrist,
                               ArmorSleeveCuff rightCuff, ArmorSleeveCuff leftCuff, boolean coversFace) {
        private ParsedModel(Map<String, MeshGroup> groups) {
            this(groups, ArmorWristMount.fit(playerSpaceTriangles(groups.get("arm_l"), groups.get("servo_l"))),
                    ArmorSleeveCuff.find(playerSpaceTriangles(groups.get("arm_r"))),
                    ArmorSleeveCuff.find(playerSpaceTriangles(groups.get("arm_l"))),
                    LegacyArmorModel.coversFace(groups.get("head")));
        }
        private static final ParsedModel EMPTY = new ParsedModel(Map.of());
    }

    private static final class MeshGroup {
        private final List<MeshVertex> vertices = new ArrayList<>();
    }

    private record FaceVertex(float[] position, float[] uv, float[] normal) {
        private MeshVertex toMeshVertex(float[] fallbackNormal) {
            float[] selectedNormal = normal == null ? fallbackNormal : normal;
            return new MeshVertex(position[0], position[1], position[2], uv[0], uv[1],
                    selectedNormal[0], selectedNormal[1], selectedNormal[2]);
        }
    }

    private record MeshVertex(float x, float y, float z, float u, float v,
                              float nx, float ny, float nz) {
    }
}
