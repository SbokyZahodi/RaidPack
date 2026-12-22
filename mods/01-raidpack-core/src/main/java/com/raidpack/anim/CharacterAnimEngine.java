package com.raidpack.anim;

import com.raidpack.anim.AnimClip.FiredEvent;
import com.raidpack.anim.AnimMath.Vec3d;
import com.raidpack.anim.AnimSprings.CriticalSpring;
import com.raidpack.anim.AnimSprings.DampedSpring;
import com.raidpack.anim.HumanoidLocomotion.AnimEvent;
import com.raidpack.anim.HumanoidLocomotion.Input;
import com.raidpack.anim.HumanoidLocomotion.Telemetry;
import com.raidpack.anim.HumanoidSkeleton.SkeletonPose;
import com.raidpack.anim.HumanoidSkeleton.WorldTransforms;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;

/**
 * Unified fixed-tick (20 Hz Minecraft or custom Hz) animation engine for both
 * the Player and NPCs.
 *
 * <p>Simulation strictly advances on fixed ticks via {@link #stepFixed}; render
 * sampling via {@link #sampleRenderState(double)} is a pure side-effect-free
 * interpolation between {@code prevPose} and {@code currPose} using {@code partialTick}.</p>
 */
public final class CharacterAnimEngine {
    public record LoggedEvent(long tick, double time, String name, String kind) {
    }

    public record RenderState(
            SkeletonPose pose,
            WorldTransforms world,
            Vec3d rootOrigin,
            Telemetry telemetry,
            boolean hasRifle,
            boolean rifleSlung,
            boolean muzzleFlash,
            boolean isAds,
            boolean isLooting,
            double lootWeight,
            double tacSprintWeight,
            double watchWeight,
            boolean isClimbing,
            double climbWeight,
            LadderClimbSolver.LadderMode ladderMode,
            double ladderScrollY,
            double ladderCamRoll,
            double ladderCamPitch) {
    }

    public final HumanoidLocomotion locomotion;
    public final LadderClimbSolver ladder;
    private double fixedDt;

    private AnimClip.Instance postureLayer;
    private AnimClip.Instance tacSprintLayer;
    private final CriticalSpring tacSprintBlend = new CriticalSpring(9.0, 0.0);
    private AnimClip.Instance lootLayer;
    private AnimClip.Instance actionLayer;
    private final List<AnimClip.Instance> fadingLayers = new ArrayList<>(4);
    private double watchInspectWeight;
    private final SkeletonPose watchScratch = new SkeletonPose();

    public final CriticalSpring climbBlend = new CriticalSpring(12.0, 0.0);
    private final SkeletonPose climbScratch = new SkeletonPose();
    private double activeLadderYaw;
    private boolean climbingInput;

    public final DampedSpring recoilKickSpring = new DampedSpring(24.0, 0.72, 0.0);
    public final DampedSpring recoilClimbSpring = new DampedSpring(21.0, 0.76, 0.0);
    private double muzzleFlashTimer;

    private final SkeletonPose prevPose = new SkeletonPose();
    private final SkeletonPose currPose = new SkeletonPose();
    private double prevPosY;
    private double currPosY;
    private final SkeletonPose sampledPose = new SkeletonPose();
    private final SkeletonPose additiveScratch = new SkeletonPose();
    private final WorldTransforms sampledWorld = new WorldTransforms();

    private final Deque<LoggedEvent> recentEvents = new ArrayDeque<>(24);
    private long tickCount;

    public CharacterAnimEngine(CharacterProfile profile, int seed, Vec3d position, double yaw, int tickRate) {
        this.fixedDt = 1.0 / AnimMath.clamp(tickRate, 10, 120);
        this.locomotion = new HumanoidLocomotion(profile, seed, position, yaw);
        this.ladder = new LadderClimbSolver(this.locomotion.profile());
        this.locomotion.evaluatePose(currPose);
        this.prevPose.copyFrom(currPose);
        this.prevPosY = this.locomotion.pos.y();
        this.currPosY = this.locomotion.pos.y();
    }

