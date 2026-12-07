package com.example.examplemod.compat.firstperson;

import com.example.examplemod.ai.corpse.client.SkinningClient;
import com.example.examplemod.client.watch.WatchClient;
import dev.tr7zw.firstperson.FirstPersonModelCore;
import dev.tr7zw.firstperson.versionless.mixinbase.ModelPartBase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Keeps the lowered right arm and its sleeve on the local first-person body. */
public final class FirstPersonWatchBodyBridge {
    private static Visibility pending;

    private FirstPersonWatchBodyBridge() { }

    public static void install() {
        MinecraftForge.EVENT_BUS.register(FirstPersonWatchBodyBridge.class);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void beforeModel(RenderLivingEvent.Pre<?, ?> event) {
        pending = null;
        var player = Minecraft.getInstance().player;
        if (!FirstPersonModelCore.isRenderingPlayer || player == null || event.getEntity() != player
                || !WatchClient.ownsHands(player) || SkinningClient.ownsHands(player)
                || !WatchClient.frame(player, event.getPartialTick()).showsRightBodyArm()
                || !(event.getRenderer() instanceof PlayerRenderer renderer)) {
            return;
        }
        var model = renderer.getModel();
        // Armor may already cover the skin, and the player's sleeve may be disabled.
        pending = new Visibility(renderer, player, model.rightArm.visible, model.rightSleeve.visible);
    }

    public static void apply(LivingEntityRenderer<?, ?> renderer, LivingEntity entity) {
        Visibility visibility = pending;
        if (visibility == null || renderer != visibility.renderer() || entity != visibility.entity()) return;
        pending = null;
        var model = visibility.renderer().getModel();
        show(model.rightArm, visibility.arm());
        show(model.rightSleeve, visibility.sleeve());
        model.rightArm.xRot = 0;
        model.rightArm.yRot = 0;
        model.rightArm.zRot = 0;
        model.rightSleeve.copyFrom(model.rightArm);
    }

    private static void show(ModelPart part, boolean visible) {
        ((ModelPartBase) (Object) part).showAgain();
        part.visible = visible;
    }

    private record Visibility(PlayerRenderer renderer, LivingEntity entity, boolean arm, boolean sleeve) { }
}
