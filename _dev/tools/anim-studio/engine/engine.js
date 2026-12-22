/**
 * CharacterAnimationEngine — the unified fixed-tick animation runtime for
 * both the Player and NPCs.
 *
 * Architecture:
 *   Fixed tick (20 Hz Minecraft mode OR 60 Hz Studio mode):
 *     1. Advance CharacterMotor (optional sandbox physics / acceleration / banking)
 *     2. Advance LocomotionController (world-locked gait + IK + springs)
 *     3. Advance Clip Layer Stack (posture layer + one-shot gesture layer + custom clips)
 *     4. Evaluate current canonical Pose (Layer 0 -> Layer 1 -> Layer 2 -> Additive Gait Transfer)
 *   Render sampling (any FPS):
 *     - Slerp between `prevPose` and `currPose` using `partialTick in [0, 1]`
 *     - Compute world transforms (`computeWorldTransforms`) for rendering & overlays
 *     - Never advances clocks or re-fires events in render callbacks!
 */

import { TAU, Vec3, angleDelta, clamp, lerp, wrapAngle } from "./math.js";
import { CriticalSpring, DampedSpring } from "./springs.js";
import { BONE_INDEX, BONE_MASKS, Pose, computeWorldTransforms } from "./skeleton.js";
import { CHARACTER_PROFILES, LocomotionController } from "./locomotion.js";
import { LADDER_METRICS, LadderClimbController } from "./ladder.js";
import { BUILTIN_CLIP_DEFS, ClipInstance, compileClip } from "./clips.js";

export class CharacterAnimationEngine {
  constructor({
    profile = "stalker",
    seed = 1,
    position = { x: 0, y: 0, z: 0 },
    yaw = 0,
    tickRate = 60,
  } = {}) {
    this.tickRate = tickRate;
    this.fixedDt = 1 / tickRate;
    this.accumulator = 0;

    this.locomotion = new LocomotionController({ profile, seed, position, yaw });
    this.ladder = new LadderClimbController(this.locomotion.profile);
    this.climbBlend = new CriticalSpring(12.0, 0);
    this.climbPoseScratch = new Pose();
    this.isClimbingInput = false;

    // Compiled clip registry (can be extended at runtime with custom JSON!)
    this.clipLibrary = new Map();
    for (const def of Object.values(BUILTIN_CLIP_DEFS)) {
      this.registerClip(def);
    }

    // Active layered clip slots:
    //   postureLayer : sustained upper-body posture (e.g. `low_ready`, `ads`)
    //   actionLayer  : one-shot gesture / interaction (e.g. `check_watch`, `radio_call`, `wave_signal`)
    //   fadingLayers : interrupted layers smoothly fading out from their current pose
    this.postureLayer = null;
    this.requestedPostureId = null;
    this.actionLayer = null;
    this.fadingLayers = [];

    // Automatic tactical sprint overlay when holding a weapon (`low_ready`) while sprinting
    this.tacSprintLayer = null;
    this.tacSprintBlend = new CriticalSpring(9.0, 0);

    // Automatic NPC corpse-looting upper-body layer (`loot_corpse`) synchronized with half-kneel lower body
    this.lootLayer = null;

    // Weapon firing recoil impulse springs (additive kick into shoulder + slight muzzle climb)
    this.recoilKickSpring = new DampedSpring(24.0, 0.72, 0);
    this.recoilClimbSpring = new DampedSpring(21.0, 0.76, 0);
    this.muzzleFlashTimer = 0;
    this.shotCount = 0;

    // Double-buffered poses for exact partialTick interpolation at any framerate
    this.prevPose = new Pose();
    this.currPose = new Pose();
    this.sampledPose = new Pose();
    this.locomotion.evaluatePose(this.currPose);
    this.prevPose = this.currPose.clone();

    // Event log (footsteps + clip markers)
    this.recentEvents = [];
    this.tickCount = 0;
  }

  setTickRate(hz) {
    const safe = clamp(Math.round(hz), 10, 120);
    this.tickRate = safe;
    this.fixedDt = 1 / safe;
  }

  registerClip(clipDef) {
    const compiled = compileClip(clipDef);
    this.clipLibrary.set(compiled.id, compiled);
    return compiled;
  }

  setProfile(profileId, overrides = null) {
    this.locomotion.setProfile(profileId, overrides);
    this.ladder.setProfile(this.locomotion.profile);
  }