    public void setProfile(CharacterProfile profile) {
        locomotion.setProfile(profile);
        ladder.setProfile(locomotion.profile());
    }

    public void setFirstPersonMode(boolean firstPerson) {
        locomotion.setFirstPersonTightFacing(firstPerson);
    }

    public void setIdleStanceSide(int side) {
        locomotion.setIdleStanceSide(side);
    }

    public void setStationaryFacing(boolean overrideBodyYaw, double bodyYawTarget, double turnTriggerDeg) {
        locomotion.setStationaryFacing(overrideBodyYaw, bodyYawTarget, turnTriggerDeg);
    }

    public void reset(Vec3d position, double yaw, SurfaceSampler terrain) {
        locomotion.reset(position, yaw, terrain);
        ladder.setProfile(locomotion.profile());
        ladder.reset(0.04);
        climbBlend.reset(0.0);
        activeLadderYaw = yaw;
        climbingInput = false;
        postureLayer = null;
        tacSprintLayer = null;
        tacSprintBlend.reset(0.0);
        lootLayer = null;
        actionLayer = null;
        fadingLayers.clear();
        watchInspectWeight = 0.0;
        recoilKickSpring.reset(0.0);
        recoilClimbSpring.reset(0.0);
        muzzleFlashTimer = 0.0;
        recentEvents.clear();
        locomotion.evaluatePose(currPose);
        prevPose.copyFrom(currPose);
        prevPosY = locomotion.pos.y();
        currPosY = locomotion.pos.y();
    }

    /** Switch persistent weapon posture clip ({@code null}, {@code "low_ready"}, {@code "ads"}). */
    public void setPostureClip(String clipId) {
        if (clipId == null || clipId.isEmpty()) {
            if (postureLayer != null) {
                postureLayer.requestStop();
                fadingLayers.add(postureLayer);
                postureLayer = null;
            }
            if (tacSprintLayer != null) {
                tacSprintLayer.requestStop();
                fadingLayers.add(tacSprintLayer);
                tacSprintLayer = null;
            }
            return;
        }
        if (postureLayer != null && clipId.equals(postureLayer.clip.id) && !postureLayer.stopping) {
            return;
        }
        AnimClip clip = AnimClip.BUILTINS.get(clipId);
        if (clip == null) {
            throw new IllegalArgumentException("Unknown clip id: " + clipId);
        }
        if (postureLayer != null) {
            postureLayer.requestStop();
            fadingLayers.add(postureLayer);
        }
        postureLayer = new AnimClip.Instance(clip);
    }

    /** Set continuous watch-inspection blend weight [0..1] (driven by held Watch key / remote sync). */
    public void setWatchInspectWeight(double weight) {
        this.watchInspectWeight = AnimMath.clamp(weight, 0.0, 1.0);
    }

    public double watchInspectWeight() {
        return watchInspectWeight;
    }

    public void playActionClip(String clipId) {
        AnimClip clip = AnimClip.BUILTINS.get(clipId);
        if (clip == null) {
            throw new IllegalArgumentException("Unknown clip id: " + clipId);
        }
        if (actionLayer != null && !actionLayer.finished) {
            actionLayer.requestStop();
            fadingLayers.add(actionLayer);
        }
        actionLayer = new AnimClip.Instance(clip);
    }

    public void triggerRecoil(double strength) {
        double s = AnimMath.clamp(strength, 0.25, 2.0);
        double invMass = 1.0 / AnimMath.clamp(locomotion.profile().massInertia(), 0.7, 1.8);
        double adsScale = isAdsActive() ? 0.78 : 1.0;
        recoilKickSpring.velocity += 4.4 * s * adsScale * Math.pow(invMass, 0.35);
        recoilClimbSpring.velocity += 3.6 * s * adsScale * Math.pow(invMass, 0.35);
        muzzleFlashTimer = 0.11;
        pushEvent("weapon_fire", "clip");
    }

