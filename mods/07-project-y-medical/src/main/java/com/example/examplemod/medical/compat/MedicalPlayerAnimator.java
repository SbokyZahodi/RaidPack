package com.example.examplemod.medical.compat;

import com.example.examplemod.medical.MedicalItem;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.api.layered.modifier.AbstractFadeModifier;
import dev.kosmx.playerAnim.core.data.AnimationFormat;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.util.Ease;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Optional third-person treatment poses on top of playerAnimator.
 *
 * <p>Loaded reflectively from {@code MedicalClientSetup} only when the
 * {@code playeranimator} mod is present, so this class must never be
 * referenced from common code. The layer priority (90) sits below the TaCZ
 * gun layers (93-96), and only rotation channels of torso-adjacent parts
 * are enabled, so gun poses fall through untouched. The poses are built in
 * code to avoid shipping hand-authored keyframe JSON.</p>
 *
 * <p>The medkit pose raises both hands with the case in front of the torso
 * and performs slow press cycles; the bandage pose raises the injured
 * forearm and winds the working hand around it with a roll wave. Both keep
 * the hands away from the mouth, so treatment never reads as eating.</p>
 */
public final class MedicalPlayerAnimator {
    private static final ResourceLocation LAYER_ID =
            new ResourceLocation("examplemod", "medical_use");
    /** Below the TaCZ gun layers so reload/fire poses keep priority. */
    private static final int LAYER_PRIORITY = 90;
    private static final int FADE_TICKS = 8;
    /** 40-tick loop = 2s, four application cycles per loop. */
    private static final int LOOP_TICKS = 40;

    private static KeyframeAnimation medkitLoop;
    private static KeyframeAnimation bandageLoop;
    private static KeyframeAnimation injectionLoop;

    private MedicalPlayerAnimator() {
    }

    /** Registers the animation layer and the client tick watcher. */
    public static void register() {
        medkitLoop = buildMedkitLoop();
        bandageLoop = buildBandageLoop();
        injectionLoop = buildInjectionLoop();
        PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(
                LAYER_ID, LAYER_PRIORITY, player -> new ModifierLayer<IAnimation>());
        MinecraftForge.EVENT_BUS.register(MedicalPlayerAnimator.class);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        // minecraft.player is statically LocalPlayer (which extends
        // AbstractClientPlayer), so a plain null check is enough.
        if (minecraft.player == null) {
            return;
        }
        AbstractClientPlayer player = minecraft.player;
        // First person shows the dedicated first-person item animation; the
        // body pose below is third-person only, mirroring the TaCZ approach.
        if (minecraft.options.getCameraType().isFirstPerson()) {
            stop(player);
            return;
        }
        if (player.isUsingItem() && player.getUseItem().getItem() instanceof MedicalItem medical) {
            String key = medical.animationKey();
            KeyframeAnimation wanted = "bandage".equals(key) ? bandageLoop
                    : "medcocktail".equals(key) ? injectionLoop : medkitLoop;
            play(player, wanted);
        } else {
            stop(player);
        }
    }

    @SuppressWarnings("unchecked")
    private static ModifierLayer<IAnimation> layer(AbstractClientPlayer player) {
        return (ModifierLayer<IAnimation>) PlayerAnimationAccess
                .getPlayerAssociatedData(player).get(LAYER_ID);
    }

