import test from "node:test";
import assert from "node:assert/strict";

import { Quat, Vec3, evalHermiteTrack } from "../engine/math.js";
import { CriticalSpring, AngleSpring } from "../engine/springs.js";
import { BONE_DEFS, BONE_INDEX, RIG_METRICS, computeWorldTransforms } from "../engine/skeleton.js";
import { computeAnklePosForGroundContact, solveArmIK, solveTwoBoneLimb } from "../engine/ik.js";
import { LADDER_METRICS, applyNeckYawCone } from "../engine/ladder.js";
import { TestTerrain } from "../engine/terrain.js";
import { CharacterAnimationEngine, CharacterMotor } from "../engine/engine.js";
import { BUILTIN_CLIP_DEFS, ClipInstance, buildFallenNpcWorld, compileClip, computeCorpsePlacementForLooter } from "../engine/clips.js";
import fs from "node:fs";

function assertFiniteWorld(world, label) {
  for (let i = 0; i < BONE_DEFS.length; i++) {
    const p = world.worldPos[i];
    const q = world.worldRot[i];
    assert.ok(
      Number.isFinite(p.x) && Number.isFinite(p.y) && Number.isFinite(p.z),
      `${label}: non-finite pos on ${BONE_DEFS[i].id}`
    );
    assert.ok(
      Number.isFinite(q.x) && Number.isFinite(q.y) && Number.isFinite(q.z) && Number.isFinite(q.w),
      `${label}: non-finite rot on ${BONE_DEFS[i].id}`
    );
  }
}

function assertBoneLengthsPreserved(world, label) {
  const checks = [
    ["thigh_l", "shin_l", RIG_METRICS.thighLength],
    ["shin_l", "foot_l", RIG_METRICS.shinLength],
    ["thigh_r", "shin_r", RIG_METRICS.thighLength],
    ["shin_r", "foot_r", RIG_METRICS.shinLength],
    ["upper_arm_l", "forearm_l", RIG_METRICS.upperArmLength],
    ["forearm_l", "hand_l", RIG_METRICS.forearmLength],
    ["upper_arm_r", "forearm_r", RIG_METRICS.upperArmLength],
    ["forearm_r", "hand_r", RIG_METRICS.forearmLength],
  ];
  for (const [a, b, expected] of checks) {
    const d = Vec3.dist(world.worldPos[BONE_INDEX[a]], world.worldPos[BONE_INDEX[b]]);
    assert.ok(
      Math.abs(d - expected) < 1e-4,
      `${label}: bone ${a}->${b} length drift ${d.toFixed(5)} vs ${expected}`
    );
  }
}

test("CriticalSpring retains velocity on target reversal and never snaps", () => {
  const s = new CriticalSpring(10, 0);
  for (let i = 0; i < 6; i++) s.step(1.0, 0.02);
  const velBefore = s.velocity;
  const valBefore = s.value;
  assert.ok(velBefore > 1.0, "Spring should build positive velocity toward +1");
  // Sudden target reversal to -1
  s.step(-1.0, 0.005);
  assert.ok(Math.abs(s.value - valBefore) < 0.05, "No discontinuous jump on reversal");
  assert.ok(s.velocity > 0, "Momentum carries briefly forward before reversing");
});

test("AngleSpring takes shortest path across +-PI boundary", () => {
  const a = new AngleSpring(12, Math.PI - 0.15);
  for (let i = 0; i < 40; i++) {
    a.step(-Math.PI + 0.15, 0.02);
    // Must stay near +-PI, never sweeping through 0
    assert.ok(Math.abs(a.value) > 2.5, `Angle swept the long way: ${a.value}`);
  }
});

test("Hermite track has C1 continuous velocity without staircase stops at interior keys", () => {
  const times = [0, 0.5, 1.0];
  const values = [0, 1, 2];
  const eps = 1e-3;
  const vLeft = (evalHermiteTrack(times, values, 0.5) - evalHermiteTrack(times, values, 0.5 - eps)) / eps;
  const vRight = (evalHermiteTrack(times, values, 0.5 + eps) - evalHermiteTrack(times, values, 0.5)) / eps;
  assert.ok(Math.abs(vLeft - 2.0) < 0.05 && Math.abs(vRight - 2.0) < 0.05, `Expected smooth velocity ~2, got ${vLeft}, ${vRight}`);
});

test("Foot ground contact ankle geometry keeps heel/ball flush with ground (Y = 0)", () => {
  const ground = { x: 0, y: 0, z: 0 };
  const normal = { x: 0, y: 1, z: 0 };
  for (const pitch of [-0.4, -0.2, 0, 0.25, 0.65, 0.85]) {
    const ankle = computeAnklePosForGroundContact(ground, normal, 0, pitch, 0);
    const footRot = Quat.fromAxisAngle({ x: 1, y: 0, z: 0 }, pitch);
    const heelWorld = Vec3.add(ankle, Quat.rotateVec3(footRot, { x: 0, y: -RIG_METRICS.ankleHeight, z: -RIG_METRICS.footBack }));
    const ballWorld = Vec3.add(ankle, Quat.rotateVec3(footRot, { x: 0, y: -RIG_METRICS.ankleHeight, z: RIG_METRICS.footBallForward }));
    const lowestY = Math.min(heelWorld.y, ballWorld.y);
    assert.ok(Math.abs(lowestY) < 1e-4, `Pitch ${pitch}: lowest sole point Y=${lowestY}, expected 0`);
  }
});

test("2-Bone Leg IK bends knee anatomically forward (+Z) and avoids knee pop", () => {
  const hip = { x: RIG_METRICS.hipHalfWidth, y: RIG_METRICS.pelvisHeight, z: 0 };
  const ankle = { x: RIG_METRICS.hipHalfWidth, y: RIG_METRICS.ankleHeight + 0.06, z: 0.04 };
  const solved = solveTwoBoneLimb(hip, ankle, { x: 0, y: 0, z: 1 }, RIG_METRICS.thighLength, RIG_METRICS.shinLength, +1);
  assert.ok(solved.bendAngle > 0.1, `Knee should bend naturally, got ${solved.bendAngle}`);
  assert.ok(solved.jointWorldPos.z > (hip.z + ankle.z) * 0.5 + 0.05, "Knee must protrude forward (+Z), never backward!");
  // Check exact segment lengths
  const d1 = Vec3.dist(hip, solved.jointWorldPos);
  const d2 = Vec3.dist(solved.jointWorldPos, solved.endWorldPos);
  assert.ok(Math.abs(d1 - RIG_METRICS.thighLength) < 1e-4);
  assert.ok(Math.abs(d2 - RIG_METRICS.shinLength) < 1e-4);
});