    public boolean isAdsActive() {
        return postureLayer != null && postureLayer.fade > 0.2 && postureLayer.clip.propAds;
    }

    public boolean hasRifleProp() {
        if (postureLayer != null && postureLayer.fade > 0.15 && postureLayer.clip.propRifle) {
            return true;
        }
        for (AnimClip.Instance f : fadingLayers) {
            if (f.fade > 0.15 && f.clip.propRifle) {
                return true;
            }
        }
        return false;
    }

    public List<LoggedEvent> recentEvents() {
        return List.copyOf(recentEvents);
    }

    public void stepFixed(Input input, SurfaceSampler terrain) {
        stepFixed(input, terrain, fixedDt, LadderClimbSolver.LadderInput.NONE);
    }

    public void stepFixed(Input input, SurfaceSampler terrain, double dt) {
        stepFixed(input, terrain, dt, LadderClimbSolver.LadderInput.NONE);
    }

    public void stepFixed(Input input, SurfaceSampler terrain, double dt, LadderClimbSolver.LadderInput ladderInput) {
        tickCount++;
        prevPose.copyFrom(currPose);
        prevPosY = currPosY;

        boolean wantClimb = ladderInput != null && ladderInput.climbing();
        boolean wasClimbing = climbingInput;
        climbingInput = wantClimb;
        if (wantClimb) {
            activeLadderYaw = ladderInput.ladderYaw();
            if (!wasClimbing && climbBlend.value < 0.05) {
                // Anchor initial climbY cleanly onto nearest 4-point hold phase relative to world Y
                double initY = ladderInput.hasWorldY() ? ladderInput.worldY() : 0.04;
                ladder.reset(initY);
            }
        }
        double climbW = climbBlend.step(wantClimb ? 1.0 : 0.0, dt);

        // 1. Advance locomotion biomechanics & 2-Bone IK (plus ladder climb solver when active)
        locomotion.step(input, terrain, dt);
        currPosY = wantClimb && ladderInput.hasWorldY() ? ladderInput.worldY() : locomotion.pos.y();
        if (wantClimb || climbW > 0.005) {
            ladder.setProfile(locomotion.profile());
            LadderClimbSolver.LadderInput stepIn = wantClimb
                    ? ladderInput
                    : new LadderClimbSolver.LadderInput(false, activeLadderYaw, 0.0, false,
                            0.0, 0.0, false, false, 0.0);
            ladder.step(stepIn, dt);
            for (LadderClimbSolver.ClimbEvent ev : ladder.events) {
                pushEvent(ev.name(), "ladder");
            }
        }

        // 2. Advance clip layers, automatic tac_sprint, loot_corpse, and recoil springs
        double lootW = AnimMath.clamp(locomotion.lootBlend.value, 0.0, 1.0);
        boolean wantLoot = input.looting() && locomotion.grounded && locomotion.speed <= 0.14;
        if (wantLoot && lootLayer == null) {
            lootLayer = new AnimClip.Instance(AnimClip.LOOT_CORPSE);
        } else if (!wantLoot && lootLayer != null && lootW < 0.02) {
            lootLayer = null;
        }

        boolean wantTacSprint = postureLayer != null
                && AnimClip.LOW_READY.id.equals(postureLayer.clip.id)
                && (locomotion.sprintBlend.value > 0.38 || (input.sprinting() && locomotion.runBlend.value > 0.65))
                && locomotion.grounded
                && !wantLoot;
        double tacW = tacSprintBlend.step(wantTacSprint ? 1.0 : 0.0, dt);
        if (wantTacSprint && tacSprintLayer == null) {
            tacSprintLayer = new AnimClip.Instance(AnimClip.TAC_SPRINT);
        }
        if (!wantTacSprint && tacSprintLayer != null && tacW < 0.02) {
            tacSprintLayer = null;
        }

        recoilKickSpring.step(0.0, dt);
        recoilClimbSpring.step(0.0, dt);
        muzzleFlashTimer = Math.max(0.0, muzzleFlashTimer - dt);

        stepLayer(postureLayer, dt);
        stepLayer(tacSprintLayer, dt);
        stepLayer(lootLayer, dt);
        stepLayer(actionLayer, dt);
        Iterator<AnimClip.Instance> it = fadingLayers.iterator();
        while (it.hasNext()) {
            AnimClip.Instance f = it.next();
            stepLayer(f, dt);
            if (f.finished) {
                it.remove();
            }
        }
        if (actionLayer != null && actionLayer.finished) {
            actionLayer = null;
        }

        for (AnimEvent ev : locomotion.events) {
            pushEvent(ev.name(), "footstep");
        }

        // 3. Compose layered canonical pose
        composePose(currPose);
    }

