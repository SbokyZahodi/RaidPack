package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Runs clientside world-space post passes after Oculus has composed the frame
 * and before the hand pass clears world depth. Forge's AFTER_LEVEL fires inside
 * the shader-pack pipeline, so late anomaly effects must not draw there.
 */
public final class CompletedWorldRender {
    @FunctionalInterface
    public interface Listener {
        void render(Minecraft mc, float partialTick, PoseStack worldPose, Matrix4f worldProjection);
    }

    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private CompletedWorldRender() { }

    public static void register(Listener listener) {
        if (listener != null && !LISTENERS.contains(listener)) {
            LISTENERS.add(listener);
        }
    }

    public static void dispatch(Minecraft mc, float partialTick, PoseStack worldPose, Matrix4f worldProjection) {
        if (mc == null || worldPose == null || worldProjection == null) return;
        for (Listener listener : LISTENERS) {
            try {
                listener.render(mc, partialTick, worldPose, worldProjection);
            } catch (RuntimeException exception) {
                ExampleMod.LOGGER.error("Completed-world render listener failed", exception);
            }
        }
    }
}
