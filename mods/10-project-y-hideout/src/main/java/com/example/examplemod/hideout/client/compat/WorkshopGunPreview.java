package com.example.examplemod.hideout.client.compat;

import com.example.examplemod.client.GlassItemIcons;
import com.example.examplemod.client.GuiSceneRenderState;
import com.example.examplemod.compat.tacz.OculusGunBuffers;
import com.example.examplemod.hideout.client.WorkshopCanvas;
import com.example.examplemod.hideout.client.WorkshopLayout.Rect;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.logging.LogUtils;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.util.RenderDistance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Renders the selected stack through TaCZ with a perspective camera confined to the workshop viewport. */
final class WorkshopGunPreview {
    private static final float PI = (float) Math.PI;
    // TaCZ stores first-person reticles, stencil masks and beam origins in the model tree.
    private static final Pattern VIEW_EFFECT = Pattern.compile(
            "(?:division|ocular|ocular_sight|ocular_scope|laser_beam)(?:_\\d+)?|divisions|oculars");
    private static final AttachmentType[] MODEL_ATTACHMENTS = {
            AttachmentType.SCOPE, AttachmentType.MUZZLE, AttachmentType.STOCK, AttachmentType.GRIP, AttachmentType.LASER
    };
    private final WorkshopGunCamera camera = new WorkshopGunCamera();
    private BedrockGunModel model;
    private WorkshopGunCamera.Bounds bodyBounds;
    private WorkshopGunCamera.Bounds bounds;
    private ItemStack framedStack;
    private AttachmentType framedSlot;
    private Rect framedArea;
    private BedrockGunModel failedModel;

    void reset() {
        camera.reset();
        framedSlot = null;
        framedArea = null;
        framedStack = null;
    }

    void draw(WorkshopCanvas canvas, Rect area, ItemStack stack, AttachmentType slot) {
        GunDisplayInstance display = TimelessAPI.getGunDisplay(stack).orElse(null);
        BedrockGunModel nextModel = display == null ? null : display.getGunModel();
        if (model != nextModel) {
            model = nextModel;
            bodyBounds = null;
            reset();
        }
        if (model == null || model == failedModel || display.getModelTexture() == null) {
            drawFallback(canvas, area, stack);
            return;
        }

        Rect pixels = canvas.framebufferRect(area);
        if (pixels.width() < 1 || pixels.height() < 1) return;
        float aspect = pixels.width() / (float) pixels.height();
        long now = System.nanoTime();
        try {
            boolean changedStack = framedStack != stack;
            if (changedStack) {
                bounds = measureRendered(canvas, pixels, stack, display);
                if (bounds == null) {
                    if (bodyBounds == null) bodyBounds = measure(model.getShouldRender());
                    if (bodyBounds != null) bounds = withAttachments(stack);
                }
            }
            if (bounds == null) {
                drawFallback(canvas, area, stack);
                framedStack = stack;
                return;
            }
            if (changedStack || framedSlot != slot || !pixels.equals(framedArea)) {
                camera.aim(frame(slot, aspect), now);
                framedSlot = slot;
                framedArea = pixels;
                framedStack = stack;
            }
            var view = WorkshopGunCamera.keepInFrame(bounds, camera.view(now), aspect);
            render(canvas, pixels, stack, display, view, aspect);
        } catch (RuntimeException | LinkageError error) {
            logFailure(error);
            drawFallback(canvas, area, stack);
        }
    }

    private void logFailure(Throwable error) {
        failedModel = model;
        LogUtils.getLogger().warn("Could not draw the TaCZ workshop view", error);
    }

    private WorkshopGunCamera.View frame(AttachmentType slot, float aspect) {
        Matrix4f overviewAnchor = authoredView(model.getRefitAttachmentViewPath(AttachmentType.NONE));
        Quaternionf side = overviewAnchor == null
                ? new Quaternionf().rotationZ(PI).rotateY(-PI / 2)
                : rotationOf(overviewAnchor);
        Quaternionf overviewAngle = new Quaternionf().rotationX(radians(9)).rotateY(radians(-12)).mul(side);
        var overview = WorkshopGunCamera.overview(bounds, overviewAngle, aspect);
        if (slot == AttachmentType.NONE) return overview;

        Matrix4f authored = authoredView(model.getRefitAttachmentViewPath(slot));
        Vector3f focus = focalPoint(slot);
        Quaternionf angle = authored == null ? fallbackAngle(slot, side) : rotationOf(authored);
        float distance = authored == null ? Float.NaN : -authored.transformPosition(focus, new Vector3f()).z;
        return WorkshopGunCamera.closeUp(bounds, overview, focus, angle, distance, aspect);
    }

    private static Matrix4f authoredView(List<BedrockPart> path) {
        if (path == null || path.isEmpty()) return null;
        PoseStack pose = new PoseStack();
        for (BedrockPart part : path) restTransform(part, pose);
        // A view bone gives the camera-to-model pose. TaCZ's Bedrock basis has Y pointing down.
        return new Matrix4f().rotationZ(PI).mul(pose.last().pose().invert());
    }