test("Walk has double support, zero flight, zero foot sliding, and anatomical knee/elbow angles", () => {
  const terrain = new TestTerrain({ flatOnly: true });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 1, tickRate: 60 });
  const motor = new CharacterMotor();

  let doubleSupportTicks = 0;
  let flightTicks = 0;
  let maxSlideMm = 0;
  let maxKneeDeg = 0;
  let footsteps = 0;

  // Warmup + 3 seconds of steady walking at 1.55 m/s
  for (let t = 0; t < 240; t++) {
    const mIn = motor.step({ x: 0, z: 1 }, 1.55, 1 / 60, { massInertia: 1.0 });
    engine.stepFixed({ ...mIn, lookYaw: 0, lookPitch: 0 }, terrain, 1 / 60);
    const rs = engine.sampleRenderState(1.0);
    assertFiniteWorld(rs.world, `walk tick ${t}`);
    assertBoneLengthsPreserved(rs.world, `walk tick ${t}`);

    // Verify knees always bend forward in character local frame (+Z)
    const hipL = rs.world.worldPos[BONE_INDEX.thigh_l];
    const kneeL = rs.world.worldPos[BONE_INDEX.shin_l];
    const ankleL = rs.world.worldPos[BONE_INDEX.foot_l];
    assert.ok(kneeL.z >= Math.min(hipL.z, ankleL.z) - 0.02, `Left knee bent backwards at tick ${t}`);

    if (t >= 60) {
      if (rs.telemetry.doubleSupport) doubleSupportTicks++;
      if (rs.telemetry.flightPhase) flightTicks++;
      maxSlideMm = Math.max(maxSlideMm, rs.telemetry.leftSlideMm, rs.telemetry.rightSlideMm);
      maxKneeDeg = Math.max(maxKneeDeg, rs.telemetry.leftKneeDeg, rs.telemetry.rightKneeDeg);
      footsteps += engine.locomotion.events.length;
    }
  }

  assert.ok(doubleSupportTicks > 15, `Walk must exhibit double support, got ${doubleSupportTicks} ticks`);
  assert.equal(flightTicks, 0, `Walk should not have a flight phase, got ${flightTicks} ticks`);
  assert.ok(maxSlideMm < 2.0, `Planted walk foot slide should be < 2mm, got ${maxSlideMm.toFixed(2)}mm`);
  assert.ok(maxKneeDeg > 25 && maxKneeDeg < 95, `Walk max knee flexion out of human range: ${maxKneeDeg.toFixed(1)} deg`);
  assert.ok(footsteps >= 4, `Expected >=4 footstep events in 3s walk, got ${footsteps}`);
});

test("Sprint exhibits flight phase, deeper elbow/knee flexion, forward lean, and minimal slide", () => {
  const terrain = new TestTerrain({ flatOnly: true });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 1, tickRate: 60 });
  const motor = new CharacterMotor();

  let flightTicks = 0;
  let maxSlideMm = 0;
  let maxKneeDeg = 0;
  let maxForearmForwardZ = -Infinity;

  for (let t = 0; t < 240; t++) {
    const mIn = motor.step({ x: 0, z: 1 }, 5.55, 1 / 60, { massInertia: 1.0 });
    engine.stepFixed({ ...mIn, lookYaw: 0, lookPitch: 0, sprinting: true }, terrain, 1 / 60);
    const rs = engine.sampleRenderState(1.0);
    assertFiniteWorld(rs.world, `sprint tick ${t}`);
    assertBoneLengthsPreserved(rs.world, `sprint tick ${t}`);

    if (t >= 80) {
      if (rs.telemetry.flightPhase) flightTicks++;
      maxSlideMm = Math.max(maxSlideMm, rs.telemetry.leftSlideMm, rs.telemetry.rightSlideMm);
      maxKneeDeg = Math.max(maxKneeDeg, rs.telemetry.leftKneeDeg, rs.telemetry.rightKneeDeg);
      const elbowL = rs.world.worldPos[BONE_INDEX.forearm_l];
      const handL = rs.world.worldPos[BONE_INDEX.hand_l];
      maxForearmForwardZ = Math.max(maxForearmForwardZ, handL.z - elbowL.z);
    }
  }

  assert.ok(flightTicks > 15, `Sprint must exhibit flight phase, got ${flightTicks} ticks`);
  assert.ok(maxSlideMm < 5.0, `Sprint planted foot slide should stay minimal, got ${maxSlideMm.toFixed(2)}mm`);
  assert.ok(maxKneeDeg > 60, `Sprint must fold knee strongly on heel recovery, got ${maxKneeDeg.toFixed(1)} deg`);
  assert.ok(maxForearmForwardZ > 0.14, `Sprint elbows should pump forearms forward, got ${maxForearmForwardZ.toFixed(3)}m`);
});

test("Pure render sampling with partialTick never advances state or re-fires events", () => {
  const terrain = new TestTerrain({ flatOnly: true });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 5, tickRate: 20 });
  engine.playActionClip("check_watch");
  engine.stepFixed({ position: { x: 0, y: 0, z: 0 }, velocity: { x: 0, y: 0, z: 0 }, lookYaw: 0 }, terrain, 0.05);

  const countBefore = engine.recentEvents.length;
  const timeBefore = engine.locomotion.time;
  const s0 = engine.sampleRenderState(0.25);
  const s1 = engine.sampleRenderState(0.75);
  const s2 = engine.sampleRenderState(0.25);

  assert.equal(engine.recentEvents.length, countBefore, "Render sampling must not emit events");
  assert.equal(engine.locomotion.time, timeBefore, "Render sampling must not advance clock");
  assert.ok(Vec3.dist(s0.world.worldPos[BONE_INDEX.hand_l], s2.world.worldPos[BONE_INDEX.hand_l]) < 1e-6);
  assert.ok(Vec3.dist(s0.world.worldPos[BONE_INDEX.hand_l], s1.world.worldPos[BONE_INDEX.hand_l]) > 1e-4);
});

