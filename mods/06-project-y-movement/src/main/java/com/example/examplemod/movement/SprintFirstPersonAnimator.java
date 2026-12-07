package com.example.examplemod.movement;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.corpse.client.SkinningClient;
import com.example.examplemod.client.PdaDeviceScene;
import com.example.examplemod.client.detector.DetectorFirstPersonAnimator;
import com.example.examplemod.client.food.FoodFirstPersonAnimator;
import com.example.examplemod.client.tools.SledgehammerFirstPersonAnimator;
import com.example.examplemod.client.watch.WatchClient;
import com.example.examplemod.compat.firstperson.FirstPersonItemUseBridge;
import com.example.examplemod.medical.client.MedicalFirstPersonAnimator;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * First-person sprinting animation for empty hands and non-weapon held items.
 *
 * <p>Runs at {@link EventPriority#LOWEST} so dedicated item/weapon renderers
 * (TaCZ guns, detector, sledgehammer, food, PDA, watch, skinning) claim their
 * hands first. Transforms the pose stack in-place around the vanilla hand
 * pivot so any vanilla or modded item, armor sleeve, and attack swing stay
 * intact, and draws the free empty off-hand pumping in counter-phase.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class SprintFirstPersonAnimator {
    private static final String PLAYER_ANIMATOR_CLASS =
            "com.example.examplemod.movement.compat.SprintPlayerAnimator";
    /** Match FPM's dynamic-hands transition so looking down reveals real shoulder-attached body arms. */
    public static final float LOOK_DOWN_START_DEG = 15.0F;
    public static final float LOOK_DOWN_END_DEG = 28.0F;

    private SprintFirstPersonAnimator() {
    }

    /** True when sprint hand poses actively control the first-person view. */
    public static boolean ownsHands(LocalPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()
                || player.getXRot() > LOOK_DOWN_END_DEG || WatchClient.ownsHands(player)
                || hasDedicatedScene(player)) {
            return false;
        }
        return SprintClientMotion.frame(player, 1.0F).sprint() > 0.005F;
    }

    private static boolean hasDedicatedScene(LocalPlayer player) {
        return player.isUsingItem()
                || PdaDeviceScene.ownsHands(player)
                || SkinningClient.ownsHands(player)
                || DetectorFirstPersonAnimator.ownsHands(player)
                || SledgehammerFirstPersonAnimator.ownsHands(player)
                || MedicalFirstPersonAnimator.isReturningHands(player)
                || FoodFirstPersonAnimator.isReturningHands(player)
                || SprintClientMotion.hasWeaponInHands(player)
                || SprintClientMotion.isTaczKeepingGun(player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderHand(RenderHandEvent event) {
        if (event.isCanceled()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !player.isAlive() || player.isSpectator()
                || mc.getCameraEntity() != player || !mc.options.getCameraType().isFirstPerson()
                || hasDedicatedScene(player)) {
            return;
        }
        float partial = event.getPartialTick();
        SprintMotion.Frame frame = SprintClientMotion.frame(player, partial);
        if (frame.sprint() <= 0.002F) {
            return;
        }

        boolean mainHand = event.getHand() == InteractionHand.MAIN_HAND;
        float lookDown = lookDownDrop(player.getXRot());
        if (lookDown >= 1.0F) {
            return;
        }
        if (mainHand && SprintClientMotion.offHand(player).isEmpty()) {
            renderSpareEmptyOffhand(event, player, partial);
        }

        boolean rightSide = mainHand == (player.getMainArm() == HumanoidArm.RIGHT);
        float itemWeight = mainHand ? frame.mainItem() : frame.offItem();
        if (lookDown > 0.0F) {
            event.getPoseStack().translate(0.0F, -0.55F * lookDown, 0.0F);
        }
        applyHandTransform(event.getPoseStack(), frame, player.walkAnimation.position(partial),
                rightSide, mainHand, itemWeight);
    }

    /** Applies the item-carry sprint transform to idle held food in {@link FoodFirstPersonAnimator}. */
    public static void applyFoodCarry(PoseStack pose, LocalPlayer player, float partial,
                                      boolean rightSide, boolean isMainHand) {
        if (player == null || hasDedicatedScene(player)) {
            return;
        }
        float lookDown = lookDownDrop(player.getXRot());
        if (lookDown >= 1.0F) {
            return;
        }
        SprintMotion.Frame frame = SprintClientMotion.frame(player, partial);
        if (frame.sprint() <= 0.002F) {
            return;
        }
        if (lookDown > 0.0F) {
            pose.translate(0.0F, -0.55F * lookDown, 0.0F);
        }
        applyHandTransform(pose, frame, player.walkAnimation.position(partial),
                rightSide, isMainHand, 1.0F);
    }

    /** Renders the pumping empty off-hand when main hand holds an ordinary item or idle food. */
    public static void renderSpareEmptyOffhand(RenderHandEvent event, LocalPlayer player, float partial) {
        if (player == null || player.isInvisible() || hasDedicatedScene(player)) {
            return;
        }
        renderEmptyOffhandSprint(event, player, partial);
    }

    /** Renders the counter-phase pumping empty off-hand during sprint for dedicated hold scenes (e.g. detectors). */
    public static void renderEmptyOffhandSprint(RenderHandEvent event, LocalPlayer player, float partial) {
        if (player == null || player.isInvisible()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) {
            return;
        }
        SprintMotion.Frame frame = SprintClientMotion.frame(player, partial);
        if (frame.sprint() <= 0.002F) {
            return;
        }
        float lookDown = lookDownDrop(player.getXRot());
        float watchLower = WatchClient.ownsHands(player) ? WatchClient.frame(player, partial).lowered() : 0.0F;
        if (lookDown >= 1.0F || watchLower >= 0.99F) {
            return;
        }
        boolean offRight = player.getMainArm() != HumanoidArm.RIGHT;
        float side = offRight ? 1.0F : -1.0F;
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        try {
            float rise = 1.0F - frame.sprint();
            pose.translate(0.0F, -0.70F * rise - 0.55F * lookDown - 0.75F * watchLower, 0.12F * rise);
            applyHandTransform(pose, frame, player.walkAnimation.position(partial),
                    offRight, false, 0.0F);
            // Match vanilla ItemInHandRenderer.renderPlayerArm placement so both
            // forearms share identical proportions, skin mapping and armor sleeves.
            pose.translate(side * 0.64F, -0.60F, -0.72F);
            pose.mulPose(Axis.YP.rotationDegrees(side * 45.0F));
            pose.translate(side * -1.0F, 3.6F, 3.5F);
            pose.mulPose(Axis.ZP.rotationDegrees(side * 120.0F));
            pose.mulPose(Axis.XP.rotationDegrees(200.0F));
            pose.mulPose(Axis.YP.rotationDegrees(side * -135.0F));
            pose.translate(side * 5.6F, 0.0F, 0.0F);
            if (offRight) {
                renderer.renderRightHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
            } else {
                renderer.renderLeftHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
            }
        } finally {
            pose.popPose();
        }
    }

    private static void applyHandTransform(PoseStack pose, SprintMotion.Frame frame, float walkPos,
                                           boolean rightSide, boolean isMainHand, float itemWeight) {
        SprintMotion.HandPose hand = SprintMotion.firstPersonHand(
                frame, walkPos, rightSide, isMainHand, itemWeight);
        if (hand.equals(SprintMotion.HandPose.ZERO)) {
            return;
        }
        float side = rightSide ? 1.0F : -1.0F;
        float pivotX = side * (0.50F + 0.06F * itemWeight);
        float pivotY = -0.72F + 0.20F * itemWeight;
        float pivotZ = -0.62F - 0.10F * itemWeight;
        pose.translate(hand.x(), hand.y(), hand.z());
        pose.translate(pivotX, pivotY, pivotZ);
        pose.mulPose(Axis.YP.rotationDegrees(hand.yaw()));
        pose.mulPose(Axis.XP.rotationDegrees(hand.pitch()));
        pose.mulPose(Axis.ZP.rotationDegrees(hand.roll()));
        pose.translate(-pivotX, -pivotY, -pivotZ);
    }

    private static float lookDownDrop(float pitchDeg) {
        if (pitchDeg <= LOOK_DOWN_START_DEG) {
            return 0.0F;
        }
        if (pitchDeg >= LOOK_DOWN_END_DEG) {
            return 1.0F;
        }
        float t = (pitchDeg - LOOK_DOWN_START_DEG) / (LOOK_DOWN_END_DEG - LOOK_DOWN_START_DEG);
        return t * t * (3.0F - 2.0F * t);
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Setup {
        private Setup() {
        }

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                FirstPersonItemUseBridge.registerScene(
                        entity -> entity instanceof LocalPlayer local && ownsHands(local));
                if (!ModList.get().isLoaded("playeranimator")) {
                    return;
                }
                try {
                    Class.forName(PLAYER_ANIMATOR_CLASS).getMethod("register").invoke(null);
                } catch (ReflectiveOperationException exception) {
                    LogUtils.getLogger().warn("RaidPack: unable to register sprint body pose", exception);
                }
            });
        }
    }
}