  reset(position = { x: 0, y: 0, z: 0 }, yaw = 0, terrain = null) {
    this.accumulator = 0;
    this.locomotion.reset(position, yaw, terrain);
    this.ladder.setProfile(this.locomotion.profile);
    this.ladder.reset(0.04);
    this.climbBlend.reset(0);
    this.isClimbingInput = false;
    this.postureLayer = null;
    this.requestedPostureId = null;
    this.tacSprintLayer = null;
    this.tacSprintBlend.reset(0);
    this.lootLayer = null;
    this.actionLayer = null;
    this.fadingLayers = [];
    this.recoilKickSpring.reset(0);
    this.recoilClimbSpring.reset(0);
    this.muzzleFlashTimer = 0;
    this.recentEvents = [];
    this.locomotion.evaluatePose(this.currPose);
    this.prevPose = this.currPose.clone();
  }

  /** Toggle or switch a persistent weapon/posture clip (`null`, `low_ready`, `ads`, or custom id). */
  setPostureClip(clipId) {
    this.requestedPostureId = clipId || null;
    if (!clipId) {
      if (this.postureLayer) {
        this.postureLayer.requestStop();
        this.fadingLayers.push(this.postureLayer);
        this.postureLayer = null;
      }
      if (this.tacSprintLayer) {
        this.tacSprintLayer.requestStop();
        this.fadingLayers.push(this.tacSprintLayer);
        this.tacSprintLayer = null;
      }
      return;
    }
    if (this.postureLayer && this.postureLayer.clip.id === clipId && !this.postureLayer.stopping) {
      return;
    }
    const compiled = this.clipLibrary.get(clipId);
    if (!compiled) throw new Error(`Unknown clip id: ${clipId}`);
    if (this.postureLayer) {
      this.postureLayer.requestStop();
      this.fadingLayers.push(this.postureLayer);
    }
    this.postureLayer = new ClipInstance(compiled);
  }

  /** Trigger a short, weighty spring recoil impulse when firing the weapon! */
  triggerRecoil(strength = 1.0) {
    const s = clamp(strength, 0.25, 2.0);
    const invMass = 1 / clamp(this.locomotion.profile.massInertia || 1.0, 0.7, 1.8);
    // Crisp shoulder kick + noticeable muzzle climb (tighter in ADS with firmer shoulder weld)
    const adsScale = this.isAdsActive() ? 0.78 : 1.0;
    this.recoilKickSpring.velocity += 4.4 * s * adsScale * Math.pow(invMass, 0.35);
    this.recoilClimbSpring.velocity += 3.6 * s * adsScale * Math.pow(invMass, 0.35);
    this.muzzleFlashTimer = 0.11;
    this.shotCount++;
    this._pushEvent("weapon_fire", "clip", `shot=#${this.shotCount}`);
  }

  isAdsActive() {
    return Boolean(this.postureLayer && this.postureLayer.fade > 0.2 && this.postureLayer.clip.props.ads);
  }

  /** Play a one-shot action clip (interrupting any active action smoothly without snapping). */
  playActionClip(clipId) {
    const compiled = this.clipLibrary.get(clipId);
    if (!compiled) throw new Error(`Unknown clip id: ${clipId}`);
    if (this.actionLayer && !this.actionLayer.finished) {
      this.actionLayer.requestStop();
      this.fadingLayers.push(this.actionLayer);
    }
    this.actionLayer = new ClipInstance(compiled);
  }

  stopActionClip() {
    if (this.actionLayer) {
      this.actionLayer.requestStop();
      this.fadingLayers.push(this.actionLayer);
      this.actionLayer = null;
    }
  }

  /** Whether an active posture/action requests holding the visual rifle prop. */
  hasProp(propName) {
    if (this.postureLayer && this.postureLayer.fade > 0.15 && this.postureLayer.clip.props[propName]) {
      return true;
    }
    for (const f of this.fadingLayers) {
      if (f.fade > 0.15 && f.clip.props[propName]) return true;
    }
    return false;
  }

  /**
   * Advance simulation using fixed-timestep accumulator (safe for variable browser frame dt).
   * Returns number of fixed ticks executed this frame.
   */
  update(frameDt, input, terrain) {
    const clampedDt = clamp(frameDt, 0, 0.1);
    this.accumulator += clampedDt;
    let steps = 0;
    while (this.accumulator >= this.fixedDt && steps < 8) {
      this.stepFixed(input, terrain, this.fixedDt);
      this.accumulator -= this.fixedDt;
      steps++;
    }
    return steps;
  }