    private static Quaternionf rotationOf(Matrix4f matrix) {
        return matrix.getUnnormalizedRotation(new Quaternionf()).normalize();
    }

    private Vector3f focalPoint(AttachmentType slot) {
        BedrockPart mount = attachmentMount(slot);
        if (mount == null) {
            mount = switch (slot) {
                case MUZZLE -> model.getNode("muzzle_flash");
                case EXTENDED_MAG -> model.getNode("magazine");
                case LASER -> model.getNode("laser_beam");
                default -> null;
            };
        }
        WorkshopGunCamera.Bounds reference = bodyBounds == null ? bounds : bodyBounds;
        if (mount != null) {
            PoseStack pose = new PoseStack();
            mountPose(mount, pose);
            Vector3f focus = pose.last().pose().getTranslation(new Vector3f());
            float height = reference.max().y - reference.min().y;
            if (slot == AttachmentType.SCOPE) focus.y -= height * .09F;
            if (slot == AttachmentType.EXTENDED_MAG) focus.y += height * .19F;
            return focus;
        }

        Vector3f center = reference.center();
        Vector3f min = reference.min(), max = reference.max();
        switch (slot) {
            case SCOPE -> center.y = min.y;
            case MUZZLE -> center.z = min.z;
            case STOCK -> center.z = max.z;
            case GRIP -> { center.y = mix(min.y, max.y, .57F); center.z = mix(min.z, max.z, .35F); }
            case LASER -> center.z = mix(min.z, max.z, .27F);
            case EXTENDED_MAG -> center.y = mix(min.y, max.y, .77F);
            default -> { }
        }
        return center;
    }

    private BedrockPart attachmentMount(AttachmentType slot) {
        return model.getNode(slot.name().toLowerCase(Locale.ROOT) + "_pos");
    }

    private WorkshopGunCamera.Bounds withAttachments(ItemStack stack) {
        var gun = IGun.getIGunOrNull(stack);
        if (gun == null) return bodyBounds;

        WorkshopGunCamera.Bounds combined = bodyBounds;
        for (AttachmentType slot : MODEL_ATTACHMENTS) {
            BedrockPart mount = attachmentMount(slot);
            if (mount == null) continue;
            ItemStack part = gun.getAttachment(stack, slot);
            if (part.isEmpty()) part = gun.getBuiltinAttachment(stack, slot);
            var attachment = IAttachment.getIAttachmentOrNull(part);
            if (attachment == null) continue;
            var index = TimelessAPI.getClientAttachmentIndex(attachment.getAttachmentId(part)).orElse(null);
            var mesh = index == null ? null : index.getAttachmentModel();
            if (mesh != null) combined = measureMountedAttachment(combined, mount, mesh.getShouldRender());
        }
        return combined;
    }

    static WorkshopGunCamera.Bounds measureMountedAttachment(WorkshopGunCamera.Bounds body, BedrockPart mount,
                                                              List<BedrockPart> roots) {
        PoseStack pose = new PoseStack();
        mountPose(mount, pose);
        // TaCZ's AttachmentRender uses this offset under the mount.
        pose.translate(0, -1.5F, 0);

        var collector = new BoundsCollector();
        collector.min.set(body.min());
        collector.max.set(body.max());
        for (BedrockPart root : roots) collect(root, pose, collector);
        var measured = collector.bounds();
        return measured == null ? body : measured;
    }

    private static Quaternionf fallbackAngle(AttachmentType slot, Quaternionf side) {
        return switch (slot) {
            case SCOPE -> new Quaternionf().rotationX(radians(15)).rotateY(radians(25)).mul(side);
            case MUZZLE, LASER -> new Quaternionf().rotationY(radians(-28)).mul(side);
            case STOCK -> new Quaternionf().rotationY(radians(15)).mul(side);
            case GRIP -> new Quaternionf().rotationX(radians(-20)).mul(side);
            case EXTENDED_MAG -> new Quaternionf().rotationZ(radians(-18)).rotateX(radians(-8)).mul(side);
            default -> side;
        };
    }

    private static float mix(float from, float to, float t) {
        return from + (to - from) * t;
    }

    private static float radians(float degrees) {
        return (float) Math.toRadians(degrees);
    }

    private WorkshopGunCamera.Bounds measureRendered(WorkshopCanvas canvas, Rect area, ItemStack stack,
                                                     GunDisplayInstance display) {
        canvas.g.flush();
        // TaCZ can clear its scope stencil even during a capture with no GPU geometry.
        try (GuiSceneRenderState ignored = new GuiSceneRenderState()) {
            RenderSystem.enableScissor(area.x(), area.y(), area.width(), area.height());
            float[] samples = GlassItemIcons.captureGunBounds(() -> drawModel(new PoseStack(), stack, display));
            return samples == null ? null : new WorkshopGunCamera.Bounds(
                    new Vector3f(samples[0], samples[1], samples[2]), new Vector3f(samples[3], samples[4], samples[5]));
        }
    }

