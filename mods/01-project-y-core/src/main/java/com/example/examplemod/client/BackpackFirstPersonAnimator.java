package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.client.model.BackpackModel;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.OpenInventoryPacket;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;
import org.slf4j.Logger;

/**
 * First-person backpack bring-up animation between the E key press and the
 * moment {@link ProjectYInventoryScreen} opens.
 *
 * <p>Both hands' vanilla {@link RenderHandEvent}s are cancelled for the
 * duration; the handler draws the whole scene itself: the local player's
 * right arm holding a blocky backpack up to the face ({@code
 * PlayerRenderer#renderRightHand} + {@link BackpackModel}), then the left
 * arm reaching over and pulling the zipper slider down while the front
 * flaps part. When the inventory closes, the reverse plays: the left hand
 * zips the flaps shut and both arms lower the backpack out of view.</p>
 *
 * <p>Scene coordinates are camera space (+x right, +y up, -z forward). The
 * backpack model is front-faced with a 180-degree X rotation (vanilla
 * entity models point their front along -z with y pointing down). Arms
 * follow the {@code MedicalFirstPersonAnimator} convention: the translated
 * point is the elbow end of the forearm, the hand sits further along the
 * rotated +y axis, and the model's internal shoulder pivot is subtracted so
 * the elbow lands exactly on the computed point.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BackpackFirstPersonAnimator {
    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Feature switch for the backpack bring-up/closing animation. While
     * {@code false} the model and animator stay in the codebase unused and
     * the inventory opens the old direct way.
     */
    public static final boolean ENABLED = false;

    private enum Phase {
        IDLE,
        OPENING,
        CLOSING
    }

    private static final long OPEN_MILLIS = 700L;
    private static final long CLOSE_MILLIS = 620L;

    // Camera space: +x right, +y up, -z forward (away from the eye).
    /** Backpack centre while it waits out of view at the player's hip. */
    private static final Vector3f REST_BACKPACK = new Vector3f(0.55F, -0.90F, -0.30F);
    /** Backpack centre once raised in front of the face. */
    private static final Vector3f FACE_BACKPACK = new Vector3f(0.10F, -0.32F, -0.60F);
    /** Right-hand grip point relative to the backpack centre. */
    private static final Vector3f GRIP_OFFSET = new Vector3f(0.24F, -0.26F, 0.02F);
    /** Left hand park position out of view at the lower-left edge. */
    private static final Vector3f LEFT_REST = new Vector3f(-0.60F, -1.00F, -0.25F);
    /** Zipper slider endpoints in view space (top/bottom of the seam). */
    private static final Vector3f SLIDER_TOP = new Vector3f(0.10F, 0.02F, -0.31F);
    private static final Vector3f SLIDER_BOTTOM = new Vector3f(0.10F, -0.62F, -0.31F);

    // Arm pose tuning. The forearm extends along the rotated +y axis from
    // the elbow point; yaw is a Z rotation, pitch tilts the elbow behind the
    // hand. Values place the elbow off-screen below the respective hand.
    private static final float RIGHT_ARM_YAW_DEG = 24.0F;
    private static final float RIGHT_ARM_PITCH_DEG = -9.0F;
    private static final float LEFT_ARM_YAW_DEG = -34.0F;
    private static final float LEFT_ARM_PITCH_DEG = -12.0F;
    /** Elbow-to-hand distance along the forearm axis, in blocks. */
    private static final float HAND_FROM_ELBOW = 0.55F;

    private static Phase phase = Phase.IDLE;
    private static long phaseStartMillis;
    private static boolean openPacketSent;
    private static BackpackModel model;

    private BackpackFirstPersonAnimator() {
    }

    /** Begins the unzip animation; the inventory packet is sent on completion. */
    public static void startOpening() {
        if (phase != Phase.IDLE) {
            LOGGER.info("Backpack: opening ignored, phase already {}", phase);
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null) {
            LOGGER.info("Backpack: opening ignored, player={} screen={}", minecraft.player, minecraft.screen);
            return;
        }
        openPacketSent = false;
        phase = Phase.OPENING;
        phaseStartMillis = Util.getMillis();
        LOGGER.info("Backpack: opening animation started");
    }

    /** Begins the close-up animation after the inventory screen shuts. */
    public static void startClosing() {
        if (phase != Phase.IDLE) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        openPacketSent = false;
        phase = Phase.CLOSING;
        phaseStartMillis = Util.getMillis();
        LOGGER.info("Backpack: closing animation started");
    }

    /** Sends the deferred inventory-open request exactly once. */
    private static void completeOpening() {
        phase = Phase.IDLE;
        if (openPacketSent) {
            return;
        }
        openPacketSent = true;
        LOGGER.info("Backpack: opening animation complete, sending OpenInventoryPacket");
        ModNetworking.sendToServer(new OpenInventoryPacket());
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || phase == Phase.IDLE) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            phase = Phase.IDLE;
            return;
        }

        long elapsed = Util.getMillis() - phaseStartMillis;
        if (phase == Phase.OPENING) {
            // A screen opened by something other than our packet aborts the
            // bring-up so the scene never sticks around behind a GUI.
            if (minecraft.screen != null) {
                LOGGER.info("Backpack: opening aborted, screen appeared early: {}", minecraft.screen);
                phase = Phase.IDLE;
                return;
            }
            if (elapsed >= OPEN_MILLIS) {
                completeOpening();
            }
        } else if (elapsed >= CLOSE_MILLIS) {
            phase = Phase.IDLE;
        }
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (phase == Phase.IDLE) {
            return;
        }
        // The scene owns both hands: cancel the vanilla render of each and
        // draw it once, from the main-hand invocation.
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }

        long elapsed = Util.getMillis() - phaseStartMillis;
        // Render-loop fallback for the packet send: ClientTickEvent does not
        // fire while the level is paused, and RenderHandEvent does not fire
        // with the GUI hidden, so each path can complete the opening alone.
        if (phase == Phase.OPENING && elapsed >= OPEN_MILLIS) {
            completeOpening();
            return;
        }
        if (phase == Phase.CLOSING && elapsed >= CLOSE_MILLIS) {
            phase = Phase.IDLE;
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (model == null) {
            model = new BackpackModel(BackpackModel.createLayer().bakeRoot());
        }

        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource buffers = event.getMultiBufferSource();
        int packedLight = event.getPackedLight();

        if (phase == Phase.OPENING) {
            float t = Mth.clamp(elapsed / (float) OPEN_MILLIS, 0.0F, 1.0F);
            renderOpening(poseStack, buffers, packedLight, player, t);
        } else {
            float t = Mth.clamp(elapsed / (float) CLOSE_MILLIS, 0.0F, 1.0F);
            renderClosing(poseStack, buffers, packedLight, player, t);
        }
    }

    private static void renderOpening(PoseStack poseStack, MultiBufferSource buffers,
                                      int packedLight, LocalPlayer player, float t) {
        // 0.00-0.45 rise to the face, 0.30-0.50 left hand reaches the slider,
        // 0.50-0.90 the zipper opens, then a short settle before the GUI.
        float rise = smoothstep(t / 0.45F);
        float reach = smoothstep((t - 0.30F) / 0.20F);
        float zip = smoothstep((t - 0.50F) / 0.40F);

        Vector3f backpack = lerp(REST_BACKPACK, FACE_BACKPACK, rise);
        Vector3f grip = add(backpack, GRIP_OFFSET);
        // Once the hand has grabbed the slider it rides the seam down; the
        // reach and unzip windows meet at t = 0.5 so the hand never snaps.
        Vector3f leftHand = zip > 0.0F
                ? lerp(SLIDER_TOP, SLIDER_BOTTOM, zip)
                : lerp(LEFT_REST, SLIDER_TOP, reach);

        renderBackpack(poseStack, buffers, packedLight, backpack, rise, zip);
        renderArm(poseStack, buffers, packedLight, player, grip, true);
        renderArm(poseStack, buffers, packedLight, player, leftHand, false);
    }

    private static void renderClosing(PoseStack poseStack, MultiBufferSource buffers,
                                      int packedLight, LocalPlayer player, float t) {
        // 0.00-0.45 the left hand zips the seam back up, 0.45-1.00 everything
        // lowers out of view and the vanilla held item render resumes.
        float zipClose = smoothstep(t / 0.45F);
        float lower = smoothstep((t - 0.45F) / 0.55F);
        float retract = smoothstep((t - 0.50F) / 0.50F);

        float open = 1.0F - zipClose;
        Vector3f backpack = lerp(FACE_BACKPACK, REST_BACKPACK, lower);
        Vector3f grip = add(backpack, GRIP_OFFSET);
        Vector3f leftHand = lerp(SLIDER_BOTTOM, SLIDER_TOP, zipClose);
        leftHand = lerp(leftHand, LEFT_REST, retract);

        renderBackpack(poseStack, buffers, packedLight, backpack, 1.0F - lower, open);
        renderArm(poseStack, buffers, packedLight, player, grip, true);
        renderArm(poseStack, buffers, packedLight, player, leftHand, false);
    }

    private static void renderBackpack(PoseStack poseStack, MultiBufferSource buffers,
                                       int packedLight, Vector3f centre, float rise, float open) {
        poseStack.pushPose();
        poseStack.translate(centre.x(), centre.y(), centre.z());
        // Face the front panel (model -z, y-down) toward the eye and tilt it
        // upright as it arrives; it swings in from the right side.
        poseStack.mulPose(Axis.XP.rotationDegrees(180.0F));
        poseStack.mulPose(Axis.ZP.rotationDegrees(8.0F * (1.0F - rise)));
        poseStack.mulPose(Axis.YP.rotationDegrees(-20.0F * (1.0F - rise)));
        model.render(poseStack, buffers, packedLight, open);
        poseStack.popPose();
    }

    /**
     * Draws one local-player forearm so its hand lands on {@code handTarget}.
     *
     * @param right true for the right (backpack-holding) arm, false for the
     *              left (zipper-pulling) arm.
     */
    private static void renderArm(PoseStack poseStack, MultiBufferSource buffers,
                                  int packedLight, LocalPlayer player, Vector3f handTarget, boolean right) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player)
                instanceof PlayerRenderer renderer)) {
            return;
        }

        float yawDeg = right ? RIGHT_ARM_YAW_DEG : LEFT_ARM_YAW_DEG;
        float pitchDeg = right ? RIGHT_ARM_PITCH_DEG : LEFT_ARM_PITCH_DEG;
        Vector3f direction = armDirection(yawDeg, pitchDeg);
        Vector3f elbow = new Vector3f(
                handTarget.x() - direction.x() * HAND_FROM_ELBOW,
                handTarget.y() - direction.y() * HAND_FROM_ELBOW,
                handTarget.z() - direction.z() * HAND_FROM_ELBOW);

        poseStack.pushPose();
        poseStack.translate(elbow.x(), elbow.y(), elbow.z());
        poseStack.mulPose(Axis.ZP.rotationDegrees(yawDeg));
        poseStack.mulPose(Axis.XP.rotationDegrees(pitchDeg));
        // Pull the model's internal shoulder pivot back onto the elbow point
        // so the hand lands exactly on the computed target (+x pivot for the
        // right arm, mirrored for the left; both sit 2px down).
        if (right) {
            poseStack.translate(-0.3125F, -0.125F, 0.0F);
        } else {
            poseStack.translate(0.3125F, -0.125F, 0.0F);
        }
        if (right) {
            renderer.renderRightHand(poseStack, buffers, packedLight, player);
        } else {
            renderer.renderLeftHand(poseStack, buffers, packedLight, player);
        }
        poseStack.popPose();
    }

    /**
     * The forearm axis in camera space: {@code (x, y, z) -> (-cos(pitch)
     * sin(yaw), cos(pitch) cos(yaw), sin(pitch))} for the local +y arm axis.
     */
    private static Vector3f armDirection(float yawDeg, float pitchDeg) {
        float yawRad = yawDeg * Mth.DEG_TO_RAD;
        float pitchRad = pitchDeg * Mth.DEG_TO_RAD;
        return new Vector3f(
                -Mth.cos(pitchRad) * Mth.sin(yawRad),
                Mth.cos(pitchRad) * Mth.cos(yawRad),
                Mth.sin(pitchRad));
    }

    private static Vector3f lerp(Vector3f from, Vector3f to, float t) {
        return new Vector3f(
                Mth.lerp(t, from.x(), to.x()),
                Mth.lerp(t, from.y(), to.y()),
                Mth.lerp(t, from.z(), to.z()));
    }

    private static Vector3f add(Vector3f base, Vector3f offset) {
        return new Vector3f(base.x() + offset.x(), base.y() + offset.y(), base.z() + offset.z());
    }

    private static float smoothstep(float value) {
        float clamped = Mth.clamp(value, 0.0F, 1.0F);
        return clamped * clamped * (3.0F - 2.0F * clamped);
    }
}