  /** Advance strictly one deterministic fixed tick of duration `dt`. */
  stepFixed(input, terrain, dt = this.fixedDt) {
    this.tickCount++;
    // Snapshot previous canonical pose before advancing
    this.prevPose = this.currPose.clone();

    // 1. Advance locomotion biomechanics & IK (plus ladder climb solver when active)
    this.isClimbingInput = Boolean(input.climbing);
    const climbW = this.climbBlend.step(this.isClimbingInput ? 1.0 : 0.0, dt);
    this.locomotion.step(input, terrain, dt);
    if (this.isClimbingInput || climbW > 0.005) {
      this.ladder.setProfile(this.locomotion.profile);
      this.ladder.step(input, dt);
      for (const ev of this.ladder.events) {
        this._pushEvent(ev.name, "footstep", `intensity=${ev.intensity.toFixed(2)}`);
      }
    }

    // 2. Advance clip layers, automatic tactical sprint transition, corpse-looting layer, and weapon recoil springs
    const lootW = clamp(this.locomotion.lootBlend.value, 0, 1);
    const wantLootLayer = Boolean(input.looting && this.locomotion.grounded && this.locomotion.speed <= 0.14 && this.clipLibrary.has("loot_corpse"));
    if (wantLootLayer && !this.lootLayer) {
      this.lootLayer = new ClipInstance(this.clipLibrary.get("loot_corpse"));
    } else if (!wantLootLayer && this.lootLayer && lootW < 0.02) {
      this.lootLayer = null;
    }

    const wantTacSprint = Boolean(
      this.postureLayer
      && this.postureLayer.clip.id === "low_ready"
      && this.locomotion.sprintBlend.value > 0.38
      && this.locomotion.grounded
      && !wantLootLayer
      && this.clipLibrary.has("tac_sprint")
    );
    const tacW = this.tacSprintBlend.step(wantTacSprint ? 1.0 : 0.0, dt);
    if (wantTacSprint && !this.tacSprintLayer) {
      this.tacSprintLayer = new ClipInstance(this.clipLibrary.get("tac_sprint"));
    }
    if (!wantTacSprint && this.tacSprintLayer && tacW < 0.02) {
      this.tacSprintLayer = null;
    }

    this.recoilKickSpring.step(0, dt);
    this.recoilClimbSpring.step(0, dt);
    this.muzzleFlashTimer = Math.max(0, this.muzzleFlashTimer - dt);

    const stepLayer = (layer) => {
      if (!layer) return;
      layer.step(dt);
      for (const ev of layer.firedEvents) {
        this._pushEvent(ev.name, "clip", ev.clipId);
      }
    };
    stepLayer(this.postureLayer);
    stepLayer(this.tacSprintLayer);
    stepLayer(this.lootLayer);
    stepLayer(this.actionLayer);
    for (const f of this.fadingLayers) stepLayer(f);

    if (this.actionLayer && this.actionLayer.finished) this.actionLayer = null;
    this.fadingLayers = this.fadingLayers.filter((f) => !f.finished);

    for (const ev of this.locomotion.events) {
      this._pushEvent(ev.name, "footstep", `intensity=${ev.intensity.toFixed(2)}`);
    }

    // 3. Compose canonical layered pose for this tick
    this._composePose(this.currPose);
  }

  _pushEvent(name, kind, detail = "") {
    this.recentEvents.push({
      tick: this.tickCount,
      time: this.locomotion.time,
      name,
      kind,
      detail,
    });
    if (this.recentEvents.length > 24) {
      this.recentEvents.shift();
    }
  }

