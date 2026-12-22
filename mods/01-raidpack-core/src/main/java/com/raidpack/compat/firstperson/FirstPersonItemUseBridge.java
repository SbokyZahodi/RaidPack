package com.raidpack.compat.firstperson;

import com.raidpack.client.food.FoodFirstPersonAnimator;
import com.raidpack.client.detector.DetectorFirstPersonAnimator;
import com.raidpack.client.tools.SledgehammerFirstPersonAnimator;
import com.raidpack.content.food.FoodPresentation;
import com.raidpack.medical.MedicalItem;
import com.raidpack.medical.client.MedicalFirstPersonAnimator;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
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
    private static final List<BooleanSupplier> BODY_SUPPRESSORS = new ArrayList<>();

    private FirstPersonItemUseBridge() { }

    /** Registers a scene that renders its own first-person arm; call once from client setup. */
    public static void registerScene(Predicate<LivingEntity> scene) {
        SCENES.add(Objects.requireNonNull(scene, "scene"));
    }

    /** Registers a first-person camera cutscene that temporarily shifts the camera away from the body. */
    public static void registerBodySuppressor(BooleanSupplier suppressor) {
        BODY_SUPPRESSORS.add(Objects.requireNonNull(suppressor, "suppressor"));
    }

    /** True when any registered first-person camera scene wants FPM's local body hidden. */
    public static boolean isBodySuppressed() {
        for (BooleanSupplier suppressor : BODY_SUPPRESSORS) {
            if (suppressor.getAsBoolean()) {
                return true;
            }
        }
        return false;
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

    /** True when a registered scene other than {@code excluded} claims the hands. */
    public static boolean sceneOwnsHandsExcluding(LivingEntity player, Predicate<LivingEntity> excluded) {
        for (Predicate<LivingEntity> scene : SCENES) {
            if (scene != excluded && scene.test(player)) {
                return true;
            }
        }
        return false;
    }

    public static boolean ownsHands(LivingEntity entity) {
        return ownsHandsExcluding(entity, null);
    }

    /** Same as {@link #ownsHands} while ignoring one scene that is asking about its own turn. */
    public static boolean ownsHandsExcluding(LivingEntity entity, Predicate<LivingEntity> excluded) {
        Minecraft minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (player == null || entity != player || minecraft.getCameraEntity() != player
                || !minecraft.options.getCameraType().isFirstPerson()) {
            return false;
        }
        if (com.raidpack.client.PlayerDeathClient.ownsHands(player)) {
            return true;
        }
        if (!player.isAlive()) {
            return false;
        }
        if (player.isUsingItem() && (player.getUseItem().getItem() instanceof MedicalItem
                || FoodPresentation.of(player.getUseItem()) != null)) {
            return true;
        }
        return sceneOwnsHandsExcluding(player, excluded)
                || com.raidpack.client.PdaDeviceScene.ownsHands(player)
                || com.raidpack.ai.corpse.client.SkinningClient.ownsHands(player)
                || DetectorFirstPersonAnimator.ownsHands(player)
                || com.raidpack.ai.client.ScannerFirstPersonAnimator.ownsHands(player)
                || SledgehammerFirstPersonAnimator.ownsHands(player)
                || MedicalFirstPersonAnimator.isReturningHands(player)
                || FoodFirstPersonAnimator.isReturningHands(player);
    }
}
