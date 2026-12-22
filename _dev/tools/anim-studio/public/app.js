/**
 * Project Y Animation Studio — Interactive Controller.
 *
 * Connects the pure CharacterAnimationEngine + TestTerrain + StudioRenderer
 * with:
 * - 4 Modes: Treadmill Showcase, Playable WASD Sandbox (with ramp/stairs/curb),
 *   Automated Demo Cycle (Idle -> Walk -> Jog -> Sprint -> Brake -> Turn -> Stop),
 *   and 3-NPC Squad Comparison (Stalker vs Heavy Exo vs Wounded/Limp side by side!).
 * - Live biomechanics tuning, JSON clip editor, 20Hz/60Hz tick toggle, slow-mo & step-tick,
 *   and a live 2D Gait Lab telemetry strip (foot contact bars, knee angles, pelvis Y wave).
 */

import { DEG2RAD, RAD2DEG, Quat, Vec3, clamp, lerp, wrapAngle } from "/engine/math.js";
import { BONE_COUNT, BONE_INDEX, Pose, computeWorldTransforms } from "/engine/skeleton.js";
import { TestTerrain } from "/engine/terrain.js";
import { CHARACTER_PROFILES, CharacterAnimationEngine, CharacterMotor } from "/engine/engine.js";
import { LADDER_METRICS, applyNeckYawCone, clampLadderPitch } from "/engine/ladder.js";
import { BUILTIN_CLIP_DEFS, buildFallenNpcWorld, computeCorpsePlacementForLooter } from "/engine/clips.js";
import { StudioRenderer } from "/renderer.js";
import { loadProjectYArmor } from "/armor_loader.js";

const glCanvas = document.getElementById("glCanvas");
const teleCanvas = document.getElementById("telemetryCanvas");
const teleCtx = teleCanvas.getContext("2d");

const terrain = new TestTerrain({ flatOnly: true });
const renderer = new StudioRenderer(glCanvas, terrain);

// Primary character (single mode) & 3-member NPC squad (squad comparison mode)
const mainEngine = new CharacterAnimationEngine({ profile: "stalker", seed: 7, tickRate: 60 });
const mainMotor = new CharacterMotor();

const squadSpecs = [
  { profile: "stalker", seed: 7, offsetX: 0.0, label: "Сталкер" },
  { profile: "heavy", seed: 19, offsetX: -1.35, label: "Тяжёлый" },
  { profile: "wounded", seed: 42, offsetX: 1.35, label: "Раненый" },
];
const squadEngines = squadSpecs.map((s) => ({
  ...s,
  engine: new CharacterAnimationEngine({ profile: s.profile, seed: s.seed, position: { x: s.offsetX, y: 0, z: 0 }, tickRate: 60 }),
  motor: new CharacterMotor({ position: { x: s.offsetX, y: 0, z: 0 } }),
}));

// Application State
const state = {
  mode: "java",            // java | ladder | treadmill | sandbox | demo | squad
  ladderSubMode: "auto",   // auto | up | hold | down (fast slide!) | down_step | manual
  ladderSpeed: 1.05,
  ladderTime: 0,
  ladderYawDeg: 0,
  ladderPitchDeg: 6,
  ladderConeClamped: false,
  ladderConeSoft: false,
  ladderRifleSlung: true,
  javaClipId: "mc_sprint",
  javaFrameFloat: 0,
  fpPitchDeg: 72,
  fpYawDeg: 0,
  fpFovDeg: 70,
  profileId: "stalker",
  skinId: "mc_test",
  slimArms: false,
  showBackpack: false,
  armorId: "none",
  armorSkinMode: "skinned", // skinned (21-bone LBS) | rigid6 (6-part rigid)
  gaitPreset: "walk",
  treadmillDir: { x: 0, z: 1 }, // Supports forward, back, strafe_l, strafe_r presets on treadmill!
  targetSpeed: 1.55,
  lookYawDeg: 0,
  lookPitchDeg: 0,
  strafeMode: false,
  crouching: false,
  looting: false,
  weaponStance: "none",     // none | low_ready | ads
  paused: false,
  timeScale: 1.0,
  tickRate: 60,
  camPreset: "threeQuarter",
  demoTime: 0,
  scrollOffset: { x: 0, z: 0 },
  overlays: {
    skeleton: false,
    xraySkeleton: false,
    ik: true,
    trails: true,
    com: false,
    ghosts: false,
  },
  keys: new Set(),
};

// Real Java CharacterAnimEngine 60Hz clip playback cache
let javaClipsData = null;
let activeJavaClip = null;
const javaPoseScratch = new Pose();
const javaPoseTailScratch = new Pose();

function isLadderViewActive() {
  return state.mode === "ladder" || (state.mode === "java" && Boolean(activeJavaClip?.ladder));
}

function buildLadderFirstPersonCam(primaryState, armor, yawDeg, pitchDeg, fovDeg) {
  const headPos = primaryState.world.worldPos[BONE_INDEX.head];
  const yawRad = yawDeg * DEG2RAD;
  const pitchRad = pitchDeg * DEG2RAD;
  const lookDownW = clamp((pitchDeg - 25) / 49, 0, 1);
  const turnSideW = clamp(Math.abs(yawDeg) / 78, 0, 1);
  const armorOvershoot = armor ? Math.max(0.06, armor.chestFrontOvershoot || 0.08) : 0.0;
  const armorLift = armor ? 0.085 : 0.0;
  const armorFwd = armor ? Math.min(0.055, armorOvershoot * 0.65) : 0.0;
  const eyeX = headPos.x + Math.sin(yawRad) * (0.048 + (armor ? 0.032 : 0.0) * turnSideW);
  const eyeY = headPos.y + 0.258 + armorLift + turnSideW * (armor ? 0.030 : 0.015);
  const eyeZ = Math.min(
    LADDER_METRICS.rungZ - (armor ? 0.36 : 0.37) + lookDownW * 0.09,
    headPos.z + 0.012 + armorFwd + lookDownW * 0.14 + Math.cos(yawRad) * 0.02
  );
  const imp = primaryState.ladderState?.camImpulse || { rollRad: 0, pitchRad: 0 };
  const backInfo = $("fpBackInfo");
  if (backInfo) backInfo.textContent = `До ступ.: ${Math.round((LADDER_METRICS.rungZ - eyeZ) * 100)} см`;
  return {
    eyePos: { x: eyeX, y: eyeY, z: eyeZ },
    yaw: yawRad,
    pitch: pitchRad + imp.pitchRad,
    roll: imp.rollRad,
    fovDeg,
  };
}

function javaClipLoopLen(clip) {
  return clip.loopLen && clip.loopLen > 0 ? clip.loopLen : clip.frames.length;
}

function evalJavaPoseAt(frames, tFloat, outPose) {
  const i0 = Math.min(Math.max(0, Math.floor(tFloat)), frames.length - 1);
  const i1 = Math.min(i0 + 1, frames.length - 1);
  const alpha = i1 > i0 ? (tFloat - i0) : 0;
  const f0 = frames[i0];
  const f1 = frames[i1];
  outPose.reset();
  const po0 = f0.po;
  const po1 = f1.po;
  outPose.posOffset[BONE_INDEX.pelvis] = {
    x: lerp(po0[0], po1[0], alpha),
    y: lerp(po0[1], po1[1], alpha),
    z: lerp(po0[2], po1[2], alpha),
  };
  const q0 = f0.q;
  const q1 = f1.q;
  for (let i = 0; i < BONE_COUNT; i++) {
    const o = i * 4;
    const qa = { x: q0[o], y: q0[o + 1], z: q0[o + 2], w: q0[o + 3] };
    if (alpha > 1e-4) {
      const qb = { x: q1[o], y: q1[o + 1], z: q1[o + 2], w: q1[o + 3] };
      outPose.rot[i] = Quat.slerp(qa, qb, alpha);
    } else {
      outPose.rot[i] = qa;
    }
  }
  return { f0, f1, alpha };
}

