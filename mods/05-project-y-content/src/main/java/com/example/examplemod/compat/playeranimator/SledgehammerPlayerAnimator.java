package com.example.examplemod.compat.playeranimator;

import com.example.examplemod.compat.firstperson.FirstPersonAnimationMask;
import com.example.examplemod.content.ConstructionTools;
import com.example.examplemod.content.SledgehammerMotion;
import com.example.examplemod.client.tools.SledgehammerClientMotion;
import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.api.layered.modifier.AbstractFadeModifier;
import dev.kosmx.playerAnim.core.data.AnimationFormat;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.util.Ease;
import dev.kosmx.playerAnim.core.util.Vec3f;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Shared hammer clock, one striking arm and a small additive torso weight shift. */
public final class SledgehammerPlayerAnimator {
    private static final ResourceLocation ID = new ResourceLocation("examplemod", "sledgehammer_hold");
    private static final KeyframeAnimation[] HOLD = {hold(false), hold(true)};
    private SledgehammerPlayerAnimator() { }

    public static void register() {
        PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(ID, 88, player -> {
            ModifierLayer<IAnimation> layer = new ModifierLayer<>();
            layer.addModifierBefore(new FirstPersonAnimationMask(() -> player == Minecraft.getInstance().getCameraEntity()
                    && Minecraft.getInstance().options.getCameraType().isFirstPerson()));
            return layer;
        });
        MinecraftForge.EVENT_BUS.register(SledgehammerPlayerAnimator.class);
    }

    @SubscribeEvent
    @SuppressWarnings("unchecked")
    public static void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.level == null) return;
        for (AbstractClientPlayer player : mc.level.players()) {
            var layer = (ModifierLayer<IAnimation>) PlayerAnimationAccess.getPlayerAssociatedData(player).get(ID);
            if (layer == null) continue;
            boolean held = player.isAlive() && !player.isSpectator() && !player.isUsingItem()
                    && player.getInventory().getSelected().is(ConstructionTools.SLEDGEHAMMER.get());
            var wanted = HOLD[player.getMainArm() == HumanoidArm.RIGHT ? 1 : 0];
            if (held && (!(layer.getAnimation() instanceof KeyframeAnimationPlayer current) || current.getData() != wanted)) {
                layer.replaceAnimationWithFade(AbstractFadeModifier.standardFadeIn(4, Ease.INOUTSINE), animation(player));
            } else if (!held && layer.getAnimation() instanceof KeyframeAnimationPlayer) {
                layer.replaceAnimationWithFade(AbstractFadeModifier.standardFadeIn(4, Ease.INOUTSINE), null);
            }
        }
    }

    private static KeyframeAnimationPlayer animation(AbstractClientPlayer player) {
        return new KeyframeAnimationPlayer(HOLD[player.getMainArm() == HumanoidArm.RIGHT ? 1 : 0]) {
            @Override
            public Vec3f get3DTransform(String part, TransformType type, float delta, Vec3f original) {
                if (type != TransformType.ROTATION || !(part.equals("rightArm") || part.equals("leftArm") || part.equals("body"))) return original;
                boolean right = player.getMainArm() == HumanoidArm.RIGHT;
                var frame = SledgehammerClientMotion.frame(player, delta);
                var motion = SledgehammerMotion.body(frame.progress(), frame.lowered(), frame.gait(), player.walkAnimation.position(delta), right);
                if (part.equals("body")) return radians(motion.torso(), original);
                boolean holding = part.equals(right ? "rightArm" : "leftArm");
                if (!holding) return original;
                return radians(motion.holding(), new Vec3f(0, 0, 0));
            }
        };
    }

    private static Vec3f radians(SledgehammerMotion.Arm pose, Vec3f base) {
        float degrees = (float) (Math.PI / 180);
        return new Vec3f(base.getX() + pose.pitch() * degrees, base.getY() + pose.yaw() * degrees,
                base.getZ() + pose.roll() * degrees);
    }

    private static KeyframeAnimation hold(boolean right) {
        var builder = new KeyframeAnimation.AnimationBuilder(AnimationFormat.SERVER);
        for (var part : new KeyframeAnimation.StateCollection[]{builder.head, builder.body, builder.torso,
                builder.leftArm, builder.rightArm, builder.leftLeg, builder.rightLeg, builder.leftItem, builder.rightItem}) part.setEnabled(false);
        builder.beginTick = 0;
        builder.endTick = builder.stopTick = 80;
        builder.returnTick = 0;
        builder.isLooped = true;
        for (var arm : new KeyframeAnimation.StateCollection[]{right ? builder.rightArm : builder.leftArm}) {
            arm.pitch.setEnabled(true);
            arm.pitch.addKeyFrame(0, -1, Ease.LINEAR);
            arm.pitch.addKeyFrame(80, -1, Ease.LINEAR);
        }
        builder.body.pitch.setEnabled(true);
        builder.body.pitch.addKeyFrame(0, 0, Ease.LINEAR);
        builder.body.pitch.addKeyFrame(80, 0, Ease.LINEAR);
        return builder.build();
    }
}