  _composePose(outPose) {
    // Layer 0: Base procedural locomotion + 2-Bone Leg IK
    this.locomotion.evaluatePose(outPose);

    // Layer 1: Fading-out interrupted layers (smooth handoff from current pose)
    for (const f of this.fadingLayers) {
      f.applyTo(outPose, 1.0);
    }

    // Layer 2: Sustained weapon posture layer (`low_ready` / `ads`) + automatic `tac_sprint` blend
    if (this.postureLayer) {
      this.postureLayer.applyTo(outPose, 1.0);

      const tacW = clamp(this.tacSprintBlend.value, 0, 1);
      if (this.tacSprintLayer && tacW > 0.005) {
        this.tacSprintLayer.targetWeight = tacW;
        this.tacSprintLayer.applyTo(outPose, 1.0);
      }

      const w = this.postureLayer.fade;
      const isAds = Boolean(this.postureLayer.clip.props.ads);
      const mv = this.locomotion.moveWeight.value;
      const runB = this.locomotion.runBlend.value;

      // Aim pitch tracking: in ADS (and mildly in low_ready), chest & arms follow vertical lookPitch!
      const lookPitch = this.locomotion.headPitchSpring.value;
      if (w > 0.01 && Math.abs(lookPitch) > 0.005) {
        const pitchScale = isAds ? 0.85 : 0.35;
        const aimPose = new Pose();
        aimPose.setEuler("chest", lookPitch * pitchScale * 0.45, 0, 0);
        aimPose.setEuler("upper_arm_r", lookPitch * pitchScale * 0.55, 0, 0);
        aimPose.setEuler("upper_arm_l", lookPitch * pitchScale * 0.55, 0, 0);
        outPose.applyAdditive(aimPose, w, BONE_MASKS.upperBody);
      }

      // Gait transfer onto weapon-holding upper body:
      // - ADS damps step/breath sway by ~78% so aim remains rock steady (animation-guidelines Section 6)!
      // - Tac Sprint drives crisp athletic rhythm synchronized with the sprint stride!
      if (w > 0.01 && mv > 0.02) {
        const phi = this.locomotion.gaitPhase * TAU;
        const swayDamp = isAds ? 0.22 : lerp(1.0, 1.85, tacW);
        const stepBounce = Math.cos(phi * 2) * lerp(0.012, 0.032, runB) * mv * w * swayDamp;
        const stepSway = Math.sin(phi) * lerp(0.014, 0.032, runB) * mv * w * swayDamp;
        const addPose = new Pose();
        addPose.setEuler("chest", stepBounce, -stepSway * 0.65, stepSway * 0.5);
        addPose.setEuler("upper_arm_r", stepBounce * 0.8 - stepSway * 0.5 * tacW, 0, 0);
        addPose.setEuler("upper_arm_l", stepBounce * 0.8 + stepSway * 0.5 * tacW, 0, 0);
        outPose.applyAdditive(addPose, 1.0, BONE_MASKS.upperBody);
      }
    }

    // Layer 2.5: Additive firing recoil impulse (shoulder kick + crisp muzzle rise, zero jelly!)
    const kick = clamp(this.recoilKickSpring.value, -0.05, 0.35);
    const climb = clamp(this.recoilClimbSpring.value, -0.05, 0.35);
    if (Math.abs(kick) > 0.001 || Math.abs(climb) > 0.001) {
      const recPose = new Pose();
      recPose.setEuler("chest", -kick * 0.42, -kick * 0.22, 0);
      recPose.setEuler("upper_arm_r", -climb * 0.95, 0, -kick * 0.25);
      recPose.setEuler("upper_arm_l", -climb * 0.85, 0, kick * 0.15);
      recPose.setEuler("forearm_r", -kick * 0.55, 0, 0);
      recPose.setEuler("forearm_l", -kick * 0.40, 0, 0);
      recPose.setEuler("head", -climb * 0.22, 0, 0);
      outPose.applyAdditive(recPose, 1.0, BONE_MASKS.upperBody);
    }

    // Layer 2.75: NPC Corpse-Looting upper-body interaction layer (smoothly takes over arms/torso/head
    // from weapon posture while kneeling; slings weapon onto back strap and releases cleanly on interrupt!)
    const lootW = clamp(this.locomotion.lootBlend.value, 0, 1);
    if (this.lootLayer && lootW > 0.005) {
      this.lootLayer.targetWeight = lootW;
      this.lootLayer.applyTo(outPose, 1.0);
    }

    // Layer 3: Active one-shot gesture / action layer (overrides only its bone mask)
    if (this.actionLayer) {
      this.actionLayer.applyTo(outPose, 1.0);
    }

    // Layer 4: Full-body 22-bone Ladder Climbing IK (overrides weapon/locomotion smoothly;
    // any carried rifle automatically slings onto the back strap!)
    const climbW = clamp(this.climbBlend.value, 0, 1);
    if (climbW > 0.002) {
      this.ladder.evaluatePose(this.climbPoseScratch, this.locomotion.pos, 0);
      outPose.blendOver(this.climbPoseScratch, climbW, BONE_MASKS.fullBody);
    }
  }