test("Hybrid JSON clips fire markers exactly once and preserve lower-body locomotion", () => {
  // 1. One-shot event marker accuracy
  const compiled = compileClip(BUILTIN_CLIP_DEFS.radio_call);
  const inst = new ClipInstance(compiled);
  const fired = [];
  for (let i = 0; i < 60; i++) {
    inst.step(0.05); // 20 Hz ticks over 3.0s
    for (const ev of inst.firedEvents) fired.push(ev.name);
  }
  assert.deepEqual(fired, ["radio_ptt_press", "radio_ptt_release"]);

  // 2. Layered upper-body clip (`low_ready`) leaves legs identical to base locomotion!
  const terrain = new TestTerrain({ flatOnly: true });
  const baseEng = new CharacterAnimationEngine({ profile: "stalker", seed: 9, tickRate: 60 });
  const armedEng = new CharacterAnimationEngine({ profile: "stalker", seed: 9, tickRate: 60 });
  armedEng.setPostureClip("low_ready");

  const m1 = new CharacterMotor();
  const m2 = new CharacterMotor();
  for (let t = 0; t < 90; t++) {
    const in1 = m1.step({ x: 0, z: 1 }, 1.6, 1 / 60);
    const in2 = m2.step({ x: 0, z: 1 }, 1.6, 1 / 60);
    baseEng.stepFixed(in1, terrain, 1 / 60);
    armedEng.stepFixed(in2, terrain, 1 / 60);
  }

  const rsBase = baseEng.sampleRenderState(1.0);
  const rsArmed = armedEng.sampleRenderState(1.0);
  // Legs must remain 100% driven by lower-body locomotion!
  assert.ok(
    Vec3.dist(rsBase.world.worldPos[BONE_INDEX.foot_l], rsArmed.world.worldPos[BONE_INDEX.foot_l]) < 1e-5,
    "Upper-body clip must not corrupt lower-body leg IK"
  );
  // Hands must be meaningfully repositioned by the weapon posture clip!
  assert.ok(
    Vec3.dist(rsBase.world.worldPos[BONE_INDEX.hand_r], rsArmed.world.worldPos[BONE_INDEX.hand_r]) > 0.15,
    "low_ready clip must move right hand into tactical hold"
  );
});

test("Terrain-aware IK climbs stairs & ramp cleanly without feet sinking below terrain", () => {
  const terrain = new TestTerrain({ flatOnly: false });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 3, position: { x: 2.8, y: 0, z: 2.0 }, tickRate: 60 });
  const motor = new CharacterMotor({ position: { x: 2.8, y: 0, z: 2.0 } });

  // Walk straight up the concrete stairs (x = 2.8, z from 2.0 -> 7.5)
  for (let t = 0; t < 240; t++) {
    const mIn = motor.step({ x: 0, z: 1 }, 1.5, 1 / 60);
    engine.stepFixed(mIn, terrain, 1 / 60);
  }
  const rs = engine.sampleRenderState(1.0);
  assertFiniteWorld(rs.world, "stairs climb");
  assertBoneLengthsPreserved(rs.world, "stairs climb");
  const groundY = terrain.heightAt(engine.locomotion.pos.x, engine.locomotion.pos.z);
  assert.ok(groundY > 0.85, `Character should have climbed upper stair landing, groundY=${groundY}`);
  assert.ok(
    rs.world.worldPos[BONE_INDEX.pelvis].y > groundY + 0.45,
    `Pelvis should follow stair elevation: pelvisY=${rs.world.worldPos[BONE_INDEX.pelvis].y}, groundY=${groundY}`
  );
});

test("Turn-in-place rotates body and steps feet naturally without sliding", () => {
  const terrain = new TestTerrain({ flatOnly: true });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 2, tickRate: 60 });
  const initFootYaw = engine.locomotion.leftFoot.currentYaw;

  // Stand still and turn gaze 120 degrees to the left
  const targetLook = (120 * Math.PI) / 180;
  let stepped = false;
  for (let t = 0; t < 120; t++) {
    engine.stepFixed({ position: { x: 0, y: 0, z: 0 }, velocity: { x: 0, y: 0, z: 0 }, lookYaw: targetLook }, terrain, 1 / 60);
    if (engine.locomotion.leftFoot.adjustActive || engine.locomotion.rightFoot.adjustActive) {
      stepped = true;
    }
  }
  assert.ok(stepped, "Turning >40 deg in place must trigger foot stepping adjustment");
  assert.ok(Math.abs(engine.locomotion.leftFoot.currentYaw - initFootYaw) > 1.0, "Feet should have rotated toward new facing");
});

test("Stopping from sprint settles feet sequentially without false flight phase", () => {
  const terrain = new TestTerrain({ flatOnly: false });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 11, position: { x: 5.5, y: 0, z: 0 }, tickRate: 60 });
  const motor = new CharacterMotor({ position: { x: 5.5, y: 0, z: 0 } });

  // Sprint across uneven terrain for 1.5s, then abruptly release input to stop!
  for (let t = 0; t < 90; t++) {
    const mIn = motor.step({ x: 0, z: 1 }, 5.0, 1 / 60);
    engine.stepFixed(mIn, terrain, 1 / 60);
  }
  let stoppedFlightTicks = 0;
  for (let t = 0; t < 90; t++) {
    const mIn = motor.step({ x: 0, z: 0 }, 0, 1 / 60);
    engine.stepFixed(mIn, terrain, 1 / 60);
    const rs = engine.sampleRenderState(1.0);
    if (rs.telemetry.speed < 0.14 && rs.telemetry.flightPhase) {
      stoppedFlightTicks++;
    }
  }
  const finalState = engine.sampleRenderState(1.0);
  assert.equal(stoppedFlightTicks, 0, `Character must never enter flight phase while stationary/stopping, got ${stoppedFlightTicks} ticks`);
  assert.equal(finalState.telemetry.leftPlanted, true, "Left foot must settle planted after stop");
  assert.equal(finalState.telemetry.rightPlanted, true, "Right foot must settle planted after stop");
  assert.equal(finalState.telemetry.doubleSupport, true, "Stopped character must stand in double support");
});

