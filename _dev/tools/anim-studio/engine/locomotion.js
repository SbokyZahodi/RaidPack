/**
 * Biomechanical Humanoid Locomotion Solver (Idle, Walk, Jog, Sprint, Strafe, Turn-in-Place, Stop-Step).
 *
 * Key realism principles implemented here:
 * 1. Continuous gait spectrum from Idle -> Walk (inverted pendulum, double support)
 *    -> Jog/Sprint (spring-mass bounce, flight phase, heel kick & paw-back).
 * 2. World-space Foot Contact Locking: planted feet stay anchored to their world
 *    touchdown coordinates with heel-to-toe rolling (near-zero foot sliding).
 * 3. Full 6-DOF pelvis determinants (vertical CoM wave, lateral weight transfer,
 *    Trendelenburg pelvic list/drop, counter-rotating pelvic yaw, momentum lean).
 * 4. Decoupled Head -> Chest -> Pelvis gaze cascade with turn-in-place stepping.
 * 5. Character & NPC locomotion profiles (Stalker, Heavy Exo, Wounded/Limp, Cautious)
 *    driven by the exact same solver without duplicate rigs or clip sets.
 */

import {
  DEG2RAD,
  TAU,
  Quat,
  Vec3,
  angleDelta,
  clamp,
  lerp,
  lerpAngle,
  smootherstep,
  smoothstep,
  wrapAngle,
} from "./math.js";
import { AngleSpring, CriticalSpring, DampedSpring, Vec3Spring } from "./springs.js";
import { BONE_INDEX, Pose, RIG_METRICS, computeWorldTransforms } from "./skeleton.js";
import { computeAnklePosForGroundContact, solveLegIK } from "./ik.js";

/** Preset character/NPC physical profiles — all share the exact same engine. */
export const CHARACTER_PROFILES = Object.freeze({
  stalker: {
    id: "stalker",
    label: "Сталкер (норма)",
    description: "Уверенный, собранный человек со снаряжением; сбалансированная масса и шаг.",
    walkSpeed: 1.55,
    jogSpeed: 3.25,
    sprintSpeed: 5.55,
    crouchSpeed: 1.05,
    strideScale: 1.0,
    pelvisDropBase: 0.001,
    armSwingScale: 1.0,
    spineLeanScale: 1.0,
    hipSwayScale: 1.0,
    massInertia: 1.0,       // Higher = heavier, slower lean & recovery
    breathDepth: 1.0,
    breathRate: 0.27,       // Hz (~16 breaths/min)
    asymmetry: 0.0,         // 0 = symmetric, >0 = limp favoring left leg
    crouchBias: 0.0,
    slouchPitch: 0.03,
  },
  heavy: {
    id: "heavy",
    label: "Тяжёлый / Экзоскелет",
    description: "Большая масса: ниже центр тяжести, короче тяжёлый шаг, глубокая амортизация и инерция.",
    walkSpeed: 1.32,
    jogSpeed: 2.75,
    sprintSpeed: 4.35,
    crouchSpeed: 0.9,
    strideScale: 0.87,
    pelvisDropBase: 0.001,
    armSwingScale: 0.82,
    spineLeanScale: 1.18,
    hipSwayScale: 1.25,
    massInertia: 1.55,
    breathDepth: 1.25,
    breathRate: 0.30,
    asymmetry: 0.0,
    crouchBias: 0.0,
    slouchPitch: 0.065,
  },
  wounded: {
    id: "wounded",
    label: "Раненый / Хромота",
    description: "Асимметричная опора: правая нога щадится, вес дольше на левой, усталая осанка.",
    walkSpeed: 1.15,
    jogSpeed: 2.25,
    sprintSpeed: 3.15,
    crouchSpeed: 0.82,
    strideScale: 0.82,
    pelvisDropBase: 0.012,
    armSwingScale: 0.72,
    spineLeanScale: 1.1,
    hipSwayScale: 1.38,
    massInertia: 1.25,
    breathDepth: 1.75,
    breathRate: 0.42,
    asymmetry: 0.75,
    crouchBias: 0.015,
    slouchPitch: 0.14,
  },
  cautious: {
    id: "cautious",
    label: "Осторожный / Тактический",
    description: "Пригнутый центр тяжести, мягкий перекат стопы, собранные локти, минимум лишнего шума.",
    walkSpeed: 1.25,
    jogSpeed: 2.85,
    sprintSpeed: 4.95,
    crouchSpeed: 0.95,
    strideScale: 0.91,
    pelvisDropBase: 0.012,
    armSwingScale: 0.65,
    spineLeanScale: 1.12,
    hipSwayScale: 0.78,
    massInertia: 0.9,
    breathDepth: 0.85,
    breathRate: 0.25,
    asymmetry: 0.0,
    crouchBias: 0.025,
    slouchPitch: 0.11,
  },
});

function createFootState(side, worldPos, yaw) {
  return {
    side, // +1 left, -1 right
    planted: true,
    wasPlanted: true,
    plantedPos: Vec3.clone(worldPos),
    plantedYaw: yaw,
    plantedNormal: { x: 0, y: 1, z: 0 },
    liftOffPos: Vec3.clone(worldPos),
    liftOffYaw: yaw,
    currentPos: Vec3.clone(worldPos),
    currentYaw: yaw,
    currentNormal: { x: 0, y: 1, z: 0 },
    footPitch: 0,
    footRoll: 0,
    liftHeight: 0,
    phase: side > 0 ? 0.0 : 0.5,
    inSwing: false,
    swingU: 0,
    // Step adjustment (for stop-step & turn-in-place)
    adjustActive: false,
    adjustT: 0,
    adjustDur: 0.24,
    adjustFrom: Vec3.clone(worldPos),
    adjustFromYaw: yaw,
    adjustTo: Vec3.clone(worldPos),
    adjustToYaw: yaw,
    // Diagnostics
    lastPlantedAnchor: Vec3.clone(worldPos),
    slideDistance: 0,
    stepEventFired: false,
  };
}

export class LocomotionController {
  constructor({ profile = "stalker", seed = 1, position = { x: 0, y: 0, z: 0 }, yaw = 0 } = {}) {
    this.seed = seed;
    this.profile = { ...(CHARACTER_PROFILES[profile] || CHARACTER_PROFILES.stalker) };

    this.time = (Math.abs(seed * 17) % 100) * 0.13;
    this.pos = Vec3.clone(position);
    this.prevPos = Vec3.clone(position);
    this.vel = Vec3.create(0, 0, 0);
    this.prevVel = Vec3.create(0, 0, 0);
    this.speed = 0;

    // Facing & gaze cascade (radians, 0 = +Z)
    this.bodyYaw = wrapAngle(yaw);
    this.bodyYawSpring = new AngleSpring(8.5, yaw);
    this.chestYawSpring = new AngleSpring(11.0, yaw);
    this.headYawSpring = new AngleSpring(14.5, yaw);
    this.headPitchSpring = new CriticalSpring(14.0, 0);

    // Locomotion scalars & momentum springs
    this.gaitPhase = 0.12;
    this.prevGaitPhase = 0.12;
    this.moveWeight = new CriticalSpring(9.5, 0);
    this.runBlend = new CriticalSpring(7.5, 0);
    this.sprintBlend = new CriticalSpring(6.8, 0);
    this.crouchBlend = new CriticalSpring(9.0, this.profile.crouchBias);
    this.lootBlend = new CriticalSpring(7.5, 0);
    this.airBlend = new CriticalSpring(14.0, 0);
    this.strafeWeightSpring = new CriticalSpring(10.0, 0);
    this.backwardWeightSpring = new CriticalSpring(10.0, 0);
    this.localMoveDirSpring = new Vec3Spring(11.0, { x: 0, y: 0, z: 1 });
    this.accelLocalSpring = new Vec3Spring(7.2, { x: 0, y: 0, z: 0 });
    this.turnRateSpring = new CriticalSpring(7.0, 0);
    this.pelvisSlopeOffsetSpring = new CriticalSpring(14.0, 0);
    this.slopeAngleSpring = new CriticalSpring(10.0, 0);
    this.pelvisOffsetSpring = new Vec3Spring(13.5, { x: 0, y: 0, z: 0 });

    // Jump / Airborne / Landing shock-absorption state
    this.grounded = true;
    this.wasGrounded = true;
    this.verticalVel = 0;
    this.airTime = 0;
    this.jumpLeadSide = 1;
    this.landingDipSpring = new DampedSpring(17.5, 0.76, 0);
    this.landingPitchSpring = new DampedSpring(15.0, 0.78, 0);
    this.takeoffBoost = 0;

    // Secondary physical springs (backpack / gear weight bounce & sway)
    this.backpackYSpring = new DampedSpring(14.5, 0.62, 0);
    this.backpackRollSpring = new DampedSpring(11.0, 0.66, 0);
    this.prevPelvisWorldY = position.y + RIG_METRICS.pelvisHeight;

    // Turn-in-place state
    this.turnActive = false;
    this.turnTargetYaw = yaw;
    this.turnNextSide = 1; // alternates +1 / -1
    this.wasMoving = false;
    this.idleStanceSide = (seed & 1) === 0 ? 1 : -1;

    // Foot states initialized to natural resting stance
    const leftInit = this._restFootWorld(1, this.pos, this.bodyYaw);
    const rightInit = this._restFootWorld(-1, this.pos, this.bodyYaw);
    this.leftFoot = createFootState(1, leftInit.pos, leftInit.yaw);
    this.rightFoot = createFootState(-1, rightInit.pos, rightInit.yaw);

    // Diagnostics / events emitted on the latest tick
    this.events = [];
    this.telemetry = {
      speed: 0,
      runBlend: 0,
      sprintBlend: 0,
      dutyLeft: 0.6,
      dutyRight: 0.6,
      gaitPhase: 0,
      strideLength: 1.35,
      cadenceSpm: 0,
      pelvisHeight: RIG_METRICS.pelvisHeight,
      leftPlanted: true,
      rightPlanted: true,
      leftKneeDeg: 0,
      rightKneeDeg: 0,
      leftSlideMm: 0,
      rightSlideMm: 0,
      doubleSupport: true,
      flightPhase: false,
      grounded: true,
      airborne: false,
      crouchBlend: 0,
      lootBlend: 0,
      looting: false,
      strafeWeight: 0,
      backwardWeight: 0,
      landingDip: 0,
      inTurnInPlace: false,
      backpackBounce: 0,
      backpackRoll: 0,
      accelForward: 0,
      accelLateral: 0,
      turnRate: 0,
      comGroundPos: Vec3.clone(position),
    };
  }