  /**
   * Sample interpolated Pose & world bone transforms for rendering at any FPS.
   * Pure read — never advances animation state.
   */
  sampleRenderState(partialTick = null) {
    const alpha = partialTick === null
      ? clamp(this.accumulator / this.fixedDt, 0, 1)
      : clamp(partialTick, 0, 1);

    this.sampledPose = this.prevPose.clone();
    this.sampledPose.blendOver(this.currPose, alpha, BONE_MASKS.fullBody);
    const world = computeWorldTransforms(this.sampledPose);

    const lootWeight = clamp(this.locomotion.lootBlend.value, 0, 1);
    const climbWeight = clamp(this.climbBlend.value, 0, 1);
    const isClimbing = climbWeight > 0.25;
    const hasRifle = this.hasProp("rifle");
    const rifleSlung = hasRifle && (lootWeight > 0.32 || climbWeight > 0.25);

    const telemetry = isClimbing
      ? {
          ...this.locomotion.telemetry,
          speed: Math.abs(this.ladder.verticalVel),
          strideLength: LADDER_METRICS.cycleHeight,
          cadenceSpm: this.ladder.mode === "slide" ? 0 : (Math.abs(this.ladder.verticalVel) / LADDER_METRICS.cycleHeight) * 120,
          leftPlanted: this.ladder.lastTelemetry.leftFootLocked,
          rightPlanted: this.ladder.lastTelemetry.rightFootLocked,
          leftSlideMm: this.ladder.lastTelemetry.maxGripSlideMm,
          rightSlideMm: this.ladder.lastTelemetry.maxGripSlideMm,
          leftKneeDeg: this.ladder.lastTelemetry.leftKneeDeg,
          rightKneeDeg: this.ladder.lastTelemetry.rightKneeDeg,
          pelvisHeight: this.ladder.lastTelemetry.pelvisY,
          doubleSupport: this.ladder.lastTelemetry.leftHandLocked && this.ladder.lastTelemetry.rightHandLocked,
          flightPhase: this.ladder.mode === "slide",
          grounded: true,
        }
      : this.locomotion.telemetry;

    return {
      pose: this.sampledPose,
      world,
      telemetry,
      feet: isClimbing
        ? {
            left: {
              currentPos: this.ladder.leftFoot.worldPos,
              currentNormal: { x: 0, y: 1, z: 0 },
              planted: this.ladder.leftFoot.locked,
              liftHeight: 0,
            },
            right: {
              currentPos: this.ladder.rightFoot.worldPos,
              currentNormal: { x: 0, y: 1, z: 0 },
              planted: this.ladder.rightFoot.locked,
              liftHeight: 0,
            },
          }
        : {
            left: this.locomotion.leftFoot,
            right: this.locomotion.rightFoot,
          },
      hands: isClimbing
        ? {
            left: {
              currentPos: this.ladder.leftHand.worldPos,
              locked: this.ladder.leftHand.locked,
            },
            right: {
              currentPos: this.ladder.rightHand.worldPos,
              locked: this.ladder.rightHand.locked,
            },
          }
        : null,
      isClimbing,
      climbWeight,
      ladderState: isClimbing
        ? {
            mode: this.ladder.mode,
            scrollY: this.ladder.climbY,
            verticalVel: this.ladder.verticalVel,
            camImpulse: this.ladder.camImpulse,
            headYawDeg: (this.ladder.headYawSpring.value * 180) / Math.PI,
            headPitchDeg: (this.ladder.headPitchSpring.value * 180) / Math.PI,
            leftElbowDeg: this.ladder.lastTelemetry.leftElbowDeg,
            rightElbowDeg: this.ladder.lastTelemetry.rightElbowDeg,
          }
        : null,
      hasRifle,
      rifleSlung,
      muzzleFlash: this.muzzleFlashTimer > 0 && !rifleSlung,
      isAds: this.isAdsActive() && lootWeight < 0.35 && !isClimbing,
      isLooting: lootWeight > 0.35 && !isClimbing,
      lootWeight,
      tacSprintWeight: isClimbing ? 0 : clamp(this.tacSprintBlend.value, 0, 1),
      activePosture: this.postureLayer ? this.postureLayer.clip.id : null,
      activeAction: this.actionLayer ? this.actionLayer.clip.id : null,
      events: this.recentEvents,
      partialTick: alpha,
    };
  }
}

/**
 * CharacterMotor — smooth physical locomotion driver with vertical jump/gravity physics,
 * step-up & sheer-wall capsule collision, and realistic acceleration/braking curves.
 */
export class CharacterMotor {
  constructor({ position = { x: 0, y: 0, z: 0 }, yaw = 0 } = {}) {
    this.pos = Vec3.clone(position);
    this.vel = Vec3.create(0, 0, 0);
    this.lookYaw = yaw;
    this.lookPitch = 0;
    this.grounded = true;
    this.lastLandingSpeed = 0;
    this.jumpQueued = false;
  }

