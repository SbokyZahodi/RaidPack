package com.example.examplemod.compat.firstperson;

import com.example.examplemod.client.watch.WatchClient;
import dev.tr7zw.firstperson.FirstPersonModelCore;
import dev.tr7zw.firstperson.versionless.mixinbase.ModelPartBase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Hides only the left body arm while the watch scene owns the left hand.
 *
 * <p>First-person Model either hides both body arms or neither. During inspection the
 * left arm is replaced by the raised watch arm from the hand pass, while the right arm
 * and its held item keep their usual first-person body pose.</p>
 *
 * <p>Loaded reflectively from {@link FirstPersonModelSetup} only when First-person Model
 * is present, so this class must never be referenced from common code.</p>
 */
public final class FirstPersonWatchBodyBridge {
    private static boolean installed;
    private static ModelPart hiddenLeftArm;

    private FirstPersonWatchBodyBridge() { }

    public static void install() {
        if (!installed) {
            installed = true;
            MinecraftForge.EVENT_BUS.register(FirstPersonWatchBodyBridge.class);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderPlayer(RenderPlayerEvent.Pre event) {
        // Only FPM's dedicated first-person body pass is touched; third person keeps both arms.
        if (!FirstPersonModelCore.isRenderingPlayer || hiddenLeftArm != null) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || event.getEntity() != player || !WatchClient.ownsHands(player)) {
            return;
        }
        PlayerRenderer renderer = event.getRenderer();
        ModelPart leftArm = renderer.getModel().leftArm;
        ModelPartBase base = (ModelPartBase) (Object) leftArm;
        // FPM may already hide both arms for this pass; only the visible left arm needs removing.
        if (base.isHidden()) {
            return;
        }
        base.setHidden();
        hiddenLeftArm = leftArm;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderPlayerPost(RenderPlayerEvent.Post event) {
        ModelPart leftArm = hiddenLeftArm;
        hiddenLeftArm = null;
        if (leftArm != null) {
            ((ModelPartBase) (Object) leftArm).showAgain();
        }
    }
}