  setProfile(profileId, overrides = null) {
    const base = CHARACTER_PROFILES[profileId] || CHARACTER_PROFILES.stalker;
    this.profile = { ...base, ...(overrides || {}) };
    this._syncInertiaSprings();
  }

  updateProfileParam(key, value) {
    if (key in this.profile && Number.isFinite(value)) {
      this.profile[key] = value;
      this._syncInertiaSprings();
    }
  }

  _syncInertiaSprings() {
    const invMass = 1 / clamp(this.profile.massInertia || 1.0, 0.5, 2.5);
    this.accelLocalSpring.setOmega(7.2 * Math.pow(invMass, 0.55));
    this.turnRateSpring.omega = 7.0 * Math.pow(invMass, 0.5);
    this.bodyYawSpring.omega = 8.5 * Math.pow(invMass, 0.45);
    this.backpackYSpring.omega = 14.5 * Math.pow(invMass, 0.4);
  }

  reset(position = { x: 0, y: 0, z: 0 }, yaw = 0, terrain = null) {
    const gy = terrain ? terrain.heightAt(position.x, position.z) : position.y;
    this.pos = { x: position.x, y: gy, z: position.z };
    this.prevPos = Vec3.clone(this.pos);
    this.vel = Vec3.create(0, 0, 0);
    this.prevVel = Vec3.create(0, 0, 0);
    this.speed = 0;
    this.bodyYaw = wrapAngle(yaw);
    this.bodyYawSpring.reset(yaw);
    this.chestYawSpring.reset(yaw);
    this.headYawSpring.reset(yaw);
    this.headPitchSpring.reset(0);
    this.moveWeight.reset(0);
    this.runBlend.reset(0);
    this.sprintBlend.reset(0);
    this.crouchBlend.reset(this.profile.crouchBias);
    this.lootBlend.reset(0);
    this.airBlend.reset(0);
    this.strafeWeightSpring.reset(0);
    this.backwardWeightSpring.reset(0);
    this.localMoveDirSpring.reset({ x: 0, y: 0, z: 1 });
    this.accelLocalSpring.reset({ x: 0, y: 0, z: 0 });
    this.turnRateSpring.reset(0);
    this.pelvisSlopeOffsetSpring.reset(0);
    this.slopeAngleSpring.reset(0);
    this.pelvisOffsetSpring.reset({ x: 0, y: 0, z: 0 });
    this.grounded = true;
    this.wasGrounded = true;
    this.verticalVel = 0;
    this.airTime = 0;
    this.landingDipSpring.reset(0);
    this.landingPitchSpring.reset(0);
    this.takeoffBoost = 0;
    this.backpackYSpring.reset(0);
    this.backpackRollSpring.reset(0);
    this.turnActive = false;
    this.turnTargetYaw = yaw;
    this.wasMoving = false;

    const l = this._restFootWorld(1, this.pos, this.bodyYaw, terrain);
    const r = this._restFootWorld(-1, this.pos, this.bodyYaw, terrain);
    this.leftFoot = createFootState(1, l.pos, l.yaw);
    this.rightFoot = createFootState(-1, r.pos, r.yaw);
  }

  /**
   * Anatomically safe terrain query for a foot: rejects sheer walls / high ledges
   * (> maxStepUp above the character's root ground) so a foot never climbs up a 1m wall!
   */
  _safeFootSample(wx, wz, terrain, refY) {
    if (!terrain) return { height: refY, normal: { x: 0, y: 1, z: 0 } };
    const maxStepUp = 0.26;
    const maxStepDown = 0.36;
    const s = terrain.sample(wx, wz);
    if (s.height - refY <= maxStepUp && refY - s.height <= maxStepDown) {
      // Clamp extreme surface tilt so boots never pitch wildly on edge samples
      const ny = clamp(s.normal.y, 0.86, 1.0);
      const horiz = Math.hypot(s.normal.x, s.normal.z);
      if (horiz > 1e-4 && s.normal.y < 0.86) {
        const k = Math.sqrt(1 - ny * ny) / horiz;
        return { height: s.height, normal: { x: s.normal.x * k, y: ny, z: s.normal.z * k } };
      }
      return s;
    }
    // Sheer wall or drop-off directly under foot edge: pull sample inward toward character center!
    const pullX = lerp(wx, this.pos.x, 0.72);
    const pullZ = lerp(wz, this.pos.z, 0.72);
    const inner = terrain.sample(pullX, pullZ);
    const clampedH = clamp(inner.height, refY - maxStepDown, refY + maxStepUp);
    const safeNormal = Math.abs(inner.height - clampedH) < 0.02 ? inner.normal : { x: 0, y: 1, z: 0 };
    return { height: clampedH, normal: safeNormal };
  }

  /**
   * Natural asymmetric idle stance foot placement (slight contrapposto so character
   * looks like a real person standing at ease, never a symmetric wooden statue).
   */
  _restFootWorld(side, rootPos, yaw, terrain = null, lootWeight = 0) {
    const lead = side === this.idleStanceSide ? 1 : -1;
    // Minecraft legs are 4px wide (half-width = 2px = 0.117m), so rest stance sits slightly wider (~0.135m) with subtle contrapposto.
    const standX = side * (RIG_METRICS.hipHalfWidth + 0.030);
    const standZ = lead * 0.024;
    const standYaw = wrapAngle(yaw + side * (0.07 + (lead > 0 ? 0.02 : 0.0)));

    // Tactical half-kneel stance for NPC corpse looting:
    //   Left foot planted forward flat (+0.185m, +0.275m) as sturdy brace;
    //   Right leg drops onto right knee (-0.15m, knee touches ground at y~0.115m) with boot toe planted behind (-0.27m).
    const lootW = clamp(lootWeight, 0, 1);
    const kneelX = side > 0 ? 0.185 : -0.155;
    const kneelZ = side > 0 ? 0.275 : -0.275;
    const kneelYaw = wrapAngle(yaw + (side > 0 ? 0.16 : -0.06));

    const localX = lerp(standX, kneelX, lootW);
    const localZ = lerp(standZ, kneelZ, lootW);
    const worldOff = Vec3.rotateY({ x: localX, y: 0, z: localZ }, yaw);
    const wx = rootPos.x + worldOff.x;
    const wz = rootPos.z + worldOff.z;
    const sample = this._safeFootSample(wx, wz, terrain, rootPos.y);
    return {
      pos: { x: wx, y: sample.height, z: wz },
      yaw: lerpAngle(standYaw, kneelYaw, lootW),
      normal: sample.normal,
    };
  }

  /**
   * Stride cycle length (meters per full L->R->L cycle) scaled to Minecraft leg length
   * (Froude-consistent so blocky 12px legs never over-stretch yet keep crisp 0% foot slide!).
   */
  _strideLength(speed, runB, crouchB, strafeW = 0, backW = 0) {
    const legScale = (RIG_METRICS.thighLength + RIG_METRICS.shinLength) / 0.88; // ~0.706 for 12px MC legs
    const base = (0.86 + 0.34 * speed + 0.16 * Math.sqrt(Math.max(0, speed))) * lerp(0.84, 0.90, runB) * (0.35 + 0.65 * legScale);
    const clamped = clamp(base, 0.72, 2.24);
    const crouchFactor = lerp(1.0, 0.74, crouchB);
    const dirFactor = 1 - strafeW * 0.44 - backW * 0.18;
    return clamped * this.profile.strideScale * crouchFactor * clamp(dirFactor, 0.48, 1.0);
  }