function buildJavaRenderState(clip, frameFloat) {
  const frames = clip.frames;
  const loopLen = javaClipLoopLen(clip);
  const wrapped = ((frameFloat % loopLen) + loopLen) % loopLen;
  const { f0: f, f1, alpha } = evalJavaPoseAt(frames, wrapped, javaPoseScratch);
  // C2-continuous 6-frame seam crossfade (uses real recorded tail frames past loopLen -> 0.00mm wrap jump!)
  const SEAM_FADE = 6.0;
  if (clip.loopLen > 0 && wrapped < SEAM_FADE && wrapped + loopLen + 1 < frames.length) {
    const u = clamp(wrapped / SEAM_FADE, 0, 1);
    const s = u * u * u * (u * (u * 6 - 15) + 10);
    evalJavaPoseAt(frames, wrapped + loopLen, javaPoseTailScratch);
    const pA = javaPoseScratch.posOffset[BONE_INDEX.pelvis];
    const pB = javaPoseTailScratch.posOffset[BONE_INDEX.pelvis];
    javaPoseScratch.posOffset[BONE_INDEX.pelvis] = {
      x: lerp(pB.x, pA.x, s),
      y: lerp(pB.y, pA.y, s),
      z: lerp(pB.z, pA.z, s),
    };
    for (let i = 0; i < BONE_COUNT; i++) {
      javaPoseScratch.rot[i] = Quat.slerp(javaPoseTailScratch.rot[i], javaPoseScratch.rot[i], s);
    }
  }
  const world = computeWorldTransforms(javaPoseScratch);
  const t = f.tel;
  const t1 = f1.tel;
  const lf0 = t.lf, lf1 = t1.lf;
  const rf0 = t.rf, rf1 = t1.rf;
  const ry = lerp(f.ry, f1.ry, alpha);
  const isLadder = Boolean(clip.ladder);
  const lh0 = f.lh, lh1 = f1.lh;
  const rh0 = f.rh, rh1 = f1.rh;
  return {
    frame: {
      by: lerp(f.by, f1.by, alpha),
      ey: lerp(f.ey, f1.ey, alpha),
      fb: lerp(f.fb, f1.fb, alpha),
      ry,
    },
    world,
    feet: {
      left: {
        currentPos: { x: lerp(lf0[0], lf1[0], alpha), y: lerp(lf0[1], lf1[1], alpha) + ry, z: lerp(lf0[2], lf1[2], alpha) },
        currentNormal: { x: 0, y: 1, z: 0 },
        planted: Boolean(t.lp),
        liftHeight: lerp(lf0[3], lf1[3], alpha),
      },
      right: {
        currentPos: { x: lerp(rf0[0], rf1[0], alpha), y: lerp(rf0[1], rf1[1], alpha) + ry, z: lerp(rf0[2], rf1[2], alpha) },
        currentNormal: { x: 0, y: 1, z: 0 },
        planted: Boolean(t.rp),
        liftHeight: lerp(rf0[3], rf1[3], alpha),
      },
    },
    hands: isLadder && lh0 && rh0 ? {
      left: {
        currentPos: { x: lerp(lh0[0], lh1[0], alpha), y: lerp(lh0[1], lh1[1], alpha), z: lerp(lh0[2], lh1[2], alpha) },
        locked: Boolean(lh0[3]),
      },
      right: {
        currentPos: { x: lerp(rh0[0], rh1[0], alpha), y: lerp(rh0[1], rh1[1], alpha), z: lerp(rh0[2], rh1[2], alpha) },
        locked: Boolean(rh0[3]),
      },
    } : null,
    isClimbing: isLadder,
    ladderState: isLadder ? {
      mode: f.lm || "hold",
      scrollY: lerp(f.sy ?? 0, f1.sy ?? (f.sy ?? 0), alpha),
      headYawDeg: lerp(f.hy ?? 0, f1.hy ?? (f.hy ?? 0), alpha),
      headPitchDeg: lerp(f.hp ?? 0, f1.hp ?? (f.hp ?? 0), alpha),
      leftElbowDeg: lerp(t.le ?? 85, t1.le ?? (t.le ?? 85), alpha),
      rightElbowDeg: lerp(t.re ?? 95, t1.re ?? (t.re ?? 95), alpha),
      camImpulse: {
        rollRad: lerp(f.cr ?? 0, f1.cr ?? (f.cr ?? 0), alpha),
        pitchRad: lerp(f.cp ?? 0, f1.cp ?? (f.cp ?? 0), alpha),
      },
    } : null,
    telemetry: {
      speed: t.spd,
      strideLength: t.str,
      cadenceSpm: t.cad,
      leftPlanted: Boolean(t.lp),
      rightPlanted: Boolean(t.rp),
      leftSlideMm: t.lsm,
      rightSlideMm: t.rsm,
      leftKneeDeg: lerp(t.lk, t1.lk, alpha),
      rightKneeDeg: lerp(t.rk, t1.rk, alpha),
      pelvisHeight: lerp(t.py, t1.py, alpha) + ry,
      crouchBlend: lerp(t.cb, t1.cb, alpha),
      sprintBlend: lerp(t.sb, t1.sb, alpha),
      flightPhase: Boolean(t.fp),
      doubleSupport: Boolean(t.ds),
      grounded: Boolean(t.g),
      landingDip: lerp(t.ld, t1.ld, alpha),
      strafeWeight: clip.id.includes("strafe") ? 1 : 0,
      backwardWeight: clip.id.includes("back") ? 1 : 0,
      backpackBounce: 0,
      backpackRoll: 0,
      comGroundPos: { x: 0, y: 0, z: 0 },
    },
    hasRifle: Boolean(f.hr),
    rifleSlung: Boolean(f.rs),
    muzzleFlash: false,
    isAds: false,
    isLooting: false,
    lootWeight: 0,
    tacSprintWeight: Number.isFinite(f.tsw) ? lerp(f.tsw, f1.tsw ?? f.tsw, alpha) : ((f.hr && t.sb > 0.5) ? t.sb : 0),
    events: [],
  };
}

async function initJavaClips() {
  const statusEl = $("javaClipsStatus");
  const grid = $("javaClipBtns");
  try {
    const resp = await fetch(`/java_clips.json?t=${Date.now()}`);
    if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
    javaClipsData = await resp.json();
    grid.innerHTML = javaClipsData.clips
      .map((c) => `<button data-jclip="${c.id}">${c.label.replace(/^MC /, "")}</button>`)
      .join("");
    grid.querySelectorAll("button").forEach((btn) => {
      btn.addEventListener("click", () => {
        if (state.mode !== "java") setMode("java");
        selectJavaClip(btn.dataset.jclip);
      });
    });
    selectJavaClip(state.javaClipId);
    statusEl.textContent = `Загружено ${javaClipsData.clips.length} реальных 60 Hz клипов из Java-движка мода!`;
  } catch (err) {
    statusEl.textContent = `java_clips.json не найден (${err.message}). Выполните exportAnimStudioJavaClips.`;
    if (state.mode === "java") setMode("treadmill");
  }
}

function selectJavaClip(clipId) {
  if (!javaClipsData) return;
  const found = javaClipsData.clips.find((c) => c.id === clipId) || javaClipsData.clips[0];
  if (!found) return;
  const wasLadder = Boolean(activeJavaClip?.ladder);
  state.javaClipId = found.id;
  activeJavaClip = found;
  state.javaFrameFloat = 0;
  trails.left = [];
  trails.right = [];
  history.length = 0;
  document.querySelectorAll("#javaClipBtns button").forEach((b) => {
    b.classList.toggle("active", b.dataset.jclip === found.id);
  });
  if (state.mode === "java") {
    hudModeLabel.textContent = `JAVA (60 Hz): ${found.label.replace(/^MC /, "").toUpperCase()}`;
    const isLadderNow = Boolean(found.ladder);
    configureBodycamBarForMode(isLadderNow ? "ladder" : "java");
    if (isLadderNow !== wasLadder) {
      if (isLadderNow) {
        setLadderYaw(0);
        setLadderPitch(6);
      } else if (state.camPreset === "firstPerson") {
        setFpPitch(72);
      }
      applyCameraPreset(state.camPreset);
    }
    if (isLadderNow && found.suggestArmor && found.suggestArmor !== "none" && armorCatalog.length > 0) {
      selectArmor(found.suggestArmor);
    }
  }
}

// Armor catalog & GPU cache
let armorCatalog = [];
const armorCache = new Map();
let activeArmor = null;

// Foot 3D trail buffers & onion-skin ghost snapshots
const trails = { left: [], right: [] };
const ghosts = [];
let ghostTimer = 0;

// Telemetry rolling history for 2D gait strip
const HIST_LEN = 180;
const history = [];

// UI References
const $ = (id) => document.getElementById(id);
const speedSlider = $("speedSlider");
const speedValue = $("speedValue");
const lookYawSlider = $("lookYawSlider");
const lookYawValue = $("lookYawValue");
const lookPitchSlider = $("lookPitchSlider");
const lookPitchValue = $("lookPitchValue");
const chkStrafe = $("chkStrafe");
const profileDesc = $("profileDesc");
const armorSelect = $("armorSelect");
const skinSelect = $("skinSelect");
const armorStatus = $("armorStatus");
const hudModeLabel = $("hudModeLabel");
const controlsHint = $("controlsHint");
const eventLog = $("eventLog");

async function initArmorCatalog() {
  try {
    const resp = await fetch("/api/armors");
    if (!resp.ok) return;
    armorCatalog = await resp.json();
    armorSelect.innerHTML = `<option value="none">Без брони (Minecraft-скин)</option>` + armorCatalog
      .map((a) => `<option value="${a.id}">${a.name} (${a.suitClass})</option>`)
      .join("");
  } catch (err) {
    armorStatus.textContent = `Каталог брони недоступен: ${err.message}`;
  }
}

async function selectArmor(armorId) {
  state.armorId = armorId;
  armorSelect.value = armorId;
  document.querySelectorAll("#quickArmorBtns button").forEach((b) => {
    b.classList.toggle("active", b.dataset.armor === armorId);
  });

  if (armorId === "none") {
    activeArmor = null;
    armorStatus.textContent = "Модель: кубический Minecraft-персонаж (64×64)";
    return;
  }

  const entry = armorCatalog.find((a) => a.id === armorId);
  if (!entry) {
    armorStatus.textContent = `Броня "${armorId}" не найдена в ресурсах мода.`;
    return;
  }

  if (armorCache.has(armorId)) {
    activeArmor = armorCache.get(armorId);
    armorStatus.textContent = `Броня: ${entry.name} (${entry.source}, ${Math.round(activeArmor.vertexCount / 3)} треуг.)`;
    return;
  }

  armorStatus.textContent = `Загружаю ${entry.name} (${entry.source})...`;
  try {
    const loaded = await loadProjectYArmor(renderer.gl, entry);
    armorCache.set(armorId, loaded);
    if (state.armorId === armorId) {
      activeArmor = loaded;
      armorStatus.textContent = `Броня: ${entry.name} (${entry.source}, ${Math.round(loaded.vertexCount / 3)} треуг.)`;
    }
  } catch (err) {
    armorStatus.textContent = `Ошибка загрузки ${entry.name}: ${err.message}`;
  }
}

function updateProfileUI() {
  const p = mainEngine.locomotion.profile;
  profileDesc.textContent = p.description || "";
  $("paramMass").value = p.massInertia;
  $("paramMassVal").textContent = `${p.massInertia.toFixed(2)}×`;
  $("paramStride").value = p.strideScale;
  $("paramStrideVal").textContent = `${p.strideScale.toFixed(2)}×`;
  $("paramLean").value = p.spineLeanScale;
  $("paramLeanVal").textContent = `${p.spineLeanScale.toFixed(2)}×`;
  $("paramArms").value = p.armSwingScale;
  $("paramArmsVal").textContent = `${p.armSwingScale.toFixed(2)}×`;
  $("paramAsym").value = p.asymmetry;
  $("paramAsymVal").textContent = `${Math.round(p.asymmetry * 100)}%`;
}

// Sandbox interactive fallen NPC corpse located on the flat concrete apron near spawn
const SANDBOX_CORPSE = { pos: { x: 1.9, y: 0, z: -1.45 }, yaw: 1.25 };

function setLooting(active) {
  const next = Boolean(active);
  if (next && state.mode === "demo") {
    setMode("treadmill");
  }
  state.looting = next;
  $("btnLootNpc").classList.toggle("active", next);

  if (next) {
    state.crouching = false;
    if (state.mode === "treadmill" || state.mode === "squad") {
      state.targetSpeed = 0;
      speedSlider.value = "0.00";
      speedValue.textContent = "0.00 м/с";
      document.querySelectorAll("#gaitPresets button").forEach((b) => b.classList.remove("active"));
    } else if (state.mode === "sandbox") {
      // If standing near the fallen NPC on the test course, turn cleanly toward its chest!
      const dx = SANDBOX_CORPSE.pos.x - mainMotor.pos.x;
      const dz = SANDBOX_CORPSE.pos.z - mainMotor.pos.z;
      if (Math.hypot(dx, dz) < 2.8) {
        state.lookYawDeg = Math.round(Math.atan2(dx, dz) * RAD2DEG);
        lookYawSlider.value = String(state.lookYawDeg);
        lookYawValue.textContent = `${state.lookYawDeg}°`;
      }
    }
  }
}

