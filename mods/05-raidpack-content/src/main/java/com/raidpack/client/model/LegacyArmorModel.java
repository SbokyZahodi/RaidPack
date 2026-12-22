package com.raidpack.client.model;

import com.raidpack.ExampleMod;
import com.raidpack.anim.AnimMath;
import com.raidpack.anim.HumanoidSkeleton;
import com.raidpack.compat.render.EntityQuadBufferCompat;
import com.raidpack.content.LegacyArmorContent;
import com.raidpack.content.LegacyArmorDefinition;
import com.raidpack.client.watch.ArmorWristMount;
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
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OutlineBufferSource;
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
import org.lwjgl.system.MemoryUtil;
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
    static final float MODEL_Y_OFFSET_PX = 24.2F;
    private static final float MODEL_Y_OFFSET = MODEL_Y_OFFSET_PX * MODEL_SCALE;
    private static final Map<String, ParsedModel> CACHE = new ConcurrentHashMap<>();
    /** Servo/hose detail groups are skipped beyond this distance from the camera. */
    public static final float DETAIL_DISTANCE_SQR = 48.0F * 48.0F;
    /** Articulated 22-bone DQS skinning is used within this distance; farther suits fall back to rigid 6-part GPU bakes. */
    public static final float ARTICULATED_DISTANCE_SQR = 48.0F * 48.0F;
    /** Exact scale converting 1/16 OBJ armor units (0..2.0m) to the 32px Minecraft player skeleton (0..1.875m). */
    private static final float ARTICULATED_SCALE = (float) (HumanoidSkeleton.MC_PX / 0.0625);
    /** Reusable zero-GC render-thread DQS output buffers. */
    private static final ThreadLocal<DqsScratch> DQS_SCRATCH = ThreadLocal.withInitial(DqsScratch::new);
    /** GPU geometry is shared by all wearers of the same suit. */
    private static final Map<String, BakedSuit> BAKED = new ConcurrentHashMap<>();
    /** Indexed 22-bone DQS geometry shared by all wearers of the same suit. */
    private static final Map<String, ArticulatedSuit> ARTICULATED = new ConcurrentHashMap<>();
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
            ArticulatedArmorGpu.clearAll();
            ARTICULATED.clear();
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

    /** True when authored sleeves reach down to cover closed gauntlets/gloves (e.g. Altyn, Bulat, SEVA). */
    public boolean hasClosedHands() {
        ParsedModel model = CACHE.computeIfAbsent(modelId, ignored -> loadModel(modelResourcePath));
        return model.leftCuff == null && model.rightCuff == null;
    }

    /** Extra forward chest thickness beyond bare skin (2px = 0.117m), in articulated rig meters, for 1P clearance. */
    public float chestFrontOvershoot() {
        ParsedModel model = CACHE.computeIfAbsent(modelId, ignored -> loadModel(modelResourcePath));
        ArticulatedSuit suit = ARTICULATED.computeIfAbsent(modelId, ignored -> ArticulatedSuit.build(model.groups));
        return suit.chestFrontOvershoot;
    }

    /**
     * Render this suit using 22-bone Dual Quaternion Skinning (Kavan et al. 2008).
     * Uses the direct indexed GL 3.3 VBO path when available (bypassing per-triangle
     * {@link VertexConsumer} degenerate quads and Oculus CPU {@code NormalHelper.computeTangent}),
     * lazily requesting the fallback buffer only if direct GPU drawing is unavailable.
     */
    public void renderArticulated(PoseStack poseStack, MultiBufferSource buffers, ResourceLocation texture,
                                  int packedLight, int packedOverlay,
                                  float[] boneReal, float[] boneDual,
                                  boolean skipHead, boolean skipLeftArm, boolean skipRightArm,
                                  float red, float green, float blue, float alpha) {
        ParsedModel model = CACHE.computeIfAbsent(modelId, ignored -> loadModel(modelResourcePath));
        if (model.groups.isEmpty()) {
            return;
        }
        ArticulatedSuit suit = ARTICULATED.computeIfAbsent(modelId, ignored -> ArticulatedSuit.build(model.groups));
        if (suit.uniqueCount == 0) {
            return;
        }
        if (!(buffers instanceof OutlineBufferSource)
                && ArticulatedArmorGpu.render(suit, poseStack, texture, packedLight, packedOverlay,
                        boneReal, boneDual, detailGroups, skipHead, skipLeftArm, skipRightArm,
                        red, green, blue, alpha)) {
            return;
        }
        VertexConsumer consumer = buffers.getBuffer(RenderType.armorCutoutNoCull(texture));
        renderArticulatedSoftware(suit, poseStack, consumer, packedLight, packedOverlay,
                boneReal, boneDual, skipHead, skipLeftArm, skipRightArm, red, green, blue, alpha);
    }

    public void renderArticulated(PoseStack poseStack, VertexConsumer consumer,
                                  int packedLight, int packedOverlay,
                                  float[] boneReal, float[] boneDual,
                                  float red, float green, float blue, float alpha) {
        renderArticulated(poseStack, consumer, packedLight, packedOverlay, boneReal, boneDual,
                false, false, false, red, green, blue, alpha);
    }

    public void renderArticulated(PoseStack poseStack, VertexConsumer consumer,
                                  int packedLight, int packedOverlay,
                                  float[] boneReal, float[] boneDual,
                                  boolean skipHead, boolean skipLeftArm, boolean skipRightArm,
                                  float red, float green, float blue, float alpha) {
        ParsedModel model = CACHE.computeIfAbsent(modelId, ignored -> loadModel(modelResourcePath));
        if (model.groups.isEmpty()) {
            return;
        }
        ArticulatedSuit suit = ARTICULATED.computeIfAbsent(modelId, ignored -> ArticulatedSuit.build(model.groups));
        if (suit.uniqueCount == 0) {
            return;
        }
        renderArticulatedSoftware(suit, poseStack, consumer, packedLight, packedOverlay,
                boneReal, boneDual, skipHead, skipLeftArm, skipRightArm, red, green, blue, alpha);
    }

    private void renderArticulatedSoftware(ArticulatedSuit suit, PoseStack poseStack, VertexConsumer consumer,
                                           int packedLight, int packedOverlay,
                                           float[] boneReal, float[] boneDual,
                                           boolean skipHead, boolean skipLeftArm, boolean skipRightArm,
                                           float red, float green, float blue, float alpha) {
        int activeMask = suit.activeBucketMask(detailGroups, skipHead, skipLeftArm, skipRightArm);
        if (activeMask == 0) {
            return;
        }
        DqsScratch sc = DQS_SCRATCH.get();
        sc.ensure(suit.uniqueCount);
        PoseStack.Pose pose = poseStack.last();
        suit.skinActiveBucketsTransformed(activeMask, boneReal, boneDual, pose.pose(), pose.normal(), sc.pos, sc.norm);
        float[] sp = sc.pos;
        float[] sn = sc.norm;
        int[] indices = suit.indices;
        float[] uvs = suit.vertUv;
        for (int b = 0; b < ArticulatedSuit.BUCKET_COUNT; b++) {
            if ((activeMask & (1 << b)) == 0) continue;
            int start = suit.bucketIndexStart[b];
            int end = start + suit.bucketIndexCount[b];
            emitArticulatedTriangles(consumer, sp, sn, uvs, indices, start, end,
                    packedLight, packedOverlay, red, green, blue, alpha);
        }
    }

    private static void emitArticulatedTriangles(VertexConsumer consumer,
                                                 float[] sp, float[] sn, float[] uvs,
                                                 int[] indices, int start, int end,
                                                 int packedLight, int packedOverlay,
                                                 float red, float green, float blue, float alpha) {
        for (int i = start; i + 2 < end; i += 3) {
            int v0 = indices[i];
            int v1 = indices[i + 1];
            int v2 = indices[i + 2];
            int i0 = v0 * 3, i1 = v1 * 3, i2 = v2 * 3;
            int u0 = v0 * 2, u1 = v1 * 2, u2 = v2 * 2;
            // armorCutoutNoCull uses QUADS mode: repeat 3rd corner to form one clean degenerate quad per triangle.
            consumer.vertex(sp[i0], sp[i0 + 1], sp[i0 + 2]).color(red, green, blue, alpha)
                    .uv(uvs[u0], uvs[u0 + 1]).overlayCoords(packedOverlay).uv2(packedLight)
                    .normal(sn[i0], sn[i0 + 1], sn[i0 + 2]).endVertex();
            consumer.vertex(sp[i1], sp[i1 + 1], sp[i1 + 2]).color(red, green, blue, alpha)
                    .uv(uvs[u1], uvs[u1 + 1]).overlayCoords(packedOverlay).uv2(packedLight)
                    .normal(sn[i1], sn[i1 + 1], sn[i1 + 2]).endVertex();
            consumer.vertex(sp[i2], sp[i2 + 1], sp[i2 + 2]).color(red, green, blue, alpha)
                    .uv(uvs[u2], uvs[u2 + 1]).overlayCoords(packedOverlay).uv2(packedLight)
                    .normal(sn[i2], sn[i2 + 1], sn[i2 + 2]).endVertex();
            consumer.vertex(sp[i2], sp[i2 + 1], sp[i2 + 2]).color(red, green, blue, alpha)
                    .uv(uvs[u2], uvs[u2 + 1]).overlayCoords(packedOverlay).uv2(packedLight)
                    .normal(sn[i2], sn[i2 + 1], sn[i2 + 2]).endVertex();
        }
    }

    private static boolean coversFace(MeshGroup head) {
        if (!hasVertices(head)) return false;
        // A full mask covers the central face from chin to brow. A hood,
        // hat or half mask leaves at least one of these points open.
        for (float height : new float[]{1.3F, 2.8F, 4.3F, 5.0F}) {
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
        renderFirstPersonArmSoftware(poseStack, consumer, packedLight, suffix, model);
    }

    /**
     * Buffered variant for renderers with their own scene pass. The buffer is
     * only requested when the GPU bake is unavailable, so a baked draw cannot
     * leave an empty pending batch in the caller's buffer source.
     */
    public void renderFirstPersonArm(PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource buffers,
                                     RenderType fallbackType, int packedLight, HumanoidArm arm) {
        ParsedModel model = CACHE.computeIfAbsent(modelId, ignored -> loadModel(modelResourcePath));
        String suffix = arm == HumanoidArm.RIGHT ? "_r" : "_l";
        if (renderArmBaked(model, poseStack, packedLight, suffix)) {
            return;
        }
        renderFirstPersonArmSoftware(poseStack, buffers.getBuffer(fallbackType), packedLight, suffix, model);
    }

    private void renderFirstPersonArmSoftware(PoseStack poseStack, VertexConsumer consumer, int packedLight,
                                              String suffix, ParsedModel model) {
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
            ShaderInstance shader = null;
            Vector3f light0 = null;
            Vector3f light1 = null;
            try {
                shader = RenderSystem.getShader();
                if (shader == null) {
                    return false;
                }
                RenderSystem.setupShaderLights(shader);
                Matrix4f projection = RenderSystem.getProjectionMatrix();
                // The base matrix mirrors what the buffered pipeline would use
                // as MODEL_VIEW (camera rotation, view-offset z layering).
                Matrix4f base = new Matrix4f(RenderSystem.getModelViewMatrix());
                light0 = readUniform(shader.LIGHT0_DIRECTION);
                light1 = readUniform(shader.LIGHT1_DIRECTION);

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
                if (shader != null) {
                    shader.clear();
                    restoreLights(shader, light0, light1);
                }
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
            ShaderInstance shader = null;
            Vector3f light0 = null;
            Vector3f light1 = null;
            try {
                shader = RenderSystem.getShader();
                if (shader == null) {
                    return false;
                }
                RenderSystem.setupShaderLights(shader);
                Matrix4f base = new Matrix4f(RenderSystem.getModelViewMatrix());
                Matrix4f modelView = new Matrix4f(base).mul(poseStack.last().pose());
                Matrix3f rotInv = new Matrix3f(poseStack.last().normal()).transpose();
                Matrix4f projection = RenderSystem.getProjectionMatrix();
                light0 = readUniform(shader.LIGHT0_DIRECTION);
                light1 = readUniform(shader.LIGHT1_DIRECTION);
                if (armBuffer != null) {
                    drawBaked(armBuffer, shader, modelView, rotInv, projection, light0, light1);
                }
                if (servoBuffer != null) {
                    drawBaked(servoBuffer, shader, modelView, rotInv, projection, light0, light1);
                }
            } finally {
                if (shader != null) {
                    shader.clear();
                    restoreLights(shader, light0, light1);
                }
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
        applyBakedShaderState(shader, modelView, rotInverse, projection, light0, light1);
        vbo.bind();
        vbo.draw();
        VertexBuffer.unbind();
    }

    static void applyBakedShaderState(ShaderInstance shader, Matrix4f modelView,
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
    }

    static void restoreLights(ShaderInstance shader, Vector3f light0, Vector3f light1) {
        if (shader.LIGHT0_DIRECTION != null && light0 != null) {
            shader.LIGHT0_DIRECTION.set(light0);
        }
        if (shader.LIGHT1_DIRECTION != null && light1 != null) {
            shader.LIGHT1_DIRECTION.set(light1);
        }
    }

    /** Last view-space direction uploaded by the vanilla lighting setup. */
    static Vector3f readUniform(Uniform uniform) {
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
        ResourceLocation resourceLocation = new ResourceLocation("raidpack", resourcePath);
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

    private static final class DqsScratch {
        final float[] boneRot = new float[HumanoidSkeleton.BONE_COUNT * 9];
        final float[] boneTrans = new float[HumanoidSkeleton.BONE_COUNT * 3];
        float[] pos = new float[4096 * 3];
        float[] norm = new float[4096 * 3];

        void ensure(int uniqueVerts) {
            int needed = uniqueVerts * 3;
            if (pos.length < needed) {
                pos = new float[needed];
                norm = new float[needed];
            }
        }
    }

    /**
     * Indexed 22-bone DQS representation of a parsed armor suit, partitioned into 8
     * contiguous visibility buckets (core/detail x body+legs, arm_l, arm_r, head) with
     * rigid 1-bone vertices separated from 2-bone blended vertices and bind-space
     * tangents + mid-texcoords precomputed for direct GPU rendering.
     */
    static final class ArticulatedSuit {
        static final int BUCKET_CORE_BODY_LEGS = 0;
        static final int BUCKET_CORE_ARM_L = 1;
        static final int BUCKET_CORE_ARM_R = 2;
        static final int BUCKET_CORE_HEAD = 3;
        static final int BUCKET_DETAIL_BODY_LEGS = 4;
        static final int BUCKET_DETAIL_ARM_L = 5;
        static final int BUCKET_DETAIL_ARM_R = 6;
        static final int BUCKET_DETAIL_HEAD = 7;
        static final int BUCKET_COUNT = 8;

        private static final String[][] BUCKET_GROUPS = {
                {"body", "leg_r", "leg_l"},
                {"arm_l"},
                {"arm_r"},
                {"head"},
                {"servo", "hoses", "servo_leg_r", "servo_leg_l"},
                {"servo_l"},
                {"servo_r"},
                {}
        };

        final int uniqueCount;
        final int coreUniqueCount;
        final boolean hasClosedHands;
        final float chestFrontOvershoot;
        final int[] bucketVertStart;
        final int[] bucketVertCount;
        final int[] bucketRigidCount;
        final int[] bucketIndexStart;
        final int[] bucketIndexCount;
        final int[] indices;
        final float[] bindPos;
        final float[] bindNorm;
        final float[] bindTan;
        final byte[] bindTanW;
        final float[] vertUv;
        final float[] vertMidUv;
        final byte[] b0;
        final byte[] b1;
        final float[] w0;
        final float[] w1;

        private ArticulatedSuit(int uniqueCount, int coreUniqueCount, boolean hasClosedHands,
                                float chestFrontOvershoot,
                                int[] bucketVertStart, int[] bucketVertCount, int[] bucketRigidCount,
                                int[] bucketIndexStart, int[] bucketIndexCount, int[] indices,
                                float[] bindPos, float[] bindNorm, float[] bindTan, byte[] bindTanW,
                                float[] vertUv, float[] vertMidUv,
                                byte[] b0, byte[] b1, float[] w0, float[] w1) {
            this.uniqueCount = uniqueCount;
            this.coreUniqueCount = coreUniqueCount;
            this.hasClosedHands = hasClosedHands;
            this.chestFrontOvershoot = chestFrontOvershoot;
            this.bucketVertStart = bucketVertStart;
            this.bucketVertCount = bucketVertCount;
            this.bucketRigidCount = bucketRigidCount;
            this.bucketIndexStart = bucketIndexStart;
            this.bucketIndexCount = bucketIndexCount;
            this.indices = indices;
            this.bindPos = bindPos;
            this.bindNorm = bindNorm;
            this.bindTan = bindTan;
            this.bindTanW = bindTanW;
            this.vertUv = vertUv;
            this.vertMidUv = vertMidUv;
            this.b0 = b0;
            this.b1 = b1;
            this.w0 = w0;
            this.w1 = w1;
        }

        private record VertKey(String group, int px, int py, int pz, int nx, int ny, int nz, int u, int v) {
        }

        int activeBucketMask(boolean detailGroups, boolean skipHead, boolean skipLeftArm, boolean skipRightArm) {
            int mask = 0;
            if (bucketIndexCount[BUCKET_CORE_BODY_LEGS] > 0) mask |= 1 << BUCKET_CORE_BODY_LEGS;
            if (!skipLeftArm && bucketIndexCount[BUCKET_CORE_ARM_L] > 0) mask |= 1 << BUCKET_CORE_ARM_L;
            if (!skipRightArm && bucketIndexCount[BUCKET_CORE_ARM_R] > 0) mask |= 1 << BUCKET_CORE_ARM_R;
            if (!skipHead && bucketIndexCount[BUCKET_CORE_HEAD] > 0) mask |= 1 << BUCKET_CORE_HEAD;
            if (detailGroups) {
                if (bucketIndexCount[BUCKET_DETAIL_BODY_LEGS] > 0) mask |= 1 << BUCKET_DETAIL_BODY_LEGS;
                if (!skipLeftArm && bucketIndexCount[BUCKET_DETAIL_ARM_L] > 0) mask |= 1 << BUCKET_DETAIL_ARM_L;
                if (!skipRightArm && bucketIndexCount[BUCKET_DETAIL_ARM_R] > 0) mask |= 1 << BUCKET_DETAIL_ARM_R;
                if (!skipHead && bucketIndexCount[BUCKET_DETAIL_HEAD] > 0) mask |= 1 << BUCKET_DETAIL_HEAD;
            }
            return mask;
        }

        int maxActiveVertex(int activeMask) {
            int max = 0;
            for (int b = 0; b < BUCKET_COUNT; b++) {
                if ((activeMask & (1 << b)) != 0) {
                    int end = bucketVertStart[b] + bucketVertCount[b];
                    if (end > max) max = end;
                }
            }
            return max;
        }

        static void fillBoneMatrices(float[] boneReal, float[] boneDual, float[] rot, float[] trans) {
            for (int b = 0; b < HumanoidSkeleton.BONE_COUNT; b++) {
                int o = b * 4;
                float rx = boneReal[o], ry = boneReal[o + 1], rz = boneReal[o + 2], rw = boneReal[o + 3];
                float dx = boneDual[o], dy = boneDual[o + 1], dz = boneDual[o + 2], dw = boneDual[o + 3];
                float lenSq = rx * rx + ry * ry + rz * rz + rw * rw;
                if (Math.abs(lenSq - 1.0F) > 1.0e-4F && lenSq > 1.0e-12F) {
                    float inv = (float) (1.0 / Math.sqrt(lenSq));
                    rx *= inv; ry *= inv; rz *= inv; rw *= inv;
                    dx *= inv; dy *= inv; dz *= inv; dw *= inv;
                }
                int t3 = b * 3;
                trans[t3]     = 2.0F * (rw * dx - dw * rx + ry * dz - rz * dy);
                trans[t3 + 1] = 2.0F * (rw * dy - dw * ry + rz * dx - rx * dz);
                trans[t3 + 2] = 2.0F * (rw * dz - dw * rz + rx * dy - ry * dx);

                float xx = rx * rx, yy = ry * ry, zz = rz * rz;
                float xy = rx * ry, xz = rx * rz, yz = ry * rz;
                float wx = rw * rx, wy = rw * ry, wz = rw * rz;
                int m = b * 9;
                rot[m]     = 1.0F - 2.0F * (yy + zz);
                rot[m + 1] = 2.0F * (xy - wz);
                rot[m + 2] = 2.0F * (xz + wy);
                rot[m + 3] = 2.0F * (xy + wz);
                rot[m + 4] = 1.0F - 2.0F * (xx + zz);
                rot[m + 5] = 2.0F * (yz - wx);
                rot[m + 6] = 2.0F * (xz - wy);
                rot[m + 7] = 2.0F * (yz + wx);
                rot[m + 8] = 1.0F - 2.0F * (xx + yy);
            }
        }

        void skinActiveBucketsToNative(int activeMask, float[] boneReal, float[] boneDual,
                                       boolean extended, long baseAddr, int stride) {
            DqsScratch sc = DQS_SCRATCH.get();
            float[] rot = sc.boneRot;
            float[] trans = sc.boneTrans;
            fillBoneMatrices(boneReal, boneDual, rot, trans);

            float[] bp = this.bindPos;
            float[] bn = this.bindNorm;
            float[] bt = this.bindTan;
            byte[] btw = this.bindTanW;
            byte[] b0Arr = this.b0;
            byte[] b1Arr = this.b1;
            float[] w0Arr = this.w0;
            float[] w1Arr = this.w1;

            for (int bucket = 0; bucket < BUCKET_COUNT; bucket++) {
                if ((activeMask & (1 << bucket)) == 0) continue;
                int vStart = bucketVertStart[bucket];
                int vRigidEnd = vStart + bucketRigidCount[bucket];
                int vEnd = vStart + bucketVertCount[bucket];

                // Fast branch-free path for rigid 1-bone vertices (~75% of suit geometry).
                for (int i = vStart; i < vRigidEnd; i++) {
                    int bIdx = b0Arr[i] & 0xFF;
                    int m = bIdx * 9;
                    int t3 = bIdx * 3;
                    float m00 = rot[m],     m01 = rot[m + 1], m02 = rot[m + 2];
                    float m10 = rot[m + 3], m11 = rot[m + 4], m12 = rot[m + 5];
                    float m20 = rot[m + 6], m21 = rot[m + 7], m22 = rot[m + 8];

                    int p3 = i * 3;
                    float bx = bp[p3], by = bp[p3 + 1], bz = bp[p3 + 2];
                    float px = org.joml.Math.fma(m00, bx, org.joml.Math.fma(m01, by, org.joml.Math.fma(m02, bz, trans[t3])));
                    float py = org.joml.Math.fma(m10, bx, org.joml.Math.fma(m11, by, org.joml.Math.fma(m12, bz, trans[t3 + 1])));
                    float pz = org.joml.Math.fma(m20, bx, org.joml.Math.fma(m21, by, org.joml.Math.fma(m22, bz, trans[t3 + 2])));

                    float bnx = bn[p3], bny = bn[p3 + 1], bnz = bn[p3 + 2];
                    float nx = org.joml.Math.fma(m00, bnx, org.joml.Math.fma(m01, bny, m02 * bnz));
                    float ny = org.joml.Math.fma(m10, bnx, org.joml.Math.fma(m11, bny, m12 * bnz));
                    float nz = org.joml.Math.fma(m20, bnx, org.joml.Math.fma(m21, bny, m22 * bnz));

                    long addr = baseAddr + (long) i * stride;
                    MemoryUtil.memPutFloat(addr, px);
                    MemoryUtil.memPutFloat(addr + 4, py);
                    MemoryUtil.memPutFloat(addr + 8, pz);
                    MemoryUtil.memPutInt(addr + 12, packNormal3(nx, ny, nz));
                    if (extended) {
                        float btx = bt[p3], bty = bt[p3 + 1], btz = bt[p3 + 2];
                        float tanX = org.joml.Math.fma(m00, btx, org.joml.Math.fma(m01, bty, m02 * btz));
                        float tanY = org.joml.Math.fma(m10, btx, org.joml.Math.fma(m11, bty, m12 * btz));
                        float tanZ = org.joml.Math.fma(m20, btx, org.joml.Math.fma(m21, bty, m22 * btz));
                        MemoryUtil.memPutInt(addr + 16, packTangent4(tanX, tanY, tanZ, btw[i]));
                    }
                }

                // Smooth 2-bone DQS path for joint blend regions (knees, elbows, waist, wrists, shoulders).
                for (int i = vRigidEnd; i < vEnd; i++) {
                    int o0 = (b0Arr[i] & 0xFF) * 4;
                    int o1 = (b1Arr[i] & 0xFF) * 4;
                    float w0v = w0Arr[i], w1v = w1Arr[i];
                    float r0x = boneReal[o0], r0y = boneReal[o0 + 1], r0z = boneReal[o0 + 2], r0w = boneReal[o0 + 3];
                    float d0x = boneDual[o0], d0y = boneDual[o0 + 1], d0z = boneDual[o0 + 2], d0w = boneDual[o0 + 3];
                    float r1x = boneReal[o1], r1y = boneReal[o1 + 1], r1z = boneReal[o1 + 2], r1w = boneReal[o1 + 3];
                    float d1x = boneDual[o1], d1y = boneDual[o1 + 1], d1z = boneDual[o1 + 2], d1w = boneDual[o1 + 3];
                    if (r0x * r1x + r0y * r1y + r0z * r1z + r0w * r1w < 0.0F) {
                        r1x = -r1x; r1y = -r1y; r1z = -r1z; r1w = -r1w;
                        d1x = -d1x; d1y = -d1y; d1z = -d1z; d1w = -d1w;
                    }
                    float rx = r0x * w0v + r1x * w1v;
                    float ry = r0y * w0v + r1y * w1v;
                    float rz = r0z * w0v + r1z * w1v;
                    float rw = r0w * w0v + r1w * w1v;
                    float dx = d0x * w0v + d1x * w1v;
                    float dy = d0y * w0v + d1y * w1v;
                    float dz = d0z * w0v + d1z * w1v;
                    float dw = d0w * w0v + d1w * w1v;
                    float invLen = (float) (1.0 / Math.max(Math.sqrt(rx * rx + ry * ry + rz * rz + rw * rw), 1.0e-6));
                    rx *= invLen; ry *= invLen; rz *= invLen; rw *= invLen;
                    dx *= invLen; dy *= invLen; dz *= invLen; dw *= invLen;

                    float tx = 2.0F * (rw * dx - dw * rx + ry * dz - rz * dy);
                    float ty = 2.0F * (rw * dy - dw * ry + rz * dx - rx * dz);
                    float tz = 2.0F * (rw * dz - dw * rz + rx * dy - ry * dx);

                    int p3 = i * 3;
                    float bx = bp[p3], by = bp[p3 + 1], bz = bp[p3 + 2];
                    float cx = 2.0F * (ry * bz - rz * by);
                    float cy = 2.0F * (rz * bx - rx * bz);
                    float cz = 2.0F * (rx * by - ry * bx);
                    float px = bx + rw * cx + (ry * cz - rz * cy) + tx;
                    float py = by + rw * cy + (rz * cx - rx * cz) + ty;
                    float pz = bz + rw * cz + (rx * cy - ry * cx) + tz;

                    float bnx = bn[p3], bny = bn[p3 + 1], bnz = bn[p3 + 2];
                    float ncx = 2.0F * (ry * bnz - rz * bny);
                    float ncy = 2.0F * (rz * bnx - rx * bnz);
                    float ncz = 2.0F * (rx * bny - ry * bnx);
                    float nx = bnx + rw * ncx + (ry * ncz - rz * ncy);
                    float ny = bny + rw * ncy + (rz * ncx - rx * ncz);
                    float nz = bnz + rw * ncz + (rx * ncy - ry * ncx);

                    long addr = baseAddr + (long) i * stride;
                    MemoryUtil.memPutFloat(addr, px);
                    MemoryUtil.memPutFloat(addr + 4, py);
                    MemoryUtil.memPutFloat(addr + 8, pz);
                    MemoryUtil.memPutInt(addr + 12, packNormal3(nx, ny, nz));
                    if (extended) {
                        float btx = bt[p3], bty = bt[p3 + 1], btz = bt[p3 + 2];
                        float tcx = 2.0F * (ry * btz - rz * bty);
                        float tcy = 2.0F * (rz * btx - rx * btz);
                        float tcz = 2.0F * (rx * bty - ry * btx);
                        float tanX = btx + rw * tcx + (ry * tcz - rz * tcy);
                        float tanY = bty + rw * tcy + (rz * tcx - rx * tcz);
                        float tanZ = btz + rw * tcz + (rx * tcy - ry * tcx);
                        MemoryUtil.memPutInt(addr + 16, packTangent4(tanX, tanY, tanZ, btw[i]));
                    }
                }
            }
        }

        /** Software fallback skinning: skins only active buckets and applies pose/normal matrices once per unique vertex. */
        void skinActiveBucketsTransformed(int activeMask, float[] boneReal, float[] boneDual,
                                          Matrix4f poseMat, Matrix3f normMat,
                                          float[] outPos, float[] outNorm) {
            DqsScratch sc = DQS_SCRATCH.get();
            float[] rot = sc.boneRot;
            float[] trans = sc.boneTrans;
            fillBoneMatrices(boneReal, boneDual, rot, trans);

            float pm00 = poseMat.m00(), pm10 = poseMat.m10(), pm20 = poseMat.m20(), pm30 = poseMat.m30();
            float pm01 = poseMat.m01(), pm11 = poseMat.m11(), pm21 = poseMat.m21(), pm31 = poseMat.m31();
            float pm02 = poseMat.m02(), pm12 = poseMat.m12(), pm22 = poseMat.m22(), pm32 = poseMat.m32();
            float nm00 = normMat.m00(), nm10 = normMat.m10(), nm20 = normMat.m20();
            float nm01 = normMat.m01(), nm11 = normMat.m11(), nm21 = normMat.m21();
            float nm02 = normMat.m02(), nm12 = normMat.m12(), nm22 = normMat.m22();

            float[] bp = this.bindPos;
            float[] bn = this.bindNorm;
            byte[] b0Arr = this.b0;
            byte[] b1Arr = this.b1;
            float[] w0Arr = this.w0;
            float[] w1Arr = this.w1;

            for (int bucket = 0; bucket < BUCKET_COUNT; bucket++) {
                if ((activeMask & (1 << bucket)) == 0) continue;
                int vStart = bucketVertStart[bucket];
                int vRigidEnd = vStart + bucketRigidCount[bucket];
                int vEnd = vStart + bucketVertCount[bucket];

                for (int i = vStart; i < vRigidEnd; i++) {
                    int bIdx = b0Arr[i] & 0xFF;
                    int m = bIdx * 9;
                    int t3 = bIdx * 3;
                    int p3 = i * 3;
                    float bx = bp[p3], by = bp[p3 + 1], bz = bp[p3 + 2];
                    float px = org.joml.Math.fma(rot[m], bx, org.joml.Math.fma(rot[m + 1], by, org.joml.Math.fma(rot[m + 2], bz, trans[t3])));
                    float py = org.joml.Math.fma(rot[m + 3], bx, org.joml.Math.fma(rot[m + 4], by, org.joml.Math.fma(rot[m + 5], bz, trans[t3 + 1])));
                    float pz = org.joml.Math.fma(rot[m + 6], bx, org.joml.Math.fma(rot[m + 7], by, org.joml.Math.fma(rot[m + 8], bz, trans[t3 + 2])));
                    outPos[p3]     = org.joml.Math.fma(pm00, px, org.joml.Math.fma(pm10, py, org.joml.Math.fma(pm20, pz, pm30)));
                    outPos[p3 + 1] = org.joml.Math.fma(pm01, px, org.joml.Math.fma(pm11, py, org.joml.Math.fma(pm21, pz, pm31)));
                    outPos[p3 + 2] = org.joml.Math.fma(pm02, px, org.joml.Math.fma(pm12, py, org.joml.Math.fma(pm22, pz, pm32)));

                    float bnx = bn[p3], bny = bn[p3 + 1], bnz = bn[p3 + 2];
                    float nx = org.joml.Math.fma(rot[m], bnx, org.joml.Math.fma(rot[m + 1], bny, rot[m + 2] * bnz));
                    float ny = org.joml.Math.fma(rot[m + 3], bnx, org.joml.Math.fma(rot[m + 4], bny, rot[m + 5] * bnz));
                    float nz = org.joml.Math.fma(rot[m + 6], bnx, org.joml.Math.fma(rot[m + 7], bny, rot[m + 8] * bnz));
                    outNorm[p3]     = org.joml.Math.fma(nm00, nx, org.joml.Math.fma(nm10, ny, nm20 * nz));
                    outNorm[p3 + 1] = org.joml.Math.fma(nm01, nx, org.joml.Math.fma(nm11, ny, nm21 * nz));
                    outNorm[p3 + 2] = org.joml.Math.fma(nm02, nx, org.joml.Math.fma(nm12, ny, nm22 * nz));
                }

                for (int i = vRigidEnd; i < vEnd; i++) {
                    int p3 = i * 3;
                    HumanoidSkeleton.skinVertexDqs(
                            bp[p3], bp[p3 + 1], bp[p3 + 2],
                            bn[p3], bn[p3 + 1], bn[p3 + 2],
                            b0Arr[i] & 0xFF, b1Arr[i] & 0xFF, w0Arr[i], w1Arr[i],
                            boneReal, boneDual, outPos, p3, outNorm, p3);
                    float px = outPos[p3], py = outPos[p3 + 1], pz = outPos[p3 + 2];
                    outPos[p3]     = org.joml.Math.fma(pm00, px, org.joml.Math.fma(pm10, py, org.joml.Math.fma(pm20, pz, pm30)));
                    outPos[p3 + 1] = org.joml.Math.fma(pm01, px, org.joml.Math.fma(pm11, py, org.joml.Math.fma(pm21, pz, pm31)));
                    outPos[p3 + 2] = org.joml.Math.fma(pm02, px, org.joml.Math.fma(pm12, py, org.joml.Math.fma(pm22, pz, pm32)));
                    float nx = outNorm[p3], ny = outNorm[p3 + 1], nz = outNorm[p3 + 2];
                    outNorm[p3]     = org.joml.Math.fma(nm00, nx, org.joml.Math.fma(nm10, ny, nm20 * nz));
                    outNorm[p3 + 1] = org.joml.Math.fma(nm01, nx, org.joml.Math.fma(nm11, ny, nm21 * nz));
                    outNorm[p3 + 2] = org.joml.Math.fma(nm02, nx, org.joml.Math.fma(nm12, ny, nm22 * nz));
                }
            }
        }

        private static int clampSByte(float v) {
            return Math.max(-127, Math.min(127, Math.round(v * 127.0F))) & 0xFF;
        }

        private static int packNormal3(float nx, float ny, float nz) {
            return clampSByte(nx) | (clampSByte(ny) << 8) | (clampSByte(nz) << 16);
        }

        private static int packTangent4(float tx, float ty, float tz, byte wByte) {
            return clampSByte(tx) | (clampSByte(ty) << 8) | (clampSByte(tz) << 16) | ((wByte & 0xFF) << 24);
        }

        private static boolean detectClosedHands(Map<String, MeshGroup> groups) {
            float minY = Float.POSITIVE_INFINITY;
            for (String key : new String[]{"arm_l", "arm_r"}) {
                MeshGroup g = groups.get(key);
                if (g == null) continue;
                for (MeshVertex v : g.vertices) {
                    float y = v.y * ARTICULATED_SCALE;
                    if (y < minY) minY = y;
                }
            }
            return minY <= 12.8F * (float) HumanoidSkeleton.MC_PX;
        }

        private static float detectChestFrontOvershoot(Map<String, MeshGroup> groups) {
            float maxZ = 0.0F;
            MeshGroup body = groups.get("body");
            if (body != null) {
                float minChestY = 14.0F * (float) HumanoidSkeleton.MC_PX;
                for (MeshVertex v : body.vertices) {
                    float y = v.y * ARTICULATED_SCALE;
                    float z = v.z * ARTICULATED_SCALE;
                    if (y >= minChestY && z > maxZ) {
                        maxZ = z;
                    }
                }
            }
            float bareChestZ = 2.0F * (float) HumanoidSkeleton.MC_PX;
            return (float) AnimMath.clamp(maxZ - bareChestZ, 0.0, 0.12);
        }

        static ArticulatedSuit build(Map<String, MeshGroup> groups) {
            List<float[]> uPos = new ArrayList<>(4096);
            List<float[]> uNorm = new ArrayList<>(4096);
            List<float[]> uUv = new ArrayList<>(4096);
            List<int[]> uBones = new ArrayList<>(4096);
            List<float[]> uWeights = new ArrayList<>(4096);
            List<Integer> allIndices = new ArrayList<>(12288);

            int[] bucketVertStart = new int[BUCKET_COUNT];
            int[] bucketVertCount = new int[BUCKET_COUNT];
            int[] bucketRigidCount = new int[BUCKET_COUNT];
            int[] bucketIndexStart = new int[BUCKET_COUNT];
            int[] bucketIndexCount = new int[BUCKET_COUNT];
            int coreUniqueCount = 0;

            for (int b = 0; b < BUCKET_COUNT; b++) {
                if (b == BUCKET_DETAIL_BODY_LEGS) {
                    coreUniqueCount = uPos.size();
                }
                bucketVertStart[b] = uPos.size();
                bucketIndexStart[b] = allIndices.size();

                // Deduplicate vertices locally within this bucket so every bucket owns a self-contained vertex range.
                Map<VertKey, Integer> localMap = new HashMap<>(1024);
                List<float[]> localPos = new ArrayList<>(1024);
                List<float[]> localNorm = new ArrayList<>(1024);
                List<float[]> localUv = new ArrayList<>(1024);
                List<int[]> localBones = new ArrayList<>(1024);
                List<float[]> localWeights = new ArrayList<>(1024);
                List<Integer> localIndices = new ArrayList<>(3072);

                for (String gName : BUCKET_GROUPS[b]) {
                    MeshGroup g = groups.get(gName);
                    if (g == null || g.vertices.isEmpty()) continue;
                    int rawTriVerts = (g.vertices.size() / 3) * 3;
                    if (rawTriVerts == 0) continue;

                    List<MeshVertex> sliced = sliceGroupTriangles(gName, g.vertices, rawTriVerts);
                    int triVerts = (sliced.size() / 3) * 3;
                    for (int i = 0; i < triVerts; i++) {
                        MeshVertex v = sliced.get(i);
                        float nx = v.nx, ny = v.ny, nz = v.nz;
                        float nLen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                        if (nLen > 1.0e-6F) {
                            nx /= nLen; ny /= nLen; nz /= nLen;
                        } else {
                            nx = 0.0F; ny = 1.0F; nz = 0.0F;
                        }
                        VertKey key = new VertKey(gName,
                                Math.round(v.x * 10000.0F), Math.round(v.y * 10000.0F), Math.round(v.z * 10000.0F),
                                Math.round(nx * 1000.0F), Math.round(ny * 1000.0F), Math.round(nz * 1000.0F),
                                Math.round(v.u * 10000.0F), Math.round(v.v * 10000.0F));
                        Integer localIdx = localMap.get(key);
                        if (localIdx == null) {
                            localIdx = localPos.size();
                            localMap.put(key, localIdx);
                            localPos.add(new float[]{v.x, v.y, v.z});
                            localNorm.add(new float[]{nx, ny, nz});
                            localUv.add(new float[]{v.u, v.v});
                            int[] bones = new int[2];
                            float[] weights = new float[2];
                            computeArmorWeights(gName, v.y, v.z, bones, weights);
                            localBones.add(bones);
                            localWeights.add(weights);
                        }
                        localIndices.add(localIdx);
                    }
                }

                int localCount = localPos.size();
                if (localCount > 0) {
                    // Partition bucket vertices into [rigid 1-bone sorted by bone] followed by [blended 2-bone].
                    Integer[] order = new Integer[localCount];
                    int rigidCount = 0;
                    for (int i = 0; i < localCount; i++) {
                        order[i] = i;
                        int[] bn = localBones.get(i);
                        float[] wt = localWeights.get(i);
                        if (bn[0] == bn[1] || wt[1] <= 1.0e-5F) {
                            rigidCount++;
                        }
                    }
                    java.util.Arrays.sort(order, (ia, ib) -> {
                        int[] ba = localBones.get(ia), bb = localBones.get(ib);
                        float[] wa = localWeights.get(ia), wb = localWeights.get(ib);
                        boolean ra = ba[0] == ba[1] || wa[1] <= 1.0e-5F;
                        boolean rb = bb[0] == bb[1] || wb[1] <= 1.0e-5F;
                        if (ra != rb) return ra ? -1 : 1;
                        return Integer.compare(ba[0], bb[0]);
                    });
                    int[] remap = new int[localCount];
                    int globalBase = uPos.size();
                    for (int newLocal = 0; newLocal < localCount; newLocal++) {
                        int oldLocal = order[newLocal];
                        remap[oldLocal] = globalBase + newLocal;
                        uPos.add(localPos.get(oldLocal));
                        uNorm.add(localNorm.get(oldLocal));
                        uUv.add(localUv.get(oldLocal));
                        uBones.add(localBones.get(oldLocal));
                        uWeights.add(localWeights.get(oldLocal));
                    }
                    for (int oldIdx : localIndices) {
                        allIndices.add(remap[oldIdx]);
                    }
                    bucketVertCount[b] = localCount;
                    bucketRigidCount[b] = rigidCount;
                    bucketIndexCount[b] = localIndices.size();
                }
            }

            int n = uPos.size();
            float[] bindPos = new float[n * 3];
            float[] bindNorm = new float[n * 3];
            float[] vertUv = new float[n * 2];
            byte[] b0 = new byte[n];
            byte[] b1 = new byte[n];
            float[] w0 = new float[n];
            float[] w1 = new float[n];
            for (int i = 0; i < n; i++) {
                float[] p = uPos.get(i);
                float[] nm = uNorm.get(i);
                float[] uv = uUv.get(i);
                int[] bn = uBones.get(i);
                float[] wt = uWeights.get(i);
                bindPos[i * 3] = p[0]; bindPos[i * 3 + 1] = p[1]; bindPos[i * 3 + 2] = p[2];
                bindNorm[i * 3] = nm[0]; bindNorm[i * 3 + 1] = nm[1]; bindNorm[i * 3 + 2] = nm[2];
                vertUv[i * 2] = uv[0]; vertUv[i * 2 + 1] = uv[1];
                b0[i] = (byte) bn[0]; b1[i] = (byte) bn[1];
                w0[i] = wt[0]; w1[i] = wt[1];
            }

            int[] indices = new int[allIndices.size()];
            for (int i = 0; i < indices.length; i++) {
                indices[i] = allIndices.get(i);
            }

            // Precompute smooth bind-space tangents (matching Oculus NormalHelper handedness) and mid-texcoords.
            float[] bindTan = new float[n * 3];
            byte[] bindTanW = new byte[n];
            float[] vertMidUv = new float[n * 2];
            precomputeTangentsAndMidUv(n, bindPos, bindNorm, vertUv, indices, bindTan, bindTanW, vertMidUv);

            return new ArticulatedSuit(n, coreUniqueCount, detectClosedHands(groups),
                    detectChestFrontOvershoot(groups),
                    bucketVertStart, bucketVertCount, bucketRigidCount,
                    bucketIndexStart, bucketIndexCount, indices,
                    bindPos, bindNorm, bindTan, bindTanW, vertUv, vertMidUv,
                    b0, b1, w0, w1);
        }

        private static void precomputeTangentsAndMidUv(int vertCount, float[] pos, float[] norm, float[] uv,
                                                       int[] indices, float[] outTan, byte[] outTanW,
                                                       float[] outMidUv) {
            float[] handAcc = new float[vertCount];
            int[] triCounts = new int[vertCount];

            for (int i = 0; i + 2 < indices.length; i += 3) {
                int i0 = indices[i], i1 = indices[i + 1], i2 = indices[i + 2];
                int p0 = i0 * 3, p1 = i1 * 3, p2 = i2 * 3;
                int u0 = i0 * 2, u1 = i1 * 2, u2 = i2 * 2;

                float midU = (uv[u0] + uv[u1] + uv[u2]) * (1.0F / 3.0F);
                float midV = (uv[u0 + 1] + uv[u1 + 1] + uv[u2 + 1]) * (1.0F / 3.0F);
                outMidUv[u0] += midU; outMidUv[u0 + 1] += midV; triCounts[i0]++;
                outMidUv[u1] += midU; outMidUv[u1 + 1] += midV; triCounts[i1]++;
                outMidUv[u2] += midU; outMidUv[u2 + 1] += midV; triCounts[i2]++;

                float e1x = pos[p1] - pos[p0], e1y = pos[p1 + 1] - pos[p0 + 1], e1z = pos[p1 + 2] - pos[p0 + 2];
                float e2x = pos[p2] - pos[p0], e2y = pos[p2 + 1] - pos[p0 + 1], e2z = pos[p2 + 2] - pos[p0 + 2];
                float du1 = uv[u1] - uv[u0], dv1 = uv[u1 + 1] - uv[u0 + 1];
                float du2 = uv[u2] - uv[u0], dv2 = uv[u2 + 1] - uv[u0 + 1];
                float det = du1 * dv2 - du2 * dv1;
                float f = det == 0.0F ? 1.0F : 1.0F / det;

                float tx = f * (dv2 * e1x - dv1 * e2x);
                float ty = f * (dv2 * e1y - dv1 * e2y);
                float tz = f * (dv2 * e1z - dv1 * e2z);
                float tLenSq = tx * tx + ty * ty + tz * tz;
                if (tLenSq > 1.0e-12F) {
                    float invT = (float) (1.0 / Math.sqrt(tLenSq));
                    tx *= invT; ty *= invT; tz *= invT;
                } else {
                    continue;
                }

                float bx = f * (-du2 * e1x + du1 * e2x);
                float by = f * (-du2 * e1y + du1 * e2y);
                float bz = f * (-du2 * e1z + du1 * e2z);
                float bLenSq = bx * bx + by * by + bz * bz;
                if (bLenSq > 1.0e-12F) {
                    float invB = (float) (1.0 / Math.sqrt(bLenSq));
                    bx *= invB; by *= invB; bz *= invB;
                }

                // Face normal for consistent handedness sign matching EntityQuadPacket / Oculus NormalHelper
                float fnx = e1y * e2z - e1z * e2y;
                float fny = e1z * e2x - e1x * e2z;
                float fnz = e1x * e2y - e1y * e2x;
                float cx = ty * fnz - tz * fny;
                float cy = tz * fnx - tx * fnz;
                float cz = tx * fny - ty * fnx;
                float handedness = (bx * cx + by * cy + bz * cz) < 0.0F ? -1.0F : 1.0F;

                outTan[p0] += tx; outTan[p0 + 1] += ty; outTan[p0 + 2] += tz; handAcc[i0] += handedness;
                outTan[p1] += tx; outTan[p1 + 1] += ty; outTan[p1 + 2] += tz; handAcc[i1] += handedness;
                outTan[p2] += tx; outTan[p2 + 1] += ty; outTan[p2 + 2] += tz; handAcc[i2] += handedness;
            }

            for (int i = 0; i < vertCount; i++) {
                int u2 = i * 2;
                int count = triCounts[i];
                if (count > 0) {
                    outMidUv[u2] /= count;
                    outMidUv[u2 + 1] /= count;
                } else {
                    outMidUv[u2] = uv[u2];
                    outMidUv[u2 + 1] = uv[u2 + 1];
                }

                int p3 = i * 3;
                float nx = norm[p3], ny = norm[p3 + 1], nz = norm[p3 + 2];
                float tx = outTan[p3], ty = outTan[p3 + 1], tz = outTan[p3 + 2];
                // Gram-Schmidt orthogonalize accumulated tangent against vertex normal.
                float dot = nx * tx + ny * ty + nz * tz;
                tx -= nx * dot;
                ty -= ny * dot;
                tz -= nz * dot;
                float lenSq = tx * tx + ty * ty + tz * tz;
                if (lenSq > 1.0e-10F) {
                    float inv = (float) (1.0 / Math.sqrt(lenSq));
                    outTan[p3] = tx * inv;
                    outTan[p3 + 1] = ty * inv;
                    outTan[p3 + 2] = tz * inv;
                } else {
                    // Fallback orthonormal tangent for degenerate UVs so shaders never see a zero tangent.
                    float ax = Math.abs(ny) < 0.9F ? 0.0F : 1.0F;
                    float ay = Math.abs(ny) < 0.9F ? 1.0F : 0.0F;
                    float fx = ay * nz;
                    float fy = -ax * nz;
                    float fz = ax * ny - ay * nx;
                    float fInv = (float) (1.0 / Math.max(Math.sqrt(fx * fx + fy * fy + fz * fz), 1.0e-6));
                    outTan[p3] = fx * fInv;
                    outTan[p3 + 1] = fy * fInv;
                    outTan[p3 + 2] = fz * fInv;
                }
                outTanW[i] = handAcc[i] < 0.0F ? (byte) -127 : (byte) 127;
            }
        }

        private static List<MeshVertex> sliceGroupTriangles(String groupName, List<MeshVertex> raw, int rawTriVerts) {
            List<MeshVertex> tris = new ArrayList<>(rawTriVerts);
            for (int i = 0; i < rawTriVerts; i++) {
                MeshVertex v = raw.get(i);
                tris.add(new MeshVertex(
                        v.x * ARTICULATED_SCALE, v.y * ARTICULATED_SCALE, v.z * ARTICULATED_SCALE,
                        v.u, v.v, v.nx, v.ny, v.nz));
            }
            if ("head".equals(groupName)) {
                return tris; // Helmets/gas masks are 100% rigid on HEAD — never slice!
            }
            float P = (float) HumanoidSkeleton.MC_PX;
            if ("arm_l".equals(groupName) || "arm_r".equals(groupName)
                    || "servo_l".equals(groupName) || "servo_r".equals(groupName)) {
                float[] yPlanes = {13.2F * P, 14.8F * P, 16.2F * P, 17.0F * P, 17.8F * P, 19.6F * P, 21.4F * P, 22.8F * P};
                return sliceAlongPlanes(tris, 1, yPlanes, Float.POSITIVE_INFINITY);
            }
            if ("leg_l".equals(groupName) || "leg_r".equals(groupName)
                    || "servo_leg_l".equals(groupName) || "servo_leg_r".equals(groupName)) {
                float[] yPlanes = {1.4F * P, 2.4F * P, 4.4F * P, 5.2F * P, 6.0F * P, 6.8F * P, 8.8F * P, 10.85F * P};
                tris = sliceAlongPlanes(tris, 1, yPlanes, Float.POSITIVE_INFINITY);
                float[] zPlanes = {(float) HumanoidSkeleton.FOOT_BALL_FORWARD};
                return sliceAlongPlanes(tris, 2, zPlanes, 2.2F * P);
            }
            if ("body".equals(groupName) || "servo".equals(groupName) || "hoses".equals(groupName)) {
                float[] yPlanes = {14.0F * P, 15.8F * P, 17.5F * P, 19.2F * P, 20.8F * P};
                return sliceAlongPlanes(tris, 1, yPlanes, Float.POSITIVE_INFINITY);
            }
            return tris;
        }

        private static List<MeshVertex> sliceAlongPlanes(List<MeshVertex> input, int axis,
                                                         float[] planes, float maxYLimit) {
            List<MeshVertex> cur = input;
            for (float plane : planes) {
                List<MeshVertex> next = new ArrayList<>(cur.size() + 64);
                for (int i = 0; i + 2 < cur.size(); i += 3) {
                    MeshVertex v0 = cur.get(i);
                    MeshVertex v1 = cur.get(i + 1);
                    MeshVertex v2 = cur.get(i + 2);
                    if (axis == 2 && Math.min(v0.y, Math.min(v1.y, v2.y)) > maxYLimit) {
                        next.add(v0); next.add(v1); next.add(v2);
                        continue;
                    }
                    float d0 = coord(v0, axis) - plane;
                    float d1 = coord(v1, axis) - plane;
                    float d2 = coord(v2, axis) - plane;
                    int pos = (d0 > 1.0E-5F ? 1 : 0) + (d1 > 1.0E-5F ? 1 : 0) + (d2 > 1.0E-5F ? 1 : 0);
                    int neg = (d0 < -1.0E-5F ? 1 : 0) + (d1 < -1.0E-5F ? 1 : 0) + (d2 < -1.0E-5F ? 1 : 0);
                    if (pos == 0 || neg == 0) {
                        next.add(v0); next.add(v1); next.add(v2);
                        continue;
                    }
                    // Cyclically rotate so `a` is the lone vertex on one side and `b, c` are on the other (preserves CCW winding!).
                    MeshVertex a, b, c;
                    float da, db, dc;
                    boolean soloIsPos = pos == 1;
                    if ((soloIsPos && d0 > 1.0E-5F) || (!soloIsPos && d0 < -1.0E-5F)) {
                        a = v0; b = v1; c = v2; da = d0; db = d1; dc = d2;
                    } else if ((soloIsPos && d1 > 1.0E-5F) || (!soloIsPos && d1 < -1.0E-5F)) {
                        a = v1; b = v2; c = v0; da = d1; db = d2; dc = d0;
                    } else {
                        a = v2; b = v0; c = v1; da = d2; db = d0; dc = d1;
                    }
                    float tAB = da / (da - db);
                    float tAC = da / (da - dc);
                    MeshVertex mAB = lerpVert(a, b, tAB);
                    MeshVertex mAC = lerpVert(a, c, tAC);
                    next.add(a); next.add(mAB); next.add(mAC);
                    if (Math.abs(db) > 1.0E-5F) {
                        next.add(mAB); next.add(b); next.add(c);
                    }
                    if (Math.abs(dc) > 1.0E-5F) {
                        next.add(mAB); next.add(c); next.add(mAC);
                    }
                }
                cur = next;
            }
            return cur;
        }

        private static float coord(MeshVertex v, int axis) {
            return axis == 1 ? v.y : (axis == 2 ? v.z : v.x);
        }

        private static MeshVertex lerpVert(MeshVertex a, MeshVertex b, float t) {
            float nx = a.nx + (b.nx - a.nx) * t;
            float ny = a.ny + (b.ny - a.ny) * t;
            float nz = a.nz + (b.nz - a.nz) * t;
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len > 1.0E-6F) {
                nx /= len; ny /= len; nz /= len;
            }
            return new MeshVertex(
                    a.x + (b.x - a.x) * t,
                    a.y + (b.y - a.y) * t,
                    a.z + (b.z - a.z) * t,
                    a.u + (b.u - a.u) * t,
                    a.v + (b.v - a.v) * t,
                    nx, ny, nz);
        }

        private static void computeArmorWeights(String groupName, float y, float z, int[] b, float[] w) {
            float P = (float) HumanoidSkeleton.MC_PX;
            // Helmet, gas mask, filter canister, visor, and hood are rigid headwear: bind 100% to HEAD
            // so torso leaning (crouch, sprint, NPC looting) never stretches masks or filters!
            if ("head".equals(groupName)) {
                b[0] = HumanoidSkeleton.HEAD; b[1] = HumanoidSkeleton.HEAD; w[0] = 1.0F; w[1] = 0.0F;
                return;
            }
            if ("body".equals(groupName) || "servo".equals(groupName) || "hoses".equals(groupName)) {
                float pelvisTop = 15.8F * P;
                float spineTop = 19.2F * P;
                if (y < pelvisTop) {
                    float t = (float) AnimMath.smoothstep(pelvisTop - 1.3F * P, pelvisTop + 0.8F * P, y);
                    b[0] = HumanoidSkeleton.PELVIS; b[1] = HumanoidSkeleton.SPINE; w[0] = 1.0F - t; w[1] = t;
                } else if (y < spineTop + 0.9F * P) {
                    float t = (float) AnimMath.smoothstep(spineTop - 1.0F * P, spineTop + 0.9F * P, y);
                    b[0] = HumanoidSkeleton.SPINE; b[1] = HumanoidSkeleton.CHEST; w[0] = 1.0F - t; w[1] = t;
                } else {
                    b[0] = HumanoidSkeleton.CHEST; b[1] = HumanoidSkeleton.CHEST; w[0] = 1.0F; w[1] = 0.0F;
                }
                return;
            }
            if ("arm_l".equals(groupName) || "servo_l".equals(groupName)
                    || "arm_r".equals(groupName) || "servo_r".equals(groupName)) {
                boolean isLeft = groupName.endsWith("_l");
                int upper = isLeft ? HumanoidSkeleton.UPPER_ARM_L : HumanoidSkeleton.UPPER_ARM_R;
                int fore = isLeft ? HumanoidSkeleton.FOREARM_L : HumanoidSkeleton.FOREARM_R;
                int hand = isLeft ? HumanoidSkeleton.HAND_L : HumanoidSkeleton.HAND_R;
                float shoulderBlendStart = 21.4F * P;
                float elbowY = 17.0F * P;
                float wristY = 13.2F * P;
                if (y >= shoulderBlendStart) {
                    // Anchor armor deltoid shoulder cap into CHEST via DQS (mirrors ArticulatedSkinMesh)
                    // so bulky sleeves/pauldrons stay welded to the torso with ZERO step/gap on arm swings!
                    float wChest = (float) AnimMath.smoothstep(shoulderBlendStart, 24.0F * P, y) * 0.44F;
                    b[0] = upper; b[1] = HumanoidSkeleton.CHEST; w[0] = 1.0F - wChest; w[1] = wChest;
                } else if (y >= elbowY - 1.05F * P) {
                    float t = (float) AnimMath.smoothstep(elbowY - 1.05F * P, elbowY + 1.05F * P, y);
                    b[0] = upper; b[1] = fore; w[0] = t; w[1] = 1.0F - t;
                } else if (y >= wristY - 0.65F * P) {
                    float t = (float) AnimMath.smoothstep(wristY - 0.65F * P, wristY + 0.65F * P, y);
                    b[0] = fore; b[1] = hand; w[0] = t; w[1] = 1.0F - t;
                } else {
                    b[0] = hand; b[1] = hand; w[0] = 1.0F; w[1] = 0.0F;
                }
                return;
            }
            if ("leg_l".equals(groupName) || "servo_leg_l".equals(groupName)
                    || "leg_r".equals(groupName) || "servo_leg_r".equals(groupName)) {
                boolean isLeft = groupName.endsWith("_l");
                int thigh = isLeft ? HumanoidSkeleton.THIGH_L : HumanoidSkeleton.THIGH_R;
                int shin = isLeft ? HumanoidSkeleton.SHIN_L : HumanoidSkeleton.SHIN_R;
                int foot = isLeft ? HumanoidSkeleton.FOOT_L : HumanoidSkeleton.FOOT_R;
                int toe = isLeft ? HumanoidSkeleton.TOE_L : HumanoidSkeleton.TOE_R;
                float kneeY = 6.0F * P;
                float ankleY = 1.4F * P;
                float toeZ = (float) HumanoidSkeleton.FOOT_BALL_FORWARD;
                if (y >= 10.85F * P) {
                    // Stitch upper hip/thigh rim into PELVIS so heavy thigh plates don't tear or cross-clip!
                    float t = (float) AnimMath.smoothstep(10.85F * P, 12.2F * P, y) * 0.42F;
                    b[0] = thigh; b[1] = HumanoidSkeleton.PELVIS; w[0] = 1.0F - t; w[1] = t;
                } else if (y >= kneeY - 1.15F * P) {
                    float t = (float) AnimMath.smoothstep(kneeY - 1.15F * P, kneeY + 1.15F * P, y);
                    b[0] = thigh; b[1] = shin; w[0] = t; w[1] = 1.0F - t;
                } else if (y >= ankleY + 0.55F * P) {
                    b[0] = shin; b[1] = shin; w[0] = 1.0F; w[1] = 0.0F;
                } else if (y >= ankleY - 0.45F * P) {
                    float t = (float) AnimMath.smoothstep(ankleY - 0.45F * P, ankleY + 0.55F * P, y);
                    b[0] = shin; b[1] = foot; w[0] = t; w[1] = 1.0F - t;
                } else if (z > toeZ - 0.35F * P) {
                    float wToe = (float) AnimMath.clamp(AnimMath.smoothstep(toeZ - 0.35F * P, toeZ + 0.45F * P, z), 0.0, 1.0);
                    b[0] = foot; b[1] = toe; w[0] = 1.0F - wToe; w[1] = wToe;
                } else {
                    b[0] = foot; b[1] = foot; w[0] = 1.0F; w[1] = 0.0F;
                }
                return;
            }
            b[0] = HumanoidSkeleton.CHEST; b[1] = HumanoidSkeleton.CHEST; w[0] = 1.0F; w[1] = 0.0F;
        }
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