  /**
   * Advance locomotion physics & foot state machine by fixed step `dt` (seconds).
   *
   * `input`:
   *   {
   *     position: {x, y, z},      // current world root XZ (Y is sampled from terrain if omitted)
   *     velocity: {x, y, z},      // actual world horizontal velocity (m/s)
   *     lookYaw: number,          // desired gaze yaw (radians, 0 = +Z)
   *     lookPitch: number,        // desired gaze pitch (radians, + = down, - = up)
   *     sprinting: boolean,
   *     crouching: boolean,
   *     strafeMode: boolean,      // if true, torso faces lookYaw even while moving sideways/back
   *     treadmill: boolean,       // if true, character stays at origin while world feet scroll backward by -vel*dt
   *   }
   */
  step(input, terrain, dt) {
    this.events = [];
    if (dt <= 0) return;

    this.time += dt;
    this.prevPos = Vec3.clone(this.pos);
    this.prevVel = Vec3.clone(this.vel);
    this.prevGaitPhase = this.gaitPhase;

    const vel = input.velocity || { x: 0, y: 0, z: 0 };
    this.vel = { x: vel.x, y: 0, z: vel.z };
    this.verticalVel = Number.isFinite(vel.y) ? vel.y : 0;
    this.speed = Math.hypot(this.vel.x, this.vel.z);

    this.wasGrounded = this.grounded;
    this.grounded = input.grounded !== undefined ? Boolean(input.grounded) : true;

    if (input.treadmill) {
      // Keep root XZ at input.position, allow vertical jump Y! Scroll planted feet backward by -vel*dt.
      const beltDelta = Vec3.scale(this.vel, -dt);
      const groundH = terrain ? terrain.heightAt(input.position ? input.position.x : 0, input.position ? input.position.z : 0) : 0;
      this.pos.x = input.position ? input.position.x : 0;
      this.pos.z = input.position ? input.position.z : 0;
      this.pos.y = input.position && Number.isFinite(input.position.y) ? Math.max(groundH, input.position.y) : groundH;
      for (const f of [this.leftFoot, this.rightFoot]) {
        f.plantedPos = Vec3.add(f.plantedPos, beltDelta);
        f.liftOffPos = Vec3.add(f.liftOffPos, beltDelta);
        f.lastPlantedAnchor = Vec3.add(f.lastPlantedAnchor, beltDelta);
        f.adjustFrom = Vec3.add(f.adjustFrom, beltDelta);
        f.adjustTo = Vec3.add(f.adjustTo, beltDelta);
      }
    } else if (input.position) {
      this.pos.x = input.position.x;
      this.pos.z = input.position.z;
      const groundH = terrain ? terrain.heightAt(this.pos.x, this.pos.z) : 0;
      if (this.grounded) {
        const yAlpha = 1 - Math.exp(-28 * dt);
        this.pos.y = Math.abs(this.pos.y - groundH) < 0.28 ? lerp(this.pos.y, groundH, yAlpha) : groundH;
      } else {
        this.pos.y = Math.max(groundH, Number.isFinite(input.position.y) ? input.position.y : groundH);
      }
    } else {
      this.pos.x += this.vel.x * dt;
      this.pos.z += this.vel.z * dt;
      this.pos.y = terrain ? terrain.heightAt(this.pos.x, this.pos.z) : this.pos.y;
    }

    // Handle Takeoff & Landing transitions!
    if (this.wasGrounded && !this.grounded) {
      this.airTime = 0;
      this.takeoffBoost = 1.0;
      // Lead jump knee with whichever leg was further forward
      const lRel = Vec3.rotateY(Vec3.sub(this.leftFoot.currentPos, this.pos), -this.bodyYaw).z;
      const rRel = Vec3.rotateY(Vec3.sub(this.rightFoot.currentPos, this.pos), -this.bodyYaw).z;
      this.jumpLeadSide = lRel >= rRel ? 1 : -1;
      this.leftFoot.planted = false;
      this.rightFoot.planted = false;
      this.leftFoot.adjustActive = false;
      this.rightFoot.adjustActive = false;
      this.events.push({ name: "jump_takeoff", intensity: 0.75, pos: Vec3.clone(this.pos) });
    }
    if (!this.grounded) {
      this.airTime += dt;
      this.takeoffBoost = Math.max(0, this.takeoffBoost - dt * 5.0);
    }
    if (!this.wasGrounded && this.grounded) {
      // Shock absorption impulse proportional to impact velocity and character mass!
      const impactSpeed = Math.max(0, -(input.landingSpeed ?? this.verticalVel));
      const impactNorm = clamp((impactSpeed - 1.5) / 7.2, 0.20, 1.0) * clamp(this.profile.massInertia, 0.7, 1.8);
      const dipVel = clamp(impactNorm * 3.1, 0.45, 3.8);
      this.landingDipSpring.velocity += dipVel;
      this.landingPitchSpring.velocity += clamp(impactNorm * 3.4, 0.4, 4.2);
      // Plant both feet cleanly at current ground coordinates under stance!
      const restL = this._restFootWorld(1, this.pos, this.bodyYaw, terrain);
      const restR = this._restFootWorld(-1, this.pos, this.bodyYaw, terrain);
      for (const [f, r] of [[this.leftFoot, restL], [this.rightFoot, restR]]) {
        f.planted = true;
        f.inSwing = false;
        f.adjustActive = false;
        f.plantedPos = Vec3.clone(r.pos);
        f.currentPos = Vec3.clone(r.pos);
        f.plantedYaw = r.yaw;
        f.currentYaw = r.yaw;
        f.plantedNormal = Vec3.clone(r.normal);
        f.currentNormal = Vec3.clone(r.normal);
        f.lastPlantedAnchor = Vec3.clone(r.pos);
        f.liftHeight = 0;
        f.footPitch = 0;
      }
      this.events.push({
        name: impactNorm > 0.62 ? "land_heavy" : "land_soft",
        intensity: clamp(impactNorm, 0.25, 1.0),
        pos: Vec3.clone(this.pos),
      });
    }
    const landingDip = clamp(this.landingDipSpring.step(0, dt), -0.04, 0.22);
    this.landingPitchSpring.step(0, dt);

    const lookYaw = wrapAngle(input.lookYaw ?? this.bodyYaw);
    const lookPitch = clamp(input.lookPitch ?? 0, -1.05, 1.05);
    const isMoving = this.grounded && this.speed > 0.14;
    const airB = this.airBlend.step(this.grounded ? 0 : 1, dt);

    // 1. Gait state springs (Idle <-> Loot Half-Kneel <-> Crouch <-> Walk <-> Jog <-> Sprint)
    const walkRef = this.profile.walkSpeed;
    const sprintRef = this.profile.sprintSpeed;
    const wantLoot = Boolean(input.looting && this.grounded && !isMoving);
    const lootB = this.lootBlend.step(wantLoot ? 1.0 : 0.0, dt);
    const crouchTarget = clamp((input.crouching && !wantLoot ? 1.0 : 0) + this.profile.crouchBias * (1 - lootB), 0, 1.0);
    const crouchB = this.crouchBlend.step(crouchTarget, dt);

    const moveTarget = this.grounded ? smoothstep(0.08, 0.55, this.speed) : 0;
    const runTarget = this.grounded && crouchB < 0.45 ? smoothstep(walkRef * 1.18, walkRef * 1.95, this.speed) : 0;
    const sprintTarget = this.grounded && crouchB < 0.45 ? smoothstep(lerp(walkRef, sprintRef, 0.55), sprintRef * 0.94, this.speed) : 0;

    const mv = this.moveWeight.step(moveTarget, dt);
    const runB = this.runBlend.step(runTarget, dt);
    const sprintB = this.sprintBlend.step(sprintTarget, dt);

    // 2. Facing / Gaze cascade (Head -> Chest -> Body) + Turn-in-Place
    const prevBodyYaw = this.bodyYaw;
    const moveYaw = this.speed > 0.14 ? Math.atan2(this.vel.x, this.vel.z) : lookYaw;

    if (this.speed > 0.14) {
      this.turnActive = false;
      // In strafe/ADS mode, body faces lookYaw while legs handle 8-way strafing/backpedaling!
      const desiredBodyYaw = input.strafeMode ? lookYaw : moveYaw;
      this.bodyYawSpring.omega = lerp(8.0, 11.5, runB) / Math.pow(this.profile.massInertia, 0.45);
      this.bodyYaw = this.bodyYawSpring.step(desiredBodyYaw, dt);
    } else if (this.grounded) {
      const yawDiff = angleDelta(this.bodyYaw, lookYaw);
      const triggerDeg = 40 * DEG2RAD;
      if (!this.turnActive && Math.abs(yawDiff) > triggerDeg) {
        this.turnActive = true;
        this.turnTargetYaw = lookYaw;
        this.turnNextSide = yawDiff > 0 ? 1 : -1;
      }
      if (this.turnActive) {
        if (Math.abs(angleDelta(this.turnTargetYaw, lookYaw)) > 12 * DEG2RAD) {
          this.turnTargetYaw = lookYaw;
        }
        this.bodyYawSpring.omega = 6.2 / Math.pow(this.profile.massInertia, 0.4);
        this.bodyYaw = this.bodyYawSpring.step(this.turnTargetYaw, dt);
        if (Math.abs(angleDelta(this.bodyYaw, this.turnTargetYaw)) < 4 * DEG2RAD) {
          this.turnActive = false;
        }
      } else {
        this.bodyYaw = this.bodyYawSpring.step(this.bodyYaw, dt);
      }
    } else {
      // Airborne: gently align body toward lookYaw
      this.bodyYawSpring.omega = 4.5;
      this.bodyYaw = this.bodyYawSpring.step(lookYaw, dt);
    }

    const headDiffFromBody = clamp(angleDelta(this.bodyYaw, lookYaw), -1.35, 1.35);
    const chestTargetYaw = wrapAngle(this.bodyYaw + headDiffFromBody * lerp(0.34, 0.22, mv));
    this.chestYawSpring.step(chestTargetYaw, dt);
    this.headYawSpring.step(wrapAngle(this.bodyYaw + headDiffFromBody), dt);
    this.headPitchSpring.step(lookPitch, dt);

    // 3. Linear acceleration, turn rate, and 8-way local movement decomposition
    const rawTurnRate = clamp(angleDelta(prevBodyYaw, this.bodyYaw) / dt, -5.5, 5.5);
    this.turnRateSpring.step(rawTurnRate, dt);

    const worldAccel = {
      x: clamp((this.vel.x - this.prevVel.x) / dt, -14, 14),
      y: 0,
      z: clamp((this.vel.z - this.prevVel.z) / dt, -14, 14),
    };
    const localAccel = Vec3.rotateY(worldAccel, -this.bodyYaw);
    this.accelLocalSpring.step(localAccel, dt);

    const rawMoveDirLocal = this.speed > 0.08
      ? Vec3.normalize(Vec3.rotateY(this.vel, -this.bodyYaw))
      : { x: 0, y: 0, z: 1 };
    const moveDirLocal = this.localMoveDirSpring.step(rawMoveDirLocal, dt);
    const strafeW = this.strafeWeightSpring.step(
      isMoving ? smoothstep(0.35, 0.85, Math.abs(rawMoveDirLocal.x)) : 0,
      dt
    );
    const backW = this.backwardWeightSpring.step(
      isMoving ? smoothstep(-0.20, -0.75, rawMoveDirLocal.z) : 0,
      dt
    );

    // 4. Advance gait phase from ACTUAL horizontal distance traveled (zero speed mismatch)
    const strideLen = this._strideLength(Math.max(this.speed, 0.4), runB, crouchB, strafeW, backW);
    if (isMoving) {
      const ds = this.speed * dt;
      this.gaitPhase = (this.gaitPhase + ds / strideLen) % 1;
    }

    // Duty factors (stance fraction of cycle): Walk ~0.60, Crouch ~0.64, Strafe ~0.62, Sprint ~0.37
    const baseDuty = lerp(lerp(0.60, 0.64, Math.max(crouchB, strafeW)), 0.37, smoothstep(0.0, 1.0, runB * 0.78 + sprintB * 0.22));
    const asym = this.profile.asymmetry || 0;
    const dutyLeft = clamp(baseDuty + asym * 0.07, 0.34, 0.72);
    const dutyRight = clamp(baseDuty - asym * 0.08, 0.30, 0.68);
    const rightPhaseOffset = 0.5 - asym * 0.055;

    // 5. Transition from Moving -> Stopped (on ground): trigger sequential settle step
    if (this.grounded && this.wasMoving && !isMoving) {
      this._triggerStopSettle(terrain);
    }
    this.wasMoving = isMoving;

    // 6. Update both feet (airborne tuck OR world-locked locomotion OR idle/turn-in-place)
    if (!this.grounded) {
      this._updateAirborneFeet(dt);
    } else if (isMoving) {
      this.leftFoot.adjustActive = false;
      this.rightFoot.adjustActive = false;
      this._updateMovingFoot(this.leftFoot, this.gaitPhase, dutyLeft, strideLen, runB, sprintB, crouchB, strafeW, backW, moveDirLocal, terrain, dt);
      this._updateMovingFoot(
        this.rightFoot,
        (this.gaitPhase + rightPhaseOffset) % 1,
        dutyRight,
        strideLen,
        runB,
        sprintB,
        crouchB,
        strafeW,
        backW,
        moveDirLocal,
        terrain,
        dt
      );
    } else {
      this._updateIdleAndTurnFeet(terrain, dt);
    }

    // 7. Zero-lag slope height tracking + smooth step/stance offset!
    const rootSample = terrain ? terrain.sample(this.pos.x, this.pos.z) : { height: this.pos.y, normal: { x: 0, y: 1, z: 0 } };
    const rootGroundY = rootSample.height;
    let minPlantedY = rootGroundY;
    if (this.grounded) {
      if (this.leftFoot.planted && this.rightFoot.planted) {
        minPlantedY = Math.min(this.leftFoot.currentPos.y, this.rightFoot.currentPos.y);
      } else if (this.leftFoot.planted) {
        minPlantedY = this.leftFoot.currentPos.y;
      } else if (this.rightFoot.planted) {
        minPlantedY = this.rightFoot.currentPos.y;
      }
    }
    const rawSlopeOffset = this.grounded ? clamp(minPlantedY - rootGroundY, -0.22, 0.02) : 0;
    this.pelvisSlopeOffsetSpring.step(rawSlopeOffset, dt);

    const fwdDir = this.speed > 0.15
      ? Vec3.normalize(this.vel, { x: Math.sin(this.bodyYaw), y: 0, z: Math.cos(this.bodyYaw) })
      : { x: Math.sin(this.bodyYaw), y: 0, z: Math.cos(this.bodyYaw) };
    const rawSlopeAngle = this.grounded ? Math.asin(clamp(-Vec3.dot(rootSample.normal, fwdDir), -0.45, 0.45)) : 0;
    this.slopeAngleSpring.step(rawSlopeAngle, dt);

    // 8. Secondary physics: backpack/gear vertical bounce & lateral sway
    const pelvisDeltaY = (this.telemetry.pelvisHeight - this.prevPelvisWorldY) / dt;
    this.prevPelvisWorldY = this.telemetry.pelvisHeight;
    const bounceTarget = clamp(-pelvisDeltaY * 0.042 + landingDip * 0.18, -0.055, 0.055);
    this.backpackYSpring.step(bounceTarget, dt);
    this.backpackRollSpring.step(clamp(-this.turnRateSpring.value * 0.06 - this.accelLocalSpring.x.value * 0.012, -0.18, 0.18), dt);

    // 9. Update telemetry snapshot
    const cadenceSpm = isMoving ? (this.speed / strideLen) * 120 : 0;
    this.telemetry = {
      speed: this.speed,
      runBlend: runB,
      sprintBlend: sprintB,
      dutyLeft,
      dutyRight,
      gaitPhase: this.gaitPhase,
      strideLength: strideLen,
      cadenceSpm,
      pelvisHeight: this.telemetry.pelvisHeight,
      leftPlanted: this.leftFoot.planted,
      rightPlanted: this.rightFoot.planted,
      leftKneeDeg: this.telemetry.leftKneeDeg,
      rightKneeDeg: this.telemetry.rightKneeDeg,
      leftSlideMm: this.leftFoot.slideDistance * 1000,
      rightSlideMm: this.rightFoot.slideDistance * 1000,
      doubleSupport: this.grounded && this.leftFoot.planted && this.rightFoot.planted,
      flightPhase: !this.grounded || (!this.leftFoot.planted && !this.rightFoot.planted),
      grounded: this.grounded,
      airborne: airB > 0.25,
      crouchBlend: crouchB,
      lootBlend: lootB,
      looting: lootB > 0.35,
      strafeWeight: strafeW,
      backwardWeight: backW,
      landingDip,
      inTurnInPlace: this.turnActive,
      backpackBounce: this.backpackYSpring.value,
      backpackRoll: this.backpackRollSpring.value,
      accelForward: this.accelLocalSpring.z.value,
      accelLateral: this.accelLocalSpring.x.value,
      turnRate: this.turnRateSpring.value,
      comGroundPos: { x: this.pos.x, y: rootGroundY, z: this.pos.z },
    };
  }