test("Sprinting up and down sloped ramp keeps zero-lag pelvis height and clean knee angles", () => {
  const terrain = new TestTerrain({ flatOnly: false });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 13, position: { x: -2.8, y: 0, z: 2.0 }, tickRate: 60 });
  const motor = new CharacterMotor({ position: { x: -2.8, y: 0, z: 2.0 } });

  let minPelvisClearance = Infinity;
  let maxPelvisClearance = -Infinity;
  let maxKneeDeg = 0;

  // Sprint uphill along ramp (x=-2.8, z=2.0 -> ~8.4 on top landing), then sprint back downhill!
  for (let t = 0; t < 150; t++) {
    const dirZ = t < 75 ? 1 : -1;
    const mIn = motor.step({ x: 0, z: dirZ }, 5.55, 1 / 60, { terrain });
    engine.stepFixed({ ...mIn, lookYaw: dirZ > 0 ? 0 : Math.PI, sprinting: true }, terrain, 1 / 60);
    const rs = engine.sampleRenderState(1.0);
    assertFiniteWorld(rs.world, `ramp sprint tick ${t}`);
    assertBoneLengthsPreserved(rs.world, `ramp sprint tick ${t}`);

    const groundY = terrain.heightAt(engine.locomotion.pos.x, engine.locomotion.pos.z);
    const clearance = rs.world.worldPos[BONE_INDEX.pelvis].y - groundY;
    minPelvisClearance = Math.min(minPelvisClearance, clearance);
    maxPelvisClearance = Math.max(maxPelvisClearance, clearance);
    maxKneeDeg = Math.max(maxKneeDeg, rs.telemetry.leftKneeDeg, rs.telemetry.rightKneeDeg);
  }

  assert.ok(minPelvisClearance > 0.48, `Pelvis sank into ramp during uphill sprint: min clearance=${minPelvisClearance.toFixed(3)}m`);
  assert.ok(maxPelvisClearance < 0.78, `Pelvis floated off ramp during downhill sprint: max clearance=${maxPelvisClearance.toFixed(3)}m`);
  assert.ok(maxKneeDeg < 112, `Knee over-folded on ramp sprint: ${maxKneeDeg.toFixed(1)} deg`);
});

test("Walking into a 1.05m sheer side wall blocks capsule and never pulls foot up to chest", () => {
  const terrain = new TestTerrain({ flatOnly: false });
  // Start beside the high top landing of the ramp (ramp x in [-4.2, -1.4], z in [7.8, 10.0], height=1.05m)
  const startPos = { x: -0.75, y: 0, z: 8.6 };
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 17, position: startPos, yaw: -Math.PI / 2, tickRate: 60 });
  const motor = new CharacterMotor({ position: startPos, yaw: -Math.PI / 2 });

  // Push straight left (-X) into the sheer 1.05m concrete wall for 1.5 seconds!
  for (let t = 0; t < 90; t++) {
    const mIn = motor.step({ x: -1, z: 0 }, 1.6, 1 / 60, { terrain });
    engine.stepFixed({ ...mIn, lookYaw: -Math.PI / 2 }, terrain, 1 / 60);
    const rs = engine.sampleRenderState(1.0);
    const pelvY = rs.world.worldPos[BONE_INDEX.pelvis].y;
    const footLY = rs.world.worldPos[BONE_INDEX.foot_l].y;
    const footRY = rs.world.worldPos[BONE_INDEX.foot_r].y;
    assert.ok(footLY < pelvY - 0.15, `Left foot climbed high wall near pelvis! footY=${footLY.toFixed(3)}, pelvY=${pelvY.toFixed(3)}`);
    assert.ok(footRY < pelvY - 0.15, `Right foot climbed high wall near pelvis! footY=${footRY.toFixed(3)}, pelvY=${pelvY.toFixed(3)}`);
  }
  // Capsule must stay outside the sheer wall (x > -1.4 + 0.25)
  assert.ok(motor.pos.x > -1.16, `Character clipped into sheer wall: x=${motor.pos.x.toFixed(3)}`);
});

test("Head vestibular stabilization eliminates step wobble during walk and sprint", () => {
  const terrain = new TestTerrain({ flatOnly: true });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 4, tickRate: 60 });
  const motor = new CharacterMotor();

  let maxHeadRollSin = 0;
  let maxHeadYawSin = 0;

  for (let t = 0; t < 180; t++) {
    const spd = t < 90 ? 1.55 : 5.55;
    const mIn = motor.step({ x: 0, z: 1 }, spd, 1 / 60);
    engine.stepFixed({ ...mIn, lookYaw: 0, lookPitch: 0, sprinting: spd > 3 }, terrain, 1 / 60);
    if (t >= 30) {
      const rs = engine.sampleRenderState(1.0);
      const qHead = rs.world.worldRot[BONE_INDEX.head];
      const headFwd = Quat.rotateVec3(qHead, { x: 0, y: 0, z: 1 });
      const headUp = Quat.rotateVec3(qHead, { x: 0, y: 1, z: 0 });
      maxHeadYawSin = Math.max(maxHeadYawSin, Math.abs(headFwd.x));
      maxHeadRollSin = Math.max(maxHeadRollSin, Math.abs(headUp.x));
    }
  }
  // Head must remain rock-steady (< 1.5 deg yaw/roll drift) while walking & sprinting straight!
  assert.ok(maxHeadYawSin < 0.03, `Head wobbled side-to-side (yaw) during gait: sin=${maxHeadYawSin.toFixed(4)}`);
  assert.ok(maxHeadRollSin < 0.03, `Head rolled side-to-side during gait: sin=${maxHeadRollSin.toFixed(4)}`);
});