function applyGaitPreset(preset) {
  if (state.looting) setLooting(false);
  state.gaitPreset = preset;
  const p = mainEngine.locomotion.profile;
  state.crouching = preset === "crouch" || preset === "crouch_idle";

  const dirs = {
    back: { x: 0, z: -1 },
    strafe_l: { x: 1, z: 0 },
    strafe_r: { x: -1, z: 0 },
  };
  state.treadmillDir = dirs[preset] || { x: 0, z: 1 };

  // Strafe & backpedal presets automatically enable strafeMode so torso keeps facing forward!
  if (preset === "back" || preset === "strafe_l" || preset === "strafe_r") {
    state.strafeMode = true;
    chkStrafe.checked = true;
  } else if (state.weaponStance !== "ads") {
    state.strafeMode = false;
    chkStrafe.checked = false;
  }

  const speeds = {
    idle: 0,
    crouch_idle: 0,
    crouch: p.crouchSpeed,
    walk: p.walkSpeed,
    back: p.walkSpeed * 0.82,
    strafe_l: p.walkSpeed * 0.90,
    strafe_r: p.walkSpeed * 0.90,
    jog: p.jogSpeed,
    sprint: p.sprintSpeed,
  };
  state.targetSpeed = speeds[preset] ?? p.walkSpeed;
  speedSlider.value = state.targetSpeed.toFixed(2);
  speedValue.textContent = `${state.targetSpeed.toFixed(2)} м/с`;

  for (const btn of document.querySelectorAll("#gaitPresets button")) {
    btn.classList.toggle("active", btn.dataset.gait === preset);
  }
}

function setWeaponStance(stance) {
  state.weaponStance = stance;
  document.querySelectorAll("#weaponStanceBtns button").forEach((b) => {
    b.classList.toggle("active", b.dataset.stance === stance);
  });
  const clip = stance === "none" ? null : stance;
  mainEngine.setPostureClip(clip);
  for (const s of squadEngines) s.engine.setPostureClip(clip);

  // ADS automatically enables tactical strafing and caps treadmill speed to combat walk
  if (stance === "ads") {
    state.strafeMode = true;
    chkStrafe.checked = true;
    if (state.targetSpeed > mainEngine.locomotion.profile.walkSpeed * 1.15) {
      applyGaitPreset("walk");
    }
  }
}

function triggerJumpAll() {
  if (state.looting) setLooting(false);
  if (state.mode === "squad") {
    for (const s of squadEngines) s.motor.jump();
  } else {
    mainMotor.jump();
  }
}

function triggerFireAll() {
  if (state.weaponStance === "none") {
    setWeaponStance("low_ready");
  }
  mainEngine.triggerRecoil(1.0);
  for (const s of squadEngines) s.engine.triggerRecoil(1.0);
}

function applyCameraPreset(preset) {
  state.camPreset = preset;
  const ladderActive = isLadderViewActive();
  for (const btn of document.querySelectorAll("#camPresets button")) {
    btn.classList.toggle("active", btn.dataset.cam === preset);
  }
  const bodycamBar = $("bodycamBar");
  if (bodycamBar) {
    bodycamBar.classList.toggle("hidden", preset !== "firstPerson");
  }
  const fpYawRow = $("fpYawRow");
  if (fpYawRow) {
    fpYawRow.classList.toggle("hidden", !ladderActive);
  }
  const btnLadderFp = $("btnLadderBodycam");
  if (btnLadderFp) {
    btnLadderFp.classList.toggle("active", preset === "firstPerson");
    btnLadderFp.textContent = preset === "firstPerson"
      ? "Вернуться в 3-е лицо (3/4)"
      : "1-е лицо на лестнице (тест конуса ±78°)";
  }
  if (controlsHint) {
    controlsHint.classList.toggle("hidden", preset === "firstPerson" && !ladderActive);
  }
  if (preset === "firstPerson") {
    if (ladderActive) {
      setLadderYaw(state.ladderYawDeg);
      setFpPitch(state.ladderPitchDeg);
    } else {
      state.fpYawDeg = 0;
    }
    return;
  }
  const distScale = state.mode === "squad" ? 1.45 : state.mode === "sandbox" ? 1.52 : ladderActive ? 0.96 : 1.0;
  if (preset === "threeQuarter") {
    renderer.camYaw = ladderActive ? 2.42 : 0.62;
    renderer.camPitch = state.mode === "sandbox" ? 0.34 : ladderActive ? 0.16 : 0.24;
    renderer.camDist = 3.45 * distScale;
  } else if (preset === "side") {
    renderer.camYaw = Math.PI * 0.5; renderer.camPitch = 0.12; renderer.camDist = 3.35 * distScale;
  } else if (preset === "front") {
    renderer.camYaw = ladderActive ? Math.PI - 0.12 : 0.04;
    renderer.camPitch = 0.14; renderer.camDist = 3.0 * distScale;
  } else if (preset === "back") {
    renderer.camYaw = ladderActive ? Math.PI : Math.PI - 0.06;
    renderer.camPitch = 0.16; renderer.camDist = 3.1 * distScale;
  } else if (preset === "chase") {
    renderer.camPitch = 0.22; renderer.camDist = 3.4;
  }
}

function configureBodycamBarForMode(mode) {
  const presetsWrap = $("fpPitchPresets");
  const slider = $("fpPitchSlider");
  const isLadder = mode === "ladder";
  if (slider) {
    slider.min = isLadder ? String(LADDER_METRICS.camPitchMinDeg) : "-25";
    slider.max = isLadder ? String(LADDER_METRICS.camPitchMaxDeg) : "88";
  }
  if (presetsWrap) {
    const vals = isLadder ? [-60, 0, 45, 74] : [0, 45, 72, 88];
    const labels = isLadder ? ["-60°↑", "0°", "+45°", "+74°↓"] : ["0°", "45°", "72°", "88°"];
    presetsWrap.innerHTML = vals.map((v, i) => `<button data-pitch="${v}">${labels[i]}</button>`).join("");
    presetsWrap.querySelectorAll("button").forEach((btn) => {
      btn.addEventListener("click", () => setFpPitch(Number(btn.dataset.pitch)));
    });
  }
}

function setLadderYaw(deg, clamped = false, inSoft = false) {
  const c = clamp(deg, -LADDER_METRICS.camYawMaxDeg, LADDER_METRICS.camYawMaxDeg);
  state.ladderYawDeg = c;
  state.fpYawDeg = c;
  state.ladderConeClamped = clamped;
  state.ladderConeSoft = inSoft || Math.abs(c) > LADDER_METRICS.camYawSoftDeg;
  const sl = $("ladderYawSlider");
  const val = $("ladderYawVal");
  if (sl) sl.value = String(Math.round(c));
  if (val) val.textContent = `${Math.round(c)}°`;
  updateLadderConeUI();
}

function setLadderPitch(deg) {
  const c = clampLadderPitch(deg);
  state.ladderPitchDeg = c;
  const sl = $("ladderPitchSlider");
  const val = $("ladderPitchVal");
  if (sl) sl.value = String(Math.round(c));
  if (val) val.textContent = `${Math.round(c)}°`;
  if (isLadderViewActive()) {
    state.fpPitchDeg = Math.round(c);
    if (fpPitchSlider) fpPitchSlider.value = String(state.fpPitchDeg);
    if (fpPitchVal) fpPitchVal.textContent = `${state.fpPitchDeg}°`;
    document.querySelectorAll("#fpPitchPresets button").forEach((b) => {
      b.classList.toggle("active", Number(b.dataset.pitch) === state.fpPitchDeg);
    });
  }
}

function updateLadderConeUI() {
  const statusEl = $("ladderConeStatus");
  const fpYawVal = $("fpYawVal");
  const y = Math.round(state.ladderYawDeg);
  const absY = Math.abs(y);
  const maxD = LADDER_METRICS.camYawMaxDeg;
  const softD = LADDER_METRICS.camYawSoftDeg;
  if (fpYawVal) {
    fpYawVal.textContent = `${y > 0 ? "+" : ""}${y}° / ±${maxD}°`;
    fpYawVal.className = absY >= maxD - 1 ? "mono cone-warn" : absY > softD ? "mono cone-soft" : "mono";
  }
  if (!statusEl) return;
  if (absY >= maxD - 1) {
    statusEl.className = "cone-status clamped";
    statusEl.textContent = `УПОР ШЕИ: ${y > 0 ? "+" : ""}${y}° / ±${maxD}° (360° заблокировано)`;
  } else if (absY > softD) {
    statusEl.className = "cone-status soft";
    statusEl.textContent = `Мягкое сопротивление шеи: ${y > 0 ? "+" : ""}${y}° (58°→78°)`;
  } else {
    statusEl.className = "cone-status";
    statusEl.textContent = `Конус шеи: свободно (${y > 0 ? "+" : ""}${y}° / ±${maxD}°)`;
  }
}

function setLadderSubMode(subMode) {
  state.ladderSubMode = subMode;
  state.ladderTime = 0;
  document.querySelectorAll("#ladderSubModeBtns button").forEach((b) => {
    b.classList.toggle("active", b.dataset.lmode === subMode);
  });
}

