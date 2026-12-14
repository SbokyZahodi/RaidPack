package com.raidpack.compat.firstperson;

import com.raidpack.client.detector.DetectorFirstPersonAnimator;
import dev.tr7zw.firstperson.FirstPersonModelCore;
import dev.tr7zw.firstperson.versionless.mixinbase.ModelPartBase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Restores the off-hand arm and sleeve on the local first-person body while the detector scene draws
 * the main arm at the camera. FPM's scene policy hides both body arms, so without this pass looking
 * down amputates the off arm.
 */
public final class FirstPersonDetectorBodyBridge {
    private static Visibility pending;

    private FirstPersonDetectorBodyBridge() { }

    public static void install() {
        MinecraftForge.EVENT_BUS.register(FirstPersonDetectorBodyBridge.class);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void beforeModel(RenderLivingEvent.Pre<?, ?> event) {
        pending = null;
        var player = Minecraft.getInstance().player;
        if (!FirstPersonModelCore.isRenderingPlayer || player == null || event.getEntity() != player
                || (!DetectorFirstPersonAnimator.ownsHands(player)
                        && !com.raidpack.ai.client.ScannerFirstPersonAnimator.ownsHands(player))
                || !(event.getRenderer() instanceof PlayerRenderer renderer)) {
            return;
        }
        var model = renderer.getModel();
        // The scene draws the main arm at the camera; the body keeps the other one.
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        ModelPart arm = right ? model.leftArm : model.rightArm;
        ModelPart sleeve = right ? model.leftSleeve : model.rightSleeve;
        // Armor may already cover the skin, and the player's sleeve may be disabled.
        pending = new Visibility(renderer, player, right, arm.visible, sleeve.visible);
    }

    public static void apply(LivingEntityRenderer<?, ?> renderer, LivingEntity entity) {
        Visibility visibility = pending;
        if (visibility == null || renderer != visibility.renderer() || entity != visibility.entity()) return;
        pending = null;
        var model = visibility.renderer().getModel();
        show(visibility.right() ? model.leftArm : model.rightArm, visibility.arm());
        show(visibility.right() ? model.leftSleeve : model.rightSleeve, visibility.sleeve());
    }

    private static void show(ModelPart part, boolean visible) {
        ((ModelPartBase) (Object) part).showAgain();
        part.visible = visible;
    }

    private record Visibility(PlayerRenderer renderer, LivingEntity entity, boolean right,
            boolean arm, boolean sleeve) { }
}