    private void stepLayer(AnimClip.Instance layer, double dt) {
        if (layer == null) {
            return;
        }
        layer.step(dt);
        for (FiredEvent ev : layer.firedEvents) {
            pushEvent(ev.name(), "clip");
        }
    }

    private void pushEvent(String name, String kind) {
        if (recentEvents.size() >= 24) {
            recentEvents.removeFirst();
        }
        recentEvents.addLast(new LoggedEvent(tickCount, locomotion.time, name, kind));
    }

    private void composePose(SkeletonPose outPose) {
        // Layer 0: procedural locomotion + 2-Bone Leg IK
        locomotion.evaluatePose(outPose);

        // Layer 1: fading interrupted layers
        for (AnimClip.Instance f : fadingLayers) {
            f.applyTo(outPose, 1.0);
        }

        // Layer 2: persistent posture (weapon stances or NPC social postures) + automatic tac_sprint & rifle sway
        if (postureLayer != null) {
            postureLayer.applyTo(outPose, 1.0);

            if (postureLayer.clip.propRifle) {
                double tacW = AnimMath.clamp(tacSprintBlend.value, 0.0, 1.0);
                if (tacSprintLayer != null && tacW > 0.005) {
                    tacSprintLayer.targetWeight = tacW;
                    tacSprintLayer.applyTo(outPose, 1.0);
                }

                double w = postureLayer.fade;
                boolean isAds = postureLayer.clip.propAds;
                double mv = locomotion.moveWeight.value;
                double runB = locomotion.runBlend.value;

                double lookPitch = locomotion.headPitchSpring.value;
                if (w > 0.01 && Math.abs(lookPitch) > 0.005) {
                    double pitchScale = isAds ? 0.85 : 0.35;
                    additiveScratch.reset();
                    additiveScratch.setEuler(HumanoidSkeleton.CHEST, lookPitch * pitchScale * 0.45, 0.0, 0.0);
                    additiveScratch.setEuler(HumanoidSkeleton.UPPER_ARM_R, lookPitch * pitchScale * 0.55, 0.0, 0.0);
                    additiveScratch.setEuler(HumanoidSkeleton.UPPER_ARM_L, lookPitch * pitchScale * 0.55, 0.0, 0.0);
                    outPose.applyAdditive(additiveScratch, w, HumanoidSkeleton.MASK_UPPER_BODY);
                }

                if (w > 0.01 && mv > 0.02) {
                    double phi = locomotion.gaitPhase * AnimMath.TAU;
                    double swayDamp = isAds ? 0.22 : AnimMath.lerp(1.0, 1.85, tacW);
                    double stepBounce = Math.cos(phi * 2.0) * AnimMath.lerp(0.012, 0.032, runB) * mv * w * swayDamp;
                    double stepSway = Math.sin(phi) * AnimMath.lerp(0.014, 0.032, runB) * mv * w * swayDamp;
                    additiveScratch.reset();
                    additiveScratch.setEuler(HumanoidSkeleton.CHEST, stepBounce, -stepSway * 0.65, stepSway * 0.5);
                    additiveScratch.setEuler(HumanoidSkeleton.UPPER_ARM_R, stepBounce * 0.8 - stepSway * 0.5 * tacW, 0.0, 0.0);
                    additiveScratch.setEuler(HumanoidSkeleton.UPPER_ARM_L, stepBounce * 0.8 + stepSway * 0.5 * tacW, 0.0, 0.0);
                    outPose.applyAdditive(additiveScratch, 1.0, HumanoidSkeleton.MASK_UPPER_BODY);
                }
            }
        }

        // Layer 2.5: additive spring firing recoil
        double kick = AnimMath.clamp(recoilKickSpring.value, -0.05, 0.35);
        double climb = AnimMath.clamp(recoilClimbSpring.value, -0.05, 0.35);
        if (Math.abs(kick) > 0.001 || Math.abs(climb) > 0.001) {
            additiveScratch.reset();
            additiveScratch.setEuler(HumanoidSkeleton.CHEST, -kick * 0.42, -kick * 0.22, 0.0);
            additiveScratch.setEuler(HumanoidSkeleton.UPPER_ARM_R, -climb * 0.95, 0.0, -kick * 0.25);
            additiveScratch.setEuler(HumanoidSkeleton.UPPER_ARM_L, -climb * 0.85, 0.0, kick * 0.15);
            additiveScratch.setEuler(HumanoidSkeleton.FOREARM_R, -kick * 0.55, 0.0, 0.0);
            additiveScratch.setEuler(HumanoidSkeleton.FOREARM_L, -kick * 0.40, 0.0, 0.0);
            additiveScratch.setEuler(HumanoidSkeleton.HEAD, -climb * 0.22, 0.0, 0.0);
            outPose.applyAdditive(additiveScratch, 1.0, HumanoidSkeleton.MASK_UPPER_BODY);
        }

        // Layer 2.75: NPC corpse-looting upper body layer
        double lootW = AnimMath.clamp(locomotion.lootBlend.value, 0.0, 1.0);
        if (lootLayer != null && lootW > 0.005) {
            lootLayer.targetWeight = lootW;
            lootLayer.applyTo(outPose, 1.0);
        }

        // Layer 2.9: Held wrist-watch inspection (left arm elbow bend + head glance; preserves legs & right arm!)
        if (watchInspectWeight > 0.002 && lootW < 0.5) {
            double wWatch = AnimMath.smoothstep(0.0, 1.0, watchInspectWeight) * (1.0 - lootW);
            double readT = 0.96 + Math.sin(locomotion.time * 1.9) * 0.08;
            AnimClip.CHECK_WATCH.sampleInto(readT, watchScratch);
            outPose.blendOver(watchScratch, wWatch, AnimClip.CHECK_WATCH.authoredMask);
            // If carrying a rifle two-handed, smoothly drop the right arm to a relaxed one-handed carry
            // so the right arm does not hover in mid-air while the left hand checks the watch.
            if (hasRifleProp()) {
                watchScratch.reset();
                watchScratch.setEuler(HumanoidSkeleton.UPPER_ARM_R, -14.0 * AnimMath.DEG2RAD, 4.0 * AnimMath.DEG2RAD, -10.0 * AnimMath.DEG2RAD);
                watchScratch.setEuler(HumanoidSkeleton.FOREARM_R, -32.0 * AnimMath.DEG2RAD, 10.0 * AnimMath.DEG2RAD, 0.0);
                watchScratch.setEuler(HumanoidSkeleton.HAND_R, 4.0 * AnimMath.DEG2RAD, 0.0, -6.0 * AnimMath.DEG2RAD);
                outPose.blendOver(watchScratch, wWatch, HumanoidSkeleton.MASK_RIGHT_ARM);
            }
        }

        // Layer 3: one-shot gestures
        if (actionLayer != null) {
            actionLayer.applyTo(outPose, 1.0);
        }

        // Layer 4: full-body 22-bone Ladder Climbing IK (overrides weapon/locomotion smoothly;
        // any carried firearm automatically slings onto the back strap!)
        double climbW = AnimMath.clamp(climbBlend.value, 0.0, 1.0);
        if (climbW > 0.002) {
            Vec3d climbRoot = new Vec3d(locomotion.pos.x(), currPosY, locomotion.pos.z());
            ladder.evaluatePose(climbScratch, climbRoot, activeLadderYaw);
            outPose.blendOver(climbScratch, climbW, HumanoidSkeleton.MASK_FULL_BODY);
        }
    }

