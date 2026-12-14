package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Static inventory art at 2x supersampled resolution with mipmaps; counts, durability and hover stay live. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class InventoryItemIconCache {
    private static final int MAX_ENTRIES = 256;
    private static final long MAX_BYTES = 96L * 1024 * 1024;
    private static final int MAX_CAPTURES_PER_FRAME = 6;
    private static final int SUPERSAMPLE = 2;
    private static final int FOOTPRINT = 20; // 16-unit item plus a transparent two-unit border.
    private static final Map<Object, Entry> ENTRIES = new LinkedHashMap<>(256, .75F, true);
    private static final Map<BakedModel, Boolean> ELIGIBLE = new IdentityHashMap<>();
    private static final MultiBufferSource.BufferSource CAPTURE = MultiBufferSource.immediate(new BufferBuilder(4096));
    private static long retainedBytes;
    private static boolean failed;
    private static int capturesRemaining = MAX_CAPTURES_PER_FRAME;

    private InventoryItemIconCache() { }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
    public static final class FrameEvents {
        @SubscribeEvent
        public static void beginFrame(TickEvent.RenderTickEvent event) {
            if (event.phase == TickEvent.Phase.START) capturesRemaining = MAX_CAPTURES_PER_FRAME;
        }
    }

    @SubscribeEvent
    public static void reloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources -> {
            if (RenderSystem.isOnRenderThread()) clear();
            else RenderSystem.recordRenderCall(InventoryItemIconCache::clear);
        });
    }

    private static void clear() {
        if (!ENTRIES.isEmpty()) {
            try (GuiSceneRenderState ignored = new GuiSceneRenderState()) {
                for (Entry entry : ENTRIES.values()) entry.target.destroyBuffers();
            }
        }
        ENTRIES.clear();
        ELIGIBLE.clear();
        retainedBytes = 0;
        failed = false;
        capturesRemaining = MAX_CAPTURES_PER_FRAME;
    }

    /** Rounds capture dimensions to stable buckets so pop-in scale animations reuse one texture. */
    private static int bucket(double pixels, int max) {
        int raw = (int) Math.ceil(pixels);
        if (raw <= 0) return 0;
        if (raw <= 64) return 64;
        if (raw <= 96) return 96;
        if (raw <= 128) return 128;
        if (raw <= 192) return 192;
        if (raw <= 256) return 256;
        if (raw <= 384) return Math.min(384, max);
        if (raw <= 512) return Math.min(512, max);
        if (raw <= 768) return Math.min(768, max);
        return max;
    }

    /** Returns false for dynamic models or unavailable capture; the original renderer remains the fallback. */
    static boolean draw(GuiGraphics graphics, ItemStack stack, int centerX, int centerY, float scale) {
        if (failed || scale <= 0 || FieldHudRingCache.replayShader() == null || stack.hasFoil()
                || Minecraft.useShaderTransparency() || isDynamicVanillaItem(stack.getItem())) return false;
        Matrix4f pose = graphics.pose().last().pose();
        // Captures are axis aligned; rotated or sheared callers keep the ordinary path.
        if (pose.m01() != 0 || pose.m02() != 0 || pose.m10() != 0 || pose.m12() != 0
                || pose.m00() <= 0 || pose.m11() <= 0) return false;
        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        int width = bucket(FOOTPRINT * scale * pose.m00() * guiScale * SUPERSAMPLE, 512);
        int height = bucket(FOOTPRINT * scale * pose.m11() * guiScale * SUPERSAMPLE, 512);
        if (width <= 0 || height <= 0) return false;

        String taczKey = staticTaczItemKey(stack);
        boolean useGlobalBuffer = taczKey != null;
        Object lookupKey;
        if (taczKey != null) {
            lookupKey = new CustomKey(taczKey, width, height);
        } else {
            Minecraft mc = Minecraft.getInstance();
            BakedModel model = mc.getItemRenderer().getModel(stack, null, mc.player, 0);
            if (!ELIGIBLE.computeIfAbsent(model, InventoryItemIconCache::eligible)) return false;
            lookupKey = new ItemKey(stack.getItem(), stack.getTag(), width, height);
        }

        float[] shaderColor = RenderSystem.getShaderColor();
        float cr = shaderColor[0], cg = shaderColor[1], cb = shaderColor[2], ca = shaderColor[3];
        boolean tinted = cr != 1.0F || cg != 1.0F || cb != 1.0F || ca != 1.0F;
        boolean flushed = false;

        Entry entry = ENTRIES.get(lookupKey);
        if (entry == null) {
            // Warm a large backpack over several frames instead of allocating
            // dozens of framebuffer targets in its first frame.
            if (capturesRemaining == 0) return false;
            capturesRemaining--;
            // Flush before a capture or eviction: queued quads may still reference an old target.
            if (tinted) RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.flush();
            if (tinted) RenderSystem.setShaderColor(cr, cg, cb, ca);
            flushed = true;
            Object storeKey = lookupKey instanceof ItemKey ik && ik.tag != null
                    ? new ItemKey(ik.item, ik.tag.copy(), width, height) : lookupKey;
            evictFor((long) width * height * 10);
            entry = captureItem(stack, width, height, useGlobalBuffer);
            if (entry == null) return false;
            ENTRIES.put(storeKey, entry);
            retainedBytes += entry.bytes();
        }
        if (tinted && !flushed) {
            // Flush earlier opaque quads at white before drawing a faded icon,
            // so the caller's temporary setColor() modulates only this icon.
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.flush();
            RenderSystem.setShaderColor(cr, cg, cb, ca);
        }
        float half = FOOTPRINT * scale / 2;
        blitEntry(graphics, pose, entry, centerX - half, centerY - half, centerX + half, centerY + half);
        if (tinted) {
            graphics.flush();
        }
        return true;
    }

    /** Caches a 3D TaCZ gun icon at 2x supersampled resolution so inventory frames draw one textured quad. */
    static boolean drawGun(GuiGraphics graphics, ItemStack stack, int centerX, int centerY,
                           int maxWidth, int maxHeight, String appearanceKey) {
        if (failed || maxWidth <= 0 || maxHeight <= 0 || appearanceKey == null
                || FieldHudRingCache.replayShader() == null || Minecraft.useShaderTransparency()) {
            return false;
        }
        Matrix4f pose = graphics.pose().last().pose();
        if (pose.m01() != 0 || pose.m02() != 0 || pose.m10() != 0 || pose.m12() != 0
                || pose.m00() <= 0 || pose.m11() <= 0) {
            return false;
        }
        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        int width = bucket(maxWidth * pose.m00() * guiScale * SUPERSAMPLE, 768);
        int height = bucket(maxHeight * pose.m11() * guiScale * SUPERSAMPLE, 512);
        if (width <= 0 || height <= 0) {
            return false;
        }

        Object lookupKey = new GunKey(appearanceKey, maxWidth, maxHeight, width, height);
        float[] shaderColor = RenderSystem.getShaderColor();
        float cr = shaderColor[0], cg = shaderColor[1], cb = shaderColor[2], ca = shaderColor[3];
        boolean tinted = cr != 1.0F || cg != 1.0F || cb != 1.0F || ca != 1.0F;
        boolean flushed = false;

        Entry entry = ENTRIES.get(lookupKey);
        if (entry == null) {
            if (capturesRemaining == 0) return false;
            capturesRemaining--;
            // Measure bounds outside the offscreen FBO state so capture only renders the ready model.
            GlassItemIcons.ensureGunBounds(stack, appearanceKey);
            if (tinted) RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.flush();
            if (tinted) RenderSystem.setShaderColor(cr, cg, cb, ca);
            flushed = true;
            evictFor((long) width * height * 10);
            entry = captureIntoTarget(width, height, maxWidth, maxHeight, true, offscreen ->
                    GlassItemIcons.renderGunDirect(offscreen, stack, maxWidth * 0.5F, maxHeight * 0.5F,
                            maxWidth, maxHeight, appearanceKey));
            if (entry == null) return false;
            ENTRIES.put(lookupKey, entry);
            retainedBytes += entry.bytes();
        }
        if (tinted && !flushed) {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.flush();
            RenderSystem.setShaderColor(cr, cg, cb, ca);
        }
        float halfW = maxWidth * 0.5F;
        float halfH = maxHeight * 0.5F;
        blitEntry(graphics, pose, entry, centerX - halfW, centerY - halfH, centerX + halfW, centerY + halfH);
        if (tinted) {
            graphics.flush();
        }
        return true;
    }

    private static void blitEntry(GuiGraphics graphics, Matrix4f pose, Entry entry,
                                  float left, float top, float right, float bottom) {
        var out = graphics.bufferSource().getBuffer(entry.type);
        out.vertex(pose, left, bottom, 150).uv(0, 0).endVertex();
        out.vertex(pose, right, bottom, 150).uv(1, 0).endVertex();
        out.vertex(pose, right, top, 150).uv(1, 1).endVertex();
        out.vertex(pose, left, top, 150).uv(0, 1).endVertex();
    }

    private static void evictFor(long bytes) {
        while (!ENTRIES.isEmpty() && (ENTRIES.size() >= MAX_ENTRIES || retainedBytes + bytes > MAX_BYTES)) {
            var oldest = ENTRIES.entrySet().iterator().next();
            remove(oldest.getKey(), oldest.getValue());
        }
    }

    private static boolean isDynamicVanillaItem(Item item) {
        return item == Items.CLOCK || item == Items.COMPASS || item == Items.RECOVERY_COMPASS;
    }

    private static String staticTaczItemKey(ItemStack stack) {
        try {
            IAmmo ammo = IAmmo.getIAmmoOrNull(stack);
            if (ammo != null) {
                ResourceLocation id = ammo.getAmmoId(stack);
                return id == null ? null : "ammo:" + id;
            }
            IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
            if (attachment != null) {
                ResourceLocation id = attachment.getAttachmentId(stack);
                return id == null ? null : "att:" + id;
            }
        } catch (LinkageError | RuntimeException ignored) {
        }
        return null;
    }

    private static boolean eligible(BakedModel model) {
        if (model == null || model.isCustomRenderer()) return false;
        BakedModel guiModel = model;
        try {
            BakedModel resolved = model.applyTransform(ItemDisplayContext.GUI, new PoseStack(), false);
            if (resolved != null) guiModel = resolved;
        } catch (RuntimeException ignored) {
        }
        if (guiModel.isCustomRenderer()) return false;
        RandomSource random = RandomSource.create(42);
        for (int face = 0; face <= Direction.values().length; face++) {
            random.setSeed(42);
            for (var quad : guiModel.getQuads(null, face == Direction.values().length ? null : Direction.values()[face], random)) {
                if (quad.getSprite().contents().getUniqueFrames().limit(2).count() > 1) return false;
            }
        }
        return true;
    }

    private static Entry captureItem(ItemStack stack, int width, int height, boolean useGlobalBuffer) {
        return captureIntoTarget(width, height, FOOTPRINT, FOOTPRINT, useGlobalBuffer, offscreen ->
                GlassItemIcons.withSmoothFiltering(offscreen, stack, () -> offscreen.renderItem(stack, 2, 2)));
    }

    private static Entry captureIntoTarget(int pixelWidth, int pixelHeight, float orthoWidth, float orthoHeight,
                                           boolean useGlobalBuffer, Consumer<GuiGraphics> draw) {
        Minecraft mc = Minecraft.getInstance();
        if (useGlobalBuffer) mc.renderBuffers().bufferSource().endBatch();
        TextureTarget target = null;
        try (GuiSceneRenderState ignored = new GuiSceneRenderState()) {
            RenderSystem.disableScissor();
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            RenderSystem.clearDepth(1.0D);
            target = new TextureTarget(pixelWidth, pixelHeight, true, Minecraft.ON_OSX);
            target.setClearColor(0, 0, 0, 0);
            target.bindWrite(true);
            RenderSystem.clearColor(0, 0, 0, 0);
            RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            PoseStack modelView = RenderSystem.getModelViewStack();
            modelView.setIdentity();
            modelView.translate(0, 0, -10000);
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, orthoWidth, orthoHeight, 0, 1000, 21000),
                    VertexSorting.ORTHOGRAPHIC_Z);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            MultiBufferSource.BufferSource source = useGlobalBuffer ? mc.renderBuffers().bufferSource() : CAPTURE;
            GuiGraphics offscreen = new GuiGraphics(mc, source);
            draw.accept(offscreen);
            offscreen.flush();
            if (useGlobalBuffer) source.endBatch();
            Lighting.setupForFlatItems();
            buildMipmaps(target.getColorTextureId());
            return new Entry(target, pixelWidth, pixelHeight);
        } catch (RuntimeException | LinkageError exception) {
            failed = true;
            try { CAPTURE.endBatch(); } catch (RuntimeException | LinkageError cleanup) { exception.addSuppressed(cleanup); }
            if (target != null) {
                try (GuiSceneRenderState ignored = new GuiSceneRenderState()) {
                    target.destroyBuffers();
                }
            }
            ExampleMod.LOGGER.warn("Static inventory icon cache unavailable; drawing items live", exception);
            return null;
        }
    }

    private static void buildMipmaps(int textureId) {
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(textureId);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 4);
        GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameterf(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_LOD_BIAS, -0.5F);
    }

    private static void remove(Object key, Entry entry) {
        ENTRIES.remove(key);
        retainedBytes -= entry.bytes();
        try (GuiSceneRenderState ignored = new GuiSceneRenderState()) {
            entry.target.destroyBuffers();
        }
    }

    private record ItemKey(Item item, CompoundTag tag, int width, int height) { }

    private record CustomKey(String key, int width, int height) { }

    private record GunKey(String key, int maxWidth, int maxHeight, int width, int height) { }

    private static final class Entry extends RenderStateShard {
        final TextureTarget target;
        final int width, height;
        final RenderType type;

        Entry(TextureTarget target, int width, int height) {
            super("projecty_cached_item", () -> { }, () -> { });
            this.target = target; this.width = width; this.height = height;
            var texture = new EmptyTextureStateShard(() -> RenderSystem.setShaderTexture(0, target.getColorTextureId()), () -> { });
            var transparency = new TransparencyStateShard("premultiplied_item", () -> {
                RenderSystem.enableBlend();
                RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            }, () -> { RenderSystem.disableBlend(); RenderSystem.defaultBlendFunc(); });
            type = RenderType.create("projecty_cached_item", DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.QUADS,
                    256, false, false, RenderType.CompositeState.builder()
                            .setShaderState(new ShaderStateShard(FieldHudRingCache::replayShader))
                            .setTextureState(texture).setTransparencyState(transparency)
                            .setCullState(NO_CULL).setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_DEPTH_WRITE)
                            .createCompositeState(false));
        }

        long bytes() { return (long) width * height * 10; }
    }
}
