package com.example.examplemod.movement.compat;

import com.example.examplemod.compat.firstperson.FirstPersonAnimationMask;
import com.example.examplemod.movement.SprintClientMotion;
import com.example.examplemod.movement.SprintFirstPersonAnimator;
import com.example.examplemod.movement.SprintMotion;
import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.core.util.Vec3f;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;

/**
 * Third-person sprint pose driven by {@link SprintClientMotion}, masked in
 * the local first-person body pass so FPM keeps the chest clear of the camera
 * and hands remain owned by {@code SprintFirstPersonAnimator}.
 *
 * <p>Layer priority 82 sits below item-specific poses (detector/sledgehammer
 * at 88, food at 89, medical at 90, TaCZ at 93..96, watch/skinning at 97)
 * so holding a detector, sledgehammer, or checking the watch naturally
 * overrides only its own arm while the rest of the body keeps running.</p>
 */
public final class SprintPlayerAnimator implements IAnimation {
    private static final ResourceLocation LAYER_ID = new ResourceLocation("examplemod", "sprint");
    private static final int LAYER_PRIORITY = 82;

    private final AbstractClientPlayer player;

    public SprintPlayerAnimator(AbstractClientPlayer player) {
        this.player = player;
    }

    public static void register() {
        PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(LAYER_ID, LAYER_PRIORITY, player -> {
            ModifierLayer<IAnimation> layer = new ModifierLayer<>(new SprintPlayerAnimator(player));
            layer.addModifierBefore(new FirstPersonAnimationMask(() -> {
                Minecraft mc = Minecraft.getInstance();
                return player == mc.getCameraEntity()
                        && mc.options.getCameraType().isFirstPerson()
                        && player.getXRot() <= SprintFirstPersonAnimator.LOOK_DOWN_END_DEG;
            }));
            return layer;
        });
    }

    @Override
    public boolean isActive() {
        return player.isAlive() && SprintClientMotion.frame(player, 1.0F).sprint() > 0.002F;
    }

    @Override
    public void setupAnim(float partial) {
    }

    @Override
    public Vec3f get3DTransform(String part, TransformType type, float partial, Vec3f original) {
        SprintMotion.Frame frame = SprintClientMotion.frame(player, partial);
        float sprint = frame.sprint();
        if (sprint <= 0.0005F) {
            return original;
        }
        boolean rightHanded = player.getMainArm() == HumanoidArm.RIGHT;
        SprintMotion.BodyPose pose = SprintMotion.thirdPersonBody(
                frame, player.walkAnimation.position(partial), rightHanded);
        Minecraft mc = Minecraft.getInstance();
        boolean firstPersonBodyPass = player == mc.getCameraEntity()
                && mc.options.getCameraType().isFirstPerson();

        if ("body".equals(part)) {
            if (firstPersonBodyPass) {
                return original;
            }
            if (type == TransformType.POSITION) {
                return new Vec3f(original.getX(), original.getY() + pose.bodyPosY(), original.getZ());
            }
            if (type == TransformType.ROTATION) {
                return new Vec3f(
                        original.getX() + pose.bodyPitch(),
                        original.getY() + pose.bodyYaw(),
                        original.getZ() + pose.bodyRoll());
            }
            return original;
        }
        if (type != TransformType.ROTATION) {
            return original;
        }
        return switch (part) {
            case "head" -> firstPersonBodyPass ? original : new Vec3f(
                    original.getX() + pose.headPitchOffset(),
                    original.getY() + pose.headYawOffset(),
                    original.getZ());
            case "rightLeg" -> new Vec3f(
                    mix(original.getX(), pose.rightLegPitch(), sprint),
                    original.getY(),
                    mix(original.getZ(), pose.rightLegRoll(), sprint));
            case "leftLeg" -> new Vec3f(
                    mix(original.getX(), pose.leftLegPitch(), sprint),
                    original.getY(),
                    mix(original.getZ(), pose.leftLegRoll(), sprint));
            case "rightArm" -> blendArm(original, pose.rightArm(), sprint);
            case "leftArm" -> blendArm(original, pose.leftArm(), sprint);
            default -> original;
        };
    }

    private static Vec3f blendArm(Vec3f original, SprintMotion.ArmPose target, float sprint) {
        return new Vec3f(
                mix(original.getX(), target.pitch(), sprint),
                mix(original.getY(), target.yaw(), sprint),
                mix(original.getZ(), target.roll(), sprint));
    }

    private static float mix(float from, float to, float amount) {
        return from + (to - from) * amount;
    }
}