  /** Natural mid-air leg pose: athletic knee tuck on ascent, landing preparation on descent! */
  _updateAirborneFeet(dt) {
    const k = 1 - Math.exp(-12 * dt);
    // Ascending (vy > 0): lead knee tucks higher (+Z, +Y), trail leg trails behind (-Z).
    // Descending (vy < 0): both feet reach downward slightly forward to anticipate landing!
    const climbFactor = clamp(this.verticalVel / 5.5, -1, 1);
    const ascend = Math.max(0, climbFactor);
    const descend = Math.max(0, -climbFactor);
    const moveBonus = clamp(this.speed / 4.5, 0, 1);

    for (const foot of [this.leftFoot, this.rightFoot]) {
      const isLead = foot.side === this.jumpLeadSide;
      const localX = foot.side * (RIG_METRICS.hipHalfWidth + 0.025);
      const localZ = (isLead ? (0.14 * ascend + 0.05 * descend) : (-0.13 * ascend - 0.04 * descend)) * (0.55 + 0.45 * moveBonus);
      const tuckY = isLead ? (0.17 * ascend + 0.06 * descend) : (0.11 * ascend + 0.04 * descend);

      const off = Vec3.rotateY({ x: localX, y: 0, z: localZ }, this.bodyYaw);
      const targetPos = { x: this.pos.x + off.x, y: this.pos.y + tuckY, z: this.pos.z + off.z };

      foot.planted = false;
      foot.inSwing = true;
      foot.currentPos = Vec3.lerp(foot.currentPos, targetPos, k);
      foot.plantedPos = Vec3.clone(foot.currentPos);
      foot.currentYaw = lerpAngle(foot.currentYaw, wrapAngle(this.bodyYaw + foot.side * 0.06), k);
      foot.currentNormal = { x: 0, y: 1, z: 0 };
      foot.liftHeight = 0;
      foot.footPitch = lerp(foot.footPitch, 0.34 * ascend + 0.14 * descend, k);
      foot.footRoll = 0;
      foot.slideDistance = 0;
    }
  }

