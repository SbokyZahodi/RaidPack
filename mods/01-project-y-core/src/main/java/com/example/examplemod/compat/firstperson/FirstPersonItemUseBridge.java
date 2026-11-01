package com.example.examplemod.compat.firstperson;

import com.example.examplemod.client.food.FoodFirstPersonAnimator;
import com.example.examplemod.client.detector.DetectorFirstPersonAnimator;
import com.example.examplemod.client.tools.SledgehammerFirstPersonAnimator;
import com.example.examplemod.content.food.FoodPresentation;
import com.example.examplemod.medical.MedicalItem;
import com.example.examplemod.medical.client.MedicalFirstPersonAnimator;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * FPM hand policy for the dedicated item-use scenes; no optional-mod types are referenced.
 *
 * <p>Core cannot link against scene classes that live in content modules, so a content
 * module registers its own policy through {@link #registerScene} during client setup.
 * Every registered scene makes FPM hide its body arms and held items, which is what
 * keeps a scene's own first-person arm from being duplicated by the player model.</p>
 */
public final class FirstPersonItemUseBridge {
    private static final List<Predicate<LivingEntity>> SCENES = new ArrayList<>();

    private FirstPersonItemUseBridge() { }

    /** Registers a scene that renders its own first-person arm; call once from client setup. */
    public static void registerScene(Predicate<LivingEntity> scene) {
        SCENES.add(Objects.requireNonNull(scene, "scene"));
    }

    /** True when a registered content scene claims the hands for the local player. */
    public static boolean sceneOwnsHands(LivingEntity player) {
        for (Predicate<LivingEntity> scene : SCENES) {
            if (scene.test(player)) {
                return true;
            }
        }
        return false;
    }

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
        return sceneOwnsHands(player)
                || com.example.examplemod.client.PdaDeviceScene.ownsHands(player)
                || com.example.examplemod.ai.corpse.client.SkinningClient.ownsHands(player)
                || DetectorFirstPersonAnimator.ownsHands(player)
                || SledgehammerFirstPersonAnimator.ownsHands(player)
                || MedicalFirstPersonAnimator.isReturningHands(player)
                || FoodFirstPersonAnimator.isReturningHands(player);
    }
}
