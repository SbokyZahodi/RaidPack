package com.example.examplemod.medical.compat;

import com.example.examplemod.medical.MedicalItem;
import com.example.examplemod.medical.CaffeineUseSequence;
import com.example.examplemod.medical.MedicalBalance;
import com.example.examplemod.medical.MedkitUseSequence;
import com.example.examplemod.medical.MedCocktailUseSequence;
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
 * <p>The medkit pose opens the case and brings a loose tablet to the mouth;
 * the cocktail pose raises the target wrist and works the syringe arm.</p>
 */
public final class MedicalPlayerAnimator {
    private static final ResourceLocation LAYER_ID =
            new ResourceLocation("examplemod", "medical_use");
    /** Below the TaCZ gun layers so reload/fire poses keep priority. */
    private static final int LAYER_PRIORITY = 90;
    private static final int FADE_TICKS = 8;
    /** Default builder tick range; a concrete sequence overrides the end tick. */
    private static final int LOOP_TICKS = 40;

    private static final Map<Integer, KeyframeAnimation> MEDKIT_SEQUENCES = new HashMap<>();
    private static KeyframeAnimation injectionSequence;
    private static KeyframeAnimation injectionLeftSequence;
    private static KeyframeAnimation tabletsSequence;
    private static KeyframeAnimation tabletsLeftSequence;

    private MedicalPlayerAnimator() {
    }