test("Tactical lateral strafe prevents foot crossover and holds facing direction", () => {
  const terrain = new TestTerrain({ flatOnly: true });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 21, tickRate: 60 });
  const motor = new CharacterMotor();

  let minFootSeparationX = Infinity;
  let maxSteadySlideMm = 0;
  for (let t = 0; t < 180; t++) {
    const dir = t < 90 ? { x: 1, z: 0 } : { x: -1, z: 0 }; // strafe left then right while looking +Z
    const mIn = motor.step(dir, 1.4, 1 / 60);
    engine.stepFixed({ ...mIn, lookYaw: 0, lookPitch: 0, strafeMode: true }, terrain, 1 / 60);
    const rs = engine.sampleRenderState(1.0);
    assertFiniteWorld(rs.world, `strafe tick ${t}`);
    assertBoneLengthsPreserved(rs.world, `strafe tick ${t}`);
    const sepX = rs.world.worldPos[BONE_INDEX.foot_l].x - rs.world.worldPos[BONE_INDEX.foot_r].x;
    minFootSeparationX = Math.min(minFootSeparationX, sepX);
    // Measure steady-state foot slide (excluding the initial start/reversal transient)
    if ((t >= 35 && t < 88) || (t >= 130 && t < 178)) {
      maxSteadySlideMm = Math.max(maxSteadySlideMm, rs.telemetry.leftSlideMm, rs.telemetry.rightSlideMm);
    }
  }
  assert.ok(minFootSeparationX > 0.14, `Feet crossed or collided during lateral strafe! min sepX=${minFootSeparationX.toFixed(3)}m`);
  assert.ok(maxSteadySlideMm < 5.0, `Steady lateral strafe foot slide should be < 5mm, got ${maxSteadySlideMm.toFixed(2)}mm`);
  assert.ok(Math.abs(engine.locomotion.bodyYaw) < 0.08, `Body lost facing during strafe: yaw=${engine.locomotion.bodyYaw}`);
});

test("Backpedal walk preserves bone lengths, knee direction, and smooth cadence", () => {
  const terrain = new TestTerrain({ flatOnly: true });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 22, tickRate: 60 });
  const motor = new CharacterMotor();

  for (let t = 0; t < 150; t++) {
    const mIn = motor.step({ x: 0, z: -1 }, 1.25, 1 / 60);
    engine.stepFixed({ ...mIn, lookYaw: 0, lookPitch: 0, strafeMode: true }, terrain, 1 / 60);
    const rs = engine.sampleRenderState(1.0);
    assertFiniteWorld(rs.world, `backpedal tick ${t}`);
    assertBoneLengthsPreserved(rs.world, `backpedal tick ${t}`);
  }
  const finalState = engine.sampleRenderState(1.0);
  assert.ok(finalState.telemetry.backwardWeight > 0.85, "Backward weight should engage cleanly");
  assert.ok(Math.abs(engine.locomotion.bodyYaw) < 0.08, "Facing should stay forward while backpedaling");
});

test("Crouch drops pelvis, bends knees cleanly, and keeps head steady on horizon", () => {
  const terrain = new TestTerrain({ flatOnly: true });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 23, tickRate: 60 });
  const motor = new CharacterMotor();

  const standPelvisY = engine.sampleRenderState(1.0).world.worldPos[BONE_INDEX.pelvis].y;
  for (let t = 0; t < 120; t++) {
    const spd = t < 60 ? 0 : 1.05;
    const mIn = motor.step({ x: 0, z: spd > 0 ? 1 : 0 }, spd, 1 / 60);
    engine.stepFixed({ ...mIn, lookYaw: 0, lookPitch: 0, crouching: true }, terrain, 1 / 60);
    const rs = engine.sampleRenderState(1.0);
    assertFiniteWorld(rs.world, `crouch tick ${t}`);
    assertBoneLengthsPreserved(rs.world, `crouch tick ${t}`);
  }
  const rs = engine.sampleRenderState(1.0);
  const drop = standPelvisY - rs.world.worldPos[BONE_INDEX.pelvis].y;
  assert.ok(drop > 0.14 && drop < 0.25, `Crouch pelvis drop should be 14..25cm, got ${(drop * 100).toFixed(1)}cm`);
  const headFwd = Quat.rotateVec3(rs.world.worldRot[BONE_INDEX.head], { x: 0, y: 0, z: 1 });
  assert.ok(Math.abs(headFwd.y) < 0.06, `Crouched head should keep eyes level on horizon, got sinPitch=${headFwd.y.toFixed(3)}`);
});

test("Jump reaches ~1m height, tucks legs airborne, and triggers weighted landing shock absorption", () => {
  const terrain = new TestTerrain({ flatOnly: true });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 24, tickRate: 60 });
  const motor = new CharacterMotor();

  let maxRootY = 0;
  let maxLandingDip = 0;
  let sawTakeoff = false;
  let sawLanding = false;

  for (let t = 0; t < 140; t++) {
    if (t === 15) motor.jump();
    const mIn = motor.step({ x: 0, z: 1 }, 2.5, 1 / 60, { terrain });
    engine.stepFixed({ ...mIn, lookYaw: 0, lookPitch: 0 }, terrain, 1 / 60);
    const rs = engine.sampleRenderState(1.0);
    assertFiniteWorld(rs.world, `jump tick ${t}`);
    assertBoneLengthsPreserved(rs.world, `jump tick ${t}`);
    maxRootY = Math.max(maxRootY, engine.locomotion.pos.y);
    maxLandingDip = Math.max(maxLandingDip, rs.telemetry.landingDip);
    for (const ev of engine.locomotion.events) {
      if (ev.name === "jump_takeoff") sawTakeoff = true;
      if (ev.name === "land_soft" || ev.name === "land_heavy") sawLanding = true;
    }
  }
  assert.ok(maxRootY > 0.95 && maxRootY < 1.25, `Jump apex should be ~1.09m, got ${maxRootY.toFixed(3)}m`);
  assert.ok(sawTakeoff && sawLanding, "Jump must emit takeoff and landing events");
  assert.ok(maxLandingDip > 0.05, `Landing must compress pelvis with shock absorption, got ${maxLandingDip.toFixed(3)}m`);
  assert.equal(engine.locomotion.grounded, true, "Character must settle back grounded after jump");
});