  _updateMovingFoot(foot, phase, duty, strideLen, runB, sprintB, crouchB, strafeW, backW, moveDirLocal, terrain, dt) {
    foot.phase = phase;
    foot.wasPlanted = foot.planted;
    const isStance = phase < duty;
    const asym = this.profile.asymmetry || 0;
    const isWeakLeg = foot.side < 0 && asym > 0;

    // Keep generous lateral clearance so wide armor boots (Bulat) & knees never collide!
    // Crouch & strafe slightly widen stance for stability.
    const stepHalfWidth = lerp(RIG_METRICS.hipHalfWidth + 0.022, RIG_METRICS.hipHalfWidth + 0.012, runB)
      + crouchB * 0.024
      + strafeW * 0.022
      + (isWeakLeg ? 0.020 * asym : 0);

    const legReach = RIG_METRICS.thighLength + RIG_METRICS.shinLength;
    const slopeAngle = this.slopeAngleSpring ? this.slopeAngleSpring.value : 0;
    const slopeStrideMod = 1 - clamp(Math.abs(slopeAngle) * 0.68, 0, 0.34);
    const stanceTravel = duty * strideLen * slopeStrideMod;
    const weakScale = isWeakLeg ? (1 - 0.24 * asym) : 1.0;
    const reachAhead = Math.min(legReach * 0.55, stanceTravel * 0.50 * weakScale);

    const travelDir = this.speed > 0.08
      ? Vec3.normalize(this.vel, { x: Math.sin(this.bodyYaw), y: 0, z: Math.cos(this.bodyYaw) })
      : { x: Math.sin(this.bodyYaw), y: 0, z: Math.cos(this.bodyYaw) };
    const sideVec = Vec3.rotateY({ x: foot.side, y: 0, z: 0 }, this.bodyYaw);

    // Compute candidate landing point in character-local space with authentic Tactical Sidestep (Anti-Crossover)!
    const travelLocal = Vec3.rotateY(travelDir, -this.bodyYaw);
    const lateralStep = travelLocal.x * stanceTravel * weakScale;
    let landLocalX;
    if (strafeW > 0.05) {
      // Tactical sidestep: lead foot (moving outward) reaches far ahead (~0.85 * travel) so by lift-off
      // it still stays >= +0.10m on its own side; trailing foot lands right beside centerline (~0.10m)
      // and pushes off outward! Guarantees L.x - R.x >= 0.20m at every millisecond without foot sliding!
      const isLeadLateral = foot.side * travelLocal.x > 0;
      const lateralBias = isLeadLateral ? 1.02 : 0.04;
      const normalX = foot.side * stepHalfWidth + travelLocal.x * reachAhead;
      const strafeX = foot.side * stepHalfWidth + lateralStep * lateralBias;
      landLocalX = lerp(normalX, strafeX, strafeW);
    } else {
      landLocalX = foot.side * stepHalfWidth + travelLocal.x * reachAhead;
    }
    let landLocalZ = travelLocal.z * reachAhead;

    // Hard Anti-Crossover & max-reach guard before touchdown so plantedPos never snaps inward!
    const minSideX = RIG_METRICS.hipHalfWidth * 0.88;
    const maxSideX = legReach * 0.76;
    if (foot.side > 0) {
      landLocalX = clamp(landLocalX, minSideX, maxSideX);
    } else {
      landLocalX = clamp(landLocalX, -maxSideX, -minSideX);
    }

    const landOffWorld = Vec3.rotateY({ x: landLocalX, y: 0, z: landLocalZ }, this.bodyYaw);
    const landingXZ = { x: this.pos.x + landOffWorld.x, z: this.pos.z + landOffWorld.z };
    const landSample = this._safeFootSample(landingXZ.x, landingXZ.z, terrain, this.pos.y);
    const landingPos = { x: landingXZ.x, y: landSample.height, z: landingXZ.z };

    // Smart foot yaw: turn feet subtly toward diagonal movement (up to +-24 deg) while keeping forward combat base in strafe!
    const diagYawBias = clamp(Math.atan2(travelLocal.x, Math.max(0.25, Math.abs(travelLocal.z))) * 0.32, -0.40, 0.40) * (1 - backW * 0.65);
    const landingYaw = wrapAngle(this.bodyYaw + diagYawBias + foot.side * lerp(0.06, 0.025, runB));

    if (isStance) {
      const s = phase / Math.max(0.01, duty); // 0 = heel strike, 1 = toe-off
      if (!foot.wasPlanted) {
        // TOUCHDOWN! Lock foot strictly at its landing world point.
        foot.planted = true;
        foot.inSwing = false;
        foot.plantedPos = Vec3.clone(landingPos);
        foot.plantedYaw = landingYaw;
        foot.plantedNormal = Vec3.clone(landSample.normal);
        foot.lastPlantedAnchor = Vec3.clone(landingPos);
        foot.slideDistance = 0;
        this.events.push({
          name: foot.side > 0 ? "footstep_l" : "footstep_r",
          intensity: clamp(0.45 + runB * 0.55, 0.2, 1.0),
          pos: Vec3.clone(landingPos),
        });
      }

      // Guard against impossible over-stretch and lateral foot-crossover on sudden A<->D strafe reversals!
      const relPlanted = Vec3.rotateY(Vec3.sub(foot.plantedPos, this.pos), -this.bodyYaw);
      let adjustedPlanted = false;
      const horizDist = Math.hypot(relPlanted.x, relPlanted.z);
      const maxAnchorDist = legReach * 0.80;
      if (horizDist > maxAnchorDist) {
        const pull = maxAnchorDist / horizDist;
        relPlanted.x *= pull;
        relPlanted.z *= pull;
        adjustedPlanted = true;
      }
      if (strafeW > 0.25) {
        const minStanceSide = RIG_METRICS.hipHalfWidth * 0.65;
        if (foot.side > 0 && relPlanted.x < minStanceSide) {
          relPlanted.x = minStanceSide;
          adjustedPlanted = true;
        } else if (foot.side < 0 && relPlanted.x > -minStanceSide) {
          relPlanted.x = -minStanceSide;
          adjustedPlanted = true;
        }
      }
      if (adjustedPlanted) {
        const wOff = Vec3.rotateY({ x: relPlanted.x, y: 0, z: relPlanted.z }, this.bodyYaw);
        foot.plantedPos.x = this.pos.x + wOff.x;
        foot.plantedPos.z = this.pos.z + wOff.z;
        const clampedSample = this._safeFootSample(foot.plantedPos.x, foot.plantedPos.z, terrain, this.pos.y);
        foot.plantedPos.y = clampedSample.height;
        foot.plantedNormal = clampedSample.normal;
      }

      foot.slideDistance = Math.hypot(
        foot.plantedPos.x - foot.lastPlantedAnchor.x,
        foot.plantedPos.z - foot.lastPlantedAnchor.z
      );

      // Authentic Heel-Strike -> Foot-Flat -> Heel-Lift / Toe Push-Off roll curve!
      // When walking backward, reverse cleanly into toe-strike -> flat foot -> heel lift;
      // during pure lateral strafing, keep foot flatter to avoid awkward toe-rocking.
      const strikePitch = -lerp(0.28, 0.08, sprintB) * (1 - crouchB * 0.50) * (1 - strafeW * 0.65) * (isWeakLeg ? 0.55 : 1);
      const pushPitch = lerp(0.46, 0.74, runB * 0.7 + sprintB * 0.3) * (1 - crouchB * 0.35) * (1 - strafeW * 0.55) * (isWeakLeg ? 0.65 : 1);

      let pitch = 0;
      if (backW > 0.45) {
        // Backpedal: toe touches down first (+0.24), rolls onto flat foot, slight heel lift on release
        if (s < 0.22) pitch = lerp(0.24 * (1 - crouchB * 0.4), 0, smootherstep(0, 0.22, s));
        else if (s < 0.72) pitch = 0;
        else pitch = lerp(0, -0.18, smoothstep(0.72, 1.0, s));
      } else {
        if (s < 0.18) {
          pitch = lerp(strikePitch, 0, smootherstep(0, 0.18, s));
        } else if (s < 0.58) {
          pitch = 0;
        } else {
          pitch = lerp(0, pushPitch, smoothstep(0.58, 1.0, s));
        }
      }

      foot.currentPos = Vec3.clone(foot.plantedPos);
      foot.currentYaw = foot.plantedYaw;
      foot.currentNormal = Vec3.clone(foot.plantedNormal);
      foot.footPitch = pitch;
      foot.footRoll = 0;
      foot.liftHeight = 0;
      foot.swingU = 0;
    } else {
      // SWING PHASE
      const u = clamp((phase - duty) / Math.max(0.01, 1 - duty), 0, 1);
      if (foot.wasPlanted) {
        // LIFT-OFF! Capture exact world take-off position.
        foot.planted = false;
        foot.inSwing = true;
        foot.liftOffPos = Vec3.clone(foot.plantedPos);
        foot.liftOffYaw = foot.plantedYaw;
      }
      foot.swingU = u;
      foot.slideDistance = 0;

      // Smooth S-curve horizontal progression with subtle paw-back acceleration near touchdown on sprints.
      const horizU = smootherstep(0, 1, u);
      let pos = Vec3.lerp(foot.liftOffPos, landingPos, horizU);

      // Ensure clearance over stairs/curbs & ramps between liftoff and landing without treating
      // the higher rear liftOffPos on a downhill slope as an obstacle ahead of the foot!
      const vertU = landingPos.y < foot.liftOffPos.y ? Math.pow(u, 0.75) : horizU;
      const baseLineY = lerp(foot.liftOffPos.y, landingPos.y, vertU);
      const underSample = this._safeFootSample(pos.x, pos.z, terrain, this.pos.y);
      let chordExcess = 0;
      if (terrain) {
        for (let k = 1; k <= 4; k++) {
          const s = k * 0.20;
          const sx = lerp(foot.liftOffPos.x, landingPos.x, s);
          const sz = lerp(foot.liftOffPos.z, landingPos.z, s);
          const chordY = lerp(foot.liftOffPos.y, landingPos.y, s);
          const sh = terrain.heightAt(sx, sz);
          if (sh - this.pos.y <= 0.26) {
            chordExcess = Math.max(chordExcess, sh - chordY);
          }
        }
      }
      const stepClearance = clamp(chordExcess, 0, 0.20);
      const rawFloorY = landingPos.y < foot.liftOffPos.y
        ? baseLineY
        : Math.max(baseLineY, Math.min(underSample.height, baseLineY + 0.14));
      const prevSwingY = foot.wasPlanted ? foot.liftOffPos.y : foot.currentPos.y;
      const swingYAlpha = 1 - Math.exp(-32 * dt);
      const surfaceFloorY = Math.abs(rawFloorY - prevSwingY) < 0.22
        ? lerp(prevSwingY, rawFloorY, swingYAlpha)
        : rawFloorY;

      // Vertical swing arc calibrated for clean 72..98 deg knee flexion on 12px MC legs!
      // Reduced uphill, downhill, in crouch, and during strafe/backpedal for grounded tactical control.
      const uphillLiftScale = 1 - clamp(slopeAngle * 0.95, 0, 0.35);
      const downhillLiftScale = 1 - clamp(-slopeAngle * 0.55, 0, 0.35);
      const tacticalLiftScale = 1 - crouchB * 0.32 - strafeW * 0.22 - backW * 0.18;
      const baseLift = (lerp(0.072, 0.145, runB) + sprintB * 0.050) * (legReach / 0.62) * uphillLiftScale * downhillLiftScale * clamp(tacticalLiftScale, 0.48, 1.0);
      const weakLiftScale = isWeakLeg ? (1 - 0.55 * asym) : 1.0;
      const shapedU = Math.pow(u, lerp(0.88, 0.76, runB));
      const arc = Math.sin(shapedU * Math.PI);
      const estPelvisY = this.pos.y + RIG_METRICS.pelvisHeight + this.pelvisSlopeOffsetSpring.value
        - Math.max(0, -slopeAngle) * 0.05;
      const maxSafeLift = Math.max(0.0, (estPelvisY - RIG_METRICS.ankleHeight - 0.40) - surfaceFloorY);
      const lift = Math.min(maxSafeLift, (baseLift * weakLiftScale) * Math.pow(arc, 1.18) + stepClearance * Math.sin(u * Math.PI));

      // Controlled rear heel recovery ONLY on forward running (no awkward heel-kick when backpedaling/strafing!)
      if (runB > 0.05 && backW < 0.3 && strafeW < 0.5) {
        const kickEnv = Math.sin(clamp(u / 0.65, 0, 1) * Math.PI);
        const kickBack = -0.072 * runB * (0.68 + 0.32 * sprintB) * kickEnv;
        pos = Vec3.addScaled(pos, travelDir, kickBack);
      }

      // Keep swinging foot on its own side during A<->D strafing so boots never clip through the planted ankle!
      if (strafeW > 0.25) {
        const relSwing = Vec3.rotateY(Vec3.sub(pos, this.pos), -this.bodyYaw);
        const minSwingSide = RIG_METRICS.hipHalfWidth * 0.85;
        if (foot.side > 0 && relSwing.x < minSwingSide) {
          relSwing.x = minSwingSide;
          const wOff = Vec3.rotateY({ x: relSwing.x, y: 0, z: relSwing.z }, this.bodyYaw);
          pos.x = this.pos.x + wOff.x;
          pos.z = this.pos.z + wOff.z;
        } else if (foot.side < 0 && relSwing.x > -minSwingSide) {
          relSwing.x = -minSwingSide;
          const wOff = Vec3.rotateY({ x: relSwing.x, y: 0, z: relSwing.z }, this.bodyYaw);
          pos.x = this.pos.x + wOff.x;
          pos.z = this.pos.z + wOff.z;
        }
      }

      pos.y = surfaceFloorY;
      foot.currentPos = pos;
      foot.liftHeight = lift;
      foot.currentYaw = lerpAngle(foot.liftOffYaw, landingYaw, horizU);
      foot.currentNormal = Vec3.normalize(Vec3.lerp(foot.plantedNormal, landSample.normal, horizU));

      // Foot pitch during swing:
      // Starts plantarflexed from push-off (+0.5..0.7), clears ground smoothly, then dorsiflexes before heel strike (-0.26).
      const pushPitch = lerp(0.48, 0.76, runB * 0.7 + sprintB * 0.3) * (isWeakLeg ? 0.65 : 1);
      const strikePitch = -lerp(0.28, 0.08, sprintB) * (1 - crouchB * 0.45) * (isWeakLeg ? 0.55 : 1);
      if (u < 0.32) {
        foot.footPitch = lerp(pushPitch, 0.16 * (1 + runB * 0.8), smoothstep(0, 0.32, u));
      } else if (u < 0.72) {
        foot.footPitch = lerp(0.16 * (1 + runB * 0.8), strikePitch * 0.7, smoothstep(0.32, 0.72, u));
      } else {
        foot.footPitch = lerp(strikePitch * 0.7, strikePitch, smoothstep(0.72, 1.0, u));
      }
      foot.footRoll = 0;
    }
  }

