package com.raidpack.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import com.raidpack.ExampleMod;
import com.raidpack.combat.PlayerDeathScenario;
import com.raidpack.combat.PlayerDeathScenario.ArmPose;
import com.raidpack.combat.PlayerDeathScenario.Cue;
import com.raidpack.combat.PlayerDeathScenario.Frame;
import com.raidpack.combat.PlayerDeathScenario.ImpactStyle;
import com.raidpack.combat.PlayerDeathScenario.Kind;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderArmEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.EnumSet;

/**
 * Client-side controller for the three first-person death choreographies:
 * camera motion and collision-safe eye drop, first-person arm poses, scarlet
 * blood overlay state, cue-synchronized real audio, and seamless blackout to respawn.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class PlayerDeathClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Method CAMERA_SET_POSITION = resolveCameraSetPosition();
    private static final float SECONDS_PER_TICK = 0.05F;

    private enum Phase {
        IDLE,
        DYING,
        AWAITING_RESPAWN,
        RESPAWN_FADE
    }

    private static Phase phase = Phase.IDLE;
    private static Kind activeKind = Kind.TORSO;
    private static ImpactStyle impactStyle = ImpactStyle.NONE;
    private static int elapsedTicks;
    private static int fadeTicks;
    private static int bloodVariant;
    private static float anchorYaw;
    private static float anchorPitch;
    private static Vec3 anchorEyePos = Vec3.ZERO;
    private static boolean anchorCaptured;
    private static final EnumSet<PlayerDeathScenario.CueKind> FIRED_CUES =
            EnumSet.noneOf(PlayerDeathScenario.CueKind.class);

    private PlayerDeathClient() {
    }

    public static void start(Kind kind, ImpactStyle style) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        activeKind = kind == null ? Kind.TORSO : kind;
        impactStyle = style == null ? ImpactStyle.NONE : style;
        phase = Phase.DYING;
        elapsedTicks = 0;
        fadeTicks = 0;
        FIRED_CUES.clear();
        bloodVariant = player != null
                ? Math.floorMod(player.getId() ^ (int) player.level().getGameTime(), PlayerDeathBloodPattern.VARIANTS)
                : 0;
        captureAnchor(player);
        fireCuesUpTo(0.015F);
    }

    /** Fallback when vanilla opens a DeathScreen before our packet arrives. */
    public static void ensureStarted() {
        if (phase == Phase.IDLE || phase == Phase.RESPAWN_FADE) {
            start(Kind.TORSO, ImpactStyle.NONE);
        }
    }

    public static boolean isDying() {
        return phase == Phase.DYING || phase == Phase.AWAITING_RESPAWN;
    }

    /**
     * True while the local player is in an active death sequence or waiting
     * through zero-HP frames before respawn, so screen-space effects stay
     * visible until blackout instead of snapping off on death.
     */
    public static boolean preserveScreenEffects(LocalPlayer player) {
        return isDying() || (player != null && player.isDeadOrDying());
    }

    public static boolean isActive() {
        return phase != Phase.IDLE;
    }

    public static boolean ownsHands(Entity entity) {
        Minecraft mc = Minecraft.getInstance();
        return isDying() && entity != null && entity == mc.player;
    }

    public static boolean shouldRequestRespawn() {
        if (phase != Phase.DYING) {
            return false;
        }
        float elapsed = elapsedTicks * SECONDS_PER_TICK;
        return elapsed >= activeKind.respawnRequestTime();
    }

    public static void markRespawnRequested() {
        if (phase == Phase.DYING) {
            phase = Phase.AWAITING_RESPAWN;
        }
    }

    public static boolean isBloodied(Entity entity) {
        Minecraft mc = Minecraft.getInstance();
        if (entity == null || entity != mc.player) {
            return false;
        }
        return isDying() || entity instanceof LocalPlayer lp && lp.isDeadOrDying();
    }

    public static float bloodAlpha(Entity entity, float partialTick) {
        if (!isBloodied(entity)) {
            return 0.0F;
        }
        if (phase == Phase.AWAITING_RESPAWN) {
            return 1.0F;
        }
        if (phase == Phase.DYING) {
            return sampleFrame(partialTick).modelBlood();
        }
        return 1.0F;
    }

    public static int bloodVariant() {
        return bloodVariant;
    }

    public static Frame currentFrame(float partialTick) {
        if (phase == Phase.DYING) {
            return sampleFrame(partialTick);
        }
        if (phase == Phase.AWAITING_RESPAWN) {
            Frame end = PlayerDeathScenario.sample(activeKind, activeKind.deathDuration());
            return new Frame(end.eyeHeight(), end.slumpRight(), end.slumpBack(),
                    end.pitchDelta(), end.yawDelta(), end.roll(), end.fovDelta(),
                    end.leftArm(), end.rightArm(), 1.0F, 1.0F, 0.0F, 0.0F, 0.0F, 1.0F);
        }
        return null;
    }

    /** Returns blackout alpha in [0, 1] during the post-respawn fade-in. */
    public static float respawnFadeAlpha(float partialTick) {
        if (phase != Phase.RESPAWN_FADE) {
            return 0.0F;
        }
        float t = (fadeTicks + Mth.clamp(partialTick, 0.0F, 1.0F)) * SECONDS_PER_TICK;
        float progress = Mth.clamp(t / Math.max(0.1F, activeKind.respawnFade()), 0.0F, 1.0F);
        return 1.0F - PlayerDeathScenario.smoothstep(0.0F, 1.0F, progress);
    }

    private static Frame sampleFrame(float partialTick) {
        float t = (elapsedTicks + Mth.clamp(partialTick, 0.0F, 1.0F)) * SECONDS_PER_TICK;
        return PlayerDeathScenario.sample(activeKind, t);
    }

    private static void captureAnchor(LocalPlayer player) {
        if (player == null) {
            anchorCaptured = false;
            return;
        }
        anchorYaw = player.getYRot();
        anchorPitch = Mth.clamp(player.getXRot(), -35.0F, 35.0F);
        anchorEyePos = player.getEyePosition(1.0F);
        anchorCaptured = true;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null) {
            reset();
            return;
        }
        if (mc.isPaused()) {
            return;
        }

        if (phase == Phase.DYING) {
            if (player.isAlive() && !player.isDeadOrDying() && elapsedTicks > 4) {
                enterRespawnFade();
                return;
            }
            if (!anchorCaptured) {
                captureAnchor(player);
            }
            elapsedTicks++;
            fireCuesUpTo(elapsedTicks * SECONDS_PER_TICK);
        } else if (phase == Phase.AWAITING_RESPAWN) {
            if (player.isAlive() && !player.isDeadOrDying()) {
                enterRespawnFade();
            }
        } else if (phase == Phase.RESPAWN_FADE) {
            fadeTicks++;
            if (fadeTicks * SECONDS_PER_TICK >= activeKind.respawnFade()) {
                reset();
            }
        }
    }

    private static void enterRespawnFade() {
        phase = Phase.RESPAWN_FADE;
        fadeTicks = 0;
        anchorCaptured = false;
        FIRED_CUES.clear();
    }

    private static void fireCuesUpTo(float elapsedSeconds) {
        for (Cue cue : PlayerDeathScenario.cues(activeKind)) {
            if (elapsedSeconds >= cue.timeSeconds() && FIRED_CUES.add(cue.kind())) {
                playCue(cue.kind());
            }
        }
    }

    private static void playCue(PlayerDeathScenario.CueKind cue) {
        Minecraft mc = Minecraft.getInstance();
        switch (cue) {
            case HEARTBEAT_1 -> playNonPositional(mc, ExampleMod.ZONE_HEARTBEAT.get(), 0.68F, 1.00F);
            case HEARTBEAT_2 -> playNonPositional(mc, ExampleMod.ZONE_HEARTBEAT.get(), 0.58F, 0.92F);
            case HEARTBEAT_FADE -> playNonPositional(mc, ExampleMod.ZONE_HEARTBEAT.get(), 0.44F, 0.82F);
            case CONTAM_COUGH -> {
                playNonPositional(mc, ExampleMod.DEATH_COUGH_FULL.get(), 0.94F, 1.00F);
                playNonPositional(mc, ExampleMod.DEATH_CLOTH_LIFT.get(), 0.28F, 1.02F);
            }
            case BODY_FALL_SIDE -> playNonPositional(mc, ExampleMod.DEATH_FALL_SIDE.get(), 0.96F, 1.00F);
            case HEADSHOT_SNAP -> playNonPositional(mc, ExampleMod.DEATH_HEADSHOT_SNAP.get(), 1.00F, 1.00F);
            case SILENCE_CUT -> mc.getSoundManager().stop();
            case TORSO_HIT -> {
                if (impactStyle == ImpactStyle.MUTANT) {
                    playNonPositional(mc, ExampleMod.COMBAT_MUTANT_HIT.get(), 0.96F, 0.96F);
                    playNonPositional(mc, ExampleMod.COMBAT_FLESH_HIT.get(), 0.78F, 0.86F);
                } else {
                    playNonPositional(mc, ExampleMod.COMBAT_FLESH_HIT.get(), 0.95F, 0.94F);
                    playNonPositional(mc, ExampleMod.COMBAT_ARMOR_HIT.get(), 0.52F, 0.88F);
                }
            }
            case KNEES_HIT -> playNonPositional(mc, ExampleMod.DEATH_FALL_KNEES.get(), 0.66F, 1.00F);
            case BODY_FALL_BACK -> playNonPositional(mc, ExampleMod.DEATH_FALL_BACK.get(), 1.00F, 1.00F);
        }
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

    /** Suppresses vanilla's goofy "oof" hurt/death sounds while our death audio is playing. */
    @SubscribeEvent
    public static void onPlaySound(PlaySoundEvent event) {
        if (!isDying() || event.getSound() == null) {
            return;
        }
        ResourceLocation id = event.getSound().getLocation();
        if ("minecraft".equals(id.getNamespace())) {
            String path = id.getPath();
            if (path.startsWith("entity.player.death") || path.startsWith("entity.player.hurt")) {
                event.setSound(null);
            }
        }
    }

    /** Drives camera orientation and collision-safe eye drop during the death sequence. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!isDying()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || event.getCamera().getEntity() != player) {
            return;
        }
        if (!anchorCaptured) {
            captureAnchor(player);
        }
        Frame frame = currentFrame((float) event.getPartialTick());
        if (frame == null) {
            return;
        }

        event.setYaw(anchorYaw + frame.yawDelta());
        event.setPitch(Mth.clamp(anchorPitch + frame.pitchDelta(), -88.0F, 88.0F));
        event.setRoll(frame.roll());

        if (mc.options.getCameraType().isFirstPerson()) {
            applyCameraPosition(mc, player, event.getCamera(), frame);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (!isDying()) {
            return;
        }
        Frame frame = currentFrame((float) event.getPartialTick());
        if (frame != null && Math.abs(frame.fovDelta()) > 0.01F) {
            event.setFOV(Mth.clamp(event.getFOV() + frame.fovDelta(), 35.0D, 115.0D));
        }
    }

    private static void applyCameraPosition(Minecraft mc, LocalPlayer player, Camera camera, Frame frame) {
        if (CAMERA_SET_POSITION == null || mc.level == null) {
            return;
        }
        double yawRad = Math.toRadians(anchorYaw);
        // Minecraft facing forward = (-sin(yaw), 0, cos(yaw)), right = (-cos(yaw), 0, -sin(yaw))
        double fwdX = -Math.sin(yawRad);
        double fwdZ = Math.cos(yawRad);
        double rightX = -Math.cos(yawRad);
        double rightZ = -Math.sin(yawRad);

        double dy = frame.eyeHeight() - PlayerDeathScenario.STANDING_EYE_Y;
        double targetX = anchorEyePos.x + rightX * frame.slumpRight() - fwdX * frame.slumpBack();
        double targetY = anchorEyePos.y + dy;
        double targetZ = anchorEyePos.z + rightZ * frame.slumpRight() - fwdZ * frame.slumpBack();

        Vec3 target = new Vec3(targetX, targetY, targetZ);
        Vec3 safePos = clipCamera(mc, player, anchorEyePos, target);
        try {
            CAMERA_SET_POSITION.invoke(camera, safePos.x, safePos.y, safePos.z);
        } catch (ReflectiveOperationException error) {
            LOGGER.debug("Failed to apply death camera position", error);
        }
    }

    private static Vec3 clipCamera(Minecraft mc, LocalPlayer player, Vec3 from, Vec3 to) {
        Vec3 delta = to.subtract(from);
        double dist = delta.length();
        if (dist < 1.0E-4D) {
            return to;
        }
        BlockHitResult hit = mc.level.clip(new ClipContext(
                from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.BLOCK) {
            double hitDist = hit.getLocation().distanceTo(from);
            double backedOff = Math.max(0.0D, hitDist - 0.16D);
            return from.add(delta.scale(backedOff / dist));
        }
        return to;
    }

    /** Renders both first-person arms during active death choreography (called from DeathHandGuardClient). */
    public static void renderFirstPersonHands(RenderHandEvent event, LocalPlayer player) {
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND || player.isInvisible()) {
            return;
        }
        Frame frame = currentFrame(event.getPartialTick());
        if (frame == null || frame.blackout() >= 0.995F) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();

        renderArm(pose, buffer, light, player, renderer, false, frame.leftArm());
        renderArm(pose, buffer, light, player, renderer, true, frame.rightArm());
    }

    private static void renderArm(PoseStack pose, MultiBufferSource buffer, int light,
                                  LocalPlayer player, PlayerRenderer renderer,
                                  boolean right, ArmPose arm) {
        // Skip lowered/inactive arms cleanly so no stub ever pokes into the bottom edge.
        if (arm.y() <= -1.04F) {
            return;
        }
        pose.pushPose();
        try {
            // Camera-anchored base (matches WatchArmScene): strips vanilla bobHurt/bobView
            // and keeps the cut shoulder end well below the bottom frustum edge.
            pose.last().pose().identity();
            pose.last().normal().identity();
            pose.translate(arm.x(), arm.y(), arm.z());
            pose.mulPose(Axis.ZP.rotationDegrees(arm.rz()));
            pose.mulPose(Axis.YP.rotationDegrees(arm.ry()));
            pose.mulPose(Axis.XP.rotationDegrees(arm.rx()));
            pose.scale(0.86F, 1.48F, 0.86F);
            float pivot = ("slim".equals(player.getModelName()) ? 5.5F : 6.0F) / 16.0F;
            pose.translate(right ? pivot : -pivot, -10.0F / 16.0F, 0.0F);
            if (right) {
                renderer.renderRightHand(pose, buffer, light, player);
            } else {
                renderer.renderLeftHand(pose, buffer, light, player);
            }
        } finally {
            pose.popPose();
        }
    }

    /**
     * When the player wears no sleeve armor (so LegacyArmorFirstPersonRenderer does not cancel
     * RenderArmEvent), draw the bare skin arm + sleeve with our scarlet death blood overlay.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderUnarmoredArm(RenderArmEvent event) {
        if (event.isCanceled() || !isBloodied(event.getPlayer())) {
            return;
        }
        AbstractClientPlayer player = event.getPlayer();
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) {
            return;
        }
        PlayerModel<AbstractClientPlayer> model = renderer.getModel();
        boolean right = event.getArm() == HumanoidArm.RIGHT;
        ModelPart arm = right ? model.rightArm : model.leftArm;
        ModelPart sleeve = right ? model.rightSleeve : model.leftSleeve;

        model.attackTime = 0.0F;
        model.crouching = false;
        model.swimAmount = 0.0F;
        model.setupAnim(player, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
        arm.xRot = 0.0F;
        sleeve.xRot = 0.0F;

        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();
        ResourceLocation skin = player.getSkinTextureLocation();
        ResourceLocation blood = PlayerDeathBloodTextures.skinOverlay(bloodVariant);

        arm.render(pose, buffer.getBuffer(RenderType.entitySolid(skin)), light, OverlayTexture.NO_OVERLAY);
        arm.render(pose, buffer.getBuffer(RenderType.entityTranslucent(blood)), light, OverlayTexture.NO_OVERLAY);
        if (player.isModelPartShown(right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE)) {
            sleeve.render(pose, buffer.getBuffer(RenderType.entityTranslucent(skin)), light, OverlayTexture.NO_OVERLAY);
            sleeve.render(pose, buffer.getBuffer(RenderType.entityTranslucent(blood)), light, OverlayTexture.NO_OVERLAY);
        }
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    public static void reset() {
        phase = Phase.IDLE;
        elapsedTicks = 0;
        fadeTicks = 0;
        anchorCaptured = false;
        FIRED_CUES.clear();
    }

    private static Method resolveCameraSetPosition() {
        try {
            return ObfuscationReflectionHelper.findMethod(
                    Camera.class, "m_90584_", double.class, double.class, double.class);
        } catch (RuntimeException error) {
            LOGGER.warn("Could not resolve Camera#setPosition (m_90584_); death camera will use rotation only", error);
            return null;
        }
    }
}
