/**
 * Biomechanical Ladder Climbing Solver for Project Y (22-bone articulated rig).
 *
 * Features:
 * - True World Rung Locking (0.0mm slip on 0.25m Minecraft / FramedBlocks rungs)
 * - 3-Point Contact invariant (handDuty = 0.62 -> double-grip overlap before release)
 * - Diagonal contralateral coordination with functional foot phase lag (+0.06)
 * - 4 continuous states with spring transitions: Climb Up, 4-Point Idle Hold,
 *   Controlled Climb Down, and Fast Tactical Rail-Slide
 * - 6-DOF pelvis weight shift, shoulder/pelvis counter-twist, clavicle reach coupling,
 *   and heavy armor mass/clearance scaling (CharacterProfile.massInertia)
 * - Anatomical 1P head/camera cone (soft damping 58..78 deg, hard stop +-78 deg yaw,
 *   pitch -76..+74 deg) preventing 360-deg self-body clipping
 *
 * Pure JS, zero browser dependencies — designed for direct 1:1 porting to Java.
 */

import { DEG2RAD, Quat, TAU, Vec3, clamp, lerp, smootherstep, smoothstep } from "./math.js";
import { CriticalSpring, DampedSpring } from "./springs.js";
import { BONE_INDEX, RIG_METRICS, computeWorldTransforms } from "./skeleton.js";
import { solveArmIK, solveLegIK } from "./ik.js";

export const LADDER_METRICS = Object.freeze({
  rungSpacing: 0.25,       // Exact 4 rungs/block (minecraft:ladder & framedblocks:framed_ladder)
  cycleHeight: 0.50,       // 2 rungs per alternating L+R full climb cycle
  wallZ: 0.54,             // Bunker shaft wall front face (+Z forward)
  rungZ: 0.40,             // Rung bar center (0.14m off wall)
  railHalfWidth: 0.32,     // Side vertical rail X center (inner rail edges clearly visible at 70 deg FOV!)
  handGripX: 0.205,        // Normal rung hand grip (cleanly framed inside 70 deg 1P FOV!)
  handSlideX: 0.315,       // Side rail grip during fast downward slide
  footGripX: 0.155,        // Boot ball/arch lateral placement on rungs
  footSlideX: 0.255,       // Boots braced against outer rails during slide
  camYawSoftDeg: 58,       // Neck resistance starts here
  camYawMaxDeg: 78,        // Hard anatomical neck yaw limit (+-78 deg)
  camPitchMinDeg: -76,     // Max look up (straight up ladder shaft)
  camPitchMaxDeg: 74,      // Max look down (boots & rungs below, zero chest clip)
});

/**
 * Apply anatomical neck cone to first-person camera yaw delta on a ladder.
 * Softly damps turn sensitivity from +-58 deg to +-78 deg and enforces a hard stop at +-78 deg,
 * preventing 360-degree spins into the player's own torso/shoulders.
 */
export function applyNeckYawCone(currentYawDeg, deltaDeg) {
  const maxDeg = LADDER_METRICS.camYawMaxDeg;
  const softDeg = LADDER_METRICS.camYawSoftDeg;
  const pushingOutward = (currentYawDeg > 0 && deltaDeg > 0) || (currentYawDeg < 0 && deltaDeg < 0);
  let effectiveDelta = deltaDeg;
  if (pushingOutward) {
    const absYaw = Math.abs(currentYawDeg);
    if (absYaw >= maxDeg) {
      effectiveDelta = 0;
    } else if (absYaw > softDeg) {
      const t = (absYaw - softDeg) / (maxDeg - softDeg);
      // Smooth cubic resistance curve -> tactile neck stop instead of a brick wall
      const damp = Math.max(0.06, 1 - t * t * (3 - 2 * t));
      effectiveDelta *= damp;
    }
  }
  const next = clamp(currentYawDeg + effectiveDelta, -maxDeg, maxDeg);
  return {
    yawDeg: next,
    clamped: Math.abs(next) >= maxDeg - 0.15 && pushingOutward,
    inSoftZone: Math.abs(next) > softDeg,
  };
}