  _triggerStopSettle(terrain) {
    // Pick ONLY ONE foot to step home first (never lift both feet simultaneously on stop!).
    // Once the first foot plants, _updateIdleAndTurnFeet will step the second foot if needed.
    const restL = this._restFootWorld(1, this.pos, this.bodyYaw, terrain);
    const restR = this._restFootWorld(-1, this.pos, this.bodyYaw, terrain);
    const distL = Math.hypot(this.leftFoot.currentPos.x - restL.pos.x, this.leftFoot.currentPos.z - restL.pos.z);
    const distR = Math.hypot(this.rightFoot.currentPos.x - restR.pos.x, this.rightFoot.currentPos.z - restR.pos.z);

    // Anchor whichever foot stays planted cleanly onto its current ground contact.
    const anchorPlanted = (foot) => {
      const sample = this._safeFootSample(foot.currentPos.x, foot.currentPos.z, terrain, this.pos.y);
      foot.adjustActive = false;
      foot.planted = true;
      foot.inSwing = false;
      foot.plantedPos = { x: foot.currentPos.x, y: sample.height, z: foot.currentPos.z };
      foot.currentPos = Vec3.clone(foot.plantedPos);
      foot.plantedYaw = foot.currentYaw;
      foot.plantedNormal = Vec3.clone(sample.normal);
      foot.lastPlantedAnchor = Vec3.clone(foot.plantedPos);
      foot.liftHeight = 0;
    };

    const startAdjust = (foot, rest) => {
      foot.adjustActive = true;
      foot.adjustT = 0;
      foot.adjustDur = 0.24;
      foot.adjustFrom = Vec3.clone(foot.currentPos);
      foot.adjustFromYaw = foot.currentYaw;
      foot.adjustTo = Vec3.clone(rest.pos);
      foot.adjustToYaw = rest.yaw;
    };

    if (distL > 0.09 || distR > 0.09) {
      // Prefer lifting a foot that was already in swing, otherwise whichever is further from rest.
      const pickLeft = (!this.leftFoot.planted && this.rightFoot.planted)
        || (this.leftFoot.planted === this.rightFoot.planted && distL >= distR);
      if (pickLeft) {
        anchorPlanted(this.rightFoot);
        startAdjust(this.leftFoot, restL);
      } else {
        anchorPlanted(this.leftFoot);
        startAdjust(this.rightFoot, restR);
      }
    } else {
      anchorPlanted(this.leftFoot);
      anchorPlanted(this.rightFoot);
    }
  }

  _updateIdleAndTurnFeet(terrain, dt) {
    const lootW = clamp(this.lootBlend.value, 0, 1);
    const restL = this._restFootWorld(1, this.pos, this.bodyYaw, terrain, lootW);
    const restR = this._restFootWorld(-1, this.pos, this.bodyYaw, terrain, lootW);

    const distL = Math.hypot(this.leftFoot.currentPos.x - restL.pos.x, this.leftFoot.currentPos.z - restL.pos.z);
    const distR = Math.hypot(this.rightFoot.currentPos.x - restR.pos.x, this.rightFoot.currentPos.z - restR.pos.z);
    const yawErrL = Math.abs(angleDelta(this.leftFoot.currentYaw, restL.yaw));
    const yawErrR = Math.abs(angleDelta(this.rightFoot.currentYaw, restR.yaw));

    // When transitioning into/out of half-kneel looting, guide feet smoothly onto the kneel anchors
    // without awkward multi-step delays; once settled, keep both planted tightly.
    if (lootW > 0.02 && !this.turnActive) {
      const kPos = 1 - Math.exp(-10.5 * dt);
      for (const [foot, rest] of [[this.leftFoot, restL], [this.rightFoot, restR]]) {
        foot.adjustActive = false;
        foot.wasPlanted = foot.planted;
        foot.planted = true;
        foot.inSwing = false;
        foot.plantedPos = Vec3.lerp(foot.plantedPos, rest.pos, kPos);
        const s = this._safeFootSample(foot.plantedPos.x, foot.plantedPos.z, terrain, this.pos.y);
        foot.plantedPos.y = s.height;
        foot.plantedNormal = s.normal;
        foot.currentPos = Vec3.clone(foot.plantedPos);
        foot.plantedYaw = lerpAngle(foot.plantedYaw, rest.yaw, kPos);
        foot.currentYaw = foot.plantedYaw;
        foot.currentNormal = Vec3.clone(s.normal);
        foot.lastPlantedAnchor = Vec3.clone(foot.plantedPos);
        foot.liftHeight = 0;
        // Right boot rests upright on its toe while the right knee kneels on the ground!
        const targetPitch = foot.side < 0 ? 1.18 * lootW : 0;
        foot.footPitch = lerp(foot.footPitch, targetPitch, kPos);
        foot.footRoll = 0;
        foot.slideDistance = 0;
      }
      return;
    }

    const neitherAdjusting = !this.leftFoot.adjustActive && !this.rightFoot.adjustActive;
    // Trigger alternating turn-in-place / stance re-centering steps so feet never pivot-slide on the floor!
    if (neitherAdjusting) {
      const needL = distL > 0.12 || yawErrL > 26 * DEG2RAD;
      const needR = distR > 0.12 || yawErrR > 26 * DEG2RAD;
      if (needL || needR) {
        const pickLeft = needL && (!needR || this.turnNextSide > 0);
        const f = pickLeft ? this.leftFoot : this.rightFoot;
        const target = pickLeft ? restL : restR;
        f.adjustActive = true;
        f.adjustT = 0;
        f.adjustDur = 0.22;
        f.adjustFrom = Vec3.clone(f.currentPos);
        f.adjustFromYaw = f.currentYaw;
        f.adjustTo = Vec3.clone(target.pos);
        f.adjustToYaw = target.yaw;
        this.turnNextSide = -this.turnNextSide;
      }
    }

    for (const [foot, rest] of [[this.leftFoot, restL], [this.rightFoot, restR]]) {
      foot.wasPlanted = foot.planted;
      if (foot.adjustActive) {
        foot.adjustT += dt;
        // Continuously update destination while bodyYaw is still finishing turn.
        foot.adjustTo = Vec3.clone(rest.pos);
        foot.adjustToYaw = rest.yaw;
        if (foot.adjustT < 0) {
          // Waiting for staggered second foot delay -> stay planted.
          foot.planted = true;
          foot.liftHeight = 0;
          foot.footPitch = lerp(foot.footPitch, 0, Math.min(1, dt * 14));
          continue;
        }
        const u = clamp(foot.adjustT / foot.adjustDur, 0, 1);
        const s = smootherstep(0, 1, u);
        foot.planted = false;
        foot.inSwing = true;
        foot.currentPos = Vec3.lerp(foot.adjustFrom, foot.adjustTo, s);
        const sample = this._safeFootSample(foot.currentPos.x, foot.currentPos.z, terrain, this.pos.y);
        foot.currentPos.y = lerp(foot.adjustFrom.y, foot.adjustTo.y, s);
        foot.currentNormal = sample.normal;
        foot.currentYaw = lerpAngle(foot.adjustFromYaw, foot.adjustToYaw, s);
        foot.liftHeight = 0.075 * Math.sin(u * Math.PI);
        foot.footPitch = 0.14 * Math.sin(u * Math.PI * 2) * (1 - u);
        foot.slideDistance = 0;
        if (u >= 1) {
          foot.adjustActive = false;
          foot.planted = true;
          foot.inSwing = false;
          foot.plantedPos = Vec3.clone(foot.adjustTo);
          foot.plantedYaw = foot.adjustToYaw;
          foot.plantedNormal = Vec3.clone(rest.normal);
          foot.lastPlantedAnchor = Vec3.clone(foot.plantedPos);
          foot.liftHeight = 0;
          foot.footPitch = 0;
          this.events.push({
            name: foot.side > 0 ? "footstep_l" : "footstep_r",
            intensity: 0.28,
            pos: Vec3.clone(foot.plantedPos),
          });
        }
      } else {
        foot.planted = true;
        foot.inSwing = false;
        foot.liftHeight = 0;
        foot.footPitch = lerp(foot.footPitch, 0, Math.min(1, dt * 16));
        foot.footRoll = 0;
        foot.currentPos = Vec3.clone(foot.plantedPos);
        foot.currentYaw = foot.plantedYaw;
        foot.slideDistance = 0;
      }
    }
  }

