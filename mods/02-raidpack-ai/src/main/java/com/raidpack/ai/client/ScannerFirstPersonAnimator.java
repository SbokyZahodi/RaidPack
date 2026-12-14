package com.raidpack.ai.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.raidpack.ExampleMod;
import com.raidpack.ai.events.AnomalyScannerItem;
import com.raidpack.movement.SprintClientMotion;
import com.raidpack.movement.SprintFirstPersonAnimator;
import com.raidpack.movement.SprintMotion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Dedicated camera-space first-person scene for the AS-4M field scanner.
 * Keeps the scanner clearly framed, renders its live 3D progress screen and
 * antenna LED, and drives a smooth left-right sweep while scanning an anomaly field.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class ScannerFirstPersonAnimator {
    private static LocalPlayer owner;
    private static ClientLevel world;
    private static ItemStack drawn = ItemStack.EMPTY;
    private static int selected = -1;
    private static int drawTick;
    private static int lastHeldTick = Integer.MIN_VALUE;
    private static boolean wasHeld;
    private static float lowered, previousLowered;
    private static float scanWeight, previousScanWeight;
    private static float scanTime, previousScanTime;
    private static float displayProgress, previousDisplayProgress;
    private static float yawLag, previousYawLag, pitchLag, previousPitchLag;

    private ScannerFirstPersonAnimator() { }

    public static boolean isScanner(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof AnomalyScannerItem;
    }

    /** FPM intercepts equipment getters: read the real inventory to avoid recursion. */
    public static boolean ownsHands(LocalPlayer player) {
        if (!player.isAlive() || player.isSpectator()) return false;
        return isScanner(player.getInventory().getSelected())
                || owner == player && world == player.level() && lastHeldTick != Integer.MIN_VALUE
                && player.tickCount >= lastHeldTick && player.tickCount - lastHeldTick <= 6;
    }

    private static void reset(LocalPlayer player, ClientLevel level) {
        owner = player;
        world = level;
        drawn = ItemStack.EMPTY;
        selected = -1;
        wasHeld = false;
        lastHeldTick = Integer.MIN_VALUE;
        lowered = previousLowered = 0.0F;
        scanWeight = previousScanWeight = 0.0F;
        scanTime = previousScanTime = 0.0F;
        displayProgress = previousDisplayProgress = 0.0F;
        yawLag = previousYawLag = pitchLag = previousPitchLag = 0.0F;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (owner != player || world != mc.level || player == null || !player.isAlive()) {
            reset(player, mc.level);
        }
        if (player == null || !player.isAlive() || mc.isPaused()) return;

        ItemStack main = player.getInventory().getSelected();
        ItemStack off = player.getInventory().offhand.isEmpty() ? ItemStack.EMPTY : player.getInventory().offhand.get(0);
        boolean mainScanner = isScanner(main) && !player.isSpectator();
        boolean offScanner = !mainScanner && isScanner(off) && !player.isSpectator();
        ItemStack held = mainScanner ? main : offScanner ? off : ItemStack.EMPTY;
        boolean active = mainScanner || offScanner;

        if (active && (!wasHeld || (mainScanner && selected != player.getInventory().selected)
                || !ItemStack.isSameItem(drawn, held))) {
            drawTick = player.tickCount;
            drawn = held.copy();
            selected = mainScanner ? player.getInventory().selected : -2;
            float initialPct = AnomalyScannerItem.progressOf(held);
            displayProgress = previousDisplayProgress = initialPct;
            scanWeight = previousScanWeight = 0.0F;
        }
        wasHeld = active;
        if (mainScanner) lastHeldTick = player.tickCount;

        previousLowered = lowered;
        float targetLow = player.isSwimming() || player.isFallFlying() ? 1.0F : 0.0F;
        lowered += (targetLow - lowered) * 0.25F;

        previousScanWeight = scanWeight;
        previousScanTime = scanTime;
        boolean scanning = active && AnomalyScannerItem.stateOf(held) == AnomalyScannerItem.STATE_SCANNING;
        float targetScan = scanning ? 1.0F : 0.0F;
        scanWeight += (targetScan - scanWeight) * (scanning ? 0.20F : 0.18F);
        if (scanWeight > 0.002F) {
            scanTime += 1.0F;
        }

        previousDisplayProgress = displayProgress;
        if (active) {
            float targetPct = AnomalyScannerItem.progressOf(held);
            if (targetPct < displayProgress - 15.0F) {
                displayProgress = targetPct;
            } else {
                displayProgress += (targetPct - displayProgress) * 0.35F;
            }
        }

        previousYawLag = yawLag;
        previousPitchLag = pitchLag;
        yawLag += (Mth.clamp(Mth.wrapDegrees(player.getYRot() - player.yRotO), -12.0F, 12.0F) - yawLag) * 0.35F;
        pitchLag += (Mth.clamp(player.getXRot() - player.xRotO, -10.0F, 10.0F) - pitchLag) * 0.35F;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void render(RenderHandEvent event) {
        if (event.isCanceled() || !isScanner(event.getItemStack())) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !player.isAlive() || player.isSpectator()
                || mc.getCameraEntity() != player || !mc.options.getCameraType().isFirstPerson()) return;
        if (owner != player || world != mc.level) reset(player, mc.level);

        boolean isMain = event.getHand() == InteractionHand.MAIN_HAND;
        ItemStack stack = event.getItemStack();
        if (drawn.isEmpty()) {
            drawn = stack.copy();
            drawTick = player.tickCount;
            displayProgress = previousDisplayProgress = AnomalyScannerItem.progressOf(stack);
        }
        event.setCanceled(true);

        float partial = event.getPartialTick();
        boolean mainRight = player.getMainArm() == HumanoidArm.RIGHT;
        boolean right = isMain ? mainRight : !mainRight;
        boolean stillHeld = isMain
                ? isScanner(player.getInventory().getSelected())
                : (!player.getInventory().offhand.isEmpty() && isScanner(player.getInventory().offhand.get(0)));
        boolean stowing = !stillHeld;

        float low = stowing
                ? Math.max(Mth.lerp(partial, previousLowered, lowered), event.getEquipProgress())
                : Mth.lerp(partial, previousLowered, lowered);
        float age = player.tickCount - drawTick + partial;
        float smoothScanWeight = stowing ? 0.0F : Mth.lerp(partial, previousScanWeight, scanWeight);
        float smoothScanTime = Mth.lerp(partial, previousScanTime, scanTime);
        float smoothProgress = Mth.lerp(partial, previousDisplayProgress, displayProgress);
        SprintMotion.Frame sprintFrame = SprintClientMotion.frame(player, partial);

        ScannerHoldMotion.Pose motion = ScannerHoldMotion.sample(
                age,
                player.walkAnimation.position(partial),
                player.walkAnimation.speed(partial),
                low,
                Mth.lerp(partial, previousYawLag, yawLag),
                Mth.lerp(partial, previousPitchLag, pitchLag),
                smoothScanWeight,
                smoothScanTime,
                right,
                stowing ? 0.0F : sprintFrame.sprint(),
                sprintFrame.gait());

        float powerGlow = stowing ? 0.0F : ScannerHoldMotion.screenGlow(age);
        int state = AnomalyScannerItem.stateOf(stack);
        if (isMain && !stowing && SprintClientMotion.offHand(player).isEmpty()) {
            SprintFirstPersonAnimator.renderEmptyOffhandSprint(event, player, partial);
        }
        renderScene(event, player, stack, motion, right, powerGlow, state, smoothProgress,
                player.tickCount + partial);
    }

    private static void renderScene(RenderHandEvent event, LocalPlayer player, ItemStack stack,
                                    ScannerHoldMotion.Pose motion, boolean right,
                                    float powerGlow, int state, float progressPct, float time) {
        Minecraft mc = Minecraft.getInstance();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        try {
            // Camera-space anchoring keeps the OLED progress bar crisp under TAA and view-bob.
            pose.last().pose().identity();
            pose.last().normal().identity();
            Matrix4f cameraSpace = new Matrix4f(pose.last().pose()).invert();

            // Anchor wrist underneath the scanner bottom grip.
            Vector3f wrist = new Vector3f(right ? 0.02F : -0.02F, -0.37F, 0.01F);

            pose.pushPose();
            try {
                pose.translate(motion.x(), motion.y(), motion.z());
                pose.mulPose(Axis.YP.rotationDegrees(motion.yaw()));
                pose.mulPose(Axis.XP.rotationDegrees(motion.pitch()));
                pose.mulPose(Axis.ZP.rotationDegrees(motion.roll()));
                pose.scale(ScannerHoldMotion.SCALE, ScannerHoldMotion.SCALE, ScannerHoldMotion.SCALE);

                pose.last().pose().transformPosition(wrist);
                cameraSpace.transformPosition(wrist);

                // Rotate OBJ 180 deg around Y so the front 'glow' glass faces directly toward the camera.
                pose.mulPose(Axis.YP.rotationDegrees(180.0F));
                var model = mc.getItemRenderer().getModel(stack, player.level(), player, player.getId());
                if (!com.raidpack.compat.render.BakedModelPacket.render(model, stack,
                        ItemDisplayContext.NONE, false, pose, event.getMultiBufferSource(),
                        event.getPackedLight(), OverlayTexture.NO_OVERLAY)) {
                    mc.getItemRenderer().render(stack, ItemDisplayContext.NONE, false, pose,
                            event.getMultiBufferSource(), event.getPackedLight(), OverlayTexture.NO_OVERLAY, model);
                }

                if (powerGlow > 0.01F) {
                    ScannerScreenRenderer.render(pose, event.getMultiBufferSource(), time,
                            powerGlow, state, progressPct, event.getPackedLight());
                    ScannerScreenRenderer.renderBeaconLed(pose, event.getMultiBufferSource(), time, state);
                }
            } finally {
                pose.popPose();
            }

            if (player.isInvisible() || !(mc.getEntityRenderDispatcher().getRenderer(player)
                    instanceof PlayerRenderer renderer)) return;

            pose.pushPose();
            try {
                pose.translate(wrist.x, wrist.y, wrist.z);
                pose.mulPose(Axis.ZP.rotationDegrees((right ? 7.0F : -7.0F) + motion.roll() * 0.45F));
                pose.mulPose(Axis.XP.rotationDegrees(-24.0F + motion.pitch() * 0.45F));
                pose.mulPose(Axis.YP.rotationDegrees(right ? -10.0F : 10.0F));
                pose.scale(0.84F, 1.25F, 0.84F);
                float pivot = ("slim".equals(player.getModelName()) ? 5.5F : 6.0F) / 16.0F;
                pose.translate(right ? pivot : -pivot, -10.0F / 16.0F, 0.0F);
                if (right) renderer.renderRightHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
                else renderer.renderLeftHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
            } finally {
                pose.popPose();
            }
        } finally {
            pose.popPose();
        }
    }
}