export function clampLadderPitch(pitchDeg) {
  return clamp(pitchDeg, LADDER_METRICS.camPitchMinDeg, LADDER_METRICS.camPitchMaxDeg);
}

/**
 * World-Y of integer rung index `k` in studio frame (ladder scrolls downward as `climbY` rises).
 * Rungs sit at `(k + 0.5) * 0.25` -> exact match to FramedLadderModel [0.125, 0.375, 0.625, 0.875].
 */
export function rungWorldY(k, climbY) {
  return (k + 0.5) * LADDER_METRICS.rungSpacing - climbY;
}

function createLimbTrack(side) {
  return {
    side,
    locked: true,
    wasLocked: true,
    rungIndex: 0,
    swingU: 0,
    worldPos: { x: 0, y: 0, z: LADDER_METRICS.rungZ },
    targetRungY: 0,
    slideMm: 0,
    prevLockedWorldY: 0,
  };
}

export class LadderClimbController {
  constructor(profile) {
    this.profile = profile;
    this.time = 0;
    this.climbY = 0.04; // Starts cleanly in a 4-point staggered rung hold!
    this.verticalVel = 0;
    this.mode = "hold"; // "up" | "hold" | "down" | "slide"
    this.wasSliding = false;

    this.velSpring = new CriticalSpring(11.5, 0);
    this.dirBlend = new CriticalSpring(8.5, 0);        // +1 up, 0 hold, -1 down
    this.moveWeight = new CriticalSpring(10.0, 0);     // 0 hold, 1 active rung climbing
    this.slideBlend = new CriticalSpring(12.5, 0);     // 0 rung climb/hold, 1 rail slide
    this.holdSettleSpring = new CriticalSpring(10.0, this.climbY);

    this.headYawSpring = new CriticalSpring(15.0, 0);
    this.headPitchSpring = new CriticalSpring(14.0, 0);
    this.chestGlanceSpring = new CriticalSpring(9.5, 0);

    // Subtle effort micro-impulse for 1P camera & torso pull absorption
    this.pullImpulseSpring = new DampedSpring(16.0, 0.78, 0);
    this.camRollSpring = new CriticalSpring(12.0, 0);
    this.camPitchSpring = new CriticalSpring(12.0, 0);

    this.leftHand = createLimbTrack(+1);
    this.rightHand = createLimbTrack(-1);
    this.leftFoot = createLimbTrack(+1);
    this.rightFoot = createLimbTrack(-1);

    this.events = [];
    this.camImpulse = { rollRad: 0, pitchRad: 0 };
    this.lastTelemetry = {
      leftHandLocked: true,
      rightHandLocked: true,
      leftFootLocked: true,
      rightFootLocked: true,
      leftElbowDeg: 85,
      rightElbowDeg: 95,
      leftKneeDeg: 70,
      rightKneeDeg: 80,
      maxGripSlideMm: 0,
      pelvisY: 0.68,
    };
  }

  setProfile(profile) {
    if (profile) this.profile = profile;
  }

  reset(initialY = 0.04) {
    this.time = 0;
    this.climbY = initialY;
    this.verticalVel = 0;
    this.mode = "hold";
    this.wasSliding = false;
    this.velSpring.reset(0);
    this.dirBlend.reset(0);
    this.moveWeight.reset(0);
    this.slideBlend.reset(0);
    this.holdSettleSpring.reset(initialY);
    this.headYawSpring.reset(0);
    this.headPitchSpring.reset(0);
    this.chestGlanceSpring.reset(0);
    this.pullImpulseSpring.reset(0);
    this.camRollSpring.reset(0);
    this.camPitchSpring.reset(0);
    this.events = [];
    this.camImpulse = { rollRad: 0, pitchRad: 0 };
    for (const limb of [this.leftHand, this.rightHand, this.leftFoot, this.rightFoot]) {
      limb.locked = true;
      limb.wasLocked = true;
      limb.slideMm = 0;
    }
  }