  /**
   * Build the full 21-bone procedural locomotion Pose for the current state.
   * Pure evaluation (does not mutate controller clocks) — safe for render sampling.
   */
  evaluatePose(outPose = new Pose()) {
    outPose.reset();

    const mv = clamp(this.moveWeight.value, 0, 1);
    const runB = clamp(this.runBlend.value, 0, 1);
    const sprintB = clamp(this.sprintBlend.value, 0, 1);
    const crouchB = clamp(this.crouchBlend.value, 0, 1);
    const lootB = clamp(this.lootBlend.value, 0, 1);
    const airB = clamp(this.airBlend.value, 0, 1);
    const strafeW = clamp(this.strafeWeightSpring.value, 0, 1);
    const backW = clamp(this.backwardWeightSpring.value, 0, 1);
    const landingDip = clamp(this.landingDipSpring.value, -0.04, 0.22);
    const landingPitch = clamp(this.landingPitchSpring.value, -0.1, 0.34);
    const p = this.profile;
    const asym = p.asymmetry || 0;

    // Gait phase harmonics:
    // phase = 0.0 => left heel strike, phase = 0.25 => left mid-stance,
    // phase = 0.5 => right heel strike, phase = 0.75 => right mid-stance.
    const phi = this.gaitPhase * TAU;
    const sin1 = Math.sin(phi);              // +1 at left mid-stance, -1 at right mid-stance
    const cos1 = Math.cos(phi);              // +1 at left heel strike, -1 at right heel strike
    const cos2 = Math.cos(phi * 2);          // +1 at heel strikes, -1 at mid-stances (2x step freq!)
    const sin2 = Math.sin(phi * 2);

    // Subtle organic breathing (continuous, never robotic)
    const breathPhase = this.time * p.breathRate * TAU;
    const breath = Math.sin(breathPhase) * p.breathDepth;
    const breathSlow = Math.sin(breathPhase * 0.43 + 1.2) * p.breathDepth;
    const idleWeight = 1 - mv;

    // 1. Root world transform (position + bodyYaw)
    outPose.setOffset("root", this.pos.x, 0, this.pos.z);
    outPose.setRot("root", Quat.fromAxisAngle({ x: 0, y: 1, z: 0 }, this.bodyYaw));

    // 2. Pelvis 6-DOF kinematics (the core of human weight & rhythm!)
    // Vertical CoM wave INVERTS between walk (inverted pendulum) and run (spring-mass bounce)!
    // - Walk: peak at mid-stance (-cos2 > 0), trough at heel strike (+cos2 > 0)
    // - Run : trough at mid-stance (shock absorption!), peak in flight phase (+cos2 with phase lag)
    const walkBounce = -cos2 * 0.018 * (1 - runB);
    const runBounce = Math.cos(phi * 2 - 0.55) * (0.044 * runB + 0.022 * sprintB);
    const limpDrop = asym > 0 ? (-Math.max(0, -sin1) * 0.032 * asym * mv) : 0;

    // Base pelvis compression: crouch (up to -0.18m), half-kneel loot (-0.270m -> right knee sits cleanly on ground at y~0.116m!),
    // strafe/backpedal (-0.02m), landing shock absorption!
    const downhillCushion = Math.max(0, -this.slopeAngleSpring.value) * 0.05 * mv * (1 - airB);
    const baseDrop = p.pelvisDropBase
      + runB * 0.024
      + sprintB * 0.016
      + crouchB * 0.195
      + lootB * 0.270
      + (strafeW * 0.022 + backW * 0.018) * mv
      + downhillCushion
      + landingDip;

    // Zero-lag ground height + airborne lift!
    const supportGroundY = this.pos.y + this.pelvisSlopeOffsetSpring.value;
    let plantedLowY = this.pos.y;
    if (this.grounded) {
      if (this.leftFoot.planted && this.rightFoot.planted) {
        plantedLowY = Math.min(this.leftFoot.currentPos.y, this.rightFoot.currentPos.y);
      } else if (this.leftFoot.planted) {
        plantedLowY = this.leftFoot.currentPos.y;
      } else if (this.rightFoot.planted) {
        plantedLowY = this.rightFoot.currentPos.y;
      }
    }
    const smoothSupportY = this.grounded ? Math.min(supportGroundY, Math.max(plantedLowY, supportGroundY - 0.08)) : this.pos.y;
    const maxSafePelvisY = this.grounded
      ? smoothSupportY + RIG_METRICS.ankleHeight + (RIG_METRICS.thighLength + RIG_METRICS.shinLength) * 0.996
      : this.pos.y + RIG_METRICS.pelvisHeight + 0.10;
    const minSafePelvisY = this.pos.y + RIG_METRICS.pelvisHeight - lerp(0.32, 0.36, lootB);

    let desiredPelvisWorldY = supportGroundY + RIG_METRICS.pelvisHeight - baseDrop + (walkBounce + runBounce + limpDrop) * mv * (1 - airB) * (1 - crouchB * 0.45);
    desiredPelvisWorldY += -0.004 * breath * idleWeight * (1 - airB);
    desiredPelvisWorldY = clamp(desiredPelvisWorldY, minSafePelvisY, maxSafePelvisY);

    // Lateral weight shift (hip sway):
    const idleShift = this.idleStanceSide * 0.018 * idleWeight * (1 - lootB) + Math.sin(this.time * 0.35) * 0.006 * idleWeight * (1 - lootB);
    const gaitSwayAmp = lerp(0.034, 0.018, runB) * p.hipSwayScale * (1 - airB) * (1 - strafeW * 0.55);
    const limpShift = asym * 0.032 * (0.4 + 0.6 * mv) * (1 - lootB);
    const pelvisLocalX = idleShift * (1 - airB) + sin1 * gaitSwayAmp * mv + limpShift - lootB * 0.020;

    // Subtle fore-aft surge + slight hip back-shift in crouch; during half-kneel loot, shift weight slightly forward over front brace leg!
    const pelvisLocalZ = (0.012 * sin2 * runB + clamp(this.accelLocalSpring.z.value * 0.006, -0.04, 0.04)) * mv - crouchB * 0.048 - lootB * 0.010 - landingDip * 0.14;

    // Pelvis rotations:
    const pelvicList = (lerp(0.055, 0.085, runB) * sin1 * mv * (1 - airB) + 0.022 * this.idleStanceSide * idleWeight * (1 - airB) * (1 - lootB)) * p.hipSwayScale - lootB * 0.04;
    const strafePelvisYaw = clamp(this.localMoveDirSpring.x.value * 0.22 * strafeW, -0.25, 0.25);
    const pelvicYaw = -cos1 * lerp(0.095, 0.165, runB) * mv * (1 - airB) * (1 - strafeW * 0.5) + strafePelvisYaw - lootB * 0.10;
    const accelForward = this.accelLocalSpring.z.value;
    const accelLateral = this.accelLocalSpring.x.value;
    const turnRate = this.turnRateSpring.value;
    const pelvicPitch = (0.035 + 0.065 * runB + 0.04 * sprintB) * mv * (1 - backW * 0.5)
      + clamp(accelForward * 0.016, -0.10, 0.14)
      + crouchB * 0.20
      + lootB * 0.48
      + landingPitch * 0.38
      + airB * clamp(-this.verticalVel * 0.022, -0.10, 0.14);

    outPose.setOffset("pelvis", pelvisLocalX, desiredPelvisWorldY - RIG_METRICS.pelvisHeight, pelvisLocalZ);
    outPose.setEuler("pelvis", pelvicPitch, pelvicYaw, pelvicList);

    // 3. Spine & Chest (counter-rotation, Trendelenburg compensation, crouch lean, landing compression, strafe bank!)
    const chestRelYaw = angleDelta(this.bodyYaw, this.chestYawSpring.value);
    const counterTwist = -pelvicYaw * lerp(1.55, 1.95, runB) * (1 - strafeW * 0.55) * (1 - airB) - strafePelvisYaw * 0.85;
    const totalTorsoYaw = chestRelYaw + counterTwist;

    const slopeLean = this.slopeAngleSpring.value * (0.42 * mv + 0.15) * (1 - airB);
    const speedLean = (0.055 * mv + 0.14 * runB + 0.11 * sprintB) * p.spineLeanScale * (1 - backW * 0.65);
    const backLean = backW * 0.09 * mv; // Slight forward counter-balance when stepping backwards
    const accelLean = clamp(accelForward * 0.032 * p.massInertia, -0.22, 0.26);
    const breathPitch = -0.014 * breath;
    const totalTorsoPitch = p.slouchPitch + speedLean + backLean + accelLean + slopeLean
      + crouchB * 0.28 + landingPitch * 0.62 + airB * 0.09 + breathPitch;

    const strafeBank = clamp(-this.localMoveDirSpring.x.value * 0.085 * strafeW * mv, -0.10, 0.10);
    const bankRoll = clamp(-turnRate * this.speed * 0.034 * p.massInertia, -0.24, 0.24)
      + clamp(accelLateral * 0.018, -0.10, 0.10) + strafeBank;
    const limpRoll = -asym * 0.055 * (0.5 + 0.5 * mv);
    const totalTorsoRoll = -pelvicList * 0.85 + bankRoll + limpRoll + 0.008 * breathSlow * idleWeight;

    // Distribute smoothly between lower spine (44%) and upper chest (56%) for natural S-curve!
    outPose.setEuler("spine", totalTorsoPitch * 0.44, totalTorsoYaw * 0.42, totalTorsoRoll * 0.45);
    outPose.setEuler("chest", totalTorsoPitch * 0.56, totalTorsoYaw * 0.58, totalTorsoRoll * 0.55);

    // 4. Neck & Head — exact quaternion vestibular stabilization!
    // Human eyes & head stay steady on the gaze target and horizon while torso/hips twist underneath.
    // Set neutral neck/head first so we can read exact chest world orientation.
    outPose.setRot("neck", Quat.identity());
    outPose.setRot("head", Quat.identity());

    // 5. Arms (Clavicles -> Upper Arms -> Elbows -> Wrists) with airborne balance & landing reaction!
    this._solveArm(outPose, +1, phi, mv, runB, sprintB, crouchB, airB, landingDip, breath, breathSlow, asym, p);
    this._solveArm(outPose, -1, phi, mv, runB, sprintB, crouchB, airB, landingDip, breath, breathSlow, asym, p);

    // 6. Compute FK for pelvis + torso, apply exact quaternion head stabilization, then run 2-Bone Leg IK!
    const worldUpper = computeWorldTransforms(outPose);

    const chestWorldRot = worldUpper.worldRot[BONE_INDEX.chest];
    // Target world head orientation: locked onto gaze yaw/pitch, zero step wobble, only subtle banking in fast turns.
    const headWorldYaw = this.headYawSpring.value;
    const headWorldPitch = this.headPitchSpring.value + 0.008 * breath * idleWeight + clamp(this.slopeAngleSpring.value * 0.25, -0.12, 0.12);
    const headWorldRoll = bankRoll * 0.16;
    const targetHeadWorld = Quat.fromEulerYXZ(headWorldPitch, headWorldYaw, headWorldRoll);
    const headDeltaFromChest = Quat.normalize(Quat.mul(Quat.conjugate(chestWorldRot), targetHeadWorld));
    outPose.setRot("neck", Quat.slerp(Quat.identity(), headDeltaFromChest, 0.34));
    outPose.setRot("head", Quat.slerp(Quat.identity(), headDeltaFromChest, 0.66));

    // Only apply ground-roll pivot offset while foot is planted (or fading cleanly out right after lift-off)!
    // In mid-swing, footPitch rotates around the ankle itself instead of lifting the ankle further!
    const contactRollPitch = (foot) => {
      if (!this.grounded) return 0;
      if (foot.planted) return foot.footPitch;
      const fadeOut = 1 - smoothstep(0, 0.22, foot.swingU);
      const fadeIn = smoothstep(0.78, 1.0, foot.swingU);
      return foot.footPitch * Math.max(fadeOut, fadeIn);
    };

    const leftAnkleTarget = computeAnklePosForGroundContact(
      this.leftFoot.currentPos,
      this.leftFoot.currentNormal,
      this.leftFoot.currentYaw,
      contactRollPitch(this.leftFoot),
      this.leftFoot.liftHeight
    );
    const rightAnkleTarget = computeAnklePosForGroundContact(
      this.rightFoot.currentPos,
      this.rightFoot.currentNormal,
      this.rightFoot.currentYaw,
      contactRollPitch(this.rightFoot),
      this.rightFoot.liftHeight
    );

    const legMaxBend = lerp(1.82, 2.18, lootB);
    const leftIK = solveLegIK(outPose, worldUpper, +1, {
      anklePos: leftAnkleTarget,
      footYaw: this.leftFoot.currentYaw,
      groundNormal: this.leftFoot.currentNormal,
      footPitch: this.leftFoot.footPitch,
      footRoll: this.leftFoot.footRoll,
      maxBendRad: legMaxBend,
    });
    const rightIK = solveLegIK(outPose, worldUpper, -1, {
      anklePos: rightAnkleTarget,
      footYaw: this.rightFoot.currentYaw,
      groundNormal: this.rightFoot.currentNormal,
      footPitch: this.rightFoot.footPitch,
      footRoll: this.rightFoot.footRoll,
      maxBendRad: legMaxBend,
    });

    // Store diagnostics
    this.telemetry.pelvisHeight = desiredPelvisWorldY;
    this.telemetry.leftKneeDeg = leftIK.kneeBend * (180 / Math.PI);
    this.telemetry.rightKneeDeg = rightIK.kneeBend * (180 / Math.PI);

    return outPose;
  }

