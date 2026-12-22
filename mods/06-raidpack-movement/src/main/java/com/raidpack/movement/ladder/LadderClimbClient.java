package com.raidpack.movement.ladder;

import com.raidpack.ExampleMod;
import com.raidpack.anim.LadderClimbSolver;
import com.raidpack.client.watch.WatchClient;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.event.common.GunMeleeEvent;
import com.tacz.guns.api.event.common.GunReloadEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Client-side ladder climbing controller for Project Y:
 * <ul>
 *   <li>Detects active ladder/rope latch (distinguishing real climbing from brushing past a floor rung)</li>
 *   <li>Enforces the anatomical 1P neck cone ({@code +-78 deg} yaw with soft resistance {@code 58..78 deg},
 *       {@code -76..+74 deg} pitch) with smooth entry guidance when mounting from behind a hatch</li>
 *   <li>Applies subtle climbing effort camera roll/pitch micro-impulses</li>
 *   <li>Stows 1P held items/weapons cleanly while climbing and blocks firing a slung gun</li>
 *   <li>Plays material-matched rung contact and slide braking sounds</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class LadderClimbClient {
    private static final Map<AbstractClientPlayer, Float> FALLBACK_YAWS = new WeakHashMap<>();

    private static boolean localActive;
    private static LadderGeometry.Anchor localAnchor;
    private static float lastAllowedYawMc;
    private static boolean hasAllowedYaw;
    private static boolean entryGuiding;
    private static long lastFrameNanos;
    private static float camRollDeg;
    private static float camPitchDeg;
    private static int handAudioToggle;

    private LadderClimbClient() {
    }

    /** True when any player (local or remote) is actively climbing/hanging on a ladder or rope. */
    public static boolean isActivelyClimbing(@Nullable LivingEntity entity) {
        if (!(entity instanceof AbstractClientPlayer player) || !player.isAlive()
                || player.isSpectator() || player.isPassenger() || player.getAbilities().flying
                || player.isSwimming() || player.isFallFlying() || !player.onClimbable()) {
            return false;
        }
        if (player == Minecraft.getInstance().player && localActive) {
            return true;
        }
        if (!player.onGround()) {
            return true;
        }
        double vy = Math.abs(player.getY() - player.yOld);
        return vy > 0.035 || Math.abs(player.getDeltaMovement().y) > 0.05;
    }

    public static boolean isLocalClimbing() {
        return localActive && localAnchor != null;
    }

    @Nullable
    public static LadderGeometry.Anchor localAnchor() {
        return localActive ? localAnchor : null;
    }

    /** Resolves a stable climbable anchor for any player (preserving rope entry yaw across ticks). */
    @Nullable
    public static LadderGeometry.Anchor resolveAnchor(AbstractClientPlayer player) {
        if (!isActivelyClimbing(player)) {
            FALLBACK_YAWS.remove(player);
            return null;
        }
        float fallback = FALLBACK_YAWS.computeIfAbsent(player, p -> p.getYRot());
        LadderGeometry.Anchor anchor = LadderGeometry.resolve(player, fallback);
        if (anchor != null && !anchor.ropeMode()) {
            FALLBACK_YAWS.put(player, anchor.ladderYawMcDeg());
        }
        return anchor;
    }

    /** Called by {@code FirstPersonItemUseBridge} so FPM suppresses vanilla/dynamic hands during climb. */
    public static boolean ownsHands(LivingEntity entity) {
        Minecraft mc = Minecraft.getInstance();
        return localActive
                && entity != null
                && entity == mc.player
                && mc.getCameraEntity() == entity
                && mc.options.getCameraType().isFirstPerson();
    }

    /** Updated at 60 Hz by {@code CharacterAnimClient} from the local player's {@link LadderClimbSolver}. */
    public static void updateCameraImpulse(double rollRad, double pitchRad) {
        camRollDeg = (float) Math.toDegrees(rollRad);
        camPitchDeg = (float) Math.toDegrees(pitchRad);
    }

    /** Plays synchronized hand/foot/slide audio directly from solver phase-crossing events. */
    public static void playContactEvent(LocalPlayer player, String eventName, double intensity, boolean heavyArmor) {
        if (player == null || localAnchor == null || player.level() == null) {
            return;
        }
        SoundType st = localAnchor.blockState().getSoundType();
        SoundEvent sound;
        float volume;
        float pitch;
        if ("ladder_slide_start".equals(eventName)) {
            sound = st.getFallSound();
            volume = 0.24F;
            pitch = 1.25F;
        } else if ("ladder_slide_catch".equals(eventName)) {
            sound = st.getStepSound();
            volume = heavyArmor ? 0.52F : 0.40F;
            pitch = heavyArmor ? 0.78F : 0.90F;
        } else if (eventName.startsWith("ladder_hand")) {
            sound = st.getHitSound();
            volume = (float) (0.18 + 0.12 * intensity);
            pitch = 1.08F + ((handAudioToggle++ & 1) == 0 ? 0.04F : -0.04F);
        } else if (eventName.startsWith("ladder_foot")) {
            sound = st.getStepSound();
            volume = (float) ((heavyArmor ? 0.38 : 0.26) * (0.7 + 0.3 * intensity));
            pitch = heavyArmor ? 0.82F : 0.96F;
        } else {
            return;
        }
        player.level().playLocalSound(
                player.getX(), player.getY() + 0.8, player.getZ(),
                sound, SoundSource.PLAYERS, volume, pitch, false);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLadderRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        double frameDt = lastFrameNanos == 0L ? 0.016 : Mth.clamp((now - lastFrameNanos) * 1.0e-9, 0.0, 0.05);
        lastFrameNanos = now;

        LocalPlayer player = mc.player;
        if (mc.level == null || player == null || mc.isPaused()) {
            return;
        }
        refreshLocalState(player);
        if (!localActive || localAnchor == null || mc.screen != null) {
            return;
        }
        if (mc.getCameraEntity() != player || !mc.options.getCameraType().isFirstPerson()) {
            hasAllowedYaw = false;
            return;
        }
        applyCameraCone(player, localAnchor.ladderYawMcDeg(), frameDt);
    }

    @SubscribeEvent
    public static void onLadderClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null) {
            clearLocalState();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        refreshLocalState(player);
        if (localActive && localAnchor != null && mc.screen == null
                && mc.getCameraEntity() == player && mc.options.getCameraType().isFirstPerson()) {
            applyCameraCone(player, localAnchor.ladderYawMcDeg(), 0.0);
        }
    }

    private static void refreshLocalState(LocalPlayer player) {
        boolean eligible = player.isAlive() && !player.isSpectator() && !player.isPassenger()
                && !player.getAbilities().flying && !player.isSwimming() && !player.isFallFlying()
                && player.onClimbable();

        boolean shouldLatch = false;
        if (eligible) {
            if (!player.onGround()) {
                shouldLatch = true;
            } else if (localActive) {
                // Touching floor at bottom of ladder immediately releases latch so player can turn 180 and walk off!
                shouldLatch = player.getDeltaMovement().y > 0.04;
            } else {
                // Stepping onto a ladder from floor: latch as soon as player actively begins climbing up
                shouldLatch = player.getDeltaMovement().y > 0.06 || (player.getY() - player.yOld) > 0.06;
            }
        }

        if (shouldLatch) {
            float fallback = FALLBACK_YAWS.computeIfAbsent(player, AbstractClientPlayer::getYRot);
            LadderGeometry.Anchor anchor = LadderGeometry.resolve(player, fallback);
            if (anchor == null) {
                clearLocalState();
                return;
            }
            if (!anchor.ropeMode()) {
                FALLBACK_YAWS.put(player, anchor.ladderYawMcDeg());
            }
            if (!localActive) {
                WatchClient.interrupt();
                com.raidpack.client.PdaDeviceScene.interrupt();
                IClientPlayerGunOperator gunOp = IClientPlayerGunOperator.fromLocalPlayer(player);
                if (gunOp != null && gunOp.isAim()) {
                    gunOp.aim(false);
                }
                float rel = Mth.wrapDegrees(player.getYRot() - anchor.ladderYawMcDeg());
                entryGuiding = Math.abs(rel) > LadderClimbSolver.CAM_YAW_MAX_DEG;
                lastAllowedYawMc = player.getYRot();
                hasAllowedYaw = true;
            }
            localActive = true;
            localAnchor = anchor;
        } else if (localActive) {
            clearLocalState();
        }
    }

    private static void applyCameraCone(LocalPlayer player, float ladderYawMcDeg, double frameDt) {
        if (!hasAllowedYaw) {
            lastAllowedYawMc = player.getYRot();
            hasAllowedYaw = true;
        }
        float currentYaw = player.getYRot();
        float relNow = Mth.wrapDegrees(currentYaw - ladderYawMcDeg);

        float targetWorldYaw;
        if (entryGuiding) {
            // Player backed into a top ladder hatch facing away -> smoothly ease camera into nearest cone edge (~0.25s)
            float edgeRel = relNow >= 0.0F
                    ? (float) LadderClimbSolver.CAM_YAW_MAX_DEG
                    : (float) -LadderClimbSolver.CAM_YAW_MAX_DEG;
            if (Math.abs(relNow) <= LadderClimbSolver.CAM_YAW_MAX_DEG + 0.5) {
                entryGuiding = false;
                targetWorldYaw = currentYaw;
            } else if (frameDt > 0.0) {
                double alpha = 1.0 - Math.exp(-11.5 * frameDt);
                float nextRel = (float) (relNow + (edgeRel - relNow) * alpha);
                targetWorldYaw = ladderYawMcDeg + nextRel;
            } else {
                targetWorldYaw = currentYaw;
            }
        } else {
            float rawDelta = Mth.wrapDegrees(currentYaw - lastAllowedYawMc);
            float prevRel = Mth.wrapDegrees(lastAllowedYawMc - ladderYawMcDeg);
            LadderClimbSolver.NeckYawResult res = LadderClimbSolver.applyNeckYawCone(prevRel, rawDelta);
            targetWorldYaw = ladderYawMcDeg + (float) res.yawDeg();
        }

        float yawCorrection = Mth.wrapDegrees(targetWorldYaw - currentYaw);
        if (Math.abs(yawCorrection) > 1.0e-4F) {
            player.setYRot(currentYaw + yawCorrection);
            player.yRotO += yawCorrection;
        }
        lastAllowedYawMc = player.getYRot();

        float currentPitch = player.getXRot();
        float clampedPitch = (float) LadderClimbSolver.clampLadderPitch(currentPitch);
        float pitchCorrection = clampedPitch - currentPitch;
        if (Math.abs(pitchCorrection) > 1.0e-4F) {
            player.setXRot(clampedPitch);
            player.xRotO += pitchCorrection;
        }
    }

    @SubscribeEvent
    public static void onLadderCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (!localActive || player == null || event.getCamera().getEntity() != player
                || !mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        if (Math.abs(camRollDeg) > 1.0e-3F) {
            event.setRoll(event.getRoll() + camRollDeg);
        }
        if (Math.abs(camPitchDeg) > 1.0e-3F) {
            event.setPitch(event.getPitch() + camPitchDeg);
        }
    }

    /** Hide 1P held weapons/items cleanly while climbing so the 22-bone arms own the ladder rungs. */
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onLadderRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && ownsHands(mc.player)) {
            event.setCanceled(true);
        }
    }

    /** Prevent shooting or using stowed items while both hands grip the ladder, while still allowing hatches/doors/switches. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLadderInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!localActive) {
            return;
        }
        if (event.isAttack()) {
            event.setCanceled(true);
            event.setSwingHand(false);
            return;
        }
        if (event.isUseItem()) {
            if (isAimingAtLadderInteractable(Minecraft.getInstance())) {
                return;
            }
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    private static boolean isAimingAtLadderInteractable(Minecraft mc) {
        if (mc.level == null || !(mc.hitResult instanceof BlockHitResult bhr)) {
            return false;
        }
        BlockState state = mc.level.getBlockState(bhr.getBlockPos());
        return state.is(BlockTags.TRAPDOORS)
                || state.is(BlockTags.DOORS)
                || state.is(BlockTags.FENCE_GATES)
                || state.is(BlockTags.BUTTONS)
                || state.getBlock() instanceof LeverBlock;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLadderGunShoot(GunShootEvent event) {
        if (localActive && event.getLogicalSide().isClient()
                && event.getShooter() == Minecraft.getInstance().player && event.isCancelable()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLadderGunReload(GunReloadEvent event) {
        if (localActive && event.getLogicalSide().isClient()
                && event.getEntity() == Minecraft.getInstance().player && event.isCancelable()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLadderGunMelee(GunMeleeEvent event) {
        if (localActive && event.getLogicalSide().isClient()
                && event.getShooter() == Minecraft.getInstance().player && event.isCancelable()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLadderLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clearLocalState();
        FALLBACK_YAWS.clear();
    }

    private static void clearLocalState() {
        localActive = false;
        localAnchor = null;
        hasAllowedYaw = false;
        entryGuiding = false;
        camRollDeg = 0.0F;
        camPitchDeg = 0.0F;
        lastFrameNanos = 0L;
    }
}
