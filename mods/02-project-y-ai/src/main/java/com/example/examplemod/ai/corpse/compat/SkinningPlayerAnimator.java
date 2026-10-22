package com.example.examplemod.ai.corpse.compat;

import com.example.examplemod.ai.corpse.SkinningMotion;
import com.example.examplemod.ai.corpse.client.SkinningClient;
import com.example.examplemod.compat.firstperson.FirstPersonAnimationMask;
import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.core.data.AnimationFormat;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.util.Ease;
import dev.kosmx.playerAnim.core.util.Vec3f;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Priority 97 temporarily takes the arms above TaCZ 93–96; legs/head remain untouched. */
public final class SkinningPlayerAnimator {
    private static final ResourceLocation ID = new ResourceLocation("examplemod", "mutant_skinning");
    private static final KeyframeAnimation DATA = data();
    private SkinningPlayerAnimator() { }

    public static void register() {
        PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(ID, 97, player -> {
            ModifierLayer<IAnimation> layer = new ModifierLayer<>();
            layer.addModifierBefore(new FirstPersonAnimationMask(() -> player == Minecraft.getInstance().getCameraEntity()
                    && Minecraft.getInstance().options.getCameraType().isFirstPerson()));
            return layer;
        });
        MinecraftForge.EVENT_BUS.register(SkinningPlayerAnimator.class);
    }

    @SubscribeEvent
    @SuppressWarnings("unchecked")
    public static void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.level == null || mc.isPaused()) return;
        for (AbstractClientPlayer player : mc.level.players()) {
            var layer = (ModifierLayer<IAnimation>) PlayerAnimationAccess.getPlayerAssociatedData(player).get(ID);
            if (layer == null) continue;
            if (SkinningClient.ownsHands(player)) {
                if (layer.getAnimation() == null) layer.setAnimation(animation(player));
            } else if (layer.getAnimation() != null) layer.setAnimation(null);
        }
    }

    private static KeyframeAnimationPlayer animation(AbstractClientPlayer player) {
        return new KeyframeAnimationPlayer(DATA) {
            @Override public Vec3f get3DTransform(String part, TransformType type, float delta, Vec3f original) {
                var state = SkinningClient.state(player);
                if (state == null || type != TransformType.ROTATION) return original;
                float age = state.age(delta), weight = state.weight(delta), side = state.right ? 1 : -1;
                var pose = SkinningMotion.sample(age, state.right);
                float pitch, yaw, roll;
                if (part.equals(state.right ? "rightArm" : "leftArm")) {
                    pitch = -52 + pose.pitch()*.45F;
                    yaw = side*(-8 + (.42F-side*pose.x())*105);
                    roll = side*12 + pose.roll()*.35F;
                } else if (part.equals(state.right ? "leftArm" : "rightArm")) {
                    // Free hand stays clear of the cut, regardless of its actual held item.
                    pitch = -18; yaw = side*14; roll = -side*14;
                } else if (part.equals("body")) {
                    pitch = 5;
                    yaw = side*(-3 + (.42F-side*pose.x())*12);
                    roll = side*1.5F;
                    return add(original, pitch*weight, yaw*weight, roll*weight);
                } else return original;
                float degrees = (float) (Math.PI/180);
                return new Vec3f(mix(original.getX(), pitch*degrees, weight),
                        mix(original.getY(), yaw*degrees, weight), mix(original.getZ(), roll*degrees, weight));
            }
        };
    }
    private static float mix(float a, float b, float t) { return a+(b-a)*t; }
    private static Vec3f add(Vec3f base, float x, float y, float z) {
        float radians = (float) (Math.PI/180);
        return new Vec3f(base.getX()+x*radians, base.getY()+y*radians, base.getZ()+z*radians);
    }
    private static KeyframeAnimation data() {
        var builder = new KeyframeAnimation.AnimationBuilder(AnimationFormat.SERVER);
        for (var part : new KeyframeAnimation.StateCollection[]{builder.head, builder.body, builder.torso,
                builder.leftArm, builder.rightArm, builder.leftLeg, builder.rightLeg, builder.leftItem, builder.rightItem}) part.setEnabled(false);
        builder.beginTick = builder.returnTick = 0;
        builder.endTick = builder.stopTick = 80;
        builder.isLooped = true;
        for (var part : new KeyframeAnimation.StateCollection[]{builder.rightArm, builder.leftArm, builder.body}) {
            part.pitch.setEnabled(true); part.yaw.setEnabled(true); part.roll.setEnabled(true);
            part.pitch.addKeyFrame(0, 0, Ease.LINEAR); part.yaw.addKeyFrame(0, 0, Ease.LINEAR); part.roll.addKeyFrame(0, 0, Ease.LINEAR);
        }
        return builder.build();
    }
}