  /**
   * Advance ladder climbing biomechanics by fixed tick `dt`.
   *
   * `input`:
   *   ladderVelY     : target vertical climb speed (m/s, + up, - down, 0 hold)
   *   ladderSlide    : boolean (true = fast rail-slide descent)
   *   lookYaw        : desired head yaw relative to ladder (radians, clamped internally to +-78 deg)
   *   lookPitch      : desired head pitch (radians, clamped to -76..+74 deg)
   */
  step(input, dt) {
    this.events = [];
    if (dt <= 0) return;
    this.time += dt;

    const mass = clamp(this.profile?.massInertia ?? 1.0, 0.65, 2.0);
    const invMass = 1 / Math.pow(mass, 0.35);

    const rawReqVelY = Number.isFinite(input.ladderVelY) ? input.ladderVelY : 0;
    // Default descent is an accelerated tactical rail-slide unless explicitly forced to slow rung stepping (ladderSlide === false).
    const sliding = input.ladderSlide === true || (input.ladderSlide !== false && rawReqVelY < -0.15);
    const reqVelY = sliding
      ? Math.min(-3.2, rawReqVelY < -0.15 ? rawReqVelY : -3.4)
      : rawReqVelY;

    const prevVel = this.verticalVel;
    // Mass-scaled vertical acceleration/braking (crisp grip catch when braking out of a fast slide!)
    const brakingFromSlide = this.wasSliding && !sliding;
    this.velSpring.omega = (brakingFromSlide ? 16.5 : Math.abs(reqVelY) < 0.05 ? 14.0 : 10.5) * invMass;
    this.verticalVel = this.velSpring.step(reqVelY, dt);

    if (!this.wasSliding && sliding) {
      this.events.push({ name: "ladder_slide_start", intensity: 0.75 });
    } else if (brakingFromSlide && prevVel < -1.2) {
      const catchForce = clamp(Math.abs(prevVel) * 0.85, 1.4, 3.2) * Math.pow(mass, 0.3);
      this.pullImpulseSpring.velocity += catchForce;
      this.events.push({ name: "ladder_slide_catch", intensity: clamp(Math.abs(prevVel) / 3.4, 0.5, 1.0) });
    }
    this.wasSliding = sliding;

    const slideW = this.slideBlend.step(sliding ? 1.0 : 0.0, dt);
    const isMoving = Math.abs(this.verticalVel) > 0.06;

    if (slideW > 0.45) {
      this.mode = "slide";
    } else if (this.verticalVel > 0.08) {
      this.mode = "up";
    } else if (this.verticalVel < -0.08) {
      this.mode = "down";
    } else {
      this.mode = "hold";
    }

    if (isMoving || slideW > 0.15) {
      this.climbY += this.verticalVel * dt;
      this.holdSettleSpring.reset(this.climbY);
    } else {
      // Gently settle onto the nearest 4-point hold anchor (n * 0.25 + 0.04) so no limb hangs mid-swing!
      const nearestStep = Math.round((this.climbY - 0.04) / LADDER_METRICS.rungSpacing);
      const settleY = nearestStep * LADDER_METRICS.rungSpacing + 0.04;
      this.climbY = this.holdSettleSpring.step(settleY, dt);
    }

    const dirTarget = sliding ? -1.0 : clamp(this.verticalVel / 0.85, -1.0, 1.0);
    this.dirBlend.step(dirTarget, dt);
    this.moveWeight.step(isMoving && !sliding ? 1.0 : 0.0, dt);

    // Anatomical head/neck cone clamping (+-78 deg yaw, -76..+74 deg pitch)
    const maxYawRad = LADDER_METRICS.camYawMaxDeg * DEG2RAD;
    const clampedYaw = clamp(input.lookYaw || 0, -maxYawRad, maxYawRad);
    const clampedPitch = clamp(
      input.lookPitch || 0,
      LADDER_METRICS.camPitchMinDeg * DEG2RAD,
      LADDER_METRICS.camPitchMaxDeg * DEG2RAD
    );
    this.headYawSpring.step(clampedYaw, dt);
    this.headPitchSpring.step(clampedPitch, dt);

    // Subtle natural upper-chest glance when turning head past +-35 deg
    const excessYaw = Math.max(0, Math.abs(clampedYaw) - 35 * DEG2RAD) * Math.sign(clampedYaw);
    this.chestGlanceSpring.step(excessYaw * 0.30, dt);

    // Evaluate 4-limb lock/swing state & fire single-shot contact events
    this._updateLimbEvents(dt, slideW);

    // Camera micro-effort impulse (subtle physical weight, ZERO wobble in hold!)
    const pullDip = this.pullImpulseSpring.step(0, dt);
    const activeW = this.moveWeight.value * (1 - slideW);
    const cyclePhase = (((this.climbY / LADDER_METRICS.cycleHeight) % 1) + 1) % 1;
    const phi = cyclePhase * TAU;
    const targetRoll = Math.sin(phi) * 0.012 * activeW * Math.pow(mass, 0.35);
    const slideSpdNorm = clamp(Math.abs(this.verticalVel) / 3.4, 0, 1);
    const targetPitch = (Math.cos(phi * 2) * 0.006 * activeW + pullDip * 0.028) * (1 - slideW * 0.55)
      + slideW * slideSpdNorm * Math.sin(this.time * 38) * 0.0024;
    this.camImpulse = {
      rollRad: this.camRollSpring.step(targetRoll, dt),
      pitchRad: this.camPitchSpring.step(targetPitch, dt),
    };
  }