    private static void play(AbstractClientPlayer player, KeyframeAnimation wanted) {
        ModifierLayer<IAnimation> modifier = layer(player);
        if (modifier == null) {
            return;
        }
        IAnimation current = modifier.getAnimation();
        if (current instanceof KeyframeAnimationPlayer playerAnim
                && playerAnim.getData() == wanted
                && current.isActive()) {
            return;
        }
        modifier.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(FADE_TICKS, Ease.INOUTSINE),
                new KeyframeAnimationPlayer(wanted));
    }

    private static void stop(AbstractClientPlayer player) {
        ModifierLayer<IAnimation> modifier = layer(player);
        if (modifier != null && modifier.isActive()) {
            modifier.replaceAnimationWithFade(
                    AbstractFadeModifier.standardFadeIn(FADE_TICKS, Ease.INOUTSINE), null);
        }
    }

    private static KeyframeAnimation.AnimationBuilder baseBuilder() {
        KeyframeAnimation.AnimationBuilder builder =
                new KeyframeAnimation.AnimationBuilder(AnimationFormat.SERVER);
        builder.beginTick = 0;
        builder.endTick = LOOP_TICKS;
        builder.stopTick = LOOP_TICKS;
        builder.returnTick = 0;
        builder.isLooped = true;
        return builder;
    }

    private static void pose(KeyframeAnimation.StateCollection.State channel,
                             float... keys) {
        // keys = tick,value pairs; the last pair must be at LOOP_TICKS so the
        // loop point matches.
        channel.setEnabled(true);
        for (int i = 0; i + 1 < keys.length; i += 2) {
            channel.addKeyFrame((int) keys[i], keys[i + 1], Ease.INOUTSINE);
        }
    }

    /**
     * Both hands hold the medkit case against the torso; the torso leans in,
     * the head watches the wound, and the arms perform two slow press
     * cycles per loop. Rotations are radians.
     */
    private static KeyframeAnimation buildMedkitLoop() {
        KeyframeAnimation.AnimationBuilder builder = baseBuilder();
        pose(builder.body.pitch, 0, 0.06F, 20, 0.10F, LOOP_TICKS, 0.06F);
        pose(builder.head.pitch, 0, 0.32F, 20, 0.40F, LOOP_TICKS, 0.32F);
        // Working arm: holds the case and presses it against the body.
        pose(builder.rightArm.pitch, 0, -1.00F, 10, -1.14F, 20, -0.98F, 30, -1.14F, LOOP_TICKS, -1.00F);
        pose(builder.rightArm.roll, 0, 0.05F, 20, 0.10F, LOOP_TICKS, 0.05F);
        // Off arm steadies the case from the other side.
        pose(builder.leftArm.pitch, 0, -0.84F, 10, -0.92F, 20, -0.82F, 30, -0.92F, LOOP_TICKS, -0.84F);
        pose(builder.leftArm.roll, 0, -0.05F, 20, -0.10F, LOOP_TICKS, -0.05F);
        return builder.build();
    }

    /**
     * Left forearm raised in front of the chest (the "wound"), right hand
     * reaching up and winding around it twice per loop with a roll wave.
     */
    private static KeyframeAnimation buildBandageLoop() {
        KeyframeAnimation.AnimationBuilder builder = baseBuilder();
        pose(builder.body.pitch, 0, 0.08F, 20, 0.12F, LOOP_TICKS, 0.08F);
        pose(builder.head.pitch, 0, 0.28F, 20, 0.36F, LOOP_TICKS, 0.28F);
        // Injured arm held steady in front of the body.
        pose(builder.leftArm.pitch, 0, -1.58F, 20, -1.66F, LOOP_TICKS, -1.58F);
        pose(builder.leftArm.roll, 0, 0.12F, LOOP_TICKS, 0.12F);
        // Working hand winds the gauze around the raised forearm.
        pose(builder.rightArm.pitch, 0, -1.08F, 10, -1.24F, 20, -1.06F, 30, -1.24F, LOOP_TICKS, -1.08F);
        pose(builder.rightArm.roll,
                0, 0.0F, 5, 0.22F, 10, 0.0F, 15, -0.22F,
                20, 0.0F, 25, 0.22F, 30, 0.0F, 35, -0.22F, LOOP_TICKS, 0.0F);
        return builder.build();
    }

    /**
     * Left forearm held across the chest with the inner wrist facing up;
     * the right ampoule hand reaches across and jabs that wrist twice per
     * loop, matching the first-person injection scene.
     */
    private static KeyframeAnimation buildInjectionLoop() {
        KeyframeAnimation.AnimationBuilder builder = baseBuilder();
        pose(builder.body.pitch, 0, 0.12F, 20, 0.16F, LOOP_TICKS, 0.12F);
        pose(builder.head.pitch, 0, 0.46F, 20, 0.54F, LOOP_TICKS, 0.46F);
        pose(builder.leftArm.pitch, 0, -1.38F, 20, -1.46F, LOOP_TICKS, -1.38F);
        pose(builder.leftArm.yaw, 0, 0.48F, LOOP_TICKS, 0.48F);
        pose(builder.leftArm.roll, 0, 0.72F, LOOP_TICKS, 0.72F);
        pose(builder.rightArm.pitch, 0, -1.18F, 6, -1.44F, 12, -1.16F,
                18, -1.44F, 24, -1.16F, 32, -1.28F, LOOP_TICKS, -1.18F);
        pose(builder.rightArm.yaw, 0, -0.58F, 6, -0.68F, 12, -0.52F,
                18, -0.68F, 24, -0.52F, LOOP_TICKS, -0.58F);
        pose(builder.rightArm.roll, 0, 0.32F, 20, 0.40F, LOOP_TICKS, 0.32F);
        return builder.build();
    }
}