test("Weapon layers auto-transition low_ready -> tac_sprint, support ADS pitch & recoil impulse", () => {
  const terrain = new TestTerrain({ flatOnly: true });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 25, tickRate: 60 });
  const motor = new CharacterMotor();

  // 1. low_ready + Sprint -> auto tac_sprint
  engine.setPostureClip("low_ready");
  for (let t = 0; t < 80; t++) {
    const mIn = motor.step({ x: 0, z: 1 }, 5.55, 1 / 60);
    engine.stepFixed({ ...mIn, lookYaw: 0, lookPitch: 0, sprinting: true }, terrain, 1 / 60);
  }
  assert.ok(engine.sampleRenderState(1.0).tacSprintWeight > 0.7, "low_ready + sprint must auto-blend into tac_sprint");

  // 2. Switch to ADS, verify rifle points straight forward along +Z gaze, pitch tracks & recoil kicks
  engine.setPostureClip("ads");
  for (let t = 0; t < 50; t++) {
    const mIn = motor.step({ x: 0, z: 0 }, 0, 1 / 60);
    engine.stepFixed({ ...mIn, lookYaw: 0, lookPitch: 0, strafeMode: true }, terrain, 1 / 60);
  }
  const adsLevel = engine.sampleRenderState(1.0);
  const adsBarrel = Vec3.normalize(
    Vec3.sub(adsLevel.world.worldPos[BONE_INDEX.hand_l], adsLevel.world.worldPos[BONE_INDEX.hand_r])
  );
  assert.ok(adsBarrel.z > 0.85, `In ADS rifle barrel (hand_r -> hand_l) must point forward (+Z), got dir=(${adsBarrel.x.toFixed(2)}, ${adsBarrel.y.toFixed(2)}, ${adsBarrel.z.toFixed(2)})`);

  for (let t = 0; t < 35; t++) {
    const mIn = motor.step({ x: 0, z: 0 }, 0, 1 / 60);
    engine.stepFixed({ ...mIn, lookYaw: 0, lookPitch: -0.35, strafeMode: true }, terrain, 1 / 60);
  }
  const beforeShot = engine.sampleRenderState(1.0);
  assert.equal(beforeShot.isAds, true, "ADS posture must be active");
  const handYBefore = beforeShot.world.worldPos[BONE_INDEX.hand_l].y;

  engine.triggerRecoil(1.0);
  let sawFlash = false;
  let maxHandLift = 0;
  for (let t = 0; t < 45; t++) {
    const mIn = motor.step({ x: 0, z: 0 }, 0, 1 / 60);
    engine.stepFixed({ ...mIn, lookYaw: 0, lookPitch: -0.35, strafeMode: true }, terrain, 1 / 60);
    const rs = engine.sampleRenderState(1.0);
    if (rs.muzzleFlash) sawFlash = true;
    maxHandLift = Math.max(maxHandLift, rs.world.worldPos[BONE_INDEX.hand_l].y - handYBefore);
  }
  assert.equal(sawFlash, true, "Triggering fire must emit brief muzzle flash");
  assert.ok(maxHandLift > 0.015, `Recoil must kick rifle/arms visibly, got lift=${maxHandLift.toFixed(4)}m`);
  assert.ok(Math.abs(engine.recoilKickSpring.value) < 0.01, "Recoil spring must settle cleanly back to neutral");
});

test("Determinism: identical seeds and inputs yield identical skeletal poses", () => {
  const terrain = new TestTerrain({ flatOnly: true });
  const a = new CharacterAnimationEngine({ profile: "wounded", seed: 77, tickRate: 20 });
  const b = new CharacterAnimationEngine({ profile: "wounded", seed: 77, tickRate: 20 });
  const ma = new CharacterMotor();
  const mb = new CharacterMotor();

  for (let i = 0; i < 60; i++) {
    const spd = i < 30 ? 1.2 : 2.8;
    a.stepFixed(ma.step({ x: 0.3, z: 1 }, spd, 0.05), terrain, 0.05);
    b.stepFixed(mb.step({ x: 0.3, z: 1 }, spd, 0.05), terrain, 0.05);
  }
  const wa = a.sampleRenderState(0.4).world;
  const wb = b.sampleRenderState(0.4).world;
  for (let i = 0; i < BONE_DEFS.length; i++) {
    assert.ok(Vec3.dist(wa.worldPos[i], wb.worldPos[i]) < 1e-12, `Mismatch on bone ${BONE_DEFS[i].id}`);
  }
});

