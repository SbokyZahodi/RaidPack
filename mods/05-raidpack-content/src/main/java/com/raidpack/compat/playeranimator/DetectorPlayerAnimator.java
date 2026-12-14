package com.raidpack.compat.playeranimator;

import com.raidpack.compat.firstperson.FirstPersonAnimationMask;
import com.raidpack.content.ArtefactDetectorContent;
import com.raidpack.movement.SprintClientMotion;
import com.raidpack.movement.SprintMotion;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.TransformType;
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

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Optional arm-only hold for third-person/local and remote player views. */
public final class DetectorPlayerAnimator {
    private static final ResourceLocation ID = new ResourceLocation("raidpack", "detector_hold");
    private static final KeyframeAnimation[] POSES = {
            createPose(false, false), createPose(true, false), createPose(false, true), createPose(true, true)
    };
    private static final Set<AbstractClientPlayer> FADING = Collections.newSetFromMap(new WeakHashMap<>());

    private DetectorPlayerAnimator() { }

    public static void register() {
        PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(ID, 88, player -> {
            ModifierLayer<IAnimation> layer = new ModifierLayer<>();
            // Keep this timeline running, but leave the custom skin/armor arm and FPM body untouched.
            layer.addModifierBefore(new FirstPersonAnimationMask(() -> {
                Minecraft mc = Minecraft.getInstance();
                return player == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson();
            }));
            return layer;
        });
        MinecraftForge.EVENT_BUS.register(DetectorPlayerAnimator.class);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.level == null) return;
        for (AbstractClientPlayer player : mc.level.players()) {
            ModifierLayer<IAnimation> layer = layer(player);
            if (layer == null) continue;
            // Reading the inventory directly also works during FPM equipment interception.
            var selected = player.getInventory().getSelected();
            boolean held = player.isAlive() && !player.isSpectator() && !player.isUsingItem()
                    && (ArtefactDetectorContent.isAnyDetector(selected)
                            || selected.getItem() instanceof com.raidpack.ai.events.AnomalyScannerItem);
            if (!held) {
                if (layer.getAnimation() != null && FADING.add(player)) layer.replaceAnimationWithFade(
                        AbstractFadeModifier.standardFadeIn(6, Ease.INOUTSINE), null);
                continue;
            }
            FADING.remove(player);
            boolean right = player.getMainArm() == HumanoidArm.RIGHT;
            boolean low = player.isSwimming() || player.isFallFlying();
            KeyframeAnimation wanted = POSES[(right ? 1 : 0) + (low ? 2 : 0)];
            if (layer.getAnimation() instanceof KeyframeAnimationPlayer current && current.getData() == wanted) continue;
            layer.replaceAnimationWithFade(AbstractFadeModifier.standardFadeIn(8, Ease.INOUTSINE),
                    createPlayer(player, right, low));
        }
    }

    @SuppressWarnings("unchecked")
    private static ModifierLayer<IAnimation> layer(AbstractClientPlayer player) {
        return (ModifierLayer<IAnimation>) PlayerAnimationAccess.getPlayerAssociatedData(player).get(ID);
    }

    public static KeyframeAnimationPlayer createPlayer(boolean right, boolean lowered) {
        return createPlayer(null, right, lowered);
    }

    public static KeyframeAnimationPlayer createPlayer(AbstractClientPlayer owner, boolean right, boolean lowered) {
        KeyframeAnimation wanted = POSES[(right ? 1 : 0) + (lowered ? 2 : 0)];
        String holding = right ? "rightArm" : "leftArm";
        float side = right ? 1.0F : -1.0F;
        return new KeyframeAnimationPlayer(wanted) {
            @Override
            public Vec3f get3DTransform(String part, TransformType type, float delta, Vec3f original) {
                // KeyframeAnimationPlayer normalizes even unanimated bend vectors. Pass unrelated
                // channels through verbatim so this idle layer cannot disturb another animation.
                if (!holding.equals(part) || type != TransformType.ROTATION) {
                    return original;
                }
                Vec3f base = super.get3DTransform(part, type, delta, original);
                if (owner == null || lowered) {
                    return base;
                }
                float scanYaw = 0.0F;
                var heldStack = owner.getInventory().getSelected();
                if (heldStack.getItem() instanceof com.raidpack.ai.events.AnomalyScannerItem
                        && com.raidpack.ai.events.AnomalyScannerItem.stateOf(heldStack)
                                == com.raidpack.ai.events.AnomalyScannerItem.STATE_SCANNING) {
                    scanYaw = com.raidpack.ai.client.ScannerHoldMotion.thirdPersonScanYaw(owner.tickCount + delta, 1.0F);
                }
                SprintMotion.Frame sprintFrame = SprintClientMotion.frame(owner, delta);
                float run = sprintFrame.sprint() * sprintFrame.gait();
                if (run <= 0.002F) {
                    return scanYaw == 0.0F ? base : new Vec3f(base.getX(), base.getY() + scanYaw, base.getZ());
                }
                float cycle = owner.walkAnimation.position(delta) * 0.6662F;
                float swing = (float) Math.cos(cycle);
                return new Vec3f(
                        base.getX() - swing * 0.14F * run,
                        base.getY() + side * swing * 0.04F * run + scanYaw,
                        base.getZ() + side * (float) Math.sin(cycle) * 0.05F * run);
            }
        };
    }

    public static KeyframeAnimation createPose(boolean right, boolean lowered) {
        KeyframeAnimation.AnimationBuilder builder = new KeyframeAnimation.AnimationBuilder(AnimationFormat.SERVER);
        // SERVER format enables neutral transforms by default; those would overwrite locomotion/body poses.
        for (var part : new KeyframeAnimation.StateCollection[]{builder.head, builder.body, builder.torso,
                builder.leftArm, builder.rightArm, builder.leftLeg, builder.rightLeg, builder.leftItem, builder.rightItem}) {
            part.setEnabled(false);
        }
        builder.beginTick = 0;
        builder.endTick = 80;
        builder.stopTick = 80;
        builder.isLooped = true;
        builder.returnTick = 0;
        var arm = right ? builder.rightArm : builder.leftArm;
        float side = right ? 1 : -1;
        arm.pitch.setEnabled(true);
        arm.yaw.setEnabled(true);
        arm.roll.setEnabled(true);
        for (int tick = 0; tick <= 80; tick += 10) {
            float breath = (float) Math.sin(tick * Math.PI / 40);
            arm.pitch.addKeyFrame(tick, (lowered ? -.65F : -1.20F) + breath * .012F, Ease.INOUTSINE);
            arm.yaw.addKeyFrame(tick, side * (lowered ? -.12F : -.24F), Ease.INOUTSINE);
            arm.roll.addKeyFrame(tick, side * (.16F + breath * .008F), Ease.INOUTSINE);
        }
        return builder.build();
    }
}
