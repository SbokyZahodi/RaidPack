package com.example.examplemod.compat.playeranimator;

import com.example.examplemod.client.watch.WatchClient;
import com.example.examplemod.compat.firstperson.FirstPersonAnimationMask;
import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.core.util.Vec3f;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;

/** Read-only third-person projection of the same fixed-tick action, including remote players. */
public final class WatchPlayerAnimator implements IAnimation {
    private final AbstractClientPlayer player;
    private WatchPlayerAnimator(AbstractClientPlayer player) { this.player = player; }

    public static void register() {
        // TaCZ owns 93..96; the watch temporarily overrides the left arm only, and no other body channels.
        PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(new ResourceLocation("examplemod", "watch_inspect"),
                97, player -> {
                    ModifierLayer<IAnimation> layer = new ModifierLayer<>(new WatchPlayerAnimator(player));
                    layer.addModifierBefore(new FirstPersonAnimationMask(() -> {
                        Minecraft mc = Minecraft.getInstance();
                        return player == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson();
                    }));
                    return layer;
                });
    }

    @Override public boolean isActive() { return player.isAlive() && WatchClient.frame(player, 1).amount() > 0; }
    @Override public void setupAnim(float partial) { }

    @Override
    public Vec3f get3DTransform(String part, TransformType type, float partial, Vec3f original) {
        if (type != TransformType.ROTATION) return original;
        var frame = WatchClient.frame(player, partial);
        if ("leftArm".equals(part)) {
            float lift = frame.wrist();
            float pitch = mix(original.getX(), -.18F, frame.lowered());
            float yaw = mix(original.getY(), -.08F, frame.lowered());
            float roll = mix(original.getZ(), -.12F, frame.lowered());
            return new Vec3f(mix(pitch, -1.40F, lift), mix(yaw, -.70F, lift), mix(roll, -.48F, lift));
        }
        // The right arm keeps its TaCZ/locomotion pose: only the watch arm is taken by inspection.
        return original;
    }

    private static float mix(float from, float to, float amount) { return from + (to - from) * amount; }
}