function setMode(mode) {
  state.mode = mode;
  for (const btn of document.querySelectorAll("#modeTabs button")) {
    btn.classList.toggle("active", btn.dataset.mode === mode);
  }
  terrain.flatOnly = mode !== "sandbox";
  trails.left = [];
  trails.right = [];
  ghosts.length = 0;
  state.scrollOffset = { x: 0, z: 0 };

  const javaCard = $("javaClipsCard");
  if (javaCard) javaCard.classList.toggle("hidden", mode !== "java");
  const ladderCard = $("ladderCard");
  if (ladderCard) ladderCard.classList.toggle("hidden", mode !== "ladder");
  document.querySelectorAll(".js-only-card").forEach((el) => {
    const hideInJava = mode === "java";
    const hideInLadder = mode === "ladder" && el.classList.contains("ground-only-card");
    el.classList.toggle("hidden", hideInJava || hideInLadder);
  });
  configureBodycamBarForMode(isLadderViewActive() ? "ladder" : mode);

  if (mode === "java") {
    hudModeLabel.textContent = activeJavaClip
      ? `JAVA (60 Hz): ${activeJavaClip.label.replace(/^MC /, "").toUpperCase()}`
      : "JAVA (60 Hz)";
    controlsHint.textContent = "Прямые позы реального Java CharacterAnimEngine (100% как в игре) · Переключайте 1-е лицо (Bodycam) / Спереди / Сбоку / Сзади";
  } else if (mode === "ladder") {
    hudModeLabel.textContent = "ЛЕСТНИЦА (22 КОСТИ · 4-IK · КОНУС ШЕИ ±78°)";
    controlsHint.textContent = "ЛКМ — крутить камеру (в 1-м лице конус ±78°) · WASD: W — подъём, S — скольжение вниз, Shift — торможение, Ctrl+S — шаг вниз";
    state.ladderTime = 0;
    mainMotor.reset({ x: 0, y: 0, z: 0 }, 0);
    mainEngine.reset({ x: 0, y: 0, z: 0 }, 0, terrain);
    mainEngine.climbBlend.reset(1.0);
    mainEngine.setPostureClip(state.ladderRifleSlung ? "low_ready" : null);
    setLadderYaw(state.ladderYawDeg);
    setLadderPitch(state.ladderPitchDeg);
  } else if (mode === "sandbox") {
    hudModeLabel.textContent = "ПОЛИГОН (WASD + SHIFT + CTRL + SPACE + G)";
    controlsHint.textContent = "WASD — движение · Shift — спринт · Ctrl — присед · Space — прыжок · G — обыск НПС · F — выстрел · Q/E — взгляд";
    mainMotor.reset({ x: 0, y: 0, z: 0 }, 0);
    mainEngine.reset({ x: 0, y: 0, z: 0 }, 0, terrain);
  } else if (mode === "demo") {
    hudModeLabel.textContent = "АВТО ДЕМО-ЦИКЛ";
    controlsHint.textContent = "Стойка → Ходьба → Стрейф/ADS → Назад → Спринт/Прыжок → Присед → Поворот → Обыск НПС";
    state.demoTime = 0;
    state.looting = false;
    $("btnLootNpc").classList.remove("active");
    mainMotor.reset({ x: 0, y: 0, z: 0 }, 0);
    mainEngine.reset({ x: 0, y: 0, z: 0 }, 0, terrain);
  } else if (mode === "squad") {
    hudModeLabel.textContent = "СРАВНЕНИЕ ОТРЯДА NPC (×3)";
    controlsHint.textContent = "Слева направо: Тяжёлый / Экзоскелет · Сталкер (норма) · Раненый (хромота) — G: обыск НПС, Space: прыжок, F: выстрел";
    for (const s of squadEngines) {
      s.motor.reset({ x: s.offsetX, y: 0, z: 0 }, 0);
      s.engine.reset({ x: s.offsetX, y: 0, z: 0 }, 0, terrain);
      if (state.weaponStance !== "none") s.engine.setPostureClip(state.weaponStance);
    }
  } else {
    hudModeLabel.textContent = "БЕГОВАЯ ДОРОЖКА";
    controlsHint.textContent = "Сетка движется точно со скоростью персонажа (0% скольжения). G — обыск НПС · Space — прыжок · F — выстрел · P — пауза";
    mainMotor.reset({ x: 0, y: 0, z: 0 }, 0);
    mainEngine.reset({ x: 0, y: 0, z: 0 }, 0, terrain);
  }

  if (state.weaponStance !== "none" && mode !== "squad" && mode !== "ladder") {
    mainEngine.setPostureClip(state.weaponStance);
  } else if (mode !== "ladder" && mode !== "squad" && state.weaponStance === "none") {
    mainEngine.setPostureClip(null);
  }
  applyCameraPreset(state.camPreset);
}

// Wire Ladder Studio Controls
document.querySelectorAll("#ladderSubModeBtns button").forEach((btn) => {
  btn.addEventListener("click", () => setLadderSubMode(btn.dataset.lmode));
});
$("btnLadderBodycam")?.addEventListener("click", () => {
  applyCameraPreset(state.camPreset === "firstPerson" ? "threeQuarter" : "firstPerson");
});
$("ladderSpeedSlider")?.addEventListener("input", (e) => {
  state.ladderSpeed = Number(e.target.value);
  $("ladderSpeedVal").textContent = `${state.ladderSpeed.toFixed(2)} м/с`;
});
$("ladderYawSlider")?.addEventListener("input", (e) => {
  if (state.ladderSubMode === "auto") setLadderSubMode("up");
  setLadderYaw(Number(e.target.value));
});
$("ladderPitchSlider")?.addEventListener("input", (e) => {
  if (state.ladderSubMode === "auto") setLadderSubMode("up");
  setLadderPitch(Number(e.target.value));
});
$("chkLadderRifle")?.addEventListener("change", (e) => {
  state.ladderRifleSlung = e.target.checked;
  if (state.mode === "ladder") {
    mainEngine.setPostureClip(state.ladderRifleSlung ? "low_ready" : null);
  }
});

// Wire UI Controls
document.querySelectorAll("#modeTabs button").forEach((btn) => {
  btn.addEventListener("click", () => setMode(btn.dataset.mode));
});

document.querySelectorAll("#gaitPresets button").forEach((btn) => {
  btn.addEventListener("click", () => {
    if (state.mode === "sandbox" || state.mode === "demo") setMode("treadmill");
    applyGaitPreset(btn.dataset.gait);
  });
});

speedSlider.addEventListener("input", () => {
  if (state.mode === "demo") setMode("treadmill");
  state.targetSpeed = Number(speedSlider.value);
  if (state.targetSpeed > 0.05 && state.looting) setLooting(false);
  speedValue.textContent = `${state.targetSpeed.toFixed(2)} м/с`;
  document.querySelectorAll("#gaitPresets button").forEach((b) => b.classList.remove("active"));
});

lookYawSlider.addEventListener("input", () => {
  state.lookYawDeg = Number(lookYawSlider.value);
  lookYawValue.textContent = `${state.lookYawDeg}°`;
});

lookPitchSlider.addEventListener("input", () => {
  state.lookPitchDeg = Number(lookPitchSlider.value);
  lookPitchValue.textContent = `${state.lookPitchDeg}°`;
});

chkStrafe.addEventListener("change", () => {
  state.strafeMode = chkStrafe.checked;
});

document.querySelectorAll("#profileButtons button").forEach((btn) => {
  btn.addEventListener("click", () => {
    state.profileId = btn.dataset.profile;
    document.querySelectorAll("#profileButtons button").forEach((b) => b.classList.toggle("active", b === btn));
    mainEngine.setProfile(state.profileId);
    // Sync matching Minecraft skin unless user selected Steve or uploaded a custom PNG
    if (state.skinId !== "steve" && state.skinId !== "custom") {
      state.skinId = state.profileId;
      skinSelect.value = state.skinId;
    }
    updateProfileUI();
    applyGaitPreset(state.gaitPreset);
  });
});

// Armor & Minecraft Skin controls
document.querySelectorAll("#quickArmorBtns button").forEach((btn) => {
  btn.addEventListener("click", () => selectArmor(btn.dataset.armor));
});
armorSelect.addEventListener("change", () => selectArmor(armorSelect.value));
document.querySelectorAll("#armorSkinModeBtns button").forEach((btn) => {
  btn.addEventListener("click", () => {
    state.armorSkinMode = btn.dataset.skinmode;
    document.querySelectorAll("#armorSkinModeBtns button").forEach((b) => b.classList.toggle("active", b === btn));
  });
});
skinSelect.addEventListener("change", () => {
  state.skinId = skinSelect.value;
});
$("chkSlimArms").addEventListener("change", (e) => {
  state.slimArms = e.target.checked;
});
$("chkBackpack").addEventListener("change", (e) => {
  state.showBackpack = e.target.checked;
});
$("skinFileInput").addEventListener("change", (e) => {
  const file = e.target.files?.[0];
  if (!file) return;
  const reader = new FileReader();
  reader.onload = () => {
    const img = new Image();
    img.onload = () => {
      renderer.setCustomSkinImage(img);
      state.skinId = "custom";
      if (!skinSelect.querySelector('option[value="custom"]')) {
        const opt = document.createElement("option");
        opt.value = "custom";
        opt.textContent = `Скин: ${file.name}`;
        skinSelect.appendChild(opt);
      } else {
        skinSelect.querySelector('option[value="custom"]').textContent = `Скин: ${file.name}`;
      }
      skinSelect.value = "custom";
    };
    img.src = reader.result;
  };
  reader.readAsDataURL(file);
});

document.querySelectorAll("#weaponStanceBtns button").forEach((btn) => {
  btn.addEventListener("click", () => setWeaponStance(btn.dataset.stance));
});
$("btnJump").addEventListener("click", triggerJumpAll);
$("btnFireRecoil").addEventListener("click", triggerFireAll);
$("btnLootNpc").addEventListener("click", () => setLooting(!state.looting));

document.querySelectorAll("#actionClipBtns button").forEach((btn) => {
  btn.addEventListener("click", () => {
    const id = btn.dataset.clip;
    mainEngine.playActionClip(id);
    for (const s of squadEngines) s.engine.playActionClip(id);
  });
});

// Biomechanics live sliders
const bindParam = (sliderId, valId, key, fmt) => {
  const el = $(sliderId);
  el.addEventListener("input", () => {
    const v = Number(el.value);
    $(valId).textContent = fmt(v);
    mainEngine.locomotion.updateProfileParam(key, v);
  });
};
bindParam("paramMass", "paramMassVal", "massInertia", (v) => `${v.toFixed(2)}×`);
bindParam("paramStride", "paramStrideVal", "strideScale", (v) => `${v.toFixed(2)}×`);
bindParam("paramLean", "paramLeanVal", "spineLeanScale", (v) => `${v.toFixed(2)}×`);
bindParam("paramArms", "paramArmsVal", "armSwingScale", (v) => `${v.toFixed(2)}×`);
bindParam("paramAsym", "paramAsymVal", "asymmetry", (v) => `${Math.round(v * 100)}%`);

// Visual overlays
const bindOverlay = (id, key) => {
  const el = $(id);
  el.addEventListener("change", () => {
    state.overlays[key] = el.checked;
    if (key === "trails" && !el.checked) { trails.left = []; trails.right = []; }
    if (key === "ghosts" && !el.checked) ghosts.length = 0;
  });
};
bindOverlay("ovSkeleton", "skeleton");
bindOverlay("ovXray", "xraySkeleton");
bindOverlay("ovIK", "ik");
bindOverlay("ovTrails", "trails");
bindOverlay("ovCom", "com");
bindOverlay("ovGhosts", "ghosts");

// Tick rate toggle (60Hz vs 20Hz Minecraft)
document.querySelectorAll("#tickRateBtns button").forEach((btn) => {
  btn.addEventListener("click", () => {
    state.tickRate = Number(btn.dataset.hz);
    document.querySelectorAll("#tickRateBtns button").forEach((b) => b.classList.toggle("active", b === btn));
    mainEngine.setTickRate(state.tickRate);
    for (const s of squadEngines) s.engine.setTickRate(state.tickRate);
  });
});