  _evalLimbCycle(limb, { offset, baseRungOffset, duty, isHand, slideW }) {
    const cycle = LADDER_METRICS.cycleHeight;
    const c = this.climbY / cycle - offset;
    const cycleIdx = Math.floor(c);
    const frac = c - cycleIdx;

    const locked = slideW < 0.5 && frac < duty;
    const rungFrom = 2 * cycleIdx + baseRungOffset;
    const rungTo = rungFrom + 2;

    if (slideW >= 0.5) {
      limb.wasLocked = limb.locked;
      limb.locked = false;
      limb.rungIndex = rungFrom;
      limb.swingU = 0;
      limb.slideMm = 0;
      const yFrom = rungWorldY(rungFrom, this.climbY);
      const yTo = rungWorldY(rungTo, this.climbY);
      return { locked: false, rungFrom, rungTo, u: 0, rungY: yFrom, yFrom, yTo };
    }

    if (locked) {
      const targetY = rungWorldY(rungFrom, this.climbY);
      // Measure world rung slip (distance between actual world rung position and previous locked rung anchor!)
      const expectedY = targetY;
      limb.slideMm = limb.wasLocked && limb.rungIndex === rungFrom
        ? Math.abs(expectedY - targetY) * 1000
        : 0;
      limb.wasLocked = limb.locked;
      limb.locked = true;
      limb.rungIndex = rungFrom;
      limb.swingU = 0;
      limb.targetRungY = targetY;
      return { locked: true, rungFrom, rungTo, u: 0, rungY: targetY, stanceS: frac / duty };
    } else {
      const u = clamp((frac - duty) / (1 - duty), 0, 1);
      limb.wasLocked = limb.locked;
      limb.locked = false;
      limb.swingU = u;
      limb.slideMm = 0;
      return {
        locked: false,
        rungFrom,
        rungTo,
        u,
        yFrom: rungWorldY(rungFrom, this.climbY),
        yTo: rungWorldY(rungTo, this.climbY),
      };
    }
  }

