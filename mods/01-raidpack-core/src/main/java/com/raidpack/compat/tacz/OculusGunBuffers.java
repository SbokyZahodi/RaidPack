package com.raidpack.compat.tacz;

import com.raidpack.ExampleMod;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.tacz.guns.api.client.other.KeepingItemRenderer;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.event.FirstPersonRenderEvent;
import com.tacz.guns.compat.oculus.OculusCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.Deque;

/** TaCZ 1.1.8 reads the global buffer instead of the hand buffer supplied by Oculus.
 * Its per-model endBatch then sorts/flushed the entire FullyBuffered source.
 * Keep those immediate model/stencil operations in a small dedicated source. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class OculusGunBuffers {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Object NO_SCOPE = new Object();
    private static final ThreadLocal<Deque<Object>> ITEM_SCOPES = ThreadLocal.withInitial(ArrayDeque::new);
    private static final Class<?> FULLY_BUFFERED_SOURCE = fullyBufferedSourceClass();
    private static MultiBufferSource.BufferSource gunBuffer, npcBuffer;
    private static Field bufferField;
    private static Field batchingDepth;
    private static boolean unavailable, active;
    private OculusGunBuffers() { }

    private static Class<?> fullyBufferedSourceClass() {
        try { return Class.forName("net.irisshaders.batchedentityrendering.impl.FullyBufferedMultiBufferSource"); }
        catch (ClassNotFoundException | LinkageError ignored) { return null; }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void render(RenderHandEvent event) {
        if (event.isCanceled()
                || com.raidpack.client.PdaDeviceScene.ownsHands(Minecraft.getInstance().player)
                || com.raidpack.client.AnomalyReactionFirstPersonAnimator.ownsHands(Minecraft.getInstance().player)
                || unavailable || active || event.getHand() != InteractionHand.MAIN_HAND
                || !OculusCompat.isUsingRenderPack()) return;
        if (IGun.getIGunOrNull(KeepingItemRenderer.getRenderer().getCurrentItem()) == null) return;
        try (RenderScope scope = begin(false)) {
            if (scope == null) return;
            active = true;
            try {
                // Preserve TaCZ's keeping-item, animation state, initialization and cancellation logic.
                FirstPersonRenderEvent.onRenderHand(event);
            } finally { active = false; }
        }
    }

    /** Only TaCZ's global-buffer lookups are redirected. The NPC body keeps the
     * source supplied by Oculus, including its entity/outline wrapping. */
    public static RenderScope beginNpcRender() {
        if (unavailable || !OculusCompat.isUsingRenderPack()) return null;
        return begin(true);
    }

    /** Routes 3rd-person, shadow-pass, GUI and ground TaCZ renders into the small
     * gun buffer so attachment sub-renders never flush FullyBufferedMultiBufferSource. */
    public static RenderScope beginItemRender() {
        if (unavailable || !OculusCompat.isUsingRenderPack()) return null;
        return begin(false);
    }

    /** ASM coremod entry for TaCZ item/gun renderers; pairs with {@link #exitItemScope()}. */
    public static void enterItemScope() {
        RenderScope scope = beginItemRender();
        ITEM_SCOPES.get().push(scope != null ? scope : NO_SCOPE);
    }

    /** ASM coremod exit paired with {@link #enterItemScope()}. */
    public static void exitItemScope() {
        Deque<Object> stack = ITEM_SCOPES.get();
        if (!stack.isEmpty() && stack.pop() instanceof RenderScope scope) {
            scope.close();
        }
    }

    private static RenderScope begin(boolean npc) {
        if (FULLY_BUFFERED_SOURCE == null) return null;
        if (!RenderSystem.isOnRenderThread()) return null;
        Minecraft mc = Minecraft.getInstance();
        RenderBuffers buffers = mc.renderBuffers();
        MultiBufferSource.BufferSource original = buffers.bufferSource();
        // Only the costly Oculus source needs routing; GUI/vanilla rendering keeps its normal path.
        if (original.getClass() != FULLY_BUFFERED_SOURCE) return null;
        try {
            // Oculus replaces the getter while its nesting counter is nonzero;
            // swapping the vanilla field alone would not change that getter.
            if (batchingDepth == null) {
                for (Field field : RenderBuffers.class.getDeclaredFields()) {
                    if (field.getType() == int.class && (field.getName().equals("begins") || field.getName().endsWith("$begins"))) {
                        field.setAccessible(true); batchingDepth = field; break;
                    }
                }
                if (batchingDepth == null) throw new IllegalStateException("Oculus batching depth field not found");
            }
            if (bufferField == null) {
                int depth = batchingDepth.getInt(buffers);
                MultiBufferSource.BufferSource vanilla;
                try { batchingDepth.setInt(buffers, 0); vanilla = buffers.bufferSource(); }
                finally { batchingDepth.setInt(buffers, depth); }
                for (Field field : RenderBuffers.class.getDeclaredFields()) {
                    if (field.getType() != MultiBufferSource.BufferSource.class) continue;
                    field.setAccessible(true);
                    if (field.get(buffers) == vanilla) { bufferField = field; break; }
                }
                if (bufferField == null) throw new IllegalStateException("RenderBuffers source field not found");
            }
            if (npc) {
                // TaCZ weapon models with attachments far exceed the default
                // immediate buffer; an overflow forces per-part flushes.
                if (npcBuffer == null) npcBuffer = MultiBufferSource.immediate(new BufferBuilder(1 << 21));
            } else if (gunBuffer == null) gunBuffer = MultiBufferSource.immediate(new BufferBuilder(1 << 21));
            MultiBufferSource.BufferSource replacement = npc ? npcBuffer : gunBuffer;
            return new RenderScope(new GunBufferScope(buffers, bufferField, batchingDepth, replacement), replacement);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            unavailable = true;
            LOGGER.warn("RaidPack gun buffer optimization unavailable; keeping TaCZ renderer", exception);
            return null;
        }
    }

    public static final class RenderScope implements AutoCloseable {
        private final GunBufferScope scope;
        private final MultiBufferSource.BufferSource source;

        private RenderScope(GunBufferScope scope, MultiBufferSource.BufferSource source) {
            this.scope = scope;
            this.source = source;
        }

        @Override public void close() {
            try { source.endBatch(); }
            finally {
                try { scope.close(); }
                catch (IllegalAccessException exception) { throw new IllegalStateException("Cannot restore world buffer", exception); }
            }
        }
    }
}
