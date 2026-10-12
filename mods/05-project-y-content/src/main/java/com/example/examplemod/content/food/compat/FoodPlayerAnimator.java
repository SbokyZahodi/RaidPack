package com.example.examplemod.content.food.compat;

import com.example.examplemod.content.food.FoodPresentation;
import com.example.examplemod.content.food.FoodUseMotion;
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
    private static final ResourceLocation ID = new ResourceLocation("examplemod", "food_use");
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
            if (food == null || (player == mc.player && mc.options.getCameraType().isFirstPerson())) {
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
        holding.roll.setEnabled(true);
        if (support && (food == FoodPresentation.STEW || food == FoodPresentation.ENERGY)) {
            helping.pitch.setEnabled(true);
            helping.roll.setEnabled(true);
        }
        float side = right ? 1 : -1;
        for (int tick = 0; tick <= food.ticks; tick += 2) {
            float t = tick / (float) food.ticks;
            float rise = FoodUseMotion.smooth(tick / 8F) * (1 - FoodUseMotion.finish(t));
            float mouth = food == FoodPresentation.ENERGY
                    ? FoodUseMotion.window(t, .32F, .45F, .76F, .87F) : FoodUseMotion.mouth(t);
            float lift = food == FoodPresentation.STEW && support ? 0 : mouth * .7F;
            holding.pitch.addKeyFrame(tick, (-1.0F - lift) * rise, Ease.INOUTSINE);
            holding.roll.addKeyFrame(tick, side * .12F * rise, Ease.INOUTSINE);
            if (support && food == FoodPresentation.STEW) {
                helping.pitch.addKeyFrame(tick, (-.9F - mouth * .8F) * rise, Ease.INOUTSINE);
                helping.roll.addKeyFrame(tick, -side * .30F * rise, Ease.INOUTSINE);
            } else if (support && food == FoodPresentation.ENERGY) {
                float reach = FoodUseMotion.window(t, .07F, .14F, .24F, .35F);
                helping.pitch.addKeyFrame(tick, -1.3F * reach, Ease.INOUTSINE);
                helping.roll.addKeyFrame(tick, -side * .32F * reach, Ease.INOUTSINE);
            }
        }
        return builder.build();
    }
}