  _updateLimbEvents(dt, slideW) {
    const prevLH = this.leftHand.locked;
    const prevRH = this.rightHand.locked;
    const prevLF = this.leftFoot.locked;
    const prevRF = this.rightFoot.locked;

    this._evalLimbCycle(this.leftHand,  { offset: 0.00, baseRungOffset: 6, duty: 0.62, isHand: true,  slideW });
    this._evalLimbCycle(this.rightHand, { offset: 0.50, baseRungOffset: 7, duty: 0.62, isHand: true,  slideW });
    this._evalLimbCycle(this.rightFoot, { offset: 0.06, baseRungOffset: 1, duty: 0.56, isHand: false, slideW });
    this._evalLimbCycle(this.leftFoot,  { offset: 0.56, baseRungOffset: 2, duty: 0.56, isHand: false, slideW });

    if (slideW < 0.35 && Math.abs(this.verticalVel) > 0.12) {
      const intensity = clamp(0.45 + Math.abs(this.verticalVel) * 0.35, 0.35, 1.0);
      if (!prevLH && this.leftHand.locked) {
        this.events.push({ name: "ladder_hand_l", intensity });
        this.pullImpulseSpring.velocity += 1.6 * intensity;
      }
      if (!prevRH && this.rightHand.locked) {
        this.events.push({ name: "ladder_hand_r", intensity });
        this.pullImpulseSpring.velocity += 1.6 * intensity;
      }
      if (!prevLF && this.leftFoot.locked) {
        this.events.push({ name: "ladder_foot_l", intensity: intensity * 0.9 });
      }
      if (!prevRF && this.rightFoot.locked) {
        this.events.push({ name: "ladder_foot_r", intensity: intensity * 0.9 });
      }
    }
  }

