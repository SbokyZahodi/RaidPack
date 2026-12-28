package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Owns local hands and simulation time. The screen renders the independent 3D rig. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class PdaDeviceScene {
    private static final PdaDeviceMotion MOTION = new PdaDeviceMotion();
    private static LocalPlayer owner;
    private static ClientLevel world;
    private static float lastPartial;
    private static ProjectYPdaScreen stowingScreen;
    private static ProjectYPdaScreen renderedInGuiPass;
    private static boolean opensMap;
    private static Runnable onPowerOn;
    private static Runnable onPowerOff;
    private static Runnable onPowerStop;

    private PdaDeviceScene() { }

    static void setPowerAudio(Runnable powerOn, Runnable powerOff, Runnable powerStop) {
        onPowerOn = powerOn;
        onPowerOff = powerOff;
        onPowerStop = powerStop;
    }

    private static void resetOwner(Minecraft mc) {
        if (owner != mc.player || world != mc.level) {
            releaseStowing();
            if (onPowerStop != null) onPowerStop.run();
            owner = mc.player;
            world = mc.level;
            renderedInGuiPass = null;
            MOTION.reset();
            lastPartial = 0;
            opensMap = false;
        }
    }

    public static void requestOpen() {
        requestOpen(false);
    }

    public static void requestOpenMap() {
        requestOpen(true);
    }

    static boolean opensMap() { return opensMap; }

    private static boolean isClimbingLadder(LocalPlayer player) {
        return player != null && (com.raidpack.movement.ladder.LadderClimbClient.isLocalClimbing()
                || (player.onClimbable() && !player.onGround()));
    }

    /** Immediately stows/cancels an open or mid-draw PDA (e.g. when grabbing a ladder). */
    public static void interrupt() {
        Minecraft mc = Minecraft.getInstance();
        releaseStowing();
        renderedInGuiPass = null;
        if (onPowerStop != null) onPowerStop.run();
        MOTION.reset();
        opensMap = false;
        if (mc.screen instanceof ProjectYPdaScreen) {
            mc.setScreen(null);
        }
    }

    private static void requestOpen(boolean map) {
        Minecraft mc = Minecraft.getInstance();
        resetOwner(mc);
        if (stowingScreen != null) return;
        if (owner == null || !owner.isAlive() || owner.isSpectator() || mc.screen != null) return;
        // Do not steal either hand from an in-progress food/medical action or ladder climb.
        if (owner.isUsingItem() || isClimbingLadder(owner)) return;
        opensMap = map;
        MOTION.open(!owner.getInventory().getSelected().isEmpty()
                || !owner.getInventory().offhand.get(0).isEmpty());
        if (MOTION.deviceVisible()) mc.setScreen(new ProjectYPdaScreen());
    }

    /** Also covers returning from JourneyMap / the raid report. */
    static void screenOpened() {
        resetOwner(Minecraft.getInstance());
        if (!MOTION.deviceVisible()) MOTION.show();
    }

    public static boolean ownsHands(LocalPlayer player) {
        return player != null && owner == player && world == player.level() && player.isAlive() && !player.isSpectator()
                && !isClimbingLadder(player) && MOTION.deviceVisible();
    }

    public static boolean useDevice() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && ownsHands(mc.player) && mc.getCameraEntity() == mc.player
                && mc.options.getCameraType().isFirstPerson();
    }

    static PdaDeviceMotion.Pose sample() {
        Minecraft mc = Minecraft.getInstance();
        // Screen.render receives Timer.tickDelta (frame duration), NOT the
        // interpolation fraction used by the world/hand pass. Reading that
        // argument as partialTick quantizes this scene to the 20 Hz tick rate.
        if (!mc.isPaused()) lastPartial = mc.getFrameTime();
        return MOTION.sample(lastPartial);
    }

    static float screenPower() {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isPaused()) lastPartial = mc.getFrameTime();
        return MOTION.screenPower(lastPartial);
    }

    static boolean ready() { return MOTION.ready(); }

    static void beginStow(ProjectYPdaScreen screen) {
        MOTION.close(lastPartial);
        stowingScreen = screen;
    }

    static boolean retains(ProjectYPdaScreen screen) { return stowingScreen == screen; }

    private static void releaseStowing() {
        ProjectYPdaScreen screen = stowingScreen;
        stowingScreen = null;
        if (renderedInGuiPass == screen) renderedInGuiPass = null;
        if (screen != null) screen.releasePresentation();
    }

    static boolean consumeRenderedInGuiPass(ProjectYPdaScreen screen) {
        if (renderedInGuiPass == screen) {
            renderedInGuiPass = null;
            return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            renderedInGuiPass = null;
        }
    }

    /**
     * Draws the first-person 3D PDA (both active and stowing) before HUD shaders,
     * combat/anomaly overlays, and field HUD indicators so screen and character
     * effects remain visible instead of being covered by the device.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void renderDevicePre(RenderGuiEvent.Pre event) {
        renderedInGuiPass = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || !useDevice()) {
            return;
        }
        if (mc.screen instanceof ProjectYPdaScreen screen) {
            if (screen.renderDeviceInGuiPass(event.getGuiGraphics())) {
                renderedInGuiPass = screen;
            }
        } else if (stowingScreen != null && mc.screen == null && MOTION.deviceVisible()) {
            stowingScreen.renderStowing(event.getGuiGraphics());
        }
    }
    public static boolean screenDetached() { return !MOTION.deviceVisible(); }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        resetOwner(mc);
        if (owner == null || !owner.isAlive() || owner.isSpectator() || isClimbingLadder(owner)) {
            releaseStowing();
            if (onPowerStop != null) onPowerStop.run();
            MOTION.reset();
            if (mc.screen instanceof ProjectYPdaScreen) mc.setScreen(null);
            return;
        }
        if (MOTION.deviceVisible() && !(mc.screen instanceof ProjectYPdaScreen)
                && (stowingScreen == null || mc.screen != null)) {
            // A different GUI owns presentation now. Do not hide its hands
            // waiting for an invisible tail; reopening starts a fresh draw.
            if (onPowerStop != null) onPowerStop.run();
            MOTION.reset();
            releaseStowing();
        }
        if (mc.isPaused()) return;
        if (MOTION.phase() == PdaDeviceMotion.Phase.LOWER && mc.screen != null) MOTION.reset();
        boolean lowering = MOTION.phase() == PdaDeviceMotion.Phase.LOWER;
        float distance = (float) Math.hypot(owner.getX() - owner.xo, owner.getZ() - owner.zo);
        boolean grounded = owner.onGround() && !owner.isPassenger() && !owner.isInWater()
                && !owner.getAbilities().flying;
        MOTION.tick(distance, grounded, owner.isCrouching());
        if (MOTION.consumePowerOnEvent() && onPowerOn != null) {
            onPowerOn.run();
        }
        if (MOTION.consumePowerOffEvent() && onPowerOff != null) {
            onPowerOff.run();
        }
        if (!MOTION.deviceVisible()) releaseStowing();
        if (lowering && MOTION.deviceVisible() && mc.screen == null) {
            mc.setScreen(new ProjectYPdaScreen());
        }
    }

    /**
     * Claim BOTH events before TaCZ / its Oculus bridge. Drawing does not
     * depend on either event reaching a late subscriber, or even on the main
     * hand event existing (offhand maps and replacement renderers included).
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void renderHands(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || owner != mc.player || world != mc.level || !owner.isAlive()
                || mc.getCameraEntity() != owner || !mc.options.getCameraType().isFirstPerson()) return;
        if (ownsHands(owner)) {
            event.setCanceled(true);
            return;
        }
        if (!MOTION.active() || event.isCanceled()) return;
        float lower = MOTION.lower(mc.isPaused() ? 0 : event.getPartialTick());
        boolean right = (event.getHand() == InteractionHand.MAIN_HAND) == (owner.getMainArm() == HumanoidArm.RIGHT);
        float side = right ? 1 : -1;
        PoseStack pose = event.getPoseStack();
        pose.translate(side * .56F, -.52F, -.72F);
        pose.mulPose(Axis.XP.rotationDegrees(-48 * lower));
        pose.mulPose(Axis.ZP.rotationDegrees(-side * 8 * lower));
        pose.translate(-side * .56F, .52F, .72F);
        pose.translate(-side * .10F * lower, -.95F * lower, -.12F * lower);
    }
}