    /** Registers the animation layer and the client tick watcher. */
    public static void register() {
        injectionSequence = buildInjectionSequence(false);
        injectionLeftSequence = buildInjectionSequence(true);
        tabletsSequence = buildTabletsSequence(false);
        tabletsLeftSequence = buildTabletsSequence(true);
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
            if ("tablets".equals(key)) {
                play(player, usingArm == HumanoidArm.RIGHT ? tabletsSequence : tabletsLeftSequence,
                        player.getUseItem().getUseDuration() - player.getUseItemRemainingTicks());
                return;
            }
            if ("medcocktail".equals(key)) {
                play(player, usingArm == HumanoidArm.RIGHT ? injectionSequence : injectionLeftSequence,
                        player.getUseItem().getUseDuration() - player.getUseItemRemainingTicks());
                return;
            }
            stop(player);
        } else {
            stop(player);
        }
    }

    @SuppressWarnings("unchecked")
    private static ModifierLayer<IAnimation> layer(AbstractClientPlayer player) {
        return (ModifierLayer<IAnimation>) PlayerAnimationAccess
                .getPlayerAssociatedData(player).get(LAYER_ID);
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
        int fadeTicks = wanted == injectionSequence || wanted == injectionLeftSequence ? 3 : FADE_TICKS;
        modifier.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(fadeTicks, Ease.INOUTSINE),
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
            float oral = frame.lift() * (1.0F - frame.returnHand());
            float opened = frame.open() + frame.close();
            float degrees = (float) Math.PI / 180.0F;
            float casePitch = (frame.kitRotation().x() - MedkitUseSequence.KIT_PITCH) * degrees;
            float caseRoll = (frame.kitRotation().z() + 5.0F) * degrees;
            treatmentFrame(builder.body.pitch, tick, (.08F + casePitch * .12F) * hold - oral * .025F);
            treatmentFrame(builder.body.yaw, tick, side * caseRoll * .25F * hold);
            treatmentFrame(builder.head.pitch, tick, (.28F + frame.extract() * .08F) * hold
                    - oral * (.28F + frame.swallow() * .13F));
            treatmentFrame(builder.head.yaw, tick, side * (.04F * frame.reach() - .03F * oral) * hold);
            treatmentFrame(caseArm.pitch, tick, -.25F - hold * .87F + frame.extract() * .06F * hold + casePitch * hold);
            treatmentFrame(caseArm.yaw, tick, side * (-.35F - frame.extract() * .08F + caseRoll * .3F) * hold);
            treatmentFrame(caseArm.roll, tick, side * (.15F + caseRoll) * hold);
            float armPitch = -1.05F * opened - .10F * frame.reach() - .10F * frame.extract();
            treatmentFrame(workingArm.pitch, tick, -.25F + (armPitch + (-2.25F - armPitch) * oral) * hold);
            float armYaw = .55F * opened - .25F * frame.extract();
            treatmentFrame(workingArm.yaw, tick, side * (armYaw + (.08F - armYaw) * oral) * hold);
            float armRoll = -.25F * opened + .10F * frame.extract();
            treatmentFrame(workingArm.roll, tick, side * (armRoll + (-.15F - armRoll) * oral) * hold);
        }
        return builder.build();
    }

    private static void treatmentFrame(KeyframeAnimation.StateCollection.State channel, int tick, float value) {
        channel.setEnabled(true);
        channel.addKeyFrame(tick, value, Ease.LINEAR);
    }

    /** One mirrored application, synchronized with the first-person needle and plunger stages. */
    private static KeyframeAnimation buildInjectionSequence(boolean leftHanded) {
        KeyframeAnimation.AnimationBuilder builder = baseBuilder();
        int duration = MedicalBalance.MED_COCKTAIL_USE_TICKS;
        builder.endTick = duration;
        builder.stopTick = duration + 1;
        builder.isLooped = false;
        var targetArm = leftHanded ? builder.rightArm : builder.leftArm;
        var syringeArm = leftHanded ? builder.leftArm : builder.rightArm;
        float side = leftHanded ? -1 : 1;
        float degrees = (float) Math.PI / 180.0F;
        for (int tick = 0; tick <= duration; tick++) {
            MedCocktailUseSequence.Pose frame = MedCocktailUseSequence.at(tick / (float) duration);
            float hold = frame.draw() * (1.0F - frame.lower());
            float needleIn = frame.insert() * (1.0F - frame.withdraw());
            float wristTilt = (frame.targetRotation().z() + 65.0F) * degrees;
            float gripTilt = (frame.handRotation().z() - 32.0F) * degrees;
            treatmentFrame(builder.body.pitch, tick, (.10F + needleIn * .025F) * hold);
            treatmentFrame(builder.body.yaw, tick, side * (.035F * frame.align() + wristTilt * .15F) * hold);
            treatmentFrame(builder.head.pitch, tick, (.30F + frame.align() * .14F - frame.withdraw() * .08F) * hold);
            treatmentFrame(builder.head.yaw, tick, -side * .08F * hold);
            treatmentFrame(targetArm.pitch, tick, -.25F - 1.18F * hold);
            treatmentFrame(targetArm.yaw, tick, side * .46F * hold);
            treatmentFrame(targetArm.roll, tick, side * (.65F - wristTilt) * hold);
            treatmentFrame(syringeArm.pitch, tick, -.25F + (-.72F - frame.align() * .20F
                    - needleIn * .12F + frame.withdraw() * .18F) * hold);
            treatmentFrame(syringeArm.yaw, tick, side * (-.26F - frame.align() * .30F
                    + frame.withdraw() * .16F) * hold);
            treatmentFrame(syringeArm.roll, tick, side * (.22F + gripTilt) * hold);
        }
        return builder.build();
    }

    /** Sample the same single action as first person, including regrips and the empty-hand return. */
    private static KeyframeAnimation buildTabletsSequence(boolean leftHanded) {
        KeyframeAnimation.AnimationBuilder builder = baseBuilder();
        int duration = MedicalBalance.CAFFEINE_USE_TICKS;
        builder.endTick = duration;
        builder.stopTick = duration + 1;
        builder.isLooped = false;
        var packArm = leftHanded ? builder.leftArm : builder.rightArm;
        var palmArm = leftHanded ? builder.rightArm : builder.leftArm;
        float side = leftHanded ? -1.0F : 1.0F;
        float degrees = (float) Math.PI / 180.0F;
        for (int tick = 0; tick <= duration; tick++) {
            float progress = tick / (float) duration;
            CaffeineUseSequence.Pose frame = CaffeineUseSequence.at(progress);
            float bring = Math.min(progress / .16F, 1.0F);
            bring = bring * bring * (3.0F - 2.0F * bring);
            float hold = bring * (1.0F - frame.lower());
            float oral = frame.lift() * (1.0F - frame.returnHand());
            float withdraw = Math.max(0, Math.min(1, (frame.pack().x() - .10F) / .30F));
            float gripRoll = (frame.packHandRotation().z() - 22.0F) * degrees;
            treatmentFrame(builder.body.pitch, tick, (.08F + frame.press() * .025F) * hold - oral * .025F);
            treatmentFrame(builder.body.yaw, tick, side * gripRoll * .20F * hold);
            treatmentFrame(builder.head.pitch, tick, (.22F + frame.press() * .06F) * hold
                    - oral * (.24F + frame.swallow() * .14F));
            treatmentFrame(builder.head.yaw, tick, side * (.04F * frame.turn() - oral * .05F) * hold);
            treatmentFrame(packArm.pitch, tick, -.25F + (-1.12F - frame.press() * .12F
                    + withdraw * .58F + frame.packHandRotation().x() * degrees * .3F) * hold);
            treatmentFrame(packArm.yaw, tick, side * (-.54F + withdraw * .36F) * hold);
            treatmentFrame(packArm.roll, tick, side * (.12F + gripRoll) * hold);
            treatmentFrame(palmArm.pitch, tick, -.25F + (-1.05F - oral * 1.12F
                    - frame.swallow() * (1.0F - frame.returnHand()) * .13F) * hold);
            treatmentFrame(palmArm.yaw, tick, side * (.44F - oral * .35F) * hold);
            treatmentFrame(palmArm.roll, tick, side * (-.32F + oral * .18F
                    + (frame.palmRotation().z() + 48.0F) * degrees * .12F) * hold);
        }
        return builder.build();
    }
}
