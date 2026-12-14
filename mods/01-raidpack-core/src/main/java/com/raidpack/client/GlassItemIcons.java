package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.compat.tacz.GunIconGeometry;
import com.raidpack.compat.tacz.OculusGunBuffers;
import com.raidpack.content.artefact.ArtefactContainerItem;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.util.RenderDistance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.joml.Matrix4f;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Scaled GUI item icons. TaCZ guns use {@link ItemDisplayContext#FIXED} so the
 * 3D Bedrock model (high-poly/LOD via {@link RenderDistance}) is drawn instead
 * of the flat slot sprite. Fixed models have arbitrary per-gun extents, so
 * every gun is measured once through a capturing buffer source and then scaled
 * to exactly fit its slot rectangle; the legacy fill heuristic remains as a
 * fallback when the measurement is unavailable. Ammo stays on the slot sprite
 * path. Other items keep atlas bilinear filtering; detailed artefact textures
 * also use mipmaps to avoid aliasing when reduced into inventory slots.
 *
 * <p>Lighting: 3D gun geometry needs {@link Lighting#setupFor3DItems()} while
 * it is drawn (flat-item lighting leaves it unlit/black on the dark glass
 * background); the flat setup is restored afterwards for the rest of the UI.
 */
public final class GlassItemIcons {
    private static final int ITEM_LIGHT = 0xF000F0;
    private static final float SLOT_FILL = 0.68F;
    private static final float ARTEFACT_CONTAINER_FILL = 0.96F;
    private static final float GUN_FILL = 0.28F;
    private static final float GUN_PISTOL_FILL = 0.88F;
    private static final float GUN_STRIP_FILL = 0.42F;
    private static final int GUN_BOUNDS_CACHE_LIMIT = 64;

    /** Cached FIXED-space gun bounds: {minX, minY, minZ, maxX, maxY, maxZ}. */
    private static final Map<String, float[]> GUN_BOUNDS_CACHE =
            Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, float[]> eldest) {
                    return size() > GUN_BOUNDS_CACHE_LIMIT;
                }
            });
    /** Gun check is per item type, resolved once per item. */
    private static final Map<net.minecraft.world.item.Item, Boolean> GUN_ITEM_TYPES =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** TaCZ textures already switched to smooth filtering; keyed by texture object so a reload re-applies. */
    private static final Map<AbstractTexture, Boolean> SMOOTHED_TEXTURES =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /** The RenderBuffers field holding the buffer source TaCZ actually writes to. */
    private static Field globalBufferSourceField;
    private static boolean gunBoundsCaptureBroken;
    /** Keys whose measurement already failed once; keeps the log readable. */
    private static final Set<String> GUN_BOUNDS_FAILURE_LOGS = new HashSet<>();

    private GlassItemIcons() {
    }

    public static void renderModel(GuiGraphics graphics, Font font, ItemStack stack,
                                   int centerX, int centerY, int maxWidth, int maxHeight) {
        renderModel(graphics, font, stack, centerX, centerY, maxWidth, maxHeight, SLOT_FILL);
    }

    /** Explicit fill for frameless HUD art; inventory callers retain their usual inset. */
    public static void renderModel(GuiGraphics graphics, Font font, ItemStack stack,
                                   int centerX, int centerY, int maxWidth, int maxHeight, float fill) {
        renderModel(graphics, font, stack, centerX, centerY, maxWidth, maxHeight, fill, true);
    }

    public static void renderModel(GuiGraphics graphics, Font font, ItemStack stack,
                                   int centerX, int centerY, int maxWidth, int maxHeight, boolean decorations) {
        renderModel(graphics, font, stack, centerX, centerY, maxWidth, maxHeight, SLOT_FILL, decorations);
    }

    private static void renderModel(GuiGraphics graphics, Font font, ItemStack stack,
                                    int centerX, int centerY, int maxWidth, int maxHeight, float fill, boolean decorations) {
        if (stack.isEmpty()) {
            return;
        }
        if (prefersGunModel(stack)) {
            renderGun(graphics, font, stack, centerX, centerY, maxWidth, maxHeight);
            return;
        }
        // Wide horizontal 2:1 sprites (e.g. small modification kit) have transparent vertical margins,
        // so scale against up to 2x height to fill landscape 2x1 inventory cells cleanly.
        float fitSize = stack.getItem() instanceof com.raidpack.content.ModificationKitContent.SmallKitItem
                ? Math.min(maxWidth, maxHeight * 2.0F)
                : Math.min(maxWidth, maxHeight);
        // The container sprite is wide with transparent space above and below.
        float itemFill = stack.getItem() instanceof ArtefactContainerItem
                ? Math.max(fill, ARTEFACT_CONTAINER_FILL)
                : fill;
        float scale = fitSize / 16.0F * itemFill;
        renderCentered(graphics, stack, centerX, centerY, scale);
        if (decorations) graphics.renderItemDecorations(font, stack, centerX - 8, centerY - 8);
    }

    public static void renderScaled(GuiGraphics graphics, Font font, ItemStack stack,
                                    int centerX, int centerY, float scale) {
        renderScaled(graphics, font, stack, centerX, centerY, scale, true);
    }

    public static void renderScaled(GuiGraphics graphics, Font font, ItemStack stack,
                                    int centerX, int centerY, float scale, boolean decorations) {
        if (stack.isEmpty()) {
            return;
        }
        if (prefersGunModel(stack)) {
            float drawScale = scale * (GUN_PISTOL_FILL / SLOT_FILL);
            int box = Math.max(1, Math.round(16.0F * drawScale));
            renderGun(graphics, font, stack, centerX, centerY, box, box);
            return;
        }
        if (scale <= 1.01F) {
            if (!InventoryItemIconCache.draw(graphics, stack, centerX, centerY, 1)) {
                withSmoothFiltering(graphics, stack,
                        () -> graphics.renderItem(stack, centerX - 8, centerY - 8));
            }
            if (decorations) graphics.renderItemDecorations(font, stack, centerX - 8, centerY - 8);
            return;
        }
        renderCentered(graphics, stack, centerX, centerY, scale);
        int decX = Math.round(centerX + 8.0F * scale - 16.0F);
        int decY = Math.round(centerY + 8.0F * scale - 16.0F);
        if (decorations) graphics.renderItemDecorations(font, stack, decX, decY);
    }

    /**
     * Draws the gun's FIXED 3D model centred inside the given rectangle. With
     * the measured bounds the model fits inside the rectangle with a small
     * inset; without them the legacy fill heuristic is used.
     */
    private static void renderGun(GuiGraphics graphics, Font font, ItemStack stack,
                                  int centerX, int centerY, int maxWidth, int maxHeight) {
        if (maxWidth <= 0 || maxHeight <= 0) {
            return;
        }
        String key = gunBoundsKey(stack);
        if (!InventoryItemIconCache.drawGun(graphics, stack, centerX, centerY, maxWidth, maxHeight, key)) {
            renderGunDirect(graphics, stack, centerX, centerY, maxWidth, maxHeight, key);
        }

        int decX = Math.round(centerX + maxWidth / 2.0F) - 16;
        int decY = Math.round(centerY + maxHeight / 2.0F) - 16;
        graphics.renderItemDecorations(font, stack, decX, decY);
    }

    static void ensureGunBounds(ItemStack stack, String key) {
        gunBounds(stack, key);
    }

    static void renderGunDirect(GuiGraphics graphics, ItemStack stack,
                                float centerX, float centerY, int maxWidth, int maxHeight, String key) {
        float[] bounds = gunBounds(stack, key);
        graphics.pose().pushPose();
        graphics.pose().translate(centerX, centerY, 100.0F);
        graphics.pose().mulPoseMatrix(new Matrix4f().scaling(1.0F, -1.0F, 1.0F));
        if (bounds != null) {
            float width = Math.max(0.001F, bounds[3] - bounds[0]);
            float height = Math.max(0.001F, bounds[4] - bounds[1]);
            float padding = Math.min(2.0F, Math.min(maxWidth, maxHeight) * 0.05F);
            float unit = Math.min((maxWidth - 2 * padding) / width,
                    (maxHeight - 2 * padding) / height);
            // Keep the complete depth range in front of the slot background.
            float depth = Math.max(0.001F, bounds[5] - bounds[2]);
            graphics.pose().scale(unit, unit, Math.min(unit, 80.0F / depth));
            graphics.pose().translate(-(bounds[0] + bounds[3]) * 0.5F,
                    -(bounds[1] + bounds[4]) * 0.5F,
                    -(bounds[2] + bounds[5]) * 0.5F);
        } else {
            float scale = Math.min(maxWidth, maxHeight) / 16.0F * gunFill(maxWidth, maxHeight);
            graphics.pose().scale(16.0F * scale, 16.0F * scale, 16.0F * scale);
            graphics.pose().translate(-0.5F, -0.5F, -0.5F);
        }
        try {
            withSmoothFiltering(graphics, stack, () -> {
                RenderSystem.enableDepthTest();
                Lighting.setupFor3DItems();
                try {
                    drawGunModel(graphics, stack);
                } finally {
                    Lighting.setupForFlatItems();
                }
            });
        } finally {
            graphics.pose().popPose();
        }
    }

    private static void drawGunModel(GuiGraphics graphics, ItemStack stack) {
        Minecraft minecraft = Minecraft.getInstance();
        ItemRenderer items = minecraft.getItemRenderer();
        BakedModel baked = items.getModel(stack, null, minecraft.player, 0);
        // Both the visible render and the measurement must pick the same model
        // (high-poly vs LOD), otherwise the cached bounds do not match.
        markGunGuiRender();
        try (var ignored = OculusGunBuffers.beginItemRender()) {
            items.render(stack, ItemDisplayContext.FIXED, false, graphics.pose(),
                    minecraft.renderBuffers().bufferSource(), ITEM_LIGHT,
                    OverlayTexture.NO_OVERLAY, baked);
        }
        graphics.flush();
    }

    private static void markGunGuiRender() {
        try {
            RenderDistance.markGuiRenderTimestamp();
        } catch (Throwable ignored) {
        }
    }

    private static float[] gunBounds(ItemStack stack, String key) {
        float[] cached = GUN_BOUNDS_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        float[] measured = measureGunBounds(stack, key);
        if (measured == null) {
            return null;
        }
        GUN_BOUNDS_CACHE.put(key, measured);
        return measured;
    }

    private static String gunBoundsKey(ItemStack stack) {
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        String base = id == null ? stack.getDescriptionId() : id.toString();
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun != null) {
            return gunAppearanceKey(base, gun.getGunId(stack), gun.getGunDisplayId(stack),
                    type -> gun.getAttachmentId(stack, type));
        }
        CompoundTag tag = stack.getTag();
        return base + "|" + (tag == null ? "" : tag);
    }

    /** Keys cached 3D bounds only by gun, display skin and mounted attachments; ammo/fire-mode/flashlight changes reuse the mesh bounds. */
    public static String gunAppearanceKey(String base, ResourceLocation gunId, ResourceLocation displayId,
                                          java.util.function.Function<AttachmentType, ResourceLocation> attachments) {
        StringBuilder key = new StringBuilder(base)
                .append('|').append(gunId)
                .append('|').append(displayId);
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) continue;
            key.append('|').append(attachments.apply(type));
        }
        return key.toString();
    }

    /** Captures the emitted mesh in the caller's model space without submitting it for drawing. */
    public static float[] captureGunBounds(Runnable render) {
        GunBoundsSource source = recordGunGeometry("workshop", ignored -> render.run());
        if (source == null) return null;
        float[] bounds = robustBounds(source.samples, source.sampleCount);
        if (bounds == null) logBoundsFailure("workshop", "no usable geometry, samples=" + source.sampleCount);
        return bounds;
    }

    private static float[] measureGunBounds(ItemStack stack, String key) {
        GunBoundsSource source = recordGunGeometry(key, target -> {
            // The capture uses the same FIXED renderer and high-detail geometry as the visible icon.
            PoseStack pose = new PoseStack();
            RenderSystem.enableDepthTest();
            Lighting.setupFor3DItems();
            try {
                Minecraft minecraft = Minecraft.getInstance();
                ItemRenderer items = minecraft.getItemRenderer();
                BakedModel baked = items.getModel(stack, null, minecraft.player, 0);
                warmGunModels(stack);
                items.render(stack, ItemDisplayContext.FIXED, false, pose, target,
                        ITEM_LIGHT, OverlayTexture.NO_OVERLAY, baked);
            } finally {
                Lighting.setupForFlatItems();
            }
        });
        if (source == null) return null;
        float[] bounds = robustBounds(source.samples, source.sampleCount);
        if (bounds == null) {
            logBoundsFailure(key, "no usable geometry, samples=" + source.sampleCount);
        } else {
            ExampleMod.LOGGER.info("[GunIcon] measured {}: samples={} bounds={}",
                    key, source.sampleCount, Arrays.toString(bounds));
        }
        return bounds;
    }

    /**
     * TaCZ writes to the global buffer source, including from its attachment renderers.
     * Redirect only that source during the capture and restore it before the visible draw.
     */
    private static GunBoundsSource recordGunGeometry(String key, Consumer<MultiBufferSource.BufferSource> render) {
        if (gunBoundsCaptureBroken || !RenderSystem.isOnRenderThread()) return null;
        RenderBuffers buffers = Minecraft.getInstance().renderBuffers();
        if (buffers == null) return null;

        Field field = globalBufferSourceField();
        if (field == null) {
            gunBoundsCaptureBroken = true;
            logBoundsFailure(key, "buffer source field not found");
            return null;
        }
        GunBoundsSource source = new GunBoundsSource();
        Object original;
        try {
            original = field.get(buffers);
            field.set(buffers, source);
        } catch (ReflectiveOperationException | RuntimeException error) {
            gunBoundsCaptureBroken = true;
            logBoundsFailure(key, "buffer source swap failed: " + error);
            return null;
        }
        try {
            if (buffers.bufferSource() != source) {
                logBoundsFailure(key, "the active renderer bypasses the capture buffer");
                return null;
            }
            markGunGuiRender();
            render.accept(source);
            return source;
        } catch (RuntimeException | LinkageError error) {
            logBoundsFailure(key, "render failed: " + error);
            return null;
        } finally {
            try {
                field.set(buffers, original);
            } catch (IllegalAccessException error) {
                gunBoundsCaptureBroken = true;
                throw new IllegalStateException("Cannot restore the TaCZ render buffer", error);
            }
        }
    }

    /**
     * Bounds from raw vertices, tolerant to stray functional-render quads:
     * non-finite and far-from-median samples are dropped, so one laser beam
     * or muzzle flash cannot inflate the footprint. The result must look like
     * a gun (a few units across) or the measurement is rejected outright.
     */
    private static float[] robustBounds(float[] samples, int sampleCount) {
        if (sampleCount < 16) {
            return null;
        }
        float[] axis = new float[sampleCount];
        float[] min = new float[3];
        float[] max = new float[3];
        for (int axisIndex = 0; axisIndex < 3; axisIndex++) {
            int finite = 0;
            for (int i = 0; i < sampleCount; i++) {
                float value = samples[i * 3 + axisIndex];
                if (Float.isFinite(value)) {
                    axis[finite++] = value;
                }
            }
            if (finite < 16) {
                return null;
            }
            Arrays.sort(axis, 0, finite);
            float median = axis[finite / 2];
            float low = median - 6.0F;
            float high = median + 6.0F;
            float axisMin = Float.POSITIVE_INFINITY;
            float axisMax = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < sampleCount; i++) {
                float value = samples[i * 3 + axisIndex];
                if (Float.isFinite(value) && value >= low && value <= high) {
                    axisMin = Math.min(axisMin, value);
                    axisMax = Math.max(axisMax, value);
                }
            }
            if (!Float.isFinite(axisMin) || !Float.isFinite(axisMax)) {
                return null;
            }
            min[axisIndex] = axisMin;
            max[axisIndex] = axisMax;
        }
        float width = max[0] - min[0];
        float height = max[1] - min[1];
        if (width < 0.02F || width > 48.0F || height < 0.02F || height > 48.0F) {
            return null;
        }
        return new float[]{min[0], min[1], min[2], max[0], max[1], max[2]};
    }

    private static void logBoundsFailure(String key, String reason) {
        if (GUN_BOUNDS_FAILURE_LOGS.add(key)) {
            ExampleMod.LOGGER.warn("[GunIcon] bounds measurement failed for {}: {}",
                    key, reason);
        }
    }

    private static Field globalBufferSourceField() {
        Field field = globalBufferSourceField;
        if (field != null) {
            return field;
        }
        RenderBuffers renderBuffers = Minecraft.getInstance().renderBuffers();
        Object current = renderBuffers.bufferSource();
        for (Field candidate : RenderBuffers.class.getDeclaredFields()) {
            if (candidate.getType() != MultiBufferSource.BufferSource.class) {
                continue;
            }
            try {
                candidate.setAccessible(true);
                if (candidate.get(renderBuffers) == current) {
                    globalBufferSourceField = candidate;
                    return candidate;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static float gunFill(int maxWidth, int maxHeight) {
        float aspect = maxWidth / (float) Math.max(1, maxHeight);
        if (aspect >= 2.5F) {
            return GUN_STRIP_FILL;
        }
        return GUN_FILL;
    }

    public static void withSmoothFiltering(GuiGraphics graphics, ItemStack stack, Runnable render) {
        TextureManager textures = Minecraft.getInstance().getTextureManager();
        ensureTaczTexturesSmooth(stack, textures);

        AbstractTexture atlas = textures.getTexture(InventoryMenu.BLOCK_ATLAS);
        if (atlas != null) {
            // Flush earlier GUI draws before changing the shared atlas sampler.
            graphics.flush();
            // Artefact icons are flat sprites in the item atlas, so the block
            // atlas keeps its own mipmap settings while an item is drawn.
            atlas.setBlurMipmap(true, false);
        }
        try {
            render.run();
            graphics.flush();
        } finally {
            if (atlas != null) {
                // Preserve the atlas state, including the world's mipmaps.
                atlas.restoreLastBlurMipmap();
            }
        }
    }

    /**
     * Draws a whole texture into a square with smooth filtering. A plain GUI
     * blit binds the texture sampler as it is, so a small custom icon scaled up
     * on a 2x GUI scale shows hard pixel steps. Blur is enabled for the single
     * draw only (GUI textures carry no mipmaps to sample) and the previous
     * state is restored, mirroring {@link #withSmoothFiltering}.
     */
    public static void blitSmooth(GuiGraphics graphics, ResourceLocation texture, int x, int y, int size) {
        if (texture == null || size <= 0) {
            return;
        }
        AbstractTexture image = Minecraft.getInstance().getTextureManager().getTexture(texture);
        // Flush earlier GUI draws before changing this texture's sampler.
        graphics.flush();
        if (image != null) {
            image.setBlurMipmap(true, false);
        }
        // This blit overload does not enable blending, and the glyphs are
        // transparent PNGs: without it their soft edges composite as black.
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            // A 1x1 "sprite" over a 1x1 texture maps the UVs to the whole image,
            // so the same call works for any texture resolution.
            graphics.blit(texture, x, y, size, size, 0.0F, 0.0F, 1, 1, 1, 1);
            graphics.flush();
        } finally {
            RenderSystem.disableBlend();
            if (image != null) {
                image.restoreLastBlurMipmap();
            }
        }
    }

    private static void renderCentered(GuiGraphics graphics, ItemStack stack,
                                       int centerX, int centerY, float scale) {
        if (InventoryItemIconCache.draw(graphics, stack, centerX, centerY, scale)) return;
        withSmoothFiltering(graphics, stack, () -> {
            graphics.pose().pushPose();
            graphics.pose().translate(centerX, centerY, 0.0F);
            graphics.pose().scale(scale, scale, 1.0F);
            graphics.renderItem(stack, -8, -8);
            graphics.pose().popPose();
        });
    }

    private static boolean prefersGunModel(ItemStack stack) {
        try {
            return GUN_ITEM_TYPES.computeIfAbsent(stack.getItem(), item -> {
                try {
                    return IGun.getIGunOrNull(new ItemStack(item)) != null;
                } catch (LinkageError | RuntimeException ignored) {
                    return false;
                }
            });
        } catch (LinkageError | RuntimeException ignored) {
            return false;
        }
    }

    private static void warmGunModels(ItemStack stack) {
        try {
            if (IGun.getIGunOrNull(stack) == null) {
                return;
            }
            TimelessAPI.getGunDisplay(stack).ifPresent(display -> {
                display.warmUpModel();
                display.warmUpLod();
                display.getGunModel();
                display.getLodModel();
            });
        } catch (LinkageError | RuntimeException ignored) {
        }
    }

    private static void ensureTaczTexturesSmooth(ItemStack stack, TextureManager textures) {
        try {
            if (IGun.getIGunOrNull(stack) != null) {
                TimelessAPI.getGunDisplay(stack).ifPresent(display -> {
                    keepSmooth(textures, display.getSlotTexture());
                    keepSmooth(textures, display.getModelTexture());
                    var lod = display.getLodModel();
                    if (lod != null) {
                        keepSmooth(textures, lod.getRight());
                    }
                });
            }
            IAmmo ammo = IAmmo.getIAmmoOrNull(stack);
            if (ammo != null) {
                TimelessAPI.getClientAmmoIndex(ammo.getAmmoId(stack)).ifPresent(index -> {
                    keepSmooth(textures, index.getSlotTextureLocation());
                    keepSmooth(textures, index.getModelTextureLocation());
                });
            }
            IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
            if (attachment != null) {
                TimelessAPI.getClientAttachmentIndex(attachment.getAttachmentId(stack)).ifPresent(index -> {
                    keepSmooth(textures, index.getSlotTexture());
                    keepSmooth(textures, index.getModelTexture());
                    var lod = index.getLodModel();
                    if (lod != null) {
                        keepSmooth(textures, lod.getRight());
                    }
                });
            }
        } catch (LinkageError | RuntimeException ignored) {
        }
    }

    private static void keepSmooth(TextureManager textures, ResourceLocation id) {
        if (id == null) {
            return;
        }
        AbstractTexture texture = textures.getTexture(id);
        if (texture == null) {
            return;
        }
        if (SMOOTHED_TEXTURES.put(texture, Boolean.TRUE) != null) {
            // Already linear on this texture instance; a reload creates a new one.
            return;
        }
        texture.setFilter(true, false);
    }

    /**
     * Buffer source that records the raw vertex positions of everything
     * rendered through it; the caller derives robust bounds from the samples.
     * TaCZ calls back into the global buffer source, so this subclass
     * replaces it for the duration of one measurement render.
     */
    private static final class GunBoundsSource extends MultiBufferSource.BufferSource {
        private final Map<RenderType, Recorder> recorders = new LinkedHashMap<>();
        private float[] samples = new float[16384 * 3];
        private int sampleCount;

        private GunBoundsSource() {
            super(new BufferBuilder(256), Map.of());
        }

        @Override
        public VertexConsumer getBuffer(RenderType renderType) {
            return recorders.computeIfAbsent(renderType, type -> new Recorder());
        }

        @Override
        public void endBatch() {
        }

        @Override
        public void endBatch(RenderType renderType) {
        }

        @Override
        public void endLastBatch() {
        }

        private void record(float x, float y, float z) {
            if (sampleCount * 3 == samples.length) {
                // Complex guns and attachments must not lose their last vertices.
                samples = Arrays.copyOf(samples, samples.length * 2);
            }
            int offset = sampleCount * 3;
            samples[offset] = x;
            samples[offset + 1] = y;
            samples[offset + 2] = z;
            sampleCount++;
        }

        private final class Recorder implements VertexConsumer {
            private final float[] quad = new float[12];
            private int vertexCount;
            private float x, y, z;
            private int alpha = 255;
            private boolean visible;

            @Override
            public VertexConsumer vertex(double x, double y, double z) {
                this.x = (float) x;
                this.y = (float) y;
                this.z = (float) z;
                return this;
            }

            @Override
            public VertexConsumer color(int red, int green, int blue, int alpha) {
                this.alpha = alpha;
                return this;
            }

            @Override
            public VertexConsumer uv(float u, float v) {
                return this;
            }

            @Override
            public VertexConsumer overlayCoords(int u, int v) {
                return this;
            }

            @Override
            public VertexConsumer uv2(int u, int v) {
                return this;
            }

            @Override
            public VertexConsumer normal(float x, float y, float z) {
                return this;
            }

            @Override
            public void endVertex() {
                int offset = vertexCount++ * 3;
                quad[offset] = x;
                quad[offset + 1] = y;
                quad[offset + 2] = z;
                visible |= alpha > 0;
                if (vertexCount == 4) {
                    // TaCZ emits EMPTY_VERTEX quads for missing cube faces.
                    // Their transformed origins are not part of the silhouette.
                    if (visible && GunIconGeometry.hasProjectedArea(quad)) {
                        for (int i = 0; i < 12; i += 3) {
                            record(quad[i], quad[i + 1], quad[i + 2]);
                        }
                    }
                    vertexCount = 0;
                    visible = false;
                }
            }

            @Override
            public void defaultColor(int red, int green, int blue, int alpha) {
                this.alpha = alpha;
            }

            @Override
            public void unsetDefaultColor() {
                alpha = 255;
            }
        }
    }
}
