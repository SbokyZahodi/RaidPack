package com.example.examplemod.compat.firstperson;

import com.example.examplemod.client.food.FoodFirstPersonAnimator;
import com.example.examplemod.client.detector.DetectorFirstPersonAnimator;
import com.example.examplemod.client.tools.SledgehammerFirstPersonAnimator;
import com.example.examplemod.content.food.FoodPresentation;
import com.example.examplemod.medical.MedicalItem;
import com.example.examplemod.medical.client.MedicalFirstPersonAnimator;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;

/** FPM hand policy for the dedicated item-use scenes; no optional-mod types are referenced. */
public final class FirstPersonItemUseBridge {
    private FirstPersonItemUseBridge() { }

    public static boolean ownsHands(LivingEntity entity) {
        Minecraft minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (player == null || entity != player || minecraft.getCameraEntity() != player
                || !player.isAlive() || !minecraft.options.getCameraType().isFirstPerson()) {
            return false;
        }
        if (player.isUsingItem() && (player.getUseItem().getItem() instanceof MedicalItem
                || FoodPresentation.of(player.getUseItem()) != null)) {
            return true;
        }
        return com.example.examplemod.client.PdaDeviceScene.ownsHands(player)
                || com.example.examplemod.ai.corpse.client.SkinningClient.ownsHands(player)
                || DetectorFirstPersonAnimator.ownsHands(player)
                || SledgehammerFirstPersonAnimator.ownsHands(player)
                || MedicalFirstPersonAnimator.isReturningHands(player)
                || FoodFirstPersonAnimator.isReturningHands(player);
    }
}