    private void render(WorkshopCanvas canvas, Rect area, ItemStack stack, GunDisplayInstance display,
                        WorkshopGunCamera.View view, float aspect) {
        var graphics = canvas.g;
        graphics.flush();
        try (var bufferScope = OculusGunBuffers.beginItemRender();
             GuiSceneRenderState ignored = new GuiSceneRenderState()) {
            var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
            RenderSystem.enableScissor(area.x(), area.y(), area.width(), area.height());
            RenderSystem.viewport(area.x(), area.y(), area.width(), area.height());
            RenderSystem.getModelViewStack().setIdentity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(new Matrix4f().setPerspective(WorkshopGunCamera.FOV, aspect,
                    Math.max(.008F, bounds.span() * .025F), Math.max(12F, bounds.span() * 24F)),
                    VertexSorting.DISTANCE_TO_ORIGIN);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.clearDepth(1);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            RenderSystem.setShaderLights(new Vector3f(.35F, .8F, 1).normalize(),
                    new Vector3f(-.65F, .2F, .45F).normalize());
            PoseStack pose = new PoseStack();
            pose.translate(0, 0, -view.distance());
            pose.mulPose(view.rotation());
            Vector3f focus = view.focus();
            pose.translate(-focus.x, -focus.y, -focus.z);
            try {
                RenderSystem.setShaderColor(1.18F, 1.18F, 1.18F, 1);
                drawModel(pose, stack, display);
            } finally {
                buffers.endBatch();
                // The rest of the screen draws in the original GUI depth range.
                RenderSystem.depthMask(true);
                RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            }
        }
    }

    private void drawModel(PoseStack pose, ItemStack stack, GunDisplayInstance display) {
        boolean renderHand = model.getRenderHand();
        model.setRenderHand(false);
        try {
            // TaCZ uses the GUI marker to select the full model for mounted attachments.
            RenderDistance.markGuiRenderTimestamp();
            model.render(pose, stack, ItemDisplayContext.FIXED, RenderType.entityCutout(display.getModelTexture()),
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        } finally {
            model.setRenderHand(renderHand);
        }
    }

    private static void drawFallback(WorkshopCanvas canvas, Rect area, ItemStack stack) {
        float scale = Math.min(area.width(), area.height()) / 48F;
        PoseStack pose = canvas.g.pose();
        pose.pushPose();
        try {
            pose.translate(area.x() + area.width() / 2F, area.y() + area.height() / 2F, 0);
            pose.scale(scale, scale, 1);
            canvas.g.renderItem(stack, -8, -8);
        } finally {
            pose.popPose();
        }
    }

    private static void mountPose(BedrockPart part, PoseStack pose) {
        if (part.getParent() != null) mountPose(part.getParent(), pose);
        restTransform(part, pose);
    }

    private static void restTransform(BedrockPart part, PoseStack pose) {
        pose.translate(part.x / 16F, part.y / 16F, part.z / 16F);
        pose.mulPose(new Quaternionf().rotationZYX(part.getInitRotZ(), part.getInitRotY(), part.getInitRotX()));
    }

    static WorkshopGunCamera.Bounds measure(List<BedrockPart> roots) {
        BoundsCollector collector = new BoundsCollector();
        PoseStack pose = new PoseStack();
        for (BedrockPart root : roots) collect(root, pose, collector);
        return collector.bounds();
    }

    private static void collect(BedrockPart part, PoseStack pose, BoundsCollector collector) {
        String name = part.name;
        // TaCZ can wrap rotated cubes in unnamed parts. They still contribute to the silhouette.
        if (name != null && (name.equals("lefthand") || name.equals("righthand") || name.startsWith("bullet_in_")
                || name.equals("additional_magazine") || VIEW_EFFECT.matcher(name).matches())) return;
        pose.pushPose();
        restTransform(part, pose);
        part.compile(pose.last(), collector, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1, 1, 1, 1);
        for (BedrockPart child : part.children) collect(child, pose, collector);
        pose.popPose();
    }

    /** Reads neutral mesh extents once when the selected model changes, without a draw or buffer swap. */
    private static final class BoundsCollector implements VertexConsumer {
        private final Vector3f min = new Vector3f(Float.POSITIVE_INFINITY);
        private final Vector3f max = new Vector3f(Float.NEGATIVE_INFINITY);
        private final Vector3f point = new Vector3f();
        private boolean visible = true;

        WorkshopGunCamera.Bounds bounds() {
            var bounds = new WorkshopGunCamera.Bounds(min, max);
            if (!min.isFinite() || !max.isFinite() || bounds.span() < .025F || bounds.span() > 24F) return null;
            return bounds;
        }

        @Override public VertexConsumer vertex(double x, double y, double z) { point.set((float) x, (float) y, (float) z); return this; }
        @Override public VertexConsumer color(int r, int g, int b, int a) { visible = a > 0; return this; }
        @Override public VertexConsumer uv(float u, float v) { return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { return this; }
        @Override public VertexConsumer uv2(int u, int v) { return this; }
        @Override public VertexConsumer normal(float x, float y, float z) { return this; }
        @Override public void defaultColor(int r, int g, int b, int a) { visible = a > 0; }
        @Override public void unsetDefaultColor() { visible = true; }
        @Override public void endVertex() {
            if (!visible || !point.isFinite()) return;
            min.min(point);
            max.max(point);
        }
    }
}