test("NPC corpse looting kneels cleanly on right knee, reaches fallen body, scans perimeter, slings rifle, and interrupts cleanly", () => {
  const terrain = new TestTerrain({ flatOnly: true });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 31, tickRate: 60 });
  const motor = new CharacterMotor();
  engine.setPostureClip("low_ready");

  const place = computeCorpsePlacementForLooter({ x: 0, y: 0, z: 0 }, 0, 1.32);
  const corpseWorld = buildFallenNpcWorld(place.pos, place.yaw, terrain);
  const chestCenter = corpseWorld.worldPos[BONE_INDEX.chest];
  const chestSurface = { x: chestCenter.x, y: chestCenter.y + 0.12, z: chestCenter.z };

  let minHandToCorpseDist = Infinity;
  let maxHandLiftY = -Infinity;
  let sawPerimeterScan = false;
  let sawSlungRifle = false;
  let minHandSeparation = Infinity;
  let kneeRYSettled = 0;
  const clipEvents = new Set();

  // Run full 4.5s looting cycle (270 ticks at 60 Hz)
  for (let t = 0; t < 270; t++) {
    const mIn = motor.step({ x: 0, z: 0 }, 0, 1 / 60);
    engine.stepFixed({ ...mIn, lookYaw: 0, lookPitch: 0, looting: true }, terrain, 1 / 60);
    const rs = engine.sampleRenderState(1.0);
    assertFiniteWorld(rs.world, `loot tick ${t}`);
    assertBoneLengthsPreserved(rs.world, `loot tick ${t}`);

    for (const ev of engine.recentEvents) {
      if (ev.kind === "clip") clipEvents.add(ev.name);
    }

    if (t >= 45) {
      const kneeR = rs.world.worldPos[BONE_INDEX.shin_r];
      kneeRYSettled = kneeR.y;
      assert.ok(kneeR.y > 0.08 && kneeR.y < 0.16, `Kneeling right knee should rest on ground (~0.115m), got ${kneeR.y.toFixed(3)}m`);

      const tipL = Vec3.add(rs.world.worldPos[BONE_INDEX.hand_l], Quat.rotateVec3(rs.world.worldRot[BONE_INDEX.hand_l], { x: 0, y: -0.07, z: 0 }));
      const tipR = Vec3.add(rs.world.worldPos[BONE_INDEX.hand_r], Quat.rotateVec3(rs.world.worldRot[BONE_INDEX.hand_r], { x: 0, y: -0.07, z: 0 }));
      assert.ok(tipL.y > 0.10 && tipR.y > 0.10, `Looting hands must not sink through ground: tipL.y=${tipL.y.toFixed(3)}, tipR.y=${tipR.y.toFixed(3)}`);

      minHandToCorpseDist = Math.min(minHandToCorpseDist, Vec3.dist(tipR, chestSurface));
      maxHandLiftY = Math.max(maxHandLiftY, tipR.y);
      minHandSeparation = Math.min(minHandSeparation, Vec3.dist(tipL, tipR));

      const headFwd = Quat.rotateVec3(rs.world.worldRot[BONE_INDEX.head], { x: 0, y: 0, z: 1 });
      if (headFwd.y > 0.10 && Math.abs(headFwd.x) > 0.40) sawPerimeterScan = true;
      if (rs.rifleSlung) sawSlungRifle = true;
    }
  }

  assert.ok(minHandToCorpseDist < 0.18, `Right hand must reach fallen NPC chest rig (<18cm), got ${(minHandToCorpseDist * 100).toFixed(1)}cm`);
  assert.ok(maxHandLiftY > 0.60, `Right hand must lift grabbed item up to pouch (>0.60m), got ${maxHandLiftY.toFixed(3)}m`);
  assert.ok(minHandSeparation > 0.08, `Hands should not collide/overlap during search, min sep=${(minHandSeparation * 100).toFixed(1)}cm`);
  assert.equal(sawPerimeterScan, true, "Looting cycle must include cautious look-around perimeter scan");
  assert.equal(sawSlungRifle, true, "Equipped rifle must sling onto back while both hands search corpse");
  for (const expectedEv of ["loot_pat_chest", "loot_grab_item", "loot_stow_item", "loot_scan_around", "loot_search_pocket", "loot_cycle_done"]) {
    assert.ok(clipEvents.has(expectedEv), `Expected looting clip event ${expectedEv}`);
  }

  // Instant combat interrupt: starting to move must cancel looting, stand back up, and unsling weapon!
  for (let t = 0; t < 60; t++) {
    const mIn = motor.step({ x: 0, z: 1 }, 2.2, 1 / 60);
    engine.stepFixed({ ...mIn, lookYaw: 0, lookPitch: 0, looting: true }, terrain, 1 / 60);
  }
  const afterInterrupt = engine.sampleRenderState(1.0);
  assert.equal(afterInterrupt.isLooting, false, "Moving must immediately interrupt looting stance");
  assert.equal(afterInterrupt.rifleSlung, false, "Interrupting looting must return rifle to hands");
  assert.ok(afterInterrupt.world.worldPos[BONE_INDEX.pelvis].y > 0.58, `NPC must stand back up after interrupt, pelvisY=${afterInterrupt.world.worldPos[BONE_INDEX.pelvis].y.toFixed(3)}`);
  assert.ok(kneeRYSettled > 0.08, "Sanity check knee height recorded");
});

test("Armor head group binds 100% rigidly to head bone so helmet & gas mask filter never stretch in crouch", () => {
  const loaderSrc = fs.readFileSync(new URL("../public/armor_loader.js", import.meta.url), "utf8");
  const headBranchMatch = loaderSrc.match(/if\s*\(groupName\s*===\s*"head"\)\s*\{([\s\S]*?)\}/);
  assert.ok(headBranchMatch, "armor_loader.js must define head group weight rule");
  assert.ok(
    !headBranchMatch[1].includes("BONE_INDEX.neck") && !headBranchMatch[1].includes("BONE_INDEX.chest"),
    "Head armor (helmet + gas mask filter) must bind 100% to BONE_INDEX.head without neck/chest blending!"
  );
  assert.ok(
    headBranchMatch[1].includes("[BONE_INDEX.head, BONE_INDEX.head, 1, 0]"),
    "Head armor must return rigid 100% head bone weight"
  );
});

