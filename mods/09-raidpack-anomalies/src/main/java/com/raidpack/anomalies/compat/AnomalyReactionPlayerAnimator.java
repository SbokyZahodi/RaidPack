package com.raidpack.anomalies.compat;

import com.raidpack.anomalies.AnomalyReactionMotion;
import com.raidpack.client.AnomalyReactionClient;
import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.core.util.Vec3f;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;

/**
 * Full-body third-person (and FPM lower-body) anomaly hit reaction animation driven by
 * {@link AnomalyReactionMotion}. Uses anatomical elbow/knee/torso bends alongside smooth
 * spring-filtered rotations.
 *
 * <p>Layer priority 98 sits above sprint (82), held items (88–90), TaCZ (93–96), and
 * watch/skinning (97) so involuntary physical shock, burning slaps, acid wiping, and
 * falling reach take precedence over normal holds while active.</p>
 */
public final class AnomalyReactionPlayerAnimator implements IAnimation {
    private static final ResourceLocation LAYER_ID = new ResourceLocation("raidpack", "anomaly_reaction");
    private static final int LAYER_PRIORITY = 98;

    private final AbstractClientPlayer player;

    public AnomalyReactionPlayerAnimator(AbstractClientPlayer player) {
        this.player = player;
    }

    public static void register() {
        PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(LAYER_ID, LAYER_PRIORITY,
                player -> new ModifierLayer<>(new AnomalyReactionPlayerAnimator(player)));
    }

    @Override
    public boolean isActive() {
        return player.isAlive() && AnomalyReactionClient.isActive(player);
    }

    @Override
    public void setupAnim(float partial) {
    }

    @Override
    public Vec3f get3DTransform(String part, TransformType type, float partial, Vec3f original) {
        AnomalyReactionMotion.Frame frame = AnomalyReactionClient.sample(player, partial);
        if (frame == null) {
            return original;
        }
        AnomalyReactionMotion.BodyPose pose = frame.body();
        float w = pose.weight();
        if (w <= 0.002F) {
            return original;
        }

        Minecraft mc = Minecraft.getInstance();
        boolean firstPersonBodyPass = player == mc.getCameraEntity()
                && mc.options.getCameraType().isFirstPerson();

        if (type == TransformType.BEND) {
            return switch (part) {
                case "torso" -> firstPersonBodyPass
                        ? new Vec3f(0.0F, pose.torsoBend() * w * 0.35F, 0.0F)
                        : new Vec3f(0.0F, pose.torsoBend() * w, 0.0F);
                case "rightArm" -> firstPersonBodyPass ? original : new Vec3f(0.0F, pose.rightArm().bend() * w, 0.0F);
                case "leftArm" -> firstPersonBodyPass ? original : new Vec3f(0.0F, pose.leftArm().bend() * w, 0.0F);
                case "rightLeg" -> new Vec3f(0.0F, pose.rightLeg().bend() * w, 0.0F);
                case "leftLeg" -> new Vec3f(0.0F, pose.leftLeg().bend() * w, 0.0F);
                default -> original;
            };
        }

        if ("body".equals(part)) {
            if (firstPersonBodyPass) {
                return original;
            }
            if (type == TransformType.POSITION) {
                return new Vec3f(original.getX(), original.getY() + pose.bodyPosY() * w, original.getZ());
            }
            if (type == TransformType.ROTATION) {
                float totalYaw = original.getY() + pose.bodyYaw() * w + wrapRadians(pose.spinYawRad());
                return new Vec3f(
                        original.getX() + pose.bodyPitch() * w,
                        wrapRadians(totalYaw),
                        original.getZ() + pose.bodyRoll() * w);
            }
            return original;
        }

        if (type != TransformType.ROTATION) {
            return original;
        }

        return switch (part) {
            case "head" -> firstPersonBodyPass ? original : new Vec3f(
                    original.getX() + pose.headPitch() * w,
                    original.getY() + pose.headYaw() * w,
                    original.getZ() + pose.headRoll() * w);
            case "rightArm" -> firstPersonBodyPass ? original : blendArm(original, pose.rightArm(), w);
            case "leftArm" -> firstPersonBodyPass ? original : blendArm(original, pose.leftArm(), w);
            case "rightLeg" -> new Vec3f(
                    mix(original.getX(), pose.rightLeg().pitch(), w),
                    original.getY(),
                    mix(original.getZ(), pose.rightLeg().roll(), w));
            case "leftLeg" -> new Vec3f(
                    mix(original.getX(), pose.leftLeg().pitch(), w),
                    original.getY(),
                    mix(original.getZ(), pose.leftLeg().roll(), w));
            default -> original;
        };
    }

    private static Vec3f blendArm(Vec3f original, AnomalyReactionMotion.ArmPose target, float w) {
        return new Vec3f(
                mix(original.getX(), target.pitch(), w),
                mix(original.getY(), target.yaw(), w),
                mix(original.getZ(), target.roll(), w));
    }

    private static float mix(float from, float to, float t) {
        return from + (to - from) * t;
    }

    private static float wrapRadians(float rad) {
        return (float) Math.atan2(Math.sin(rad), Math.cos(rad));
    }
}