// Camera presets & Bodycam 1P controls
document.querySelectorAll("#camPresets button").forEach((btn) => {
  btn.addEventListener("click", () => applyCameraPreset(btn.dataset.cam));
});

const fpPitchSlider = $("fpPitchSlider");
const fpPitchVal = $("fpPitchVal");
function setFpPitch(deg) {
  if (isLadderViewActive()) {
    setLadderPitch(deg);
    return;
  }
  state.fpPitchDeg = clamp(Math.round(deg), -25, 88);
  if (fpPitchSlider) fpPitchSlider.value = String(state.fpPitchDeg);
  if (fpPitchVal) fpPitchVal.textContent = `${state.fpPitchDeg}°`;
  document.querySelectorAll("#fpPitchPresets button").forEach((b) => {
    b.classList.toggle("active", Number(b.dataset.pitch) === state.fpPitchDeg);
  });
}
if (fpPitchSlider) {
  fpPitchSlider.addEventListener("input", () => setFpPitch(Number(fpPitchSlider.value)));
}
document.querySelectorAll("#fpPitchPresets button").forEach((btn) => {
  btn.addEventListener("click", () => setFpPitch(Number(btn.dataset.pitch)));
});
document.querySelectorAll("#fpFovBtns button").forEach((btn) => {
  btn.addEventListener("click", () => {
    state.fpFovDeg = Number(btn.dataset.fov);
    document.querySelectorAll("#fpFovBtns button").forEach((b) => b.classList.toggle("active", b === btn));
  });
});

// Playback & time scale
const btnPlayPause = $("btnPlayPause");
function togglePause() {
  state.paused = !state.paused;
  btnPlayPause.textContent = state.paused ? "Продолжить" : "Пауза";
}
btnPlayPause.addEventListener("click", togglePause);
$("btnStepTick").addEventListener("click", () => {
  if (!state.paused) togglePause();
  stepSimulation(1 / state.tickRate, true);
});
document.querySelectorAll("#timeScaleBtns button").forEach((btn) => {
  btn.addEventListener("click", () => {
    state.timeScale = Number(btn.dataset.scale);
    document.querySelectorAll("#timeScaleBtns button").forEach((b) => b.classList.toggle("active", b === btn));
  });
});

$("btnReset").addEventListener("click", () => {
  state.lookYawDeg = 0;
  state.lookPitchDeg = 0;
  lookYawSlider.value = "0"; lookYawValue.textContent = "0°";
  lookPitchSlider.value = "0"; lookPitchValue.textContent = "0°";
  setMode(state.mode);
});

// JSON Clip Editor Drawer
const clipEditorDrawer = $("clipEditorDrawer");
const clipSelect = $("clipSelect");
const clipJsonArea = $("clipJsonArea");
const clipEditorStatus = $("clipEditorStatus");

function loadClipIntoEditor(id) {
  const compiled = mainEngine.clipLibrary.get(id);
  const src = compiled ? compiled.source : BUILTIN_CLIP_DEFS[id];
  clipJsonArea.value = JSON.stringify(src, null, 2);
  clipEditorStatus.className = "editor-status";
  clipEditorStatus.textContent = `Загружен клип "${id}" (${src.duration} с, ${src.loop ? "цикл" : "одноразовый"}).`;
}

$("btnClipEditor").addEventListener("click", () => {
  clipEditorDrawer.classList.toggle("hidden");
  if (!clipEditorDrawer.classList.contains("hidden")) {
    loadClipIntoEditor(clipSelect.value);
  }
});
$("btnCloseEditor").addEventListener("click", () => clipEditorDrawer.classList.add("hidden"));
clipSelect.addEventListener("change", () => loadClipIntoEditor(clipSelect.value));

$("btnApplyClip").addEventListener("click", () => {
  try {
    const parsed = JSON.parse(clipJsonArea.value);
    const compiled = mainEngine.registerClip(parsed);
    for (const s of squadEngines) s.engine.registerClip(parsed);
    if (compiled.id === "loot_corpse") {
      mainEngine.lootLayer = null;
      for (const s of squadEngines) s.engine.lootLayer = null;
      setLooting(true);
    } else if (compiled.loop) {
      state.weaponStance = compiled.id;
      document.querySelectorAll("#weaponStanceBtns button").forEach((b) => {
        b.classList.toggle("active", b.dataset.stance === compiled.id);
      });
      mainEngine.setPostureClip(compiled.id);
      for (const s of squadEngines) s.engine.setPostureClip(compiled.id);
    } else {
      mainEngine.playActionClip(compiled.id);
      for (const s of squadEngines) s.engine.playActionClip(compiled.id);
    }
    clipEditorStatus.className = "editor-status ok";
    clipEditorStatus.textContent = `Применено: "${compiled.id}" (${compiled.tracks.length} костей).`;
  } catch (err) {
    clipEditorStatus.className = "editor-status err";
    clipEditorStatus.textContent = `Ошибка JSON: ${err.message}`;
  }
});

// Mouse Orbit / Zoom on 3D Canvas
let dragging = false;
let lastMouseX = 0;
let lastMouseY = 0;
glCanvas.addEventListener("pointerdown", (e) => {
  dragging = true;
  lastMouseX = e.clientX;
  lastMouseY = e.clientY;
  glCanvas.setPointerCapture(e.pointerId);
});
glCanvas.addEventListener("pointermove", (e) => {
  if (!dragging) return;
  const dx = e.clientX - lastMouseX;
  const dy = e.clientY - lastMouseY;
  lastMouseX = e.clientX;
  lastMouseY = e.clientY;
  if (state.camPreset === "firstPerson") {
    if (isLadderViewActive()) {
      const res = applyNeckYawCone(state.fpYawDeg, -dx * 0.28);
      setLadderYaw(res.yawDeg, res.clamped, res.inSoftZone);
      setFpPitch(state.fpPitchDeg + dy * 0.28);
    } else {
      state.fpYawDeg = clamp(state.fpYawDeg - dx * 0.25, -70, 70);
      setFpPitch(state.fpPitchDeg + dy * 0.28);
    }
  } else {
    renderer.camYaw = wrapAngle(renderer.camYaw - dx * 0.008);
    renderer.camPitch = clamp(renderer.camPitch + dy * 0.006, -0.22, 1.25);
  }
});
glCanvas.addEventListener("pointerup", () => { dragging = false; });
glCanvas.addEventListener("wheel", (e) => {
  e.preventDefault();
  renderer.camDist = clamp(renderer.camDist * (1 + e.deltaY * 0.001), 1.4, 9.5);
}, { passive: false });
glCanvas.addEventListener("contextmenu", (e) => e.preventDefault());

// Keyboard controls (WASD, Shift, Ctrl, Space = Jump, F = Fire Recoil, Q/E = Look, P = Pause)
window.addEventListener("keydown", (e) => {
  if (document.activeElement === clipJsonArea) return;
  if (e.code === "Space") {
    e.preventDefault();
    triggerJumpAll();
    return;
  }
  if (e.code === "KeyF") {
    e.preventDefault();
    triggerFireAll();
    return;
  }
  if (e.code === "KeyG") {
    e.preventDefault();
    setLooting(!state.looting);
    return;
  }
  if (e.code === "KeyP") {
    e.preventDefault();
    togglePause();
    return;
  }
  state.keys.add(e.code);
});
window.addEventListener("keyup", (e) => {
  state.keys.delete(e.code);
});

/** Automated showcase cycle demonstrating full Stage 1 + NPC looting repertoire. */
function computeDemoCommand(t) {
  const cycle = t % 26.8;
  const p = mainEngine.locomotion.profile;
  if (cycle < 2.2) {
    return { phase: 0, label: "ДЕМО: СТОЙКА И ДЫХАНИЕ", speed: 0, dir: { x: 0, z: 1 }, lookYaw: Math.sin(cycle * 1.1) * 0.35, crouching: false, strafe: false, looting: false };
  }
  if (cycle < 5.5) {
    return { phase: 1, label: "ДЕМО: ХОДЬБА", speed: p.walkSpeed, dir: { x: 0, z: 1 }, lookYaw: 0, crouching: false, strafe: false, looting: false };
  }
  if (cycle < 8.8) {
    return { phase: 2, label: "ДЕМО: СТРЕЙФ ВЛЕВО + ПРИЦЕЛ", speed: p.walkSpeed * 0.88, dir: { x: 1, z: 0 }, lookYaw: 0, crouching: false, strafe: true, looting: false };
  }
  if (cycle < 11.4) {
    return { phase: 3, label: "ДЕМО: ХОДЬБА НАЗАД", speed: p.walkSpeed * 0.82, dir: { x: 0, z: -1 }, lookYaw: 0, crouching: false, strafe: true, looting: false };
  }
  if (cycle < 15.0) {
    return { phase: 4, label: "ДЕМО: СПРИНТ + ПРЫЖОК", speed: p.sprintSpeed, dir: { x: 0, z: 1 }, lookYaw: 0, crouching: false, strafe: false, looting: false, jumpAt: 13.0 };
  }
  if (cycle < 18.2) {
    return { phase: 5, label: "ДЕМО: ТАКТИЧЕСКИЙ ПРИСЕД", speed: p.crouchSpeed, dir: { x: 0, z: 1 }, lookYaw: 0, crouching: true, strafe: false, looting: false };
  }
  if (cycle < 21.8) {
    return { phase: 6, label: "ДЕМО: ПЕРЕСТУПАЮЩИЙ ПОВОРОТ", speed: 0, dir: { x: 0, z: 1 }, lookYaw: 1.55, crouching: false, strafe: false, looting: false };
  }
  return { phase: 7, label: "ДЕМО: ОБЫСК ПАВШЕГО НПС (ЛУТ)", speed: 0, dir: { x: 0, z: 1 }, lookYaw: 0, crouching: false, strafe: false, looting: true };
}

function computeLadderDemoCommand(t, baseSpeed) {
  const cycle = t % 14.5;
  if (cycle < 4.4) {
    return { label: "ЛЕСТНИЦА · ПОДЪЁМ", velY: baseSpeed, slide: false, yawDeg: Math.sin(cycle * 0.9) * 10, pitchDeg: 4 };
  }
  if (cycle < 7.6) {
    // Pause on ladder & look left/right right up to the +-78 deg neck cone!
    const u = (cycle - 4.4) / 3.2;
    const scanYaw = Math.sin(u * Math.PI * 2) * 76;
    return { label: "ЛЕСТНИЦА · ОСМОТР ±78°", velY: 0, slide: false, yawDeg: scanYaw, pitchDeg: 0 };
  }
  if (cycle < 11.8) {
    // Default descent: accelerated rail-slide down!
    return { label: "ЛЕСТНИЦА · СПУСК (СКОЛЬЖЕНИЕ)", velY: -3.4, slide: true, yawDeg: 0, pitchDeg: 32 };
  }
  return { label: "ЛЕСТНИЦА · ТОРМОЖЕНИЕ (4 ОПОРЫ)", velY: 0, slide: false, yawDeg: 0, pitchDeg: 6 };
}

