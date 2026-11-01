package com.example.examplemod.client;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Weapon-panel icons drawn once per stack state into an offscreen texture,
 * then replayed as a quad. The 3D gun models are expensive to tessellate and
 * upload, and the panel does not animate: only the stack identity (item, NBT,
 * count excluded) decides when the art must be recaptured.
 *
 * The capture is self-contained: it renders the vanilla GUI item recipe
 * (translate to the icon centre at z=150, flip Y, scale by 16) into its own
 * target-space orthographic projection, so it never depends on the matrices
 * the HUD happens to have bound at capture time.
 *
 * <p>Not wired into the HUD. On the deployed build the capture replayed a fully
 * transparent icon for TaCZ guns without raising, so the live fallback never
 * engaged and both weapon cells of the slot strip lost their art while flat
 * sprites stayed visible; {@code StalkerHud} draws the panel icons through
 * {@link GuiGraphics#renderItem} again. Re-enable only after a captured icon is
 * confirmed visible in game.
 */
@Mod.EventBusSubscriber(modid = com.example.examplemod.ExampleMod.MODID, value = net.minecraftforge.api.distmarker.Dist.CLIENT)
final class HudItemIconCache {
    private static final int RENDER_PX = 48;
    private static final int MAX_ENTRIES = 24;
    private static final Map<Long, Entry> ENTRIES = new LinkedHashMap<>(32, 0.75F, true);
    private static boolean failed;

    private HudItemIconCache() { }

    /**
     * Draws the 3D GUI item model of the stack at (x, y) with a 16x16 GUI-unit
     * footprint. Only TaCZ guns are captured (the expensive bedrock models);
     * plain flat item sprites cost almost nothing and always draw live through
     * {@link GuiGraphics#renderItem}.
     */
    static void draw(GuiGraphics graphics, ItemStack stack, int x, int y) {
        if (failed || !isGun(stack)) {
            graphics.renderItem(stack, x, y);
            return;
        }
        long key = keyOf(stack);
        Entry entry = ENTRIES.get(key);
        if (entry == null || !ItemStack.isSameItemSameTags(stack, entry.check)) {
            if (entry != null) {
                entry.close();
                ENTRIES.remove(key);
            }
            entry = capture(graphics, stack, key);
            if (entry == null) {
                graphics.renderItem(stack, x, y);
                return;
            }
        }
        replay(graphics, entry, x, y);
    }

    private static long keyOf(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return ((long) (stack.getItem().hashCode()) << 24)
                ^ (tag == null ? 0 : tag.hashCode());
    }

    private static boolean isGun(ItemStack stack) {
        try {
            return com.tacz.guns.api.item.IGun.getIGunOrNull(stack) != null;
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private static Entry capture(GuiGraphics graphics, ItemStack stack, long key) {
        // Any previous draw batch belongs to the HUD being rendered; the capture
        // must not swallow it into the offscreen target.
        graphics.flush();
        int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        int blendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), blendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int blendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), blendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        int[] viewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        float[] clearColor = new float[4];
        GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, clearColor);
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting sorting = RenderSystem.getVertexSorting();
        TextureTarget target = null;
        try {
            target = new TextureTarget(RENDER_PX, RENDER_PX, true, Minecraft.ON_OSX);
            target.setClearColor(0, 0, 0, 0);
            target.clear(Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
            target.bindWrite(true);
            // Target-space projection: one unit is one target pixel. The z range
            // matches the vanilla GUI orthographic projection so the icon's
            // depth offset (z=150) behaves exactly as on screen.
            RenderSystem.setProjectionMatrix(
                    new Matrix4f().setOrtho(0, RENDER_PX, RENDER_PX, 0, 1000, 21000),
                    VertexSorting.ORTHOGRAPHIC_Z);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ZERO);
            // The vanilla GuiGraphics.renderItem recipe, in a fresh pose scaled
            // so the 16x16 GUI-unit icon fills the whole target. A private stack
            // avoids any dependence on the HUD's pose chain at capture time.
            Minecraft mc = Minecraft.getInstance();
            ItemRenderer items = mc.getItemRenderer();
            BakedModel model = items.getModel(stack, null, mc.player, 0);
            boolean flat = !model.usesBlockLight();
            if (flat) {
                Lighting.setupForFlatItems();
            }
            mc.getTextureManager().getTexture(InventoryMenu.BLOCK_ATLAS).setFilter(false, false);
            RenderSystem.setShaderTexture(0, InventoryMenu.BLOCK_ATLAS);
            PoseStack pose = new PoseStack();
            try {
                pose.scale(RENDER_PX / 16F, RENDER_PX / 16F, 1);
                pose.translate(8, 8, 150);
                pose.mulPoseMatrix(new Matrix4f().scaling(1.0F, -1.0F, 1.0F));
                pose.scale(16, 16, 16);
                try {
                    com.tacz.guns.util.RenderDistance.markGuiRenderTimestamp();
                } catch (Throwable ignored) {
                }
                items.render(stack, ItemDisplayContext.GUI, false, pose,
                        mc.renderBuffers().bufferSource(), 0xF000F0,
                        net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, model);
                // TaCZ renders guns through the global buffer source; flush it
                // so the draw lands in the bound capture target.
                mc.renderBuffers().bufferSource().endBatch();
            } finally {
                if (flat) {
                    Lighting.setupFor3DItems();
                }
            }
            Entry entry = new Entry(target, stack.copy());
            target = null;
            ENTRIES.put(key, entry);
            while (ENTRIES.size() > MAX_ENTRIES) {
                Iterator<Map.Entry<Long, Entry>> iterator = ENTRIES.entrySet().iterator();
                Map.Entry<Long, Entry> eldest = iterator.next();
                eldest.getValue().close();
                iterator.remove();
            }
            return entry;
        } catch (RuntimeException | LinkageError | OutOfMemoryError exception) {
            failed = true;
            ENTRIES.remove(key);
            if (target != null) target.destroyBuffers();
            com.mojang.logging.LogUtils.getLogger().warn(
                    "Project Y HUD item icon capture unavailable; drawing icons live", exception);
            return null;
        } finally {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            RenderSystem.setProjectionMatrix(projection, sorting);
            RenderSystem.clearColor(clearColor[0], clearColor[1], clearColor[2], clearColor[3]);
            if (depthTest) RenderSystem.enableDepthTest();
            if (blend) RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha);
            RenderSystem.colorMask(true, true, true, true);
        }
    }

    private static void replay(GuiGraphics graphics, Entry entry, int x, int y) {
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, entry.target.getColorTextureId());
        Matrix4f pose = graphics.pose().last().pose();
        BufferBuilder builder = new BufferBuilder(256);
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        builder.vertex(pose, x, y + 16, 0).uv(0, 0).endVertex();
        builder.vertex(pose, x + 16, y + 16, 0).uv(1, 0).endVertex();
        builder.vertex(pose, x + 16, y, 0).uv(1, 1).endVertex();
        builder.vertex(pose, x, y, 0).uv(0, 1).endVertex();
        BufferUploader.drawWithShader(builder.end());
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    /** World unload / screen teardown: the icons do not survive a level change. */
    @SubscribeEvent
    static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && Minecraft.getInstance().level == null && !ENTRIES.isEmpty()) {
            for (Entry entry : ENTRIES.values()) entry.close();
            ENTRIES.clear();
        }
    }

    private static final class Entry implements AutoCloseable {
        final TextureTarget target;
        final ItemStack check;

        Entry(TextureTarget target, ItemStack check) {
            this.target = target;
            this.check = check;
        }

        @Override public void close() {
            try { target.destroyBuffers(); } catch (RuntimeException ignored) { }
        }
    }
}
