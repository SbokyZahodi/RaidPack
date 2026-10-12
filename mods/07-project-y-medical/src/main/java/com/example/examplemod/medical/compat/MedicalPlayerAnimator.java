package com.example.examplemod.medical.compat;

import com.example.examplemod.medical.MedicalItem;
import com.example.examplemod.medical.MedkitUseSequence;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import java.util.HashMap;
import java.util.Map;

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
 * <p>The medkit pose opens the case, extracts a dressing and compresses
 * the opposite wrist; the bandage pose raises the injured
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

    private static final Map<Integer, KeyframeAnimation> MEDKIT_SEQUENCES = new HashMap<>();
    private static KeyframeAnimation bandageLoop;
    private static KeyframeAnimation injectionLoop;
    private static KeyframeAnimation tabletsLoop;
    private static KeyframeAnimation tabletsLeftLoop;

    private MedicalPlayerAnimator() {
    }

    /** Registers the animation layer and the client tick watcher. */
    public static void register() {
        bandageLoop = buildBandageLoop();
        injectionLoop = buildInjectionLoop();
        tabletsLoop = buildTabletsLoop(false);
        tabletsLeftLoop = buildTabletsLoop(true);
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
            HumanoidArm usingArm = player.getUsedItemHand() == InteractionHand.MAIN_HAND
                    ? player.getMainArm() : player.getMainArm().getOpposite();
            if ("medkit".equals(key)) {
                int duration = player.getUseItem().getUseDuration();
                boolean leftHanded = usingArm == HumanoidArm.LEFT;
                KeyframeAnimation sequence = MEDKIT_SEQUENCES.computeIfAbsent(duration * 2 + (leftHanded ? 1 : 0),
                        ignored -> buildMedkitSequence(duration, leftHanded));
                play(player, sequence, duration - player.getUseItemRemainingTicks());
                return;
            }
            KeyframeAnimation wanted = "bandage".equals(key) ? bandageLoop
                    : "medcocktail".equals(key) ? injectionLoop
                    : "tablets".equals(key)
                    ? (usingArm == HumanoidArm.RIGHT ? tabletsLoop : tabletsLeftLoop) : null;
            if (wanted == null) {
                stop(player);
                return;
            }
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
        play(player, wanted, 0);
    }

    private static void play(AbstractClientPlayer player, KeyframeAnimation wanted, int elapsed) {
        ModifierLayer<IAnimation> modifier = layer(player);
        if (modifier == null) {
            return;
        }
        IAnimation current = modifier.getAnimation();
        if (current instanceof KeyframeAnimationPlayer playerAnim
                && playerAnim.getData() == wanted
                && (wanted.isInfinite || playerAnim.getTick() <= elapsed + 2)
                && current.isActive()) {
            return;
        }
        modifier.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(FADE_TICKS, Ease.INOUTSINE),
                new KeyframeAnimationPlayer(wanted, elapsed));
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
     * One complete treatment, stretched to each kit's actual use duration.
     * Case and working arm swap for left-handed/off-hand use. Rotations are radians.
     */
    private static KeyframeAnimation buildMedkitSequence(int duration, boolean leftHanded) {
        KeyframeAnimation.AnimationBuilder builder = baseBuilder();
        builder.endTick = duration;
        builder.stopTick = duration + 1;
        builder.isLooped = false;
        var caseArm = leftHanded ? builder.leftArm : builder.rightArm;
        var workingArm = leftHanded ? builder.rightArm : builder.leftArm;
        float side = leftHanded ? -1.0F : 1.0F;
        for (int tick = 0; tick <= duration; tick++) {
            float progress = tick / (float) duration;
            MedkitUseSequence.Pose frame = MedkitUseSequence.at(progress);
            float bring = Math.min(progress / .12F, 1.0F);
            bring = bring * bring * (3.0F - 2.0F * bring);
            float hold = bring * (1.0F - frame.lower());
            float treat = frame.treat() * (1.0F - frame.close());
            float opened = frame.open() + frame.close();
            treatmentFrame(builder.body.pitch, tick, (.08F + treat * .06F) * hold);
            treatmentFrame(builder.head.pitch, tick, (.32F + frame.extract() * .10F) * hold);
            treatmentFrame(caseArm.pitch, tick, -.25F - hold * .87F + treat * .24F);
            treatmentFrame(caseArm.yaw, tick, side * (-.35F - treat * .13F) * hold);
            treatmentFrame(caseArm.roll, tick, side * (.15F + treat * .13F) * hold);
            treatmentFrame(workingArm.pitch, tick, -.25F - bring * .65F - opened * .50F
                    + frame.reach() * .10F - frame.extract() * .40F + frame.treat() * .34F
                    - frame.press() * .12F - frame.close() * .04F + frame.lower() * 1.15F);
            treatmentFrame(workingArm.yaw, tick, side * (.62F * opened - .37F * frame.extract()
                    + .50F * frame.treat() - .13F * frame.close()) * (1.0F - frame.lower()));
            treatmentFrame(workingArm.roll, tick, side * (-.28F * opened + .16F * frame.extract()
                    - .33F * frame.treat() + .17F * frame.close()) * (1.0F - frame.lower()));
        }
        return builder.build();
    }

    private static void treatmentFrame(KeyframeAnimation.StateCollection.State channel, int tick, float value) {
        channel.setEnabled(true);
        channel.addKeyFrame(tick, value, Ease.LINEAR);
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

    /** Pack hand presses over the other palm; only the receiving hand rises to the mouth. */
    private static KeyframeAnimation buildTabletsLoop(boolean leftHanded) {
        KeyframeAnimation.AnimationBuilder builder = baseBuilder();
        var packArm = leftHanded ? builder.leftArm : builder.rightArm;
        var palmArm = leftHanded ? builder.rightArm : builder.leftArm;
        float side = leftHanded ? -1.0F : 1.0F;
        pose(builder.head.pitch, 0, 0.05F, 12, 0.25F, 20, 0.05F, 28, -0.14F, 33, -0.14F, LOOP_TICKS, 0.05F);
        pose(packArm.pitch, 0, -0.70F, 7, -1.45F, 12, -1.60F, 17, -1.45F,
                24, -0.80F, LOOP_TICKS, -0.70F);
        pose(packArm.yaw, 0, 0.0F, 7, -0.60F * side, 17, -0.60F * side, 24, 0.0F, LOOP_TICKS, 0.0F);
        pose(packArm.roll, 0, 0.0F, 8, 0.25F * side, 17, 0.25F * side, 24, 0.0F, LOOP_TICKS, 0.0F);
        pose(palmArm.pitch, 0, -0.70F, 7, -1.30F, 18, -1.30F, 28, -2.35F,
                32, -2.60F, 34, -2.30F, LOOP_TICKS, -0.70F);
        pose(palmArm.yaw, 0, 0.0F, 7, 0.50F * side, 18, 0.50F * side,
                28, 0.30F * side, 34, 0.30F * side, LOOP_TICKS, 0.0F);
        pose(palmArm.roll, 0, 0.0F, 7, -0.40F * side, 18, -0.40F * side, 28, -0.12F * side,
                32, 0.10F * side, 34, -0.12F * side, LOOP_TICKS, 0.0F);
        return builder.build();
    }
}