function stepSimulation(simDt, forceOneTick = false) {
  const fixedDt = 1 / state.tickRate;

  if (state.mode === "ladder") {
    const stepLadder = (dt) => {
      let velY = 0;
      let slide = false;
      let yawDeg = state.ladderYawDeg;
      let pitchDeg = state.ladderPitchDeg;

      if (state.ladderSubMode === "auto") {
        state.ladderTime += dt;
        const cmd = computeLadderDemoCommand(state.ladderTime, state.ladderSpeed);
        hudModeLabel.textContent = cmd.label;
        velY = cmd.velY;
        slide = cmd.slide;
        if (!dragging && state.camPreset !== "firstPerson") {
          yawDeg = cmd.yawDeg;
          pitchDeg = cmd.pitchDeg;
          setLadderYaw(yawDeg);
          setLadderPitch(pitchDeg);
        }
      } else if (state.ladderSubMode === "up") {
        hudModeLabel.textContent = "ЛЕСТНИЦА · ПОДЪЁМ";
        velY = state.ladderSpeed;
      } else if (state.ladderSubMode === "down" || state.ladderSubMode === "slide") {
        // Default descent = accelerated rail-slide!
        hudModeLabel.textContent = "ЛЕСТНИЦА · СПУСК (СКОЛЬЖЕНИЕ)";
        velY = -3.4;
        slide = true;
      } else if (state.ladderSubMode === "down_step") {
        hudModeLabel.textContent = "ЛЕСТНИЦА · ШАГ ВНИЗ";
        velY = -state.ladderSpeed * 0.85;
        slide = false;
      } else if (state.ladderSubMode === "hold") {
        hudModeLabel.textContent = "ЛЕСТНИЦА · УДЕРЖАНИЕ";
        velY = 0;
      } else {
        // Manual WASD control (S = accelerated rail-slide by default; Ctrl+S = cautious step down; Shift = brake/hold)
        const up = state.keys.has("KeyW") || state.keys.has("ArrowUp");
        const down = state.keys.has("KeyS") || state.keys.has("ArrowDown");
        const holdShift = state.keys.has("ShiftLeft") || state.keys.has("ShiftRight");
        const ctrlStep = state.keys.has("ControlLeft") || state.keys.has("ControlRight");
        if (holdShift) {
          velY = 0;
          hudModeLabel.textContent = "ЛЕСТНИЦА (WASD) · УДЕРЖАНИЕ (SHIFT)";
        } else if (down && ctrlStep) {
          velY = -state.ladderSpeed * 0.85;
          slide = false;
          hudModeLabel.textContent = "ЛЕСТНИЦА (WASD) · ШАГ ВНИЗ (CTRL+S)";
        } else if (up) {
          velY = state.ladderSpeed;
          hudModeLabel.textContent = "ЛЕСТНИЦА (WASD) · ПОДЪЁМ";
        } else if (down) {
          velY = -3.4;
          slide = true;
          hudModeLabel.textContent = "ЛЕСТНИЦА (WASD) · СПУСК (СКОЛЬЖЕНИЕ)";
        } else {
          velY = 0;
          hudModeLabel.textContent = "ЛЕСТНИЦА (WASD) · ОЖИДАНИЕ";
        }
      }

      mainEngine.stepFixed(
        {
          position: { x: 0, y: 0, z: 0 },
          velocity: { x: 0, y: velY, z: 0 },
          grounded: true,
          landingSpeed: 0,
          lookYaw: yawDeg * DEG2RAD,
          lookPitch: pitchDeg * DEG2RAD,
          crouching: false,
          looting: false,
          strafeMode: true,
          climbing: true,
          ladderVelY: velY,
          ladderSlide: slide,
        },
        terrain,
        dt
      );

      const sample = mainEngine.sampleRenderState(1.0);
      const lHand = sample.world.worldPos[BONE_INDEX.hand_l];
      const rHand = sample.world.worldPos[BONE_INDEX.hand_r];
      const vShift = { x: 0, y: -mainEngine.ladder.verticalVel * dt, z: 0 };
      for (const arr of [trails.left, trails.right]) {
        for (let i = 0; i < arr.length; i++) arr[i] = Vec3.add(arr[i], vShift);
      }
      trails.left.push(Vec3.clone(lHand));
      trails.right.push(Vec3.clone(rHand));
      if (trails.left.length > 72) trails.left.shift();
      if (trails.right.length > 72) trails.right.shift();

      history.push({
        leftPlanted: sample.hands?.left.locked ?? true,
        rightPlanted: sample.hands?.right.locked ?? true,
        doubleSupport: sample.telemetry.doubleSupport,
        flightPhase: sample.telemetry.flightPhase,
        leftKnee: sample.ladderState?.leftElbowDeg ?? sample.telemetry.leftKneeDeg,
        rightKnee: sample.ladderState?.rightElbowDeg ?? sample.telemetry.rightKneeDeg,
        pelvisY: sample.telemetry.pelvisHeight,
      });
      if (history.length > HIST_LEN) history.shift();
    };

    if (forceOneTick) {
      stepLadder(fixedDt);
    } else {
      mainEngine.accumulator += simDt;
      let steps = 0;
      while (mainEngine.accumulator >= fixedDt && steps < 8) {
        mainEngine.accumulator -= fixedDt;
        stepLadder(fixedDt);
        steps++;
      }
    }
    return;
  }

  if (state.mode === "java") {
    if (!activeJavaClip) return;
    const hz = javaClipsData?.hz || 60;
    const loopLen = javaClipLoopLen(activeJavaClip);
    const stepFrames = forceOneTick ? 1 : simDt * hz;
    const prevIdx = Math.floor(state.javaFrameFloat);
    state.javaFrameFloat = (state.javaFrameFloat + stepFrames) % loopLen;
    const dtScroll = forceOneTick ? (1 / hz) : simDt;
    const [vx, vz] = activeJavaClip.vel;
    const curIdx = Math.min(Math.floor(state.javaFrameFloat), activeJavaClip.frames.length - 1);
    const curFrame = activeJavaClip.frames[curIdx];
    const worldSpd = Math.hypot(vx, vz);
    const visualSpd = curFrame ? (curFrame.tel.cad / 120) * curFrame.tel.str : worldSpd;
    const velScale = worldSpd > 0.05 ? visualSpd / worldSpd : 0;
    const svx = vx * velScale;
    const svz = vz * velScale;
    state.scrollOffset.x += svx * dtScroll;
    state.scrollOffset.z += svz * dtScroll;

    if (curIdx !== prevIdx || forceOneTick) {
      const sample = buildJavaRenderState(activeJavaClip, state.javaFrameFloat);
      if (activeJavaClip.ladder) {
        const lHand = sample.world.worldPos[BONE_INDEX.hand_l];
        const rHand = sample.world.worldPos[BONE_INDEX.hand_r];
        const vVel = activeJavaClip.ladderDeltaY ? (activeJavaClip.ladderDeltaY / (loopLen / hz)) : 0;
        const vShift = { x: 0, y: -vVel * (1 / hz), z: 0 };
        for (const arr of [trails.left, trails.right]) {
          for (let i = 0; i < arr.length; i++) arr[i] = Vec3.add(arr[i], vShift);
        }
        trails.left.push(Vec3.clone(lHand));
        trails.right.push(Vec3.clone(rHand));
        if (trails.left.length > 72) trails.left.shift();
        if (trails.right.length > 72) trails.right.shift();
        history.push({
          leftPlanted: sample.hands?.left.locked ?? true,
          rightPlanted: sample.hands?.right.locked ?? true,
          doubleSupport: sample.telemetry.doubleSupport,
          flightPhase: sample.telemetry.flightPhase,
          leftKnee: sample.ladderState?.leftElbowDeg ?? sample.telemetry.leftKneeDeg,
          rightKnee: sample.ladderState?.rightElbowDeg ?? sample.telemetry.rightKneeDeg,
          pelvisY: sample.telemetry.pelvisHeight,
        });
      } else {
        const lAnkle = sample.world.worldPos[BONE_INDEX.foot_l];
        const rAnkle = sample.world.worldPos[BONE_INDEX.foot_r];
        const beltShift = { x: -svx * (1 / hz), y: 0, z: -svz * (1 / hz) };
        for (const arr of [trails.left, trails.right]) {
          for (let i = 0; i < arr.length; i++) arr[i] = Vec3.add(arr[i], beltShift);
        }
        trails.left.push(Vec3.clone(lAnkle));
        trails.right.push(Vec3.clone(rAnkle));
        if (trails.left.length > 72) trails.left.shift();
        if (trails.right.length > 72) trails.right.shift();
        history.push({
          leftPlanted: sample.telemetry.leftPlanted,
          rightPlanted: sample.telemetry.rightPlanted,
          doubleSupport: sample.telemetry.doubleSupport,
          flightPhase: sample.telemetry.flightPhase,
          leftKnee: sample.telemetry.leftKneeDeg,
          rightKnee: sample.telemetry.rightKneeDeg,
          pelvisY: sample.telemetry.pelvisHeight - sample.frame.ry,
        });
      }
      if (history.length > HIST_LEN) history.shift();
    }
    return;
  }

  if (state.mode === "squad") {
    const p = CHARACTER_PROFILES.stalker;
    const lookYaw = state.lookYawDeg * DEG2RAD;
    const lookPitch = state.lookPitchDeg * DEG2RAD;
    // Scale each NPC speed smoothly relative to stalker slider so each moves naturally in its profile
    const speedRatio = clamp(state.targetSpeed / Math.max(0.1, p.sprintSpeed), 0, 1.15);

    const runStep = (dt) => {
      for (const s of squadEngines) {
        const sp = s.engine.locomotion.profile;
        const npcTarget = state.targetSpeed <= 0.05 ? 0
          : state.crouching ? sp.crouchSpeed
          : clamp(speedRatio * sp.sprintSpeed, 0, sp.sprintSpeed);
        const mIn = s.motor.step(state.treadmillDir, npcTarget, dt, {
          massInertia: sp.massInertia,
          treadmill: true,
        });
        s.engine.stepFixed(
          {
            ...mIn,
            lookYaw,
            lookPitch,
            crouching: state.crouching,
            looting: state.looting,
            strafeMode: state.strafeMode,
            treadmill: true,
          },
          terrain,
          dt
        );
      }
      const centerVel = squadEngines[0].motor.vel;
      state.scrollOffset.x += centerVel.x * dt;
      state.scrollOffset.z += centerVel.z * dt;
    };

    if (forceOneTick) {
      runStep(fixedDt);
    } else {
      squadEngines[0].engine.accumulator += simDt;
      let n = 0;
      while (squadEngines[0].engine.accumulator >= fixedDt && n < 8) {
        squadEngines[0].engine.accumulator -= fixedDt;
        runStep(fixedDt);
        n++;
      }
      for (let i = 1; i < squadEngines.length; i++) {
        squadEngines[i].engine.accumulator = squadEngines[0].engine.accumulator;
      }
    }
    return;
  }

  // Single character modes (treadmill, sandbox, demo)
  const stepMain = (dt) => {
    const p = mainEngine.locomotion.profile;
    let wishDir = state.treadmillDir;
    let targetSpeed = state.targetSpeed;
    let lookYaw = state.lookYawDeg * DEG2RAD;
    let lookPitch = state.lookPitchDeg * DEG2RAD;
    let crouching = state.crouching;
    let looting = state.looting;
    let strafeMode = state.strafeMode || state.weaponStance === "ads";
    let treadmill = state.mode !== "sandbox";

    if (state.mode === "demo") {
      const prevDemoT = state.demoTime;
      state.demoTime += dt;
      const cmd = computeDemoCommand(state.demoTime);
      hudModeLabel.textContent = cmd.label;
      targetSpeed = cmd.speed;
      wishDir = cmd.dir;
      lookYaw = cmd.lookYaw;
      crouching = cmd.crouching;
      looting = Boolean(cmd.looting);
      strafeMode = cmd.strafe;
      if (cmd.jumpAt && (prevDemoT % 26.8) < cmd.jumpAt && (state.demoTime % 26.8) >= cmd.jumpAt) {
        mainMotor.jump();
      }
    } else if (state.mode === "sandbox") {
      // Camera-relative WASD steering!
      const fwdX = -Math.sin(renderer.camYaw);
      const fwdZ = -Math.cos(renderer.camYaw);
      const leftX = -Math.cos(renderer.camYaw);
      const leftZ = Math.sin(renderer.camYaw);

      let mx = 0, mz = 0;
      if (state.keys.has("KeyW") || state.keys.has("ArrowUp")) { mx += fwdX; mz += fwdZ; }
      if (state.keys.has("KeyS") || state.keys.has("ArrowDown")) { mx -= fwdX; mz -= fwdZ; }
      if (state.keys.has("KeyA") || state.keys.has("ArrowLeft")) { mx += leftX; mz += leftZ; }
      if (state.keys.has("KeyD") || state.keys.has("ArrowRight")) { mx -= leftX; mz -= leftZ; }

      if (state.keys.has("KeyQ")) state.lookYawDeg = ((state.lookYawDeg + 110 * dt + 180) % 360) - 180;
      if (state.keys.has("KeyE")) state.lookYawDeg = ((state.lookYawDeg - 110 * dt + 540) % 360) - 180;

      const isAds = state.weaponStance === "ads";
      const sprinting = !isAds && (state.keys.has("ShiftLeft") || state.keys.has("ShiftRight"));
      crouching = state.keys.has("ControlLeft") || state.keys.has("KeyC");
      const hasInput = Math.hypot(mx, mz) > 0.01;
      if (hasInput && state.looting) {
        setLooting(false);
        looting = false;
      }
      wishDir = { x: mx, z: mz };
      targetSpeed = !hasInput ? 0 : sprinting ? p.sprintSpeed : crouching ? p.crouchSpeed : (isAds ? p.walkSpeed * 0.85 : p.walkSpeed);

      if (hasInput && !strafeMode) {
        state.lookYawDeg = Math.round(Math.atan2(mx, mz) * RAD2DEG);
      }
      lookYaw = state.lookYawDeg * DEG2RAD;
      lookYawSlider.value = String(Math.round(state.lookYawDeg));
      lookYawValue.textContent = `${Math.round(state.lookYawDeg)}°`;
    }

    const motorIn = mainMotor.step(wishDir, targetSpeed, dt, {
      massInertia: p.massInertia,
      treadmill,
      terrain: treadmill ? null : terrain,
    });

    mainEngine.stepFixed(
      {
        ...motorIn,
        lookYaw,
        lookPitch,
        crouching,
        looting,
        strafeMode,
        treadmill,
      },
      terrain,
      dt
    );

    if (treadmill) {
      state.scrollOffset.x += motorIn.velocity.x * dt;
      state.scrollOffset.z += motorIn.velocity.z * dt;
    }

    // Record foot trails & telemetry history
    const sample = mainEngine.sampleRenderState(1.0);
    const lAnkle = sample.world.worldPos[BONE_INDEX.foot_l];
    const rAnkle = sample.world.worldPos[BONE_INDEX.foot_r];

    if (treadmill) {
      // Shift existing trail points backward with belt so the 3D foot loop is crystal clear!
      const beltShift = Vec3.scale(motorIn.velocity, -dt);
      for (const arr of [trails.left, trails.right]) {
        for (let i = 0; i < arr.length; i++) {
          arr[i] = Vec3.add(arr[i], beltShift);
        }
      }
    }
    trails.left.push(Vec3.clone(lAnkle));
    trails.right.push(Vec3.clone(rAnkle));
    if (trails.left.length > 72) trails.left.shift();
    if (trails.right.length > 72) trails.right.shift();

    ghostTimer += dt;
    if (state.overlays.ghosts && ghostTimer >= 0.14) {
      ghostTimer = 0;
      ghosts.push({
        world: {
          worldPos: sample.world.worldPos.map((v) => Vec3.clone(v)),
          worldRot: sample.world.worldRot.map((q) => ({ ...q })),
        },
        skinId: state.skinId,
        armor: activeArmor,
        telemetry: { ...sample.telemetry },
        hasRifle: sample.hasRifle,
      });
      if (ghosts.length > 4) ghosts.shift();
    }

    history.push({
      leftPlanted: sample.telemetry.leftPlanted,
      rightPlanted: sample.telemetry.rightPlanted,
      doubleSupport: sample.telemetry.doubleSupport,
      flightPhase: sample.telemetry.flightPhase,
      leftKnee: sample.telemetry.leftKneeDeg,
      rightKnee: sample.telemetry.rightKneeDeg,
      pelvisY: sample.telemetry.pelvisHeight - mainEngine.locomotion.pos.y,
    });
    if (history.length > HIST_LEN) history.shift();
  };

  if (forceOneTick) {
    stepMain(fixedDt);
  } else {
    mainEngine.accumulator += simDt;
    let steps = 0;
    while (mainEngine.accumulator >= fixedDt && steps < 8) {
      mainEngine.accumulator -= fixedDt;
      stepMain(fixedDt);
      steps++;
    }
  }
}