  reset(position = { x: 0, y: 0, z: 0 }, yaw = 0) {
    this.pos = Vec3.clone(position);
    this.vel = Vec3.create(0, 0, 0);
    this.lookYaw = yaw;
    this.lookPitch = 0;
    this.grounded = true;
    this.lastLandingSpeed = 0;
    this.jumpQueued = false;
  }

  /** Queue a jump impulse (executes immediately when grounded). */
  jump(jumpVelocity = 6.35) {
    if (this.grounded) {
      this.vel.y = jumpVelocity;
      this.grounded = false;
      this.jumpQueued = false;
      return true;
    }
    this.jumpQueued = true;
    return false;
  }

  /**
   * Integrate horizontal + vertical physics with realistic acceleration, air control,
   * gravity (-18.5 m/s^2 -> ~1.09m Minecraft block jump height!), and wall collision.
   */
  step(wishDir, targetSpeed, dt, { massInertia = 1.0, treadmill = false, arenaLimit = 10.5, terrain = null } = {}) {
    const wishLen = Math.hypot(wishDir.x || 0, wishDir.z || 0);
    const desiredVx = wishLen > 1e-4 ? (wishDir.x / wishLen) * targetSpeed : 0;
    const desiredVz = wishLen > 1e-4 ? (wishDir.z / wishLen) * targetSpeed : 0;

    const isStopping = targetSpeed < 0.05 || wishLen < 1e-4;
    const baseRate = this.grounded ? (isStopping ? 10.5 : 8.5) : 2.4; // Subtle air control
    const rate = baseRate / Math.pow(clamp(massInertia, 0.5, 2.5), 0.65);
    const k = 1 - Math.exp(-rate * dt);

    this.vel.x = lerp(this.vel.x, desiredVx, k);
    this.vel.z = lerp(this.vel.z, desiredVz, k);
    if (this.grounded && isStopping && Math.hypot(this.vel.x, this.vel.z) < 0.04) {
      this.vel.x = 0;
      this.vel.z = 0;
    }

    if (!treadmill) {
      const nextX = this.pos.x + this.vel.x * dt;
      const nextZ = this.pos.z + this.vel.z * dt;
      if (terrain && typeof terrain.resolveHorizontalMove === "function") {
        const prevX = this.pos.x;
        const prevZ = this.pos.z;
        const resolved = terrain.resolveHorizontalMove(prevX, prevZ, nextX, nextZ, 0.38, 0.30, arenaLimit, this.pos.y);
        this.pos.x = resolved.x;
        this.pos.z = resolved.z;
        if (resolved.blocked && dt > 1e-5) {
          this.vel.x = (resolved.x - prevX) / dt;
          this.vel.z = (resolved.z - prevZ) / dt;
        }
      } else {
        this.pos.x = clamp(nextX, -arenaLimit, arenaLimit);
        this.pos.z = clamp(nextZ, -arenaLimit, arenaLimit);
      }
    }

    // Vertical gravity & landing resolution
    const groundY = (!treadmill && terrain) ? terrain.heightAt(this.pos.x, this.pos.z) : 0;
    if (this.grounded && this.jumpQueued) {
      this.vel.y = 6.35;
      this.grounded = false;
      this.jumpQueued = false;
    }

    if (this.grounded) {
      // Stepping off a high drop-off (> 0.32m below feet) transitions smoothly into airborne fall!
      if (this.pos.y - groundY > 0.32) {
        this.grounded = false;
        this.vel.y = Math.min(0, this.vel.y);
      } else {
        this.pos.y = groundY;
        this.vel.y = 0;
      }
    }

    if (!this.grounded) {
      const gravity = -18.5;
      this.vel.y += gravity * dt;
      this.pos.y += this.vel.y * dt;
      if (this.pos.y <= groundY) {
        this.lastLandingSpeed = this.vel.y;
        this.pos.y = groundY;
        this.vel.y = 0;
        this.grounded = true;
      }
    }

    return {
      position: Vec3.clone(this.pos),
      velocity: Vec3.clone(this.vel),
      grounded: this.grounded,
      landingSpeed: this.lastLandingSpeed,
      lookYaw: this.lookYaw,
      lookPitch: this.lookPitch,
    };
  }
}

export { CHARACTER_PROFILES, BONE_INDEX };