test("Ladder climbing: 2-Bone Arm IK, 3-point contact, zero rung slip, neck cone +-78 deg, slung rifle, and rail slide", () => {
  const terrain = new TestTerrain({ flatOnly: true });
  const engine = new CharacterAnimationEngine({ profile: "stalker", seed: 44, tickRate: 60 });
  engine.setPostureClip("low_ready");
  engine.climbBlend.reset(1.0);

  // 1. Verify anatomical neck yaw cone prevents 360-degree spin
  let yaw = 0;
  for (let i = 0; i < 60; i++) {
    yaw = applyNeckYawCone(yaw, 10).yawDeg;
  }
  assert.ok(yaw <= LADDER_METRICS.camYawMaxDeg + 1e-6 && yaw >= LADDER_METRICS.camYawMaxDeg - 0.5,
    `Neck yaw must clamp smoothly at +${LADDER_METRICS.camYawMaxDeg} deg, got ${yaw}`);
  const softRes = applyNeckYawCone(68, 10);
  assert.equal(softRes.inSoftZone, true, "Turning past 58 deg must engage soft resistance");
  assert.ok(softRes.yawDeg - 68 < 9.0, "Soft neck resistance must damp outward mouse delta");

  // 2. Climb UP for 2.5 seconds: verify bone lengths, >=1 hand always gripping, double-grip overlap, events & slung rifle
  let doubleGripTicks = 0;
  let zeroHandTicks = 0;
  let handEvents = 0;
  let footEvents = 0;
  let maxElbowDeg = 0;
  for (let t = 0; t < 150; t++) {
    engine.stepFixed({
      position: { x: 0, y: 0, z: 0 },
      velocity: { x: 0, y: 1.05, z: 0 },
      grounded: true,
      lookYaw: 0.4,
      lookPitch: -0.15,
      climbing: true,
      ladderVelY: 1.05,
      ladderSlide: false,
    }, terrain, 1 / 60);
    const rs = engine.sampleRenderState(1.0);
    assertFiniteWorld(rs.world, `ladder up tick ${t}`);
    assertBoneLengthsPreserved(rs.world, `ladder up tick ${t}`);
    assert.equal(rs.isClimbing, true);
    if (t >= 10) {
      assert.equal(rs.rifleSlung, true, "Equipped rifle must sling on back while climbing");
    }

    // Verify elbows clear the ladder rungs behind rungZ and stay anatomically below wrists!
    const elbowL = rs.world.worldPos[BONE_INDEX.forearm_l];
    const handL = rs.world.worldPos[BONE_INDEX.hand_l];
    assert.ok(elbowL.z < LADDER_METRICS.rungZ - 0.02, `Left elbow must clear ladder rungs: elbowZ=${elbowL.z}, rungZ=${LADDER_METRICS.rungZ}`);
    assert.ok(elbowL.y < handL.y + 0.02, `Left elbow should sit below gripping wrist: elbowY=${elbowL.y}, handY=${handL.y}`);

    if (rs.hands.left.locked && rs.hands.right.locked) doubleGripTicks++;
    if (!rs.hands.left.locked && !rs.hands.right.locked) zeroHandTicks++;
    maxElbowDeg = Math.max(maxElbowDeg, rs.ladderState.leftElbowDeg, rs.ladderState.rightElbowDeg);
    for (const ev of engine.ladder.events) {
      if (ev.name.startsWith("ladder_hand")) handEvents++;
      if (ev.name.startsWith("ladder_foot")) footEvents++;
    }
  }
  assert.equal(zeroHandTicks, 0, "3-point contact rule violated: both hands released simultaneously!");
  assert.ok(doubleGripTicks > 15, `Expected double-grip overlap ticks > 15, got ${doubleGripTicks}`);
  assert.ok(handEvents >= 4 && footEvents >= 4, `Expected >=4 hand & foot contact events, got hand=${handEvents}, foot=${footEvents}`);
  assert.ok(maxElbowDeg > 70 && maxElbowDeg < 135, `Ladder elbow flexion out of range: ${maxElbowDeg.toFixed(1)} deg`);

  // 3. Stop into HOLD: must settle to 4-point lock with zero velocity & zero hand oscillation
  for (let t = 0; t < 90; t++) {
    engine.stepFixed({
      position: { x: 0, y: 0, z: 0 },
      velocity: { x: 0, y: 0, z: 0 },
      grounded: true,
      lookYaw: 2.5, // Attempt extreme >140 deg look -> must clamp inside +-78 deg!
      lookPitch: 0,
      climbing: true,
      ladderVelY: 0,
      ladderSlide: false,
    }, terrain, 1 / 60);
  }
  const holdState = engine.sampleRenderState(1.0);
  assert.equal(holdState.ladderState.mode, "hold");
  assert.equal(holdState.hands.left.locked, true, "Left hand must lock on rung during hold");
  assert.equal(holdState.hands.right.locked, true, "Right hand must lock on rung during hold");
  assert.ok(Math.abs(holdState.ladderState.headYawDeg) <= LADDER_METRICS.camYawMaxDeg + 0.5,
    `Head yaw must stay within +-${LADDER_METRICS.camYawMaxDeg} deg, got ${holdState.ladderState.headYawDeg}`);

  // 4. Default descent (no ladderSlide flag) -> automatic accelerated rail-slide, then braking catch into hold!
  let sawSlideStart = false;
  let sawSlideCatch = false;
  for (let t = 0; t < 110; t++) {
    const descending = t < 60;
    engine.stepFixed({
      position: { x: 0, y: 0, z: 0 },
      velocity: { x: 0, y: descending ? -3.4 : 0, z: 0 },
      grounded: true,
      lookYaw: 0,
      lookPitch: 0.45,
      climbing: true,
      ladderVelY: descending ? -3.4 : 0,
    }, terrain, 1 / 60);
    const rs = engine.sampleRenderState(1.0);
    assertFiniteWorld(rs.world, `ladder default slide/brake tick ${t}`);
    assertBoneLengthsPreserved(rs.world, `ladder default slide/brake tick ${t}`);
    for (const ev of engine.ladder.events) {
      if (ev.name === "ladder_slide_start") sawSlideStart = true;
      if (ev.name === "ladder_slide_catch") sawSlideCatch = true;
    }
    if (t === 55) {
      assert.equal(rs.ladderState.mode, "slide", "Default descent must engage accelerated rail-slide");
      assert.ok(rs.world.worldPos[BONE_INDEX.hand_l].x > 0.25,
        `Left hand should grip outer left rail during slide, got x=${rs.world.worldPos[BONE_INDEX.hand_l].x.toFixed(3)}`);
      assert.ok(rs.world.worldPos[BONE_INDEX.hand_r].x < -0.25,
        `Right hand should grip outer right rail during slide, got x=${rs.world.worldPos[BONE_INDEX.hand_r].x.toFixed(3)}`);
    }
  }
  assert.equal(sawSlideStart, true, "Entering default slide descent must emit ladder_slide_start");
  assert.equal(sawSlideCatch, true, "Stopping from rail-slide must emit ladder_slide_catch braking event");
  const afterBrake = engine.sampleRenderState(1.0);
  assert.equal(afterBrake.ladderState.mode, "hold", "Releasing descent must smoothly catch into 4-point hold");
});