  _solveArm(pose, side, phi, mv, runB, sprintB, crouchB, airB, landingDip, breath, breathSlow, asym, p) {
    const isLeft = side > 0;
    const clavId = isLeft ? "clavicle_l" : "clavicle_r";
    const upperId = isLeft ? "upper_arm_l" : "upper_arm_r";
    const foreId = isLeft ? "forearm_l" : "forearm_r";
    const handId = isLeft ? "hand_l" : "hand_r";

    const lagPhi = phi - 0.28;
    const armSwing = -side * Math.cos(lagPhi);
    const armVel = side * Math.sin(lagPhi);

    const weakArmScale = !isLeft && asym > 0 ? (1 - 0.38 * asym) : 1.0;
    const swingScale = p.armSwingScale * weakArmScale * (1 - airB * 0.85);

    // Airborne balance arms: slightly raised & abducted for mid-air stability!
    const airRaise = airB * (-0.38 - 0.22 * clamp(this.verticalVel / 6.0, -1, 1));
    const airAbduct = airB * (0.28 + 0.14 * clamp(-this.verticalVel / 6.0, 0, 1));
    const landAbduct = clamp(landingDip * 1.15, 0, 0.22);

    const clavBreathLift = side * (0.018 * breath);
    const clavProtractYaw = -side * (0.055 + 0.08 * runB) * armSwing * mv * swingScale;
    const clavLift = clavBreathLift + side * ((0.025 * runB + 0.025 * Math.max(0, armSwing) * runB) * mv + airB * 0.09);
    pose.setEuler(clavId, 0, clavProtractYaw, clavLift);

    const idlePitch = -0.055 - 0.018 * breath + (side === this.idleStanceSide ? -0.025 : 0.015);
    const walkPitch = -armSwing * 0.44 * swingScale - 0.06;
    const runAmp = lerp(0.76, 1.08, sprintB) * swingScale;
    const runPitch = -0.20 - armSwing * runAmp;

    const movePitch = lerp(walkPitch, runPitch, runB) - crouchB * 0.16;
    const upperPitch = lerp(lerp(idlePitch, movePitch, mv), airRaise, airB) - landingDip * 0.75;

    const upperYaw = side * (lerp(0.05, 0.22, runB) + Math.max(0, armSwing) * 0.20 * runB) * mv * (1 - airB);

    const armorClearance = p.id === "heavy" ? 0.11 : 0.07;
    const upperRoll = side * (armorClearance + 0.015 * Math.abs(breath) + (0.045 + 0.065 * runB) * mv + 0.065 * Math.max(0, -armSwing) * runB * mv + airAbduct + landAbduct);

    pose.setEuler(upperId, upperPitch, upperYaw, upperRoll);

    const idleElbow = -0.23 - 0.02 * breathSlow - crouchB * 0.34;
    const walkElbow = -(0.22 + 0.34 * Math.max(0, armSwing) + 0.08 * (1 + armSwing) * 0.5) * swingScale - crouchB * 0.34;
    const runElbow = -(lerp(1.42, 1.68, sprintB) + 0.34 * Math.max(0, armSwing) - 0.16 * Math.max(0, -armSwing)) * clamp(swingScale, 0.72, 1.15);
    const airElbow = -(0.62 + 0.24 * Math.max(0, this.verticalVel / 6.0));
    const elbowFlex = clamp(lerp(lerp(idleElbow, lerp(walkElbow, runElbow, runB), mv), airElbow, airB) - landingDip * 1.1, -2.25, -0.06);
    const forearmTwist = -side * lerp(0.18, 0.32, runB);

    pose.setEuler(foreId, elbowFlex, forearmTwist, 0);

    const wristPitch = clamp(armVel * lerp(0.07, 0.14, runB) * mv - 0.04 * (1 - mv), -0.25, 0.25);
    const wristRoll = -side * (0.04 + 0.05 * runB * mv);
    pose.setEuler(handId, wristPitch, 0, wristRoll);
  }
}