    /** Pure render sampling — never advances state or emits events. */
    public RenderState sampleRenderState(double partialTick) {
        return sampleRenderStateInternal(partialTick);
    }

    /**
     * Additional backward camera-to-body setback (meters) on top of First-Person Model's base
     * offset (~0.25m stand / ~0.27m crouch): exact 1:1 match with Animation Studio Polygon
     * (total 38cm stand/walk/jog, 41cm sprint, 44cm crouch) so the FULL unaltered 22-bone
     * Polygon pose (arms, wristwatch, chest, thighs, knees, and boots) is cleanly visible in 1P
     * without distorting torso recline or gutting arm swing!
     */
    public static double firstPersonExtraBack(double sprintBlend, double crouchBlend) {
        return 0.13 + sprintBlend * 0.03 + crouchBlend * 0.04;
    }

    /**
     * First-person Bodycam render sampling: returns the exact unaltered 22-bone Polygon pose
     * (1:1 identical to third-person {@link #sampleRenderState}), paired with {@link #firstPersonExtraBack}
     * camera clearance so 1P view shows the authentic full-body & arm locomotion.
     */
    public RenderState sampleFirstPersonBodyState(double partialTick) {
        return sampleRenderStateInternal(partialTick);
    }

    private RenderState sampleRenderStateInternal(double partialTick) {
        double alpha = AnimMath.clamp(partialTick, 0.0, 1.0);
        sampledPose.copyFrom(prevPose);
        sampledPose.blendOver(currPose, alpha, HumanoidSkeleton.MASK_FULL_BODY);

        HumanoidSkeleton.computeWorldTransforms(sampledPose, sampledWorld);
        Vec3d rootP = sampledWorld.worldPos[HumanoidSkeleton.ROOT];
        Vec3d rootOrigin = new Vec3d(rootP.x(), AnimMath.lerp(prevPosY, currPosY, alpha), rootP.z());

        double lootWeight = AnimMath.clamp(locomotion.lootBlend.value, 0.0, 1.0);
        double climbW = AnimMath.clamp(climbBlend.value, 0.0, 1.0);
        boolean isClimbing = climbW > 0.25;
        boolean hasRifle = hasRifleProp();
        boolean rifleSlung = hasRifle && (lootWeight > 0.32 || climbW > 0.25);

        return new RenderState(
                sampledPose,
                sampledWorld,
                rootOrigin,
                locomotion.telemetry,
                hasRifle,
                rifleSlung,
                muzzleFlashTimer > 0.0 && !rifleSlung,
                isAdsActive() && lootWeight < 0.35 && !isClimbing,
                lootWeight > 0.35 && !isClimbing,
                lootWeight,
                isClimbing ? 0.0 : AnimMath.clamp(tacSprintBlend.value, 0.0, 1.0),
                isClimbing ? 0.0 : AnimMath.clamp(watchInspectWeight, 0.0, 1.0),
                isClimbing,
                climbW,
                ladder.mode,
                ladder.climbY,
                ladder.camRollRad * climbW,
                ladder.camPitchRad * climbW);
    }
}