function drawTelemetryStrip() {
  const w = teleCanvas.width;
  const h = teleCanvas.height;
  const ctx = teleCtx;

  ctx.fillStyle = "#0e1316";
  ctx.fillRect(0, 0, w, h);

  // Subtle horizontal reference grid
  ctx.strokeStyle = "rgba(110, 124, 128, 0.16)";
  ctx.lineWidth = 1;
  ctx.beginPath();
  ctx.moveTo(0, 22); ctx.lineTo(w, 22);
  ctx.moveTo(0, 48); ctx.lineTo(w, 48);
  ctx.stroke();

  if (history.length < 2) return;
  const stepX = w / (HIST_LEN - 1);

  // 1. Top contact bars (Left foot y=4..10, Right foot y=12..18) + flight highlight
  for (let i = 0; i < history.length; i++) {
    const x = i * stepX;
    const item = history[i];
    if (item.flightPhase) {
      ctx.fillStyle = "rgba(232, 164, 56, 0.22)";
      ctx.fillRect(x, 2, stepX + 0.5, 18);
    }
    if (item.leftPlanted) {
      ctx.fillStyle = "#48db80";
      ctx.fillRect(x, 4, stepX + 0.5, 5);
    }
    if (item.rightPlanted) {
      ctx.fillStyle = "#31b87c";
      ctx.fillRect(x, 12, stepX + 0.5, 5);
    }
  }

  // 2. Knee flexion curves (0..135 deg mapped to y = 68..25)
  const plotCurve = (getter, color, width = 1.5) => {
    ctx.strokeStyle = color;
    ctx.lineWidth = width;
    ctx.beginPath();
    for (let i = 0; i < history.length; i++) {
      const x = i * stepX;
      const y = getter(history[i]);
      if (i === 0) ctx.moveTo(x, y);
      else ctx.lineTo(x, y);
    }
    ctx.stroke();
  };

  plotCurve((d) => 68 - clamp(d.leftKnee / 135, 0, 1) * 42, "#e8a438", 1.7);
  plotCurve((d) => 68 - clamp(d.rightKnee / 135, 0, 1) * 42, "rgba(232, 164, 56, 0.48)", 1.3);

  // 3. Pelvis height CoM wave (0.72..1.00 m mapped to y = 68..24)
  plotCurve((d) => 68 - clamp((d.pelvisY - 0.70) / 0.30, 0, 1) * 42, "#59d0f2", 1.6);

  // Axis labels
  ctx.fillStyle = "rgba(180, 192, 194, 0.72)";
  ctx.font = "10px Consolas, monospace";
  ctx.fillText("L", 4, 10);
  ctx.fillText("R", 4, 18);
  ctx.fillText("Колени / Таз CoM", 4, 34);
}

function updateHudMetrics(renderState) {
  const t = renderState.telemetry;
  $("mSpeed").textContent = t.speed.toFixed(2);
  $("mStride").textContent = t.strideLength.toFixed(2);
  $("mCadence").textContent = Math.round(t.cadenceSpm);
  const stanceTag = renderState.isClimbing
    ? (renderState.ladderState?.mode === "slide"
      ? "Скольжение"
      : renderState.ladderState?.mode === "up"
      ? "Подъём"
      : renderState.ladderState?.mode === "down"
      ? "Спуск"
      : "Удержание")
    : !t.grounded
    ? "Прыжок"
    : t.landingDip > 0.04
    ? "Амортизация"
    : renderState.isLooting
    ? "Обыск НПС"
    : renderState.tacSprintWeight > 0.45
    ? "Такт. спринт"
    : renderState.isAds
    ? "ADS"
    : t.crouchBlend > 0.45
    ? "Присед"
    : t.strafeWeight > 0.45
    ? "Стрейф"
    : t.backwardWeight > 0.45
    ? "Назад"
    : "Обычная";
  $("mStance").textContent = stanceTag;
  $("mSupport").textContent = renderState.isClimbing
    ? (renderState.ladderState?.mode === "slide"
      ? "Стойки (2 руки)"
      : t.doubleSupport ? "Двойной хват" : "3 опоры")
    : !t.grounded ? "В воздухе" : t.flightPhase ? "Полёт" : t.doubleSupport ? "Двойная" : "Одна нога";
  const maxSlide = Math.max(t.leftSlideMm, t.rightSlideMm);
  $("mSlide").textContent = maxSlide.toFixed(1);

  // Recent event badges (last 4)
  const evs = renderState.events.slice(-4).reverse();
  eventLog.innerHTML = evs
    .map((e) => `<div class="event-pill ${e.kind}">${e.name}</div>`)
    .join("");
}

