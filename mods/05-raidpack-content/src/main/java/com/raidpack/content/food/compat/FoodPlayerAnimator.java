package com.raidpack.content.food.compat;

import com.raidpack.content.food.FoodPresentation;
import com.raidpack.content.food.FoodUseMotion;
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
import java.util.Set;
import java.util.Collections;
import java.util.WeakHashMap;

/** Optional, arm-only third-person sequences for local and remote players. */
public final class FoodPlayerAnimator {
    private static final ResourceLocation ID = new ResourceLocation("raidpack", "food_use");
    private static final Map<String, KeyframeAnimation> POSES = new HashMap<>();
    private static final Set<AbstractClientPlayer> FADING = Collections.newSetFromMap(new WeakHashMap<>());

    private FoodPlayerAnimator() { }

    public static void register() {
        PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(ID, 89, player -> new ModifierLayer<IAnimation>());
        MinecraftForge.EVENT_BUS.register(FoodPlayerAnimator.class);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.level == null) return;
        for (AbstractClientPlayer player : mc.level.players()) {
            ModifierLayer<IAnimation> layer = layer(player);
            if (layer == null) continue;
            FoodPresentation food = player.isUsingItem() ? FoodPresentation.of(player.getUseItem()) : null;
            // Keep the timeline alive across camera changes; FPM's hand policy hides its duplicate arms.
            if (food == null) {
                if (layer.isActive() && FADING.add(player)) layer.replaceAnimationWithFade(
                        AbstractFadeModifier.standardFadeIn(5, Ease.INOUTSINE), null);
                continue;
            }
            FADING.remove(player);
            HumanoidArm arm = player.getUsedItemHand() == InteractionHand.MAIN_HAND
                    ? player.getMainArm() : player.getMainArm().getOpposite();
            boolean right = arm == HumanoidArm.RIGHT;
            boolean support = (player.getUsedItemHand() == InteractionHand.MAIN_HAND
                    ? player.getOffhandItem() : player.getMainHandItem()).isEmpty();
            String key = food.name() + right + support;
            KeyframeAnimation wanted = POSES.computeIfAbsent(key, ignored -> build(food, right, support));
            int elapsed = Math.max(0, food.ticks - player.getUseItemRemainingTicks());
            if (layer.getAnimation() instanceof KeyframeAnimationPlayer current
                    && current.getData() == wanted && current.isActive()
                    && Math.abs(current.getTick() - elapsed) < 4) continue;
            layer.replaceAnimationWithFade(AbstractFadeModifier.standardFadeIn(5, Ease.INOUTSINE),
                    new KeyframeAnimationPlayer(wanted, elapsed));
        }
    }

    @SuppressWarnings("unchecked")
    private static ModifierLayer<IAnimation> layer(AbstractClientPlayer player) {
        return (ModifierLayer<IAnimation>) PlayerAnimationAccess.getPlayerAssociatedData(player).get(ID);
    }

    private static KeyframeAnimation build(FoodPresentation food, boolean right, boolean support) {
        KeyframeAnimation.AnimationBuilder builder = new KeyframeAnimation.AnimationBuilder(AnimationFormat.SERVER);
        builder.beginTick = 0;
        builder.endTick = food.ticks;
        builder.stopTick = food.ticks + 5;
        builder.isLooped = false;
        KeyframeAnimation.StateCollection holding = right ? builder.rightArm : builder.leftArm;
        KeyframeAnimation.StateCollection helping = right ? builder.leftArm : builder.rightArm;
        holding.pitch.setEnabled(true);
        holding.yaw.setEnabled(true);
        holding.roll.setEnabled(true);
        builder.head.pitch.setEnabled(true);
        builder.head.yaw.setEnabled(true);
        builder.body.pitch.setEnabled(true);
        builder.body.yaw.setEnabled(true);
        if (support && food.usesHelper()) {
            helping.pitch.setEnabled(true);
            helping.roll.setEnabled(true);
        }
        // Authored smooth curves are sampled once per tick. Re-easing every tiny segment
        // would stop the arm at each generated key instead of following the continuous motion.
        for (int tick = 0; tick <= food.ticks; tick++) {
            var body = FoodUseMotion.body(food.motion, tick, food.ticks, right, support);
            holding.pitch.addKeyFrame(tick, body.holding().pitch(), Ease.LINEAR);
            holding.yaw.addKeyFrame(tick, body.holding().yaw(), Ease.LINEAR);
            holding.roll.addKeyFrame(tick, body.holding().roll(), Ease.LINEAR);
            builder.head.pitch.addKeyFrame(tick, body.head().pitch(), Ease.LINEAR);
            builder.head.yaw.addKeyFrame(tick, body.head().yaw(), Ease.LINEAR);
            builder.body.pitch.addKeyFrame(tick, body.torso().pitch(), Ease.LINEAR);
            builder.body.yaw.addKeyFrame(tick, body.torso().yaw(), Ease.LINEAR);
            if (support && food.usesHelper()) {
                helping.pitch.addKeyFrame(tick, body.helping().pitch(), Ease.LINEAR);
                helping.roll.addKeyFrame(tick, body.helping().roll(), Ease.LINEAR);
            }
        }
        return builder.build();
    }
}
