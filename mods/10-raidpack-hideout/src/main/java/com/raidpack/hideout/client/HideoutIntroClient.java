package com.raidpack.hideout.client;

import com.mojang.logging.LogUtils;
import com.raidpack.ExampleMod;
import com.raidpack.client.PlayerDeathClient;
import com.raidpack.compat.firstperson.FirstPersonItemUseBridge;
import com.raidpack.compat.tacz.TaczInspectCompat;
import com.raidpack.hideout.HideoutIntroScenario;
import com.raidpack.hideout.HideoutIntroScenario.Cue;
import com.raidpack.hideout.HideoutIntroScenario.CueKind;
import com.raidpack.hideout.HideoutIntroScenario.Frame;
import com.raidpack.hideout.StartHideoutIntroPacket;
import com.raidpack.network.DrawWeaponPacket;
import com.raidpack.network.ModNetworking;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.EnumSet;

/**
 * Client-side controller for the hideout login sofa cutscene:
 * waits for the world loading screen to clear, drives the relaxed seated-to-standing
 * first-person camera curve with soft mouse look, hides hands cleanly via
 * {@link FirstPersonItemUseBridge} while seated/rising, plays real recorded sofa
 * and clothing foley + floor footsteps, then draws the player's TaCZ weapon and
 * launches native TaCZ inspect once full player control is already unlocked.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class HideoutIntroClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Method CAMERA_SET_POSITION = resolveCameraSetPosition();
    private static final float SECONDS_PER_TICK = 0.05F;
    private static final int MAX_WAIT_TICKS = 300;

    private enum Phase {
        IDLE,
        AWAITING_WORLD,
        PLAYING
    }

    private static Phase phase = Phase.IDLE;
    private static BlockPos sofaPos = BlockPos.ZERO;
    private static float facingYaw;
    private static Vec3 standPos = Vec3.ZERO;
    private static int drawLoadoutSlot = StartHideoutIntroPacket.NO_WEAPON;
    private static int waitTicks;
    private static int elapsedTicks;
    private static boolean handedOverCamera;

    private static final EnumSet<CueKind> FIRED_CUES = EnumSet.noneOf(CueKind.class);

    private HideoutIntroClient() {
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModSetup {
        private ModSetup() {
        }

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                FirstPersonItemUseBridge.registerScene(HideoutIntroClient::ownsHands);
                FirstPersonItemUseBridge.registerBodySuppressor(HideoutIntroClient::isSuppressingBody);
            });
        }
    }

    public static void start(StartHideoutIntroPacket packet) {
        if (packet == null) {
            return;
        }
        sofaPos = packet.sofaPos();
        facingYaw = packet.facingYaw();
        standPos = new Vec3(packet.standX(), packet.standY(), packet.standZ());
        drawLoadoutSlot = packet.drawLoadoutSlot();
        waitTicks = 0;
        elapsedTicks = 0;
        handedOverCamera = false;
        FIRED_CUES.clear();
        phase = Phase.AWAITING_WORLD;
    }

    public static boolean isActive() {
        return phase != Phase.IDLE;
    }

    private static boolean hasWeapon() {
        return drawLoadoutSlot != StartHideoutIntroPacket.NO_WEAPON;
    }

    /** Hides both vanilla/TaCZ first-person hands and First-person Model body arms while seated/rising. */
    public static boolean ownsHands(LivingEntity entity) {
        Minecraft mc = Minecraft.getInstance();
        return entity != null && entity == mc.player && isHidingHands();
    }

    public static boolean isHidingHands() {
        if (phase == Phase.AWAITING_WORLD) {
            return true;
        }
        if (phase != Phase.PLAYING) {
            return false;
        }
        return sampleFrame(0.0F).hidingHands();
    }

    /** Hides First-person Model's local body while the camera sits back on the sofa and rises. */
    public static boolean isSuppressingBody() {
        if (phase == Phase.AWAITING_WORLD) {
            return true;
        }
        if (phase != Phase.PLAYING) {
            return false;
        }
        return sampleFrame(0.0F).cameraControlled();
    }

    private static boolean isMovementLocked() {
        if (phase == Phase.AWAITING_WORLD) {
            return true;
        }
        if (phase != Phase.PLAYING) {
            return false;
        }
        return sampleFrame(0.0F).movementLocked();
    }

    private static Frame sampleFrame(float partialTick) {
        float t = (elapsedTicks + Mth.clamp(partialTick, 0.0F, 1.0F)) * SECONDS_PER_TICK;
        return HideoutIntroScenario.sample(t, hasWeapon());
    }

    private static boolean isLoadingScreen(Screen screen) {
        return screen instanceof ReceivingLevelScreen
                || screen instanceof LevelLoadingScreen
                || screen instanceof ProgressScreen
                || screen instanceof GenericDirtMessageScreen;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || phase == Phase.IDLE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null || !player.isAlive() || player.isDeadOrDying()
                || PlayerDeathClient.isActive()) {
            reset();
            return;
        }
        if (mc.isPaused()) {
            return;
        }

        if (phase == Phase.AWAITING_WORLD) {
            waitTicks++;
            if (waitTicks > MAX_WAIT_TICKS) {
                reset();
                return;
            }
            if (mc.screen != null) {
                if (!isLoadingScreen(mc.screen)) {
                    // Another gameplay UI (e.g. raid summary) opened on join: yield cleanly.
                    reset();
                }
                return;
            }
            // Wait 2 ticks after loading screen clears so chunks and camera settle cleanly.
            if (waitTicks < 2) {
                return;
            }
            alignPlayerView(player, facingYaw, 0.0F);
            elapsedTicks = 0;
            phase = Phase.PLAYING;
            return;
        }

        // Cancel if the player was teleported away during the seated/stand-up phase.
        Frame current = sampleFrame(0.0F);
        if (current.cameraControlled() && player.position().distanceToSqr(standPos) > 9.0D) {
            reset();
            return;
        }

        // Lock player rotation during the seated/stand-up cutscene so mouse motion never fights
        // the camera or snaps on handover once standing finishes.
        if (current.cameraControlled()) {
            alignPlayerView(player, facingYaw, 0.0F);
        } else if (!handedOverCamera) {
            // Exact seamless handover to native player camera at the end of stand-up.
            alignPlayerView(player, facingYaw, 0.0F);
            handedOverCamera = true;
        }

        elapsedTicks++;
        float elapsedSeconds = elapsedTicks * SECONDS_PER_TICK;
        fireCuesUpTo(mc, player, elapsedSeconds);

        // Once the weapon draw finishes (TaCZ clears clientStateLock), trigger native
        // inspect while the player already has full movement and camera control.
        if (hasWeapon() && elapsedSeconds >= HideoutIntroScenario.T_INSPECT_EARLIEST) {
            if (mc.screen != null || mc.options.keyAttack.isDown() || mc.options.keyUse.isDown()) {
                reset();
                return;
            }
            if (TaczInspectCompat.tryPlayInspectWhenReady()) {
                reset();
                return;
            }
        }

        if (elapsedSeconds >= HideoutIntroScenario.duration(hasWeapon())) {
            reset();
        }
    }

    private static void alignPlayerView(LocalPlayer player, float yaw, float pitch) {
        player.setYRot(yaw);
        player.setXRot(pitch);
        player.yRotO = yaw;
        player.xRotO = pitch;
        player.setYHeadRot(yaw);
        player.yHeadRotO = yaw;
    }

    private static void fireCuesUpTo(Minecraft mc, LocalPlayer player, float elapsedSeconds) {
        for (Cue cue : HideoutIntroScenario.cues(hasWeapon())) {
            if (elapsedSeconds >= cue.timeSeconds() && FIRED_CUES.add(cue.kind())) {
                playCue(mc, player, cue.kind());
            }
        }
    }

    private static void playCue(Minecraft mc, LocalPlayer player, CueKind kind) {
        switch (kind) {
            case CLOTH_HEAD -> playNonPositional(mc, ExampleMod.HIDEOUT_INTRO_CLOTH.get(), 0.62F, 0.94F);
            case SOFA_LEAN -> playNonPositional(mc, ExampleMod.HIDEOUT_INTRO_SOFA_LEAN.get(), 0.80F, 0.93F);
            case SOFA_RISE -> playNonPositional(mc, ExampleMod.HIDEOUT_INTRO_SOFA_RISE.get(), 0.92F, 0.94F);
            case GEAR_STAND -> playNonPositional(mc, ExampleMod.HIDEOUT_INTRO_GEAR_STAND.get(), 0.62F, 0.97F);
            case BOOT_STEP_1 -> playFloorStep(mc, 0.80F, 0.92F);
            case BOOT_STEP_2 -> playFloorStep(mc, 0.64F, 0.98F);
            case DRAW_WEAPON -> {
                if (drawLoadoutSlot == StartHideoutIntroPacket.WEAPON_IN_HAND) {
                    TaczInspectCompat.playDrawIfGunInHand();
                } else if (drawLoadoutSlot >= 0) {
                    ModNetworking.sendToServer(new DrawWeaponPacket(drawLoadoutSlot));
                }
            }
            case INSPECT_WEAPON -> {
                // Only launch inspect if the player hasn't opened a screen or started firing/aiming.
                if (mc.screen == null && !mc.options.keyAttack.isDown() && !mc.options.keyUse.isDown()) {
                    TaczInspectCompat.playInspectIfGunInHand();
                }
            }
        }
    }

    private static void playFloorStep(Minecraft mc, float volume, float pitch) {
        if (mc.level == null) {
            return;
        }
        BlockPos floorPos = BlockPos.containing(standPos.x, standPos.y - 0.2D, standPos.z);
        BlockState floor = mc.level.getBlockState(floorPos);
        SoundEvent step = floor.getSoundType(mc.level, floorPos, mc.player).getStepSound();
        playNonPositional(mc, step, volume, pitch);
    }

    private static void playNonPositional(Minecraft mc, SoundEvent event, float volume, float pitch) {
        if (event == null) {
            return;
        }
        mc.getSoundManager().play(new SimpleSoundInstance(
                event.getLocation(),
                SoundSource.PLAYERS,
                volume,
                pitch,
                SoundInstance.createUnseededRandom(),
                false, 0, SoundInstance.Attenuation.NONE,
                0.0D, 0.0D, 0.0D, true));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(RenderHandEvent event) {
        if (PlayerDeathClient.isDying()) {
            return;
        }
        if (isHidingHands()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!isMovementLocked()) {
            return;
        }
        var input = event.getInput();
        input.forwardImpulse = 0.0F;
        input.leftImpulse = 0.0F;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (isHidingHands()) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (isHidingHands()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (phase == Phase.IDLE || PlayerDeathClient.isDying()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || event.getCamera().getEntity() != player) {
            return;
        }
        float partialTick = (float) event.getPartialTick();
        Frame frame = phase == Phase.AWAITING_WORLD
                ? HideoutIntroScenario.sample(0.0F, hasWeapon())
                : sampleFrame(partialTick);

        if (frame.cameraControlled()) {
            alignPlayerView(player, facingYaw, 0.0F);
            event.setYaw(facingYaw + frame.yawDelta());
            event.setPitch(Mth.clamp(frame.pitchDeg(), -85.0F, 85.0F));
            event.setRoll(frame.rollDeg());
            if (mc.options.getCameraType().isFirstPerson()) {
                applyCameraPosition(mc, player, event.getCamera(), frame);
            }
        } else if (hasWeapon() && Math.abs(frame.rollDeg()) + Math.abs(frame.pitchDeg()) > 0.01F) {
            // Subtle sympathetic shoulder weight settle while drawing the weapon.
            event.setPitch(Mth.clamp(event.getPitch() + frame.pitchDeg(), -88.0F, 88.0F));
            event.setRoll(event.getRoll() + frame.rollDeg());
        }
    }

    private static void applyCameraPosition(Minecraft mc, LocalPlayer player, Camera camera, Frame frame) {
        if (CAMERA_SET_POSITION == null || mc.level == null) {
            return;
        }
        double yawRad = Math.toRadians(facingYaw);
        double fwdX = -Math.sin(yawRad);
        double fwdZ = Math.cos(yawRad);
        double rightX = -Math.cos(yawRad);
        double rightZ = -Math.sin(yawRad);

        double sofaCenterX = sofaPos.getX() + 0.5D;
        double sofaBaseY = sofaPos.getY();
        double sofaCenterZ = sofaPos.getZ() + 0.5D;

        Vec3 standEye = new Vec3(standPos.x, standPos.y + HideoutIntroScenario.STANDING_EYE_Y, standPos.z);
        Vec3 target = new Vec3(
                sofaCenterX + fwdX * frame.forwardOffset() + rightX * frame.rightOffset(),
                sofaBaseY + frame.eyeY(),
                sofaCenterZ + fwdZ * frame.forwardOffset() + rightZ * frame.rightOffset());

        Vec3 safe = clipCamera(mc, player, standEye, target);
        try {
            CAMERA_SET_POSITION.invoke(camera, safe.x, safe.y, safe.z);
        } catch (ReflectiveOperationException error) {
            LOGGER.debug("Failed to apply hideout intro camera position", error);
        }
    }

    private static Vec3 clipCamera(Minecraft mc, LocalPlayer player, Vec3 from, Vec3 to) {
        Vec3 delta = to.subtract(from);
        double dist = delta.length();
        if (dist < 1.0E-4D) {
            return to;
        }
        BlockHitResult hit = mc.level.clip(new ClipContext(
                from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.BLOCK
                && !hit.getBlockPos().equals(sofaPos)
                && !hit.getBlockPos().equals(sofaPos.above())) {
            double hitDist = hit.getLocation().distanceTo(from);
            double backedOff = Math.max(0.0D, hitDist - 0.16D);
            return from.add(delta.scale(backedOff / dist));
        }
        return to;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderGuiPost(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || phase == Phase.IDLE || PlayerDeathClient.isActive()) {
            return;
        }
        renderVeil(event.getGuiGraphics(),
                mc.getWindow().getGuiScaledWidth(),
                mc.getWindow().getGuiScaledHeight(),
                event.getPartialTick());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        if (phase != Phase.AWAITING_WORLD || PlayerDeathClient.isActive() || !isLoadingScreen(event.getScreen())) {
            return;
        }
        // Keep the frame gently dark while the loading screen hands off to the seated frame.
        renderVeil(event.getGuiGraphics(), event.getScreen().width, event.getScreen().height, event.getPartialTick());
    }

    private static void renderVeil(GuiGraphics graphics, int width, int height, float partialTick) {
        float fadeBlack;
        float eyelidClosed;
        if (phase == Phase.AWAITING_WORLD) {
            fadeBlack = 1.0F;
            eyelidClosed = 1.0F;
        } else {
            Frame frame = sampleFrame(partialTick);
            fadeBlack = frame.fadeBlack();
            eyelidClosed = frame.eyelidClosed();
        }
        if (fadeBlack <= 0.004F && eyelidClosed <= 0.006F) {
            return;
        }

        graphics.flush();
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(0.0F, 0.0F, 990.0F);
            if (eyelidClosed > 0.006F && fadeBlack < 0.99F) {
                int lid = Math.round(height * 0.40F * eyelidClosed);
                int feather = Math.max(18, Math.round(height * 0.12F));
                int edgeAlpha = Math.min(242, Math.round(242.0F * eyelidClosed));
                int solid = edgeAlpha << 24;
                graphics.fill(0, 0, width, lid, solid);
                graphics.fillGradient(0, lid, width, lid + feather, solid, 0x00000000);
                graphics.fill(0, height - lid, width, height, solid);
                graphics.fillGradient(0, height - lid - feather, width, height - lid, 0x00000000, solid);
            }
            if (fadeBlack > 0.004F) {
                int alpha = Math.min(255, Math.round(fadeBlack * 255.0F));
                graphics.fill(0, 0, width, height, alpha << 24);
            }
            graphics.flush();
        } finally {
            graphics.pose().popPose();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    @SubscribeEvent
    public static void onClone(ClientPlayerNetworkEvent.Clone event) {
        reset();
    }

    public static void reset() {
        phase = Phase.IDLE;
        waitTicks = 0;
        elapsedTicks = 0;
        handedOverCamera = false;
        FIRED_CUES.clear();
    }

    private static Method resolveCameraSetPosition() {
        try {
            return ObfuscationReflectionHelper.findMethod(
                    Camera.class, "m_90584_", double.class, double.class, double.class);
        } catch (RuntimeException error) {
            LOGGER.warn("Could not resolve Camera#setPosition (m_90584_); hideout intro will use rotation only", error);
            return null;
        }
    }
}