// Main Animation Loop
let lastTime = performance.now();
function frame(now) {
  requestAnimationFrame(frame);
  const rawDt = Math.min((now - lastTime) / 1000, 0.05);
  lastTime = now;

  if (!state.paused) {
    stepSimulation(rawDt * state.timeScale, false);
  }

  // Build render list
  let characters;
  let primaryState;
  let firstPersonCam = null;

  if (state.mode === "java" && activeJavaClip) {
    const isFp = state.camPreset === "firstPerson";
    primaryState = buildJavaRenderState(activeJavaClip, state.javaFrameFloat);
    const [vx, vz] = activeJavaClip.vel;
    characters = [{
      skinId: state.skinId,
      armor: activeArmor,
      renderState: primaryState,
      velocity: { x: vx, y: 0, z: vz },
    }];
    if (isFp) {
      if (activeJavaClip.ladder && primaryState.isClimbing) {
        const useClipScan = activeJavaClip.id === "mc_ladder_hold" && !dragging && Math.abs(state.fpYawDeg) < 0.5;
        const fpYaw = useClipScan ? (primaryState.ladderState?.headYawDeg ?? 0) : state.fpYawDeg;
        if (useClipScan) {
          const fpYawVal = $("fpYawVal");
          if (fpYawVal) {
            const y = Math.round(fpYaw);
            fpYawVal.textContent = `${y > 0 ? "+" : ""}${y}° / ±${LADDER_METRICS.camYawMaxDeg}°`;
          }
        }
        firstPersonCam = buildLadderFirstPersonCam(primaryState, activeArmor, fpYaw, state.fpPitchDeg, state.fpFovDeg);
      } else {
        const f = primaryState.frame;
        const by = f.by;
        const armorBack = activeArmor ? Math.min(0.08, (activeArmor.chestFrontOvershoot || 0) * 0.72) : 0;
        const totalBack = f.fb + armorBack;
        firstPersonCam = {
          eyePos: {
            x: Math.sin(by) * totalBack,
            y: f.ry + f.ey,
            z: Math.cos(by) * totalBack,
          },
          yaw: by + state.fpYawDeg * DEG2RAD,
          pitch: state.fpPitchDeg * DEG2RAD,
          fovDeg: state.fpFovDeg,
        };
        const backInfo = $("fpBackInfo");
        if (backInfo) backInfo.textContent = `Откат: ${Math.round(totalBack * 100)} см`;
      }
    }
  } else if (state.mode === "squad") {
    characters = squadEngines.map((s) => ({
      skinId: s.profile,
      armor: activeArmor,
      renderState: s.engine.sampleRenderState(),
      velocity: s.motor.vel,
    }));
    primaryState = characters[0].renderState;
  } else {
    primaryState = mainEngine.sampleRenderState();
    characters = [{
      skinId: state.skinId,
      armor: activeArmor,
      renderState: primaryState,
      velocity: mainMotor.vel,
    }];
    if (state.camPreset === "firstPerson") {
      if (state.mode === "ladder" && primaryState.isClimbing) {
        firstPersonCam = buildLadderFirstPersonCam(primaryState, activeArmor, state.fpYawDeg, state.fpPitchDeg, state.fpFovDeg);
      } else {
        const by = mainEngine.locomotion.bodyYaw;
        const crouchB = primaryState.telemetry.crouchBlend || 0;
        const sprintB = primaryState.telemetry.sprintBlend || 0;
        const armorBack = activeArmor ? Math.min(0.08, (activeArmor.chestFrontOvershoot || 0) * 0.72) : 0;
        const totalBack = lerp(0.25, 0.27, crouchB) + 0.13 + sprintB * 0.03 + crouchB * 0.04 + armorBack;
        const eyeY = lerp(1.62, 1.27, crouchB);
        firstPersonCam = {
          eyePos: {
            x: mainEngine.locomotion.pos.x + Math.sin(by) * totalBack,
            y: mainEngine.locomotion.pos.y + eyeY,
            z: mainEngine.locomotion.pos.z + Math.cos(by) * totalBack,
          },
          yaw: by + state.fpYawDeg * DEG2RAD,
          pitch: state.fpPitchDeg * DEG2RAD,
          fovDeg: state.fpFovDeg,
        };
        const backInfo = $("fpBackInfo");
        if (backInfo) backInfo.textContent = `Откат: ${Math.round(totalBack * 100)} см`;
      }
    }
  }

  // Build fallen NPC corpses to give real visual context during looting & in Sandbox!
  const fallenNpcs = [];
  const makeCorpseInFront = (eng, diagYaw = 1.32) => {
    const placement = computeCorpsePlacementForLooter(eng.locomotion.pos, eng.locomotion.bodyYaw, diagYaw);
    return {
      world: buildFallenNpcWorld(placement.pos, placement.yaw, terrain),
      yaw: placement.yaw,
      skinId: "wounded",
      armor: null,
      showRing: false,
    };
  };

  if (state.mode === "sandbox") {
    fallenNpcs.push({
      world: buildFallenNpcWorld(SANDBOX_CORPSE.pos, SANDBOX_CORPSE.yaw, terrain),
      yaw: SANDBOX_CORPSE.yaw,
      skinId: "wounded",
      armor: null,
      showRing: !primaryState.isLooting,
    });
    // If user triggers looting away from the sandbox corpse, also place a fallen body right in front of them
    if (primaryState.lootWeight > 0.05) {
      const distToSandboxCorpse = Math.hypot(
        mainEngine.locomotion.pos.x - SANDBOX_CORPSE.pos.x,
        mainEngine.locomotion.pos.z - SANDBOX_CORPSE.pos.z
      );
      if (distToSandboxCorpse > 1.6) {
        fallenNpcs.push(makeCorpseInFront(mainEngine, 1.32));
      }
    }
  } else if (state.mode === "squad") {
    if (primaryState.lootWeight > 0.05) {
      for (const s of squadEngines) {
        fallenNpcs.push(makeCorpseInFront(s.engine, 0.42));
      }
    }
  } else if (primaryState.lootWeight > 0.05) {
    fallenNpcs.push(makeCorpseInFront(mainEngine, 1.32));
  }

  // Smooth camera tracking in sandbox & chase mode
  const ladderActive = isLadderViewActive();
  const focusPos = primaryState.world.worldPos[BONE_INDEX.pelvis];
  const targetY = ladderActive ? focusPos.y + 0.34 : focusPos.y + (primaryState.isLooting ? 0.05 : 0.16);
  const targetZ = ladderActive ? focusPos.z + 0.16 : (state.mode === "squad" ? 0 : focusPos.z);
  renderer.camTarget.x = lerp(renderer.camTarget.x, state.mode === "squad" ? 0 : focusPos.x, 0.14);
  renderer.camTarget.y = lerp(renderer.camTarget.y, targetY, 0.14);
  renderer.camTarget.z = lerp(renderer.camTarget.z, targetZ, 0.14);

  if (state.camPreset === "chase" && !dragging) {
    const desiredYaw = wrapAngle(mainEngine.locomotion.bodyYaw + Math.PI);
    const diff = wrapAngle(desiredYaw - renderer.camYaw);
    renderer.camYaw = wrapAngle(renderer.camYaw + diff * 0.08);
  }

  const ladderScene = ladderActive
    ? {
        scrollY: state.mode === "ladder" ? mainEngine.ladder.climbY : (primaryState.ladderState?.scrollY ?? 0),
        yawConeDeg: LADDER_METRICS.camYawMaxDeg,
        softConeDeg: LADDER_METRICS.camYawSoftDeg,
        headYawDeg: primaryState.ladderState?.headYawDeg ?? state.ladderYawDeg,
      }
    : null;

  renderer.render({
    characters,
    fallenNpcs,
    terrain,
    scrollOffset: state.scrollOffset,
    showTerrainFeatures: state.mode === "sandbox",
    overlays: state.camPreset === "firstPerson"
      ? { skeleton: false, xraySkeleton: false, ik: false, trails: false, com: false, ghosts: false }
      : state.overlays,
    trails: state.mode === "squad" ? null : trails,
    ghosts: state.mode === "squad" ? [] : ghosts,
    slimArms: state.slimArms,
    showBackpack: state.showBackpack,
    armorSkinMode: state.armorSkinMode,
    firstPersonCam,
    ladderScene,
  });

  updateHudMetrics(primaryState);
  drawTelemetryStrip();
}

// Programmatic visual inspection API (allows automated 3P/1P multi-angle verification!)
window.__studioDebug = {
  state,
  setMode,
  setLadderSubMode,
  setLadderYaw,
  setLadderPitch,
  selectJavaClip,
  selectArmor,
  applyCameraPreset,
  setFpPitch,
  setFpFov(fov) { state.fpFovDeg = fov; },
  setJavaFrame(idx) { state.paused = true; state.javaFrameFloat = idx; },
  setSkin(id) { state.skinId = id; skinSelect.value = id; },
  setOverlays(ov) { Object.assign(state.overlays, ov); },
  stepTicks(n = 1) { for (let i = 0; i < n; i++) stepSimulation(1 / state.tickRate, true); },
  getClipNames() { return javaClipsData ? javaClipsData.clips.map((c) => c.id) : []; },
};

// Initial boot (supports ?mode=ladder&cam=firstPerson for instant showcase!)
const urlParams = new URLSearchParams(window.location.search);
const bootMode = urlParams.get("mode") || "java";
const bootCam = urlParams.get("cam");
$("chkBackpack").checked = state.showBackpack;
skinSelect.value = state.skinId;
updateProfileUI();
applyGaitPreset("walk");
setMode(bootMode);
if (bootCam) applyCameraPreset(bootCam);
initArmorCatalog();
initJavaClips();
requestAnimationFrame(frame);