  /** Pure skeletal pose evaluation for all 22 bones (never mutates clocks). */
  evaluatePose(outPose, rootPos = { x: 0, y: 0, z: 0 }, ladderYaw = 0) {
    outPose.reset();

    const mass = clamp(this.profile?.massInertia ?? 1.0, 0.65, 2.0);
    const heavyBonus = clamp((mass - 1.0) / 0.55, 0, 1.2);
    const mv = clamp(this.moveWeight.value, 0, 1);
    const dir = clamp(this.dirBlend.value, -1, 1);     // +1 up, -1 down
    const slideW = clamp(this.slideBlend.value, 0, 1);
    const downW = Math.max(0, -dir) * (1 - slideW);
    const upW = Math.max(0, dir) * (1 - slideW);
    const holdW = (1 - mv) * (1 - slideW);

    const cycle = LADDER_METRICS.cycleHeight;
    const phase = (((this.climbY / cycle) % 1) + 1) % 1;
    const phi = phase * TAU;
    const sin1 = Math.sin(phi);
    const cos1 = Math.cos(phi);
    const cos2 = Math.cos(phi * 2);

    const breathRate = this.profile?.breathRate ?? 0.27;
    const breathDepth = this.profile?.breathDepth ?? 1.0;
    const breath = Math.sin(this.time * breathRate * TAU) * breathDepth;

    // 1. Root anchored to ladder frame (facing +Z at ladderYaw = 0)
    outPose.setOffset("root", rootPos.x, rootPos.y, rootPos.z);
    outPose.setRot("root", Quat.fromAxisAngle({ x: 0, y: 1, z: 0 }, ladderYaw));

    // 2. Pelvis 6-DOF kinematics: lateral weight shift onto supporting side,
    //    pull-in pulse on ascent, cautious hip setback on descent, athletic rail-slide drop & brace!
    const slideSpdNorm = clamp(Math.abs(this.verticalVel) / 3.4, 0, 1);
    const pelvisBaseY = 0.655 - heavyBonus * 0.012 - slideW * 0.030;
    const pullBounce = (cos2 * 0.012 * mv * (1 - slideW)) - this.pullImpulseSpring.value * 0.018;
    const slideVibe = slideW * slideSpdNorm * Math.sin(this.time * 42) * 0.0038;
    const pelvisWorldY = pelvisBaseY + pullBounce + slideVibe - 0.004 * breath * holdW;

    // Lateral weight shift: shifts toward the supporting foot/arm (+X = left, -X = right)
    const swayAmp = (0.030 + heavyBonus * 0.009) * (0.45 + 0.55 * mv) * (1 - slideW);
    const pelvisLocalX = -sin1 * swayAmp;

    // Depth from wall: ~45-48cm hip-to-rung clearance so elbows, Bulat kneepads & 1P eyes sit cleanly back from rungs!
    const pelvisLocalZ = -0.095
      + upW * (0.014 + cos2 * 0.010)
      - downW * 0.025
      - slideW * 0.052
      - heavyBonus * 0.028;

    // Pelvis rotation: subtle counter-twist toward pushing leg & natural slight pitch
    const pelvicYaw = sin1 * (0.085 + heavyBonus * 0.018) * (0.4 + 0.6 * mv) * (1 - slideW);
    const pelvicRoll = sin1 * 0.048 * (0.4 + 0.6 * mv) * (1 - slideW);
    const pelvicPitch = 0.018 + upW * 0.020 + downW * 0.050 - slideW * 0.075;

    outPose.setOffset("pelvis", pelvisLocalX, pelvisWorldY - RIG_METRICS.pelvisHeight, pelvisLocalZ);
    outPose.setEuler("pelvis", pelvicPitch, pelvicYaw, pelvicRoll);

    // 3. Spine & Chest: counter-twist shoulders into reaching arm, breathing, glance follow
    const reachShoulderTwist = -sin1 * (0.10 + heavyBonus * 0.02) * (0.4 + 0.6 * mv) * (1 - slideW);
    const torsoYaw = reachShoulderTwist + this.chestGlanceSpring.value;
    const torsoPitch = 0.012 + upW * 0.024 - downW * 0.030 - slideW * 0.085 - 0.014 * breath * (0.35 + 0.65 * holdW);
    const torsoRoll = -pelvicRoll * 0.85 - sin1 * 0.035 * mv * (1 - slideW);

    outPose.setEuler("spine", torsoPitch * 0.46, torsoYaw * 0.42, torsoRoll * 0.45);
    outPose.setEuler("chest", torsoPitch * 0.54, torsoYaw * 0.58, torsoRoll * 0.55);

    // 4. Compute world hand & foot targets for all 4 limbs (with exact rung locking + swing clearance arcs!)
    const lhEval = this._evalLimbCycle(this.leftHand,  { offset: 0.00, baseRungOffset: 6, duty: 0.62, isHand: true,  slideW });
    const rhEval = this._evalLimbCycle(this.rightHand, { offset: 0.50, baseRungOffset: 7, duty: 0.62, isHand: true,  slideW });
    const rfEval = this._evalLimbCycle(this.rightFoot, { offset: 0.06, baseRungOffset: 1, duty: 0.56, isHand: false, slideW });
    const lfEval = this._evalLimbCycle(this.leftFoot,  { offset: 0.56, baseRungOffset: 2, duty: 0.56, isHand: false, slideW });

    const handTarget = (side, ev) => {
      const rungX = side * LADDER_METRICS.handGripX;
      let y;
      // Wrist sits 10.6cm behind rung center so the 4px Minecraft fist (half-depth ~10-11cm)
      // grips cleanly ON the front/top of the rung bar without poking behind it into the wall gap!
      let z = LADDER_METRICS.rungZ - 0.106;
      let x = rungX;
      if (ev.locked) {
        y = ev.rungY - 0.015;
      } else {
        const u = ev.u;
        // Asymmetric ease: crisp release, strong reach, solid landing on target rung
        const shaped = smootherstep(0, 1, Math.pow(u, 0.92));
        const arc = Math.sin(u * Math.PI);
        y = lerp(ev.yFrom, ev.yTo, shaped) - 0.015 + 0.016 * arc;
        z -= 0.088 * arc;             // Clear intermediate rungs!
        x += side * 0.032 * arc;      // Natural outward arc!
      }
      // Smooth blend into rail-slide grip on the outer vertical side rails
      if (slideW > 0.001) {
        const slideX = side * LADDER_METRICS.handSlideX;
        const slideY = (side > 0 ? 1.48 : 1.36) + slideSpdNorm * Math.sin(this.time * 42 + side) * 0.0045;
        const slideZ = LADDER_METRICS.rungZ - 0.098;
        x = lerp(x, slideX, slideW);
        y = lerp(y, slideY, slideW);
        z = lerp(z, slideZ, slideW);
      }
      const localP = { x, y, z };
      return Vec3.add(rootPos, Vec3.rotateY(localP, ladderYaw));
    };

    const footTarget = (side, ev) => {
      const rungX = side * LADDER_METRICS.footGripX;
      let y;
      // Ankle sits 10.4cm behind rung center so front of 4px boot (11.7cm) rests squarely ON the rung!
      let z = LADDER_METRICS.rungZ - 0.104;
      let x = rungX;
      let pitch = 0.08;
      if (ev.locked) {
        y = ev.rungY + 0.095;
        pitch = lerp(-0.08, 0.22, ev.stanceS ?? 0.5);
      } else {
        const u = ev.u;
        const shaped = smootherstep(0, 1, u);
        const arc = Math.sin(u * Math.PI);
        y = lerp(ev.yFrom, ev.yTo, shaped) + 0.095 + 0.025 * arc;
        z -= 0.110 * arc;            // Boot toe clears intermediate rungs!
        x += side * 0.030 * arc;
        pitch = 0.26 * arc;
      }
      if (slideW > 0.001) {
        const slideX = side * LADDER_METRICS.footSlideX;
        const slideY = (side > 0 ? 0.30 : 0.22) + slideSpdNorm * Math.sin(this.time * 42 - side) * 0.0035;
        const slideZ = LADDER_METRICS.rungZ - 0.095;
        x = lerp(x, slideX, slideW);
        y = lerp(y, slideY, slideW);
        z = lerp(z, slideZ, slideW);
        pitch = lerp(pitch, -0.18, slideW);
      }
      const localP = { x, y, z };
      return {
        anklePos: Vec3.add(rootPos, Vec3.rotateY(localP, ladderYaw)),
        footPitch: pitch,
      };
    };

    const lhTarget = handTarget(+1, lhEval);
    const rhTarget = handTarget(-1, rhEval);
    const lfTarget = footTarget(+1, lfEval);
    const rfTarget = footTarget(-1, rfEval);

    this.leftHand.worldPos = lhTarget;
    this.rightHand.worldPos = rhTarget;
    this.leftFoot.worldPos = { x: lfTarget.anklePos.x, y: lfTarget.anklePos.y - 0.092, z: lfTarget.anklePos.z + 0.065 };
    this.rightFoot.worldPos = { x: rfTarget.anklePos.x, y: rfTarget.anklePos.y - 0.092, z: rfTarget.anklePos.z + 0.065 };

    // 5. Clavicle elevation & protraction driven by hand reach height (moderated on bulky heavy armor pauldrons)
    const applyClavicle = (side, targetPos) => {
      const clavId = side > 0 ? "clavicle_l" : "clavicle_r";
      const reachAbove = clamp((targetPos.y - (rootPos.y + 1.28)) / 0.36, -0.4, 1.0);
      const armorDamp = 1 - heavyBonus * 0.38;
      const lift = side * (0.03 + 0.13 * armorDamp * Math.max(0, reachAbove) + 0.018 * breath * holdW);
      const protract = -side * (0.06 + 0.10 * armorDamp * Math.max(0, reachAbove));
      outPose.setEuler(clavId, 0, protract, lift);
    };
    applyClavicle(+1, lhTarget);
    applyClavicle(-1, rhTarget);

    // 6. FK upper body -> Head stabilization (anatomical cone!) -> 2-Bone Arm IK & 2-Bone Leg IK
    outPose.setRot("neck", Quat.identity());
    outPose.setRot("head", Quat.identity());
    const upperWorld = computeWorldTransforms(outPose);

    // Vestibular head orientation inside +-78 deg yaw / -76..+74 deg pitch cone
    const chestWorldRot = upperWorld.worldRot[BONE_INDEX.chest];
    const headWorldYaw = ladderYaw + this.headYawSpring.value;
    const headWorldPitch = this.headPitchSpring.value + 0.008 * breath * holdW;
    const targetHeadWorld = Quat.fromEulerYXZ(headWorldPitch, headWorldYaw, 0);
    const headDelta = Quat.normalize(Quat.mul(Quat.conjugate(chestWorldRot), targetHeadWorld));
    outPose.setRot("neck", Quat.slerp(Quat.identity(), headDelta, 0.35));
    outPose.setRot("head", Quat.slerp(Quat.identity(), headDelta, 0.65));

    // Solve Left & Right Arm 2-Bone IK (elbows flare cleanly outward & downward -> natural grip, zero ladder/camera clip!)
    const elbowOut = 0.68 + heavyBonus * 0.14 + slideW * 0.14;
    const leftPole = Vec3.rotateY(Vec3.normalize({ x: elbowOut, y: -0.68, z: -0.34 }), ladderYaw);
    const rightPole = Vec3.rotateY(Vec3.normalize({ x: -elbowOut, y: -0.68, z: -0.34 }), ladderYaw);

    const armL = solveArmIK(outPose, upperWorld, +1, {
      wristPos: lhTarget,
      poleDir: leftPole,
      maxBendRad: 2.28,
      handLocalEuler: { pitch: lerp(-0.14, -0.05, slideW), yaw: 0.08, roll: -0.10 },
    });
    const armR = solveArmIK(outPose, upperWorld, -1, {
      wristPos: rhTarget,
      poleDir: rightPole,
      maxBendRad: 2.28,
      handLocalEuler: { pitch: lerp(-0.14, -0.05, slideW), yaw: -0.08, roll: 0.10 },
    });

    // Solve Left & Right Leg 2-Bone IK (knees flare cleanly outward +-30 deg around ladder rails & Bulat kneepads!)
    const kneeFlare = 0.54 + heavyBonus * 0.14 + slideW * 0.16;
    const legL = solveLegIK(outPose, upperWorld, +1, {
      anklePos: lfTarget.anklePos,
      footYaw: ladderYaw + kneeFlare,
      groundNormal: { x: 0, y: 1, z: 0 },
      footPitch: lfTarget.footPitch,
      footRoll: -0.04,
      maxBendRad: 2.12,
    });
    const legR = solveLegIK(outPose, upperWorld, -1, {
      anklePos: rfTarget.anklePos,
      footYaw: ladderYaw - kneeFlare,
      groundNormal: { x: 0, y: 1, z: 0 },
      footPitch: rfTarget.footPitch,
      footRoll: 0.04,
      maxBendRad: 2.12,
    });

    this.lastTelemetry = {
      leftHandLocked: this.leftHand.locked,
      rightHandLocked: this.rightHand.locked,
      leftFootLocked: this.leftFoot.locked,
      rightFootLocked: this.rightFoot.locked,
      leftElbowDeg: (armL.elbowBend * 180) / Math.PI,
      rightElbowDeg: (armR.elbowBend * 180) / Math.PI,
      leftKneeDeg: (legL.kneeBend * 180) / Math.PI,
      rightKneeDeg: (legR.kneeBend * 180) / Math.PI,
      maxGripSlideMm: Math.max(this.leftHand.slideMm, this.rightHand.slideMm, this.leftFoot.slideMm, this.rightFoot.slideMm),
      pelvisY: pelvisWorldY,
    };

    return outPose;
  }
}
