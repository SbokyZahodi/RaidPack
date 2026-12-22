package com.raidpack.client.anim;

import com.mojang.blaze3d.vertex.PoseStack;
import com.raidpack.ExampleMod;
import com.raidpack.ai.ambient.NpcActivity;
import com.raidpack.ai.compat.tacznpcs.client.NpcActivityClient;
import com.raidpack.ai.corpse.CorpseEntity;
import com.raidpack.ai.corpse.client.SkinningClient;
import com.raidpack.ai.hub.HubNpcDirector;
import com.raidpack.ai.trade.BaseNpcAttention;
import com.raidpack.ai.trade.BaseNpcBehavior;
import com.raidpack.ai.trade.BaseNpcPose;
import com.raidpack.ai.trade.BaseNpcState;
import com.raidpack.ai.trade.FenceEntity;
import com.raidpack.ai.trade.InformantEntity;
import com.raidpack.ai.trade.TraderEntity;
import com.raidpack.ai.trade.client.BaseNpcAnimator;
import com.raidpack.anim.AnimMath;
import com.raidpack.anim.AnimMath.Vec3d;
import com.raidpack.anim.CharacterAnimEngine;
import com.raidpack.anim.CharacterProfile;
import com.raidpack.anim.HumanoidLocomotion.Input;
import com.raidpack.anim.HumanoidSkeleton;
import com.raidpack.anim.LadderClimbSolver;
import com.raidpack.movement.ladder.LadderClimbClient;
import com.raidpack.movement.ladder.LadderGeometry;
import com.raidpack.armor.ArmorProfile;
import com.raidpack.client.HubNpcScreen;
import com.raidpack.client.NpcRenderContext;
import com.raidpack.client.PdaDeviceScene;
import com.raidpack.client.PlayerDeathClient;
import com.raidpack.client.ProjectYArmorClient;
import com.raidpack.client.ProjectYTraderScreen;
import com.raidpack.client.detector.DetectorFirstPersonAnimator;
import com.raidpack.client.model.LegacyArmorModel;
import com.raidpack.client.watch.WatchClient;
import com.raidpack.compat.firstperson.FirstPersonItemUseBridge;
import com.raidpack.compat.oculus.ShadowPassState;
import com.raidpack.content.ArtefactDetectorContent;
import com.raidpack.content.LegacyArmorContent;
import com.raidpack.content.LegacyArmorDefinition;
import com.raidpack.content.LegacyArmorItem;
import com.raidpack.trade.FieldTrade;
import com.raidpack.trade.TraderTrade;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.tacz.guns.api.item.IGun;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Client-side 20 Hz simulation driver and renderer bridge for the unified 22-bone
 * Project Y humanoid animation engine (third-person Players, First-Person Model
 * body pass, and nearby NPCs).
 *
 * <p>Dedicated first-person hand scenes (TaCZ guns, watch dial, PDA, detector, meds)
 * retain full ownership of the camera hands while our 22-bone rig renders the articulated
 * body/legs/DQS armor beneath them. Far entities beyond {@link LegacyArmorModel#ARTICULATED_DISTANCE_SQR}
 * seamlessly fall back to lightweight rigid/baked rendering.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class CharacterAnimClient {
    private static final double PLAYER_MAX_DIST_SQR = 28.0 * 28.0;
    private static final double NPC_TICK_DIST_SQR = 54.0 * 54.0;
    private static final double NPC_RENDER_DIST_SQR = LegacyArmorModel.ARTICULATED_DISTANCE_SQR;
    /** 60 Hz fixed simulation step — identical to anim-studio (eliminates 20 Hz Nyquist bounce/arc aliasing!). */
    private static final int SIM_HZ = 60;
    private static final double FIXED_DT = 1.0 / SIM_HZ;

    private static final Map<LivingEntity, Tracked> ENGINES = new WeakHashMap<>();
    private static ClientLevel currentWorld;
    private static WorldSurfaceSampler worldSampler;
    private static long frameCounter;
    private static long lastFrameNanos;
    private static double simAccumulator;
    private static double renderAlpha = 1.0;

    private static final class Tracked {
        final CharacterAnimEngine engine;
        double prevX;
        double prevY;
        double prevZ;
        double smoothVx;
        double smoothVy;
        double smoothVz;
        boolean wasGrounded;
        double offGroundGraceTime;
        long lastTouchedFrame;
        long prevShootCooldown;
        int lastGestureSeq = Integer.MIN_VALUE;
        boolean hasValidLookYaw;
        double lastValidLookYaw;
        double prevCamYaw;
        double prevCamPitch;
        final com.raidpack.anim.AnimSprings.CriticalSpring handYawLag =
                new com.raidpack.anim.AnimSprings.CriticalSpring(12.0, 0.0);
        final com.raidpack.anim.AnimSprings.CriticalSpring handPitchLag =
                new com.raidpack.anim.AnimSprings.CriticalSpring(12.0, 0.0);

        Tracked(CharacterAnimEngine engine, LivingEntity entity, long frame) {
            this.engine = engine;
            this.prevX = entity.getX();
            this.prevY = entity.getY();
            this.prevZ = entity.getZ();
            this.wasGrounded = entity.onGround();
            this.lastTouchedFrame = frame;
            this.prevCamYaw = entity.getYRot();
            this.prevCamPitch = entity.getXRot();
        }
    }

    /** Read-only snapshot for first-person walk/idle/landing hand feel (zero duplicate simulation). */
    public record FirstPersonHandMotion(
            double time,
            double gaitPhase,
            double moveWeight,
            double crouchBlend,
            double landingDip,
            double yawLag,
            double pitchLag) {
    }

    @Nullable
    public static FirstPersonHandMotion sampleLocalHandMotion(LocalPlayer player) {
        Tracked t = ENGINES.get(player);
        if (t == null) {
            return null;
        }
        var loco = t.engine.locomotion;
        return new FirstPersonHandMotion(
                loco.time,
                loco.gaitPhase,
                loco.moveWeight.value,
                loco.crouchBlend.value,
                loco.telemetry.landingDip,
                t.handYawLag.value,
                t.handPitchLag.value);
    }

    private CharacterAnimClient() {
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        if (mc.level != currentWorld) {
            ENGINES.clear();
            currentWorld = mc.level;
            worldSampler = currentWorld != null ? new WorldSurfaceSampler(currentWorld) : null;
            lastFrameNanos = now;
            simAccumulator = 0.0;
            renderAlpha = 1.0;
        }
        if (currentWorld == null || mc.isPaused()) {
            lastFrameNanos = now;
            return;
        }
        if (lastFrameNanos == 0L) {
            lastFrameNanos = now;
            return;
        }
        double frameDt = AnimMath.clamp((now - lastFrameNanos) * 1.0e-9, 0.0, 0.05);
        lastFrameNanos = now;
        simAccumulator = Math.min(simAccumulator + frameDt, FIXED_DT * 3.0);

        float partial = event.renderTickTime;
        var camPos = mc.gameRenderer.getMainCamera().getPosition();

        int steps = (int) Math.min(3, Math.floor(simAccumulator / FIXED_DT));
        if (steps > 0) {
            simAccumulator -= steps * FIXED_DT;
            for (int s = 1; s <= steps; s++) {
                frameCounter++;
                double stepFrac = (double) s / steps;

                // 1. Step nearby players at authentic 60 Hz using smoothly interpolated world coordinates
                for (AbstractClientPlayer player : currentWorld.players()) {
                    if (!player.isAlive() || player.isSpectator()) {
                        ENGINES.remove(player);
                        continue;
                    }
                    if (player != mc.player && player.distanceToSqr(camPos.x, camPos.y, camPos.z) > PLAYER_MAX_DIST_SQR * 1.4) {
                        continue;
                    }
                    stepPlayer(player, partial, stepFrac, FIXED_DT);
                }

                // 2. Step nearby AutoGunOperator & Trading/Base/Hub/Informant NPCs at 60 Hz
                for (var entity : currentWorld.entitiesForRendering()) {
                    if (entity instanceof AutoGunOperator npc) {
                        if (!npc.isAlive()) {
                            ENGINES.remove(npc);
                            continue;
                        }
                        if (npc.distanceToSqr(camPos.x, camPos.y, camPos.z) > NPC_TICK_DIST_SQR) {
                            continue;
                        }
                        stepNpc(npc, partial, stepFrac, FIXED_DT);
                    } else if (entity instanceof TraderEntity || entity instanceof FenceEntity || entity instanceof InformantEntity) {
                        Mob suitNpc = (Mob) entity;
                        if (!suitNpc.isAlive()) {
                            ENGINES.remove(suitNpc);
                            continue;
                        }
                        if (suitNpc.distanceToSqr(camPos.x, camPos.y, camPos.z) > NPC_TICK_DIST_SQR) {
                            continue;
                        }
                        stepSuitNpc(suitNpc, partial, stepFrac, FIXED_DT);
                    }
                }
            }
        }
        renderAlpha = AnimMath.clamp(simAccumulator / FIXED_DT, 0.0, 1.0);

        // 3. Evict stale entries no longer near camera
        if ((frameCounter & 127L) == 0L) {
            Iterator<Map.Entry<LivingEntity, Tracked>> it = ENGINES.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<LivingEntity, Tracked> e = it.next();
                if (!e.getKey().isAlive() || frameCounter - e.getValue().lastTouchedFrame > 180L) {
                    it.remove();
                }
            }
        }
    }

    @SubscribeEvent
    public static void onGunShoot(GunShootEvent event) {
        if (event.getLogicalSide().isClient() && event.getShooter() != null) {
            Tracked tracked = ENGINES.get(event.getShooter());
            if (tracked != null) {
                tracked.engine.triggerRecoil(1.0);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ENGINES.clear();
        currentWorld = null;
        worldSampler = null;
        lastFrameNanos = 0L;
        simAccumulator = 0.0;
    }

    private static Tracked getOrCreate(LivingEntity entity, CharacterProfile profile) {
        return getOrCreate(entity, profile, mcYawToEngineYaw(entity.yBodyRot));
    }

    private static Tracked getOrCreate(LivingEntity entity, CharacterProfile profile, double initialYaw) {
        Tracked tracked = ENGINES.get(entity);
        if (tracked == null) {
            Vec3d start = new Vec3d(entity.getX(), entity.getY(), entity.getZ());
            CharacterAnimEngine eng = new CharacterAnimEngine(profile, entity.getId(), start, initialYaw, SIM_HZ);
            if (worldSampler != null) {
                eng.reset(start, initialYaw, worldSampler);
            }
            tracked = new Tracked(eng, entity, frameCounter);
            ENGINES.put(entity, tracked);
        }
        tracked.lastTouchedFrame = frameCounter;
        tracked.engine.setProfile(profile);
        return tracked;
    }

    private static void stepPlayer(AbstractClientPlayer player, float partial, double stepFrac, double dt) {
        ItemStack armorStack = ProjectYArmorClient.armorFor(player);
        CharacterProfile profile = selectProfile(player, armorStack, false, true);
        Tracked tracked = getOrCreate(player, profile);

        Minecraft mc = Minecraft.getInstance();
        boolean isLocalFirstPerson = player == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson();
        tracked.engine.setFirstPersonMode(isLocalFirstPerson);

        double yawNow = Mth.rotLerp(partial, player.yRotO, player.getYRot());
        double pitchNow = Mth.lerp(partial, player.xRotO, player.getXRot());
        double yawDelta = Mth.wrapDegrees((float) (yawNow - tracked.prevCamYaw)) * (0.05 / dt);
        double pitchDelta = (pitchNow - tracked.prevCamPitch) * (0.05 / dt);
        tracked.prevCamYaw = yawNow;
        tracked.prevCamPitch = pitchNow;
        tracked.handYawLag.step(AnimMath.clamp(yawDelta, -14.0, 14.0), dt);
        tracked.handPitchLag.step(AnimMath.clamp(pitchDelta, -12.0, 12.0), dt);

        ItemStack mainHand = player.getInventory().getSelected();
        boolean holdingGun = !mainHand.isEmpty() && IGun.getIGunOrNull(mainHand) != null;
        boolean aiming = false;
        if (holdingGun) {
            if (player instanceof LocalPlayer local) {
                IClientPlayerGunOperator clientOp = IClientPlayerGunOperator.fromLocalPlayer(local);
                aiming = clientOp.isAim();
            } else {
                IGunOperator op = IGunOperator.fromLivingEntity(player);
                aiming = op.getSynIsAiming() || op.getSynAimingProgress() > 0.35F;
            }
            tracked.engine.setPostureClip(aiming ? "ads" : "low_ready");
        } else {
            tracked.engine.setPostureClip(null);
        }

        // Feed continuous watch-inspection weight (works for both local & remote players without dropping out of 22-bone rig!)
        tracked.engine.setWatchInspectWeight(WatchClient.frame(player, partial).wrist());

        double targetPx = Mth.lerp(partial, player.xOld, player.getX());
        double targetPy = Mth.lerp(partial, player.yOld, player.getY());
        double targetPz = Mth.lerp(partial, player.zOld, player.getZ());
        double px = AnimMath.lerp(tracked.prevX, targetPx, stepFrac);
        double py = AnimMath.lerp(tracked.prevY, targetPy, stepFrac);
        double pz = AnimMath.lerp(tracked.prevZ, targetPz, stepFrac);
        // Exact tick velocity (20 ticks/sec) gently filtered at 60 Hz for crisp responsive momentum
        double rawVx = (player.getX() - player.xOld) * 20.0;
        double rawVy = (player.getY() - player.yOld) * 20.0;
        double rawVz = (player.getZ() - player.zOld) * 20.0;
        double velAlpha = 1.0 - Math.exp(-26.0 * dt);
        tracked.smoothVx = AnimMath.lerp(tracked.smoothVx, rawVx, velAlpha);
        tracked.smoothVy = AnimMath.lerp(tracked.smoothVy, rawVy, velAlpha);
        tracked.smoothVz = AnimMath.lerp(tracked.smoothVz, rawVz, velAlpha);

        boolean grounded = resolveGrounded(player, tracked, px, py, pz, rawVy, dt);
        double landingSpeed = (!tracked.wasGrounded && grounded) ? Math.min(tracked.smoothVy, rawVy) : 0.0;
        tracked.prevX = px;
        tracked.prevY = py;
        tracked.prevZ = pz;
        tracked.wasGrounded = grounded;

        // Keep torso cleanly aligned with camera during all walking/strafing/backpedaling; only free-sprint follows velocity.
        boolean strafeMode = !player.isSprinting() || aiming || holdingGun;
        double lookYaw = mcYawToEngineYaw(Mth.rotLerp(partial, player.yHeadRotO, player.yHeadRot));
        double lookPitch = Math.toRadians(pitchNow);

        LadderGeometry.Anchor ladderAnchor = LadderClimbClient.resolveAnchor(player);
        boolean climbing = ladderAnchor != null;
        double rootX = px;
        double rootZ = pz;
        LadderClimbSolver.LadderInput ladderInput = LadderClimbSolver.LadderInput.NONE;
        if (climbing) {
            double ladderYaw = ladderAnchor.ladderYawEngine();
            double snappedX = ladderAnchor.rungCenterX();
            double snappedZ = ladderAnchor.rungCenterZ();
            if (!ladderAnchor.ropeMode() && ladderAnchor.wallNormal() != null) {
                double rungDist = LadderClimbSolver.RUNG_Z;
                snappedX += ladderAnchor.wallNormal().getStepX() * rungDist;
                snappedZ += ladderAnchor.wallNormal().getStepZ() * rungDist;
            }
            double snapBlend = AnimMath.clamp(tracked.engine.climbBlend.value, 0.0, 1.0);
            rootX = AnimMath.lerp(px, snappedX, snapBlend);
            rootZ = AnimMath.lerp(pz, snappedZ, snapBlend);
            double effectiveVy = player.isSuppressingSlidingDownLadder() ? 0.0 : tracked.smoothVy;
            double simClimbVy = LadderClimbSolver.mapMinecraftClimbVel(effectiveVy, true);
            double lookYawRelRad = AnimMath.angleDelta(ladderYaw, lookYaw);
            ladderInput = new LadderClimbSolver.LadderInput(
                    true,
                    ladderYaw,
                    simClimbVy,
                    null, // Auto: default descent = accelerated rail-slide, Shift = 4-point hold, W = rung climb!
                    lookYawRelRad,
                    lookPitch,
                    ladderAnchor.ropeMode(),
                    true,
                    py);
        }

        Input in = new Input(
                new Vec3d(rootX, py, rootZ),
                new Vec3d(tracked.smoothVx, tracked.smoothVy, tracked.smoothVz),
                lookYaw,
                lookPitch,
                climbing || grounded,
                climbing ? 0.0 : landingSpeed,
                !climbing && player.isSprinting() && !aiming,
                !climbing && player.isCrouching(),
                false,
                strafeMode);
        tracked.engine.stepFixed(in, worldSampler, dt, ladderInput);

        if (player instanceof LocalPlayer local && player == mc.player) {
            double climbW = AnimMath.clamp(tracked.engine.climbBlend.value, 0.0, 1.0);
            if (climbing || climbW > 0.01) {
                LadderClimbClient.updateCameraImpulse(
                        tracked.engine.ladder.camRollRad * climbW,
                        tracked.engine.ladder.camPitchRad * climbW);
                boolean heavy = profile == CharacterProfile.PLAYER_HEAVY;
                for (LadderClimbSolver.ClimbEvent ev : tracked.engine.ladder.events) {
                    LadderClimbClient.playContactEvent(local, ev.name(), ev.intensity(), heavy);
                }
            } else {
                LadderClimbClient.updateCameraImpulse(0.0, 0.0);
            }
        }
    }

    private static void stepNpc(AutoGunOperator npc, float partial, double stepFrac, double dt) {
        NpcActivity activity = NpcActivityClient.activity(npc);
        boolean shamble = activity == NpcActivity.SHAMBLE;
        ItemStack armorStack = npc.getItemBySlot(EquipmentSlot.CHEST);
        CharacterProfile profile = selectProfile(npc, armorStack, shamble, false);
        Tracked tracked = getOrCreate(npc, profile);

        ItemStack mainHand = npc.getMainHandItem();
        boolean holdingGun = !mainHand.isEmpty() && IGun.getIGunOrNull(mainHand) != null;
        long shootCd = holdingGun ? npc.getSynShootCoolDown() : 0L;
        if (shootCd > tracked.prevShootCooldown && shootCd > 0L) {
            tracked.engine.triggerRecoil(1.0);
        }
        tracked.prevShootCooldown = shootCd;

        double rawVx = (npc.getX() - npc.xOld) * 20.0;
        double rawVy = (npc.getY() - npc.yOld) * 20.0;
        double rawVz = (npc.getZ() - npc.zOld) * 20.0;

        boolean npcAiming = holdingGun && !activity.stowed() && activity == NpcActivity.READY
                && (npc.getSynIsAiming() || npc.getSynAimingProgress() > 0.20F || shootCd > 0L);
        if (holdingGun && !activity.stowed()) {
            tracked.engine.setPostureClip(npcAiming ? "ads" : "low_ready");
        } else {
            tracked.engine.setPostureClip(null);
        }

        double targetPx = Mth.lerp(partial, npc.xOld, npc.getX());
        double targetPy = Mth.lerp(partial, npc.yOld, npc.getY());
        double targetPz = Mth.lerp(partial, npc.zOld, npc.getZ());
        double px = AnimMath.lerp(tracked.prevX, targetPx, stepFrac);
        double py = AnimMath.lerp(tracked.prevY, targetPy, stepFrac);
        double pz = AnimMath.lerp(tracked.prevZ, targetPz, stepFrac);
        // Smooth across Minecraft's 3-tick remote entity update spacing so brief packet gaps do not trip stop-settle.
        double velAlpha = 1.0 - Math.exp(-14.0 * dt);
        tracked.smoothVx = AnimMath.lerp(tracked.smoothVx, rawVx, velAlpha);
        tracked.smoothVy = AnimMath.lerp(tracked.smoothVy, rawVy, velAlpha);
        tracked.smoothVz = AnimMath.lerp(tracked.smoothVz, rawVz, velAlpha);

        boolean grounded = resolveGrounded(npc, tracked, px, py, pz, rawVy, dt);
        double landingSpeed = (!tracked.wasGrounded && grounded) ? Math.min(tracked.smoothVy, rawVy) : 0.0;
        tracked.prevX = px;
        tracked.prevY = py;
        tracked.prevZ = pz;
        tracked.wasGrounded = grounded;

        boolean looting = activity == NpcActivity.SEARCH;
        double lookYaw = mcYawToEngineYaw(Mth.rotLerp(partial, npc.yHeadRotO, npc.yHeadRot));
        double lookPitch = Math.toRadians(Mth.lerp(partial, npc.xRotO, npc.getXRot()));

        // When looting a corpse (NpcScavengeGoal -> NpcActivity.SEARCH), face the nearest fallen body cleanly!
        if (looting && currentWorld != null) {
            CorpseEntity nearest = currentWorld.getEntitiesOfClass(
                    CorpseEntity.class, npc.getBoundingBox().inflate(3.5), CorpseEntity::isAlive)
                    .stream()
                    .min(Comparator.comparingDouble(npc::distanceToSqr))
                    .orElse(null);
            if (nearest != null) {
                double dx = nearest.getX() - npc.getX();
                double dz = nearest.getZ() - npc.getZ();
                if (dx * dx + dz * dz > 0.02) {
                    lookYaw = Math.atan2(dx, dz);
                }
            }
        }

        // Only strafe-align body to lookYaw when actively aiming/firing; walking patrols & alert searches face velocity.
        boolean strafeMode = npcAiming;
        boolean sprinting = Math.hypot(tracked.smoothVx, tracked.smoothVz) > 3.9 && !shamble;

        Input in = new Input(
                new Vec3d(px, py, pz),
                new Vec3d(tracked.smoothVx, tracked.smoothVy, tracked.smoothVz),
                lookYaw,
                lookPitch,
                grounded,
                landingSpeed,
                sprinting,
                npc.isCrouching() && !looting,
                looting,
                strafeMode);
        tracked.engine.stepFixed(in, worldSampler, dt);
    }

    private static void stepSuitNpc(Mob npc, float partial, double stepFrac, double dt) {
        LegacyArmorDefinition def = suitDefinitionFor(npc);
        boolean heavySuit = isHeavySuit(def);
        CharacterProfile profile;
        if (npc instanceof FenceEntity) {
            profile = CharacterProfile.HEAVY;
        } else if (npc instanceof InformantEntity) {
            profile = CharacterProfile.CAUTIOUS;
        } else {
            profile = heavySuit ? CharacterProfile.HEAVY : CharacterProfile.STALKER;
        }

        double initialYaw = (npc instanceof BaseNpcState st && st.usesBaseNpcPosture() && st.hasHomeYaw())
                ? mcYawToEngineYaw(st.getHomeYaw())
                : mcYawToEngineYaw(npc.yBodyRot);
        Tracked tracked = getOrCreate(npc, profile, initialYaw);

        double rawVx = (npc.getX() - npc.xOld) * 20.0;
        double rawVy = (npc.getY() - npc.yOld) * 20.0;
        double rawVz = (npc.getZ() - npc.zOld) * 20.0;
        double targetPx = Mth.lerp(partial, npc.xOld, npc.getX());
        double targetPy = Mth.lerp(partial, npc.yOld, npc.getY());
        double targetPz = Mth.lerp(partial, npc.zOld, npc.getZ());
        double px = AnimMath.lerp(tracked.prevX, targetPx, stepFrac);
        double py = AnimMath.lerp(tracked.prevY, targetPy, stepFrac);
        double pz = AnimMath.lerp(tracked.prevZ, targetPz, stepFrac);
        double velAlpha = 1.0 - Math.exp(-24.0 * dt);
        tracked.smoothVx = AnimMath.lerp(tracked.smoothVx, rawVx, velAlpha);
        tracked.smoothVy = AnimMath.lerp(tracked.smoothVy, rawVy, velAlpha);
        tracked.smoothVz = AnimMath.lerp(tracked.smoothVz, rawVz, velAlpha);

        boolean grounded = resolveGrounded(npc, tracked, px, py, pz, rawVy, dt);
        double landingSpeed = (!tracked.wasGrounded && grounded) ? Math.min(tracked.smoothVy, rawVy) : 0.0;
        tracked.prevX = px;
        tracked.prevY = py;
        tracked.prevZ = pz;
        tracked.wasGrounded = grounded;

        double horizSpeed = Math.hypot(tracked.smoothVx, tracked.smoothVz);
        boolean moving = horizSpeed > 0.14;
        double lookYaw;
        double lookPitch;

        if (npc instanceof BaseNpcState state && state.usesBaseNpcPosture()) {
            BaseNpcPose.Input bi = BaseNpcAnimator.buildInput(npc, state, currentWorld);
            double homeYawEng = mcYawToEngineYaw(bi.homeYaw());
            if (!tracked.hasValidLookYaw) {
                tracked.lastValidLookYaw = bi.hasLookTarget() ? mcYawToEngineYaw(bi.lookYaw()) : homeYawEng;
                tracked.hasValidLookYaw = true;
            } else if (bi.hasLookTarget()) {
                tracked.lastValidLookYaw = mcYawToEngineYaw(bi.lookYaw());
            }

            boolean engagedOrTrading = bi.mode() == BaseNpcBehavior.AttentionMode.ENGAGED
                    || bi.mode() == BaseNpcBehavior.AttentionMode.TRADING;
            lookYaw = (bi.hasLookTarget() || engagedOrTrading) ? tracked.lastValidLookYaw : homeYawEng;
            lookPitch = bi.hasLookTarget()
                    ? Math.toRadians(Mth.clamp(bi.lookPitch(), -26.0F, 30.0F))
                    : 0.0;

            if (moving) {
                tracked.engine.setStationaryFacing(false, 0.0, 40.0);
                tracked.engine.setPostureClip(null);
            } else {
                if (engagedOrTrading) {
                    tracked.engine.setStationaryFacing(true, lookYaw, 16.0);
                } else {
                    tracked.engine.setStationaryFacing(true, homeYawEng, 12.0);
                }

                if (bi.routine() == BaseNpcBehavior.IdleRoutine.RELAXED_LEFT) {
                    tracked.engine.setIdleStanceSide(+1);
                } else if (bi.routine() == BaseNpcBehavior.IdleRoutine.RELAXED_RIGHT) {
                    tracked.engine.setIdleStanceSide(-1);
                }

                boolean fence = bi.role() == BaseNpcBehavior.Role.FENCE;
                String posture;
                if (bi.mode() == BaseNpcBehavior.AttentionMode.TRADING) {
                    posture = fence ? "fence_trading" : "trader_trading";
                } else if (bi.mode() == BaseNpcBehavior.AttentionMode.ENGAGED) {
                    posture = fence ? "fence_idle" : "trader_idle";
                } else {
                    posture = switch (bi.routine()) {
                        case INSPECT_GEAR -> fence ? "fence_inspect_gear" : "trader_inspect_gear";
                        case SURVEY_ROOM -> "npc_survey_room";
                        case ADJUST_POSTURE -> "npc_adjust_posture";
                        default -> fence ? "fence_idle" : "trader_idle";
                    };
                }
                tracked.engine.setPostureClip(posture);
            }

            if (tracked.lastGestureSeq == Integer.MIN_VALUE) {
                tracked.lastGestureSeq = bi.gestureSeq();
            } else if (bi.gestureSeq() != tracked.lastGestureSeq) {
                tracked.lastGestureSeq = bi.gestureSeq();
                switch (bi.gestureType()) {
                    case GREET_NOD -> tracked.engine.playActionClip("npc_greet_nod");
                    case TRADE_OPEN -> tracked.engine.playActionClip("npc_trade_open");
                    case DEAL_COMPLETE -> tracked.engine.playActionClip("npc_deal_complete");
                    default -> {
                    }
                }
            }
        } else if (npc instanceof InformantEntity) {
            lookYaw = mcYawToEngineYaw(Mth.rotLerp(partial, npc.yHeadRotO, npc.yHeadRot));
            lookPitch = Math.toRadians(Mth.clamp(Mth.lerp(partial, npc.xRotO, npc.getXRot()), -26.0F, 30.0F));
            tracked.engine.setStationaryFacing(false, 0.0, 26.0);
            tracked.engine.setPostureClip(moving ? null : "informant_idle");
        } else {
            // Hub workers (hub:*) and mobile Field Caravan Traders (FieldTrade.ROAMER)
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer local = mc.player;
            boolean hubServiceOpen = mc.screen instanceof HubNpcScreen hs && hs.entityId() == npc.getId();
            boolean fieldTradeOpen = !hubServiceOpen
                    && npc instanceof TraderEntity te
                    && FieldTrade.isFieldTrader(te.getTraderId())
                    && mc.screen instanceof ProjectYTraderScreen
                    && local != null && local.isAlive()
                    && npc.distanceToSqr(local) <= 36.0D;

            if ((hubServiceOpen || fieldTradeOpen) && local != null && local.isAlive()) {
                double dx = local.getX() - npc.getX();
                double dz = local.getZ() - npc.getZ();
                if (dx * dx + dz * dz >= 0.25D) {
                    lookYaw = mcYawToEngineYaw(BaseNpcAttention.yawTo(npc.getX(), npc.getZ(), local.getX(), local.getZ()));
                    lookPitch = Math.toRadians(Mth.clamp(BaseNpcAttention.pitchTo(
                            npc.getX(), npc.getEyeY(), npc.getZ(),
                            local.getX(), local.getEyeY(), local.getZ()), -26.0F, 30.0F));
                    tracked.lastValidLookYaw = lookYaw;
                    tracked.hasValidLookYaw = true;
                } else {
                    lookYaw = tracked.hasValidLookYaw ? tracked.lastValidLookYaw : mcYawToEngineYaw(npc.yBodyRot);
                    lookPitch = 0.0;
                }
                if (moving) {
                    tracked.engine.setStationaryFacing(false, 0.0, 40.0);
                    tracked.engine.setPostureClip(null);
                } else {
                    tracked.engine.setStationaryFacing(true, lookYaw, 16.0);
                    tracked.engine.setPostureClip(heavySuit ? "fence_trading" : "trader_trading");
                }
            } else {
                lookYaw = mcYawToEngineYaw(Mth.rotLerp(partial, npc.yHeadRotO, npc.yHeadRot));
                lookPitch = Math.toRadians(Mth.clamp(Mth.lerp(partial, npc.xRotO, npc.getXRot()), -26.0F, 30.0F));
                if (moving) {
                    tracked.engine.setStationaryFacing(false, 0.0, 40.0);
                    tracked.engine.setPostureClip(null);
                } else {
                    tracked.engine.setStationaryFacing(false, 0.0, 26.0);
                    String idleClip = "trader_idle";
                    if (npc instanceof TraderEntity te) {
                        var station = HubNpcDirector.station(te);
                        if (station != null) {
                            idleClip = switch (station.role()) {
                                case "guard", "scout" -> "informant_idle";
                                case "technician" -> "fence_idle";
                                default -> "trader_idle";
                            };
                        }
                    }
                    tracked.engine.setPostureClip(idleClip);
                }
            }
        }

        boolean sprinting = horizSpeed > 3.9;
        Input in = new Input(
                new Vec3d(px, py, pz),
                new Vec3d(tracked.smoothVx, tracked.smoothVy, tracked.smoothVz),
                lookYaw,
                lookPitch,
                grounded,
                landingSpeed,
                sprinting,
                npc.isCrouching(),
                false,
                false);
        tracked.engine.stepFixed(in, worldSampler, dt);
    }

    @Nullable
    private static LegacyArmorDefinition suitDefinitionFor(Mob npc) {
        if (npc instanceof TraderEntity trader) {
            return LegacyArmorContent.definition(TraderTrade.suitIdForTrader(trader.getTraderId()));
        }
        if (npc instanceof FenceEntity) {
            return LegacyArmorContent.definition("ozk");
        }
        if (npc instanceof InformantEntity) {
            return LegacyArmorContent.definition("albatros_scout");
        }
        return null;
    }

    private static boolean isHeavySuit(@Nullable LegacyArmorDefinition def) {
        if (def == null) {
            return false;
        }
        ArmorProfile.WeightClass wc = def.profile().weightClass();
        return wc == ArmorProfile.WeightClass.HEAVY || wc == ArmorProfile.WeightClass.SUPER_HEAVY;
    }

    private static CharacterProfile selectProfile(LivingEntity entity, ItemStack armorStack,
                                                  boolean shamble, boolean isPlayer) {
        if (!isPlayer && (shamble || (entity.getMaxHealth() > 0.0F && entity.getHealth() / entity.getMaxHealth() < 0.35F))) {
            return CharacterProfile.WOUNDED;
        }
        boolean heavy = false;
        if (armorStack.getItem() instanceof LegacyArmorItem item) {
            ArmorProfile.WeightClass wc = item.definition().profile().weightClass();
            heavy = wc == ArmorProfile.WeightClass.HEAVY || wc == ArmorProfile.WeightClass.SUPER_HEAVY;
        }
        if (isPlayer) {
            return heavy ? CharacterProfile.PLAYER_HEAVY : CharacterProfile.PLAYER_STALKER;
        }
        return heavy ? CharacterProfile.HEAVY : CharacterProfile.STALKER;
    }

    private static boolean resolveGrounded(LivingEntity entity, Tracked tracked,
                                           double px, double py, double pz, double rawVy, double dt) {
        boolean rawOnGround = entity.onGround();
        if (rawOnGround) {
            tracked.offGroundGraceTime = 0.0;
            return true;
        }
        double deltaY = entity.getDeltaMovement().y;
        if (deltaY > 0.10 || rawVy > 0.80) {
            tracked.offGroundGraceTime = 1.0;
            return false;
        }
        tracked.offGroundGraceTime += dt;
        double clearance = worldSampler != null
                ? worldSampler.heightAboveSupport(px, py, pz)
                : Double.POSITIVE_INFINITY;
        return com.raidpack.anim.HumanoidLocomotion.resolveGroundedHysteresis(
                false, deltaY, rawVy, tracked.wasGrounded, tracked.offGroundGraceTime, clearance);
    }

    private static double mcYawToEngineYaw(float mcYawDeg) {
        // Minecraft yaw: 0=+Z (South), +90=-X (West), -90=+X (East) -> engineYaw = -radians(mcYaw)
        return AnimMath.wrapAngle(-Math.toRadians(mcYawDeg));
    }

    /**
     * Articulated 22-bone render hook for BOTH third-person players AND the local
     * First-Person Model (FPM) body pass (showing articulated legs, knees, 2-Bone IK,
     * torso, and DQS armor when looking down or walking/sprinting in first person!).
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        if (event.isCanceled() || ShadowPassState.active() || NpcRenderContext.active()) {
            return;
        }
        if (!(event.getEntity() instanceof AbstractClientPlayer player)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean firstPersonCam = player == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson();
        boolean fpmBodyPass = firstPersonCam && FirstPersonArticulatedBridge.isFpmBodyPass();
        if (firstPersonCam && !fpmBodyPass) {
            return;
        }
        if (!isPlayerArticulatedEligible(player, fpmBodyPass)) {
            return;
        }
        Tracked tracked = ENGINES.get(player);
        if (tracked == null) {
            return;
        }
        var camPos = mc.gameRenderer.getMainCamera().getPosition();
        double distSqr = fpmBodyPass ? 0.0 : player.distanceToSqr(camPos.x, camPos.y, camPos.z);
        if (distSqr > PLAYER_MAX_DIST_SQR) {
            return;
        }

        float partial = event.getPartialTick();
        CharacterAnimEngine.RenderState rs = fpmBodyPass
                ? tracked.engine.sampleFirstPersonBodyState(renderAlpha)
                : tracked.engine.sampleRenderState(renderAlpha);

        // Anchor directly to the 60 Hz sampled rootOrigin so there is ZERO frame lag or FPM position mismatch
        // at any framerate, while compensating vanilla PlayerRenderer.getRenderOffset (-0.125 Y while crouching).
        net.minecraft.world.phys.Vec3 renderOff = event.getRenderer().getRenderOffset(player, partial);
        Vec3d origin = rs.rootOrigin();
        double renderX = origin.x() + renderOff.x;
        double renderY = origin.y() + renderOff.y;
        double renderZ = origin.z() + renderOff.z;

        ItemStack armorStack = ProjectYArmorClient.armorFor(player);
        LegacyArmorItem armorItem = armorStack.getItem() instanceof LegacyArmorItem item ? item : null;

        ArticulatedCharacterRenderer.PartMask mask;
        if (fpmBodyPass && rs.isClimbing()) {
            // Exact 1:1 mirror of anim-studio 1P Ladder Bodycam framing:
            // FirstPersonLadderBridge zeroes FPM's generic offset, so aligning skelEyeWorld to
            // the player's eye height places both climbing arms, wristwatch, knees & boots identically
            // to anim-studio while keeping shoulders & bulky Bulat pauldrons behind the lens across +-78 deg!
            Vec3d headPos = rs.world().worldPos[HumanoidSkeleton.HEAD];
            double ladderYaw = mcYawToEngineYaw(LadderClimbClient.localAnchor() != null
                    ? LadderClimbClient.localAnchor().ladderYawMcDeg()
                    : player.getYRot());
            double camYawEng = mcYawToEngineYaw(Mth.rotLerp(partial, player.yRotO, player.getYRot()));
            double yawRelRad = AnimMath.clamp(AnimMath.angleDelta(ladderYaw, camYawEng),
                    -LadderClimbSolver.CAM_YAW_MAX_DEG * AnimMath.DEG2RAD,
                    LadderClimbSolver.CAM_YAW_MAX_DEG * AnimMath.DEG2RAD);
            double pitchDeg = Mth.lerp(partial, player.xRotO, player.getXRot());
            double lookDownW = AnimMath.clamp((pitchDeg - 25.0) / 49.0, 0.0, 1.0);
            double turnSideW = AnimMath.clamp(Math.abs(Math.toDegrees(yawRelRad)) / LadderClimbSolver.CAM_YAW_MAX_DEG, 0.0, 1.0);

            boolean hasArmor = armorItem != null;
            double armorOvershoot = hasArmor
                    ? Math.max(0.06, com.raidpack.client.ArmorPlayerSkin.model(armorItem).chestFrontOvershoot())
                    : 0.0;
            double armorLift = hasArmor ? 0.085 : 0.0;
            double armorFwd = hasArmor ? Math.min(0.055, armorOvershoot * 0.65) : 0.0;

            // Local ladder-space eye offset relative to head neck pivot
            double eyeOffX = Math.sin(yawRelRad) * (0.048 + (hasArmor ? 0.032 : 0.0) * turnSideW);
            double eyeOffY = 0.258 + armorLift + turnSideW * (hasArmor ? 0.030 : 0.015);
            double eyeOffZ = 0.012 + armorFwd + lookDownW * 0.14 + Math.cos(yawRelRad) * 0.02;
            Vec3d eyeDeltaWorld = new Vec3d(eyeOffX, eyeOffY, eyeOffZ).rotateY(ladderYaw);
            Vec3d skelEyeWorld = headPos.add(eyeDeltaWorld);

            double mcEyeHeight = player.getEyeHeight();
            renderX = skelEyeWorld.x() + renderOff.x;
            renderY = skelEyeWorld.y() - mcEyeHeight + renderOff.y;
            renderZ = skelEyeWorld.z() + renderOff.z;

            // Keep BOTH articulated climbing arms + wristwatch visible; hide head; weapon is slung on back!
            mask = new ArticulatedCharacterRenderer.PartMask(true, false, false, false, true);
        } else if (fpmBodyPass) {
            // PoseStack ALREADY includes FPM's base camera-back offset (~0.25m stand / ~0.27m crouch).
            // Add Polygon's exact 1P setback (+0.13..+0.20m) plus extra chest-depth clearance when wearing
            // bulky armor plates (e.g. Altyn, Bulat) so chest/collar never obstruct thighs, knees, or boots!
            double bodyYaw = tracked.engine.locomotion.bodyYaw;
            double armorBack = armorItem != null
                    ? Math.min(0.08, com.raidpack.client.ArmorPlayerSkin.model(armorItem).chestFrontOvershoot() * 0.72)
                    : 0.0;
            double extraBack = CharacterAnimEngine.firstPersonExtraBack(
                    rs.telemetry().sprintBlend, rs.telemetry().crouchBlend) + armorBack;
            renderX += Math.sin(bodyYaw) * extraBack;
            renderZ += Math.cos(bodyYaw) * extraBack;

            boolean hideArms = FirstPersonArticulatedBridge.shouldHideArms(player)
                    || FirstPersonItemUseBridge.ownsHands(player)
                    || player.isUsingItem()
                    || player.getXRot() < 34.0F;
            boolean hideLeft = hideArms;
            boolean hideRight = hideArms;
            boolean hideItems = hideArms;
            if (player instanceof LocalPlayer local && !SkinningClient.ownsHands(local)) {
                if (WatchClient.ownsHands(local)) {
                    // WatchFirstPersonAnimator renders the close-up left wrist; keep the right body arm relaxed below.
                    hideLeft = true;
                    hideRight = !WatchClient.frame(player, partial).showsRightBodyArm();
                    hideItems = true;
                } else if (DetectorFirstPersonAnimator.ownsHands(local)
                        || com.raidpack.ai.client.ScannerFirstPersonAnimator.ownsHands(local)) {
                    // Mirror FirstPersonDetectorBodyBridge: detector/scanner renders main hand at camera, body keeps off-arm.
                    boolean mainRight = player.getMainArm() == HumanoidArm.RIGHT;
                    hideRight = mainRight;
                    hideLeft = !mainRight;
                    hideItems = true;
                }
            }
            // When both arms and head are hidden and the camera looks straight ahead or upward,
            // the set-back torso/legs sit well below the bottom frustum plane — skip rendering completely.
            if (hideLeft && hideRight && hideItems) {
                double halfFov = Math.min(65.0, mc.options.fov().get() * 0.55);
                if (player.getXRot() + halfFov < 42.0) {
                    event.setCanceled(true);
                    return;
                }
            }
            mask = new ArticulatedCharacterRenderer.PartMask(true, hideLeft, hideRight, hideItems, true);
        } else {
            if (rs.isClimbing()) {
                // In 3P, lock the climbing skeleton smoothly onto the ladder rail centerline in world space
                double entityX = Mth.lerp(partial, player.xOld, player.getX());
                double entityZ = Mth.lerp(partial, player.zOld, player.getZ());
                renderX = AnimMath.lerp(origin.x(), entityX, rs.climbWeight()) + renderOff.x;
                renderZ = AnimMath.lerp(origin.z(), entityZ, rs.climbWeight()) + renderOff.z;
            }
            mask = ArticulatedCharacterRenderer.PartMask.FULL_PLAYER;
        }

        boolean slim = "slim".equals(player.getModelName());
        boolean bloodied = PlayerDeathClient.isBloodied(player);
        int bloodVariant = bloodied ? PlayerDeathClient.bloodVariant() : 0;

        ArticulatedCharacterRenderer.render(
                player,
                rs,
                renderX, renderY, renderZ,
                player.getSkinTextureLocation(),
                slim,
                armorItem,
                distSqr <= LegacyArmorModel.DETAIL_DISTANCE_SQR,
                bloodied,
                bloodVariant,
                player.getInventory().getSelected(),
                player.getOffhandItem(),
                false,
                true,
                mask,
                event.getPoseStack(),
                event.getMultiBufferSource(),
                event.getPackedLight());
        event.setCanceled(true);
    }

    private static boolean isPlayerArticulatedEligible(AbstractClientPlayer player, boolean fpmBodyPass) {
        Minecraft mc = Minecraft.getInstance();
        if (!player.isAlive() || player.isSpectator() || player.isInvisible()
                || player.isSleeping() || player.isPassenger()
                || player.isSwimming() || player.isVisuallySwimming()
                || player.isFallFlying() || player.getAbilities().flying) {
            return false;
        }
        Pose pose = player.getPose();
        if (pose == Pose.SWIMMING || pose == Pose.FALL_FLYING || pose == Pose.SLEEPING) {
            return false;
        }
        if (PlayerDeathClient.isDying() && player == mc.player) {
            return false;
        }
        // In the first-person FPM body pass, arms & held items are already masked whenever
        // 1P hands/TaCZ/PDA/watch/detector/meds own them, so keep our 22-bone legs & torso active!
        if (fpmBodyPass) {
            return !FirstPersonItemUseBridge.isBodySuppressed();
        }
        // Third-person hand-override exclusions (note: Watch inspection stays INSIDE our 22-bone engine!)
        if (player.isUsingItem() || SkinningClient.ownsHands(player)) {
            return false;
        }
        if (player instanceof LocalPlayer local && PdaDeviceScene.ownsHands(local)) {
            return false;
        }
        ItemStack selected = player.getInventory().getSelected();
        if (ArtefactDetectorContent.isAnyDetector(selected)
                || selected.getItem() instanceof com.raidpack.ai.events.AnomalyScannerItem) {
            return false;
        }
        // Let TaCZ's own third-person animator play reload/draw/bolt/melee animations cleanly
        if (IGun.getIGunOrNull(selected) != null) {
            IGunOperator op = IGunOperator.fromLivingEntity(player);
            if (op.getSynReloadState().getCountDown() > 0L
                    || op.getSynDrawCoolDown() > 0L
                    || op.getSynIsBolting()
                    || op.getSynMeleeCoolDown() > 0L) {
                return false;
            }
        }
        return true;
    }

    /**
     * Called by {@code AmbientNpcRenderer} to render nearby patrol, shambling, and corpse-looting
     * NPCs with the unified 22-bone articulated engine and DQS armor.
     *
     * @return {@code true} if rendered articulated; {@code false} to use the legacy renderer fallback.
     */
    public static boolean tryRenderArticulatedNpc(AutoGunOperator npc, float partialTick,
                                                  PoseStack poseStack, MultiBufferSource buffers, int packedLight) {
        if (ShadowPassState.active() || npc.isInvisible() || !npc.isAlive()
                || npc.isPassenger() || npc.isInWaterOrBubble() || npc.isFallFlying()) {
            return false;
        }
        NpcActivity activity = NpcActivityClient.activity(npc);
        if (activity.seated()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        var camPos = mc.gameRenderer.getMainCamera().getPosition();
        double distSqr = npc.distanceToSqr(camPos.x, camPos.y, camPos.z);
        if (distSqr > NPC_RENDER_DIST_SQR) {
            return false;
        }

        Tracked tracked = ENGINES.get(npc);
        if (tracked == null) {
            return false;
        }

        ItemStack chest = npc.getItemBySlot(EquipmentSlot.CHEST);
        @Nullable LegacyArmorItem armorItem = chest.getItem() instanceof LegacyArmorItem item ? item : null;

        CharacterAnimEngine.RenderState rs = tracked.engine.sampleRenderState(renderAlpha);
        Vec3d origin = rs.rootOrigin();
        ArticulatedCharacterRenderer.render(
                npc,
                rs,
                origin.x(), origin.y(), origin.z(),
                npc.getPlayerSkin(),
                npc.isSlim(),
                armorItem,
                distSqr <= LegacyArmorModel.DETAIL_DISTANCE_SQR,
                false,
                0,
                npc.getMainHandItem(),
                npc.getOffhandItem(),
                activity.stowed(),
                true,
                ArticulatedCharacterRenderer.PartMask.FULL_NPC,
                poseStack,
                buffers,
                packedLight);
        return true;
    }

    /**
     * Called by {@code TraderRenderer}, {@code FenceRenderer}, and {@code InformantRenderer}
     * to render nearby trading, base, hub, caravan, and informant NPCs on the unified 22-bone
     * articulated engine with DQS armor skinning and 2-Bone IK stepping.
     *
     * @return {@code true} if rendered articulated; {@code false} to fall back to the rigid/baked path.
     */
    public static boolean tryRenderArticulatedSuitNpc(Mob npc,
                                                      @Nullable LegacyArmorDefinition definition,
                                                      float partialTick,
                                                      PoseStack poseStack,
                                                      MultiBufferSource buffers,
                                                      int packedLight) {
        if (ShadowPassState.active() || definition == null || npc.isInvisible() || !npc.isAlive()
                || npc.isPassenger() || npc.isInWaterOrBubble() || npc.isFallFlying()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        var camPos = mc.gameRenderer.getMainCamera().getPosition();
        double distSqr = npc.distanceToSqr(camPos.x, camPos.y, camPos.z);
        if (distSqr > NPC_RENDER_DIST_SQR) {
            return false;
        }
        Tracked tracked = ENGINES.get(npc);
        if (tracked == null) {
            return false;
        }

        CharacterAnimEngine.RenderState rs = tracked.engine.sampleRenderState(renderAlpha);
        Vec3d origin = rs.rootOrigin();
        ArticulatedCharacterRenderer.renderSuitOnly(
                rs,
                origin.x(), origin.y(), origin.z(),
                definition,
                distSqr <= LegacyArmorModel.DETAIL_DISTANCE_SQR,
                poseStack,
                buffers,
                packedLight);
        return true;
    }
}
