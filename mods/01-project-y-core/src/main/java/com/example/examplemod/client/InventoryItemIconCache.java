package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Static inventory art at screen resolution; counts, durability and hover stay live. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class InventoryItemIconCache {
    private static final int MAX_ENTRIES = 128;
    private static final long MAX_BYTES = 16L * 1024 * 1024;
    private static final int FOOTPRINT = 20; // 16-unit item plus a transparent two-unit border.
    private static final Map<Long, Entry> ENTRIES = new LinkedHashMap<>(128, .75F, true);
    private static final Map<BakedModel, Boolean> ELIGIBLE = new IdentityHashMap<>();
    private static final MultiBufferSource.BufferSource CAPTURE = MultiBufferSource.immediate(new BufferBuilder(4096));
    private static final FieldHudRingCache.State STATE = new FieldHudRingCache.State();
    private static long retainedBytes;
    private static boolean failed;
    private static int capturesRemaining = 2;

    private InventoryItemIconCache() { }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
    public static final class FrameEvents {
        @SubscribeEvent
        public static void beginFrame(TickEvent.RenderTickEvent event) {
            if (event.phase == TickEvent.Phase.START) capturesRemaining = 2;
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
        for (Entry entry : ENTRIES.values()) entry.target.destroyBuffers();
        ENTRIES.clear();
        ELIGIBLE.clear();
        retainedBytes = 0;
        failed = false;
        capturesRemaining = 2;
    }

    /** Returns false for dynamic models or unavailable capture; the original renderer remains the fallback. */
    static boolean draw(GuiGraphics graphics, ItemStack stack, int centerX, int centerY, float scale) {
        if (failed || scale <= 0 || FieldHudRingCache.replayShader() == null || stack.hasFoil()
                || Minecraft.useShaderTransparency()) return false;
        var id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        // Only our ordinary baked loot models are covered. External renderers,
        // property overrides, animated sprites and tint handlers keep rendering live.
        if (id == null || !id.getNamespace().equals(ExampleMod.MODID)) return false;
        BakedModel model = Minecraft.getInstance().getItemRenderer().getItemModelShaper().getItemModel(stack);
        if (!ELIGIBLE.computeIfAbsent(model, InventoryItemIconCache::eligible)) return false;
        Matrix4f pose = graphics.pose().last().pose();
        // Captures are axis aligned; rotated or sheared callers keep the ordinary path.
        if (pose.m01() != 0 || pose.m02() != 0 || pose.m10() != 0 || pose.m12() != 0
                || pose.m00() <= 0 || pose.m11() <= 0) return false;
        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        int width = (int) Math.ceil(FOOTPRINT * scale * pose.m00() * guiScale);
        int height = (int) Math.ceil(FOOTPRINT * scale * pose.m11() * guiScale);
        if (width <= 0 || height <= 0 || width > 256 || height > 256) return false;
        int stackHash = 31 * System.identityHashCode(stack.getItem()) + (stack.getTag() == null ? 0 : stack.getTag().hashCode());
        long key = ((long) stackHash << 32) ^ ((long) width << 16) ^ height;
        Entry entry = ENTRIES.get(key);
        if (entry == null || entry.width != width || entry.height != height
                || !ItemStack.isSameItemSameTags(entry.stack, stack)) {
            // Warm a large backpack over several frames instead of allocating
            // dozens of framebuffer targets in its first frame.
            if (capturesRemaining == 0) return false;
            capturesRemaining--;
            // Flush before a capture or eviction: queued quads may still reference an old target.
            graphics.flush();
            if (entry != null) remove(key, entry);
            long bytes = (long) width * height * 8; // RGBA plus the capture depth buffer.
            while (ENTRIES.size() >= MAX_ENTRIES || retainedBytes + bytes > MAX_BYTES) {
                var oldest = ENTRIES.entrySet().iterator().next();
                remove(oldest.getKey(), oldest.getValue());
            }
            entry = capture(stack, width, height);
            if (entry == null) return false;
            ENTRIES.put(key, entry);
            retainedBytes += entry.bytes();
        }
        float half = FOOTPRINT * scale / 2;
        var out = graphics.bufferSource().getBuffer(entry.type);
        out.vertex(pose, centerX - half, centerY + half, 150).uv(0, 0).endVertex();
        out.vertex(pose, centerX + half, centerY + half, 150).uv(1, 0).endVertex();
        out.vertex(pose, centerX + half, centerY - half, 150).uv(1, 1).endVertex();
        out.vertex(pose, centerX - half, centerY - half, 150).uv(0, 1).endVertex();
        return true;
    }

    private static boolean eligible(BakedModel model) {
        if (model.getClass() != SimpleBakedModel.class || model.isCustomRenderer()
                || model.isGui3d() || model.usesBlockLight() || !model.getOverrides().getOverrides().isEmpty()) return false;
        var transform = model.getTransforms().getTransform(net.minecraft.world.item.ItemDisplayContext.GUI);
        if (transform.rotation.lengthSquared() != 0 || transform.translation.lengthSquared() != 0
                || transform.scale.x != 1 || transform.scale.y != 1 || transform.scale.z != 1) return false;
        RandomSource random = RandomSource.create(42);
        net.minecraft.client.renderer.texture.TextureAtlasSprite sprite = null;
        for (int face = 0; face <= Direction.values().length; face++) {
            random.setSeed(42);
            for (var quad : model.getQuads(null, face == Direction.values().length ? null : Direction.values()[face], random)) {
                // Layered translucent art needs live compositing; a single-sprite
                // generated item has only its front face at this GUI orientation.
                if (sprite != null && sprite != quad.getSprite()) return false;
                sprite = quad.getSprite();
                if (quad.isTinted() || quad.getSprite().contents().getUniqueFrames().limit(2).count() > 1) return false;
            }
        }
        return true;
    }

    private static Entry capture(ItemStack stack, int width, int height) {
        STATE.capture();
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting sorting = RenderSystem.getVertexSorting();
        PoseStack modelView = RenderSystem.getModelViewStack();
        TextureTarget target = null;
        modelView.pushPose();
        try {
            target = new TextureTarget(width, height, true, Minecraft.ON_OSX);
            RenderSystem.disableScissor();
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            target.setClearColor(0, 0, 0, 0);
            target.clear(Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
            target.bindWrite(true);
            modelView.setIdentity();
            modelView.translate(0, 0, -10000);
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, width, height, 0, 1000, 21000), VertexSorting.ORTHOGRAPHIC_Z);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            GuiGraphics offscreen = new GuiGraphics(Minecraft.getInstance(), CAPTURE);
            offscreen.pose().scale(width / (float) FOOTPRINT, height / (float) FOOTPRINT, 1);
            GlassItemIcons.withSmoothFiltering(offscreen, stack, () -> offscreen.renderItem(stack, 2, 2));
            offscreen.flush();
            return new Entry(target, stack.copy(), width, height);
        } catch (RuntimeException | LinkageError exception) {
            failed = true;
            try { CAPTURE.endBatch(); } catch (RuntimeException | LinkageError cleanup) { exception.addSuppressed(cleanup); }
            if (target != null) target.destroyBuffers();
            ExampleMod.LOGGER.warn("Static inventory icon cache unavailable; drawing items live", exception);
            return null;
        } finally {
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            STATE.restore();
        }
    }

    private static void remove(long key, Entry entry) {
        ENTRIES.remove(key);
        retainedBytes -= entry.bytes();
        entry.target.destroyBuffers();
    }

    private static final class Entry extends RenderStateShard {
        final TextureTarget target;
        final ItemStack stack;
        final int width, height;
        final RenderType type;

        Entry(TextureTarget target, ItemStack stack, int width, int height) {
            super("projecty_cached_item", () -> { }, () -> { });
            this.target = target; this.stack = stack; this.width = width; this.height = height;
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

        long bytes() { return (long) width * height * 8; }
    }
}
