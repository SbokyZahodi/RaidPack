/**
 * Hybrid Keyframe Clip format (JSON-friendly) with C1-continuous Cubic Hermite splines,
 * bone masks, one-shot/loop playback, and one-shot phase event markers.
 *
 * All track rotations are authored in degrees [pitch, yaw, roll] using the engine's
 * right-handed Y-X-Z Euler convention:
 *   - Torso/head: +pitch leans forward, +yaw turns left, +roll tilts right
 *   - Arms/legs : -pitch raises limb forward, +pitch swings back
 *   - Elbow     : -pitch bends forearm anatomically forward
 *   - Knee      : +pitch bends shin anatomically backward
 */

import { DEG2RAD, Quat, clamp, evalHermiteTrack, smoothstep } from "./math.js";
import { BONE_INDEX, Pose, RIG_METRICS, computeWorldTransforms, resolveMask } from "./skeleton.js";

/**
 * Compile a JSON clip definition into a fast runtime object with separated axis arrays.
 */
export function compileClip(def) {
  if (!def || typeof def !== "object") {
    throw new Error("Clip definition must be an object");
  }
  const id = String(def.id || "custom_clip");
  const name = String(def.name || id);
  const duration = Math.max(0.05, Number(def.duration) || 1.0);
  const loop = Boolean(def.loop);
  const mode = def.mode === "additive" ? "additive" : "override";
  const blendIn = clamp(Number(def.blendIn ?? 0.22), 0.01, 2.0);
  const blendOut = clamp(Number(def.blendOut ?? 0.25), 0.01, 2.0);
  const weight = clamp(Number(def.weight ?? 1.0), 0, 1);
  const mask = resolveMask(def.mask || "upperBody");
  const props = def.props ? { ...def.props } : {};

  const compiledTracks = [];
  const tracksObj = def.tracks || {};
  for (const [boneId, keys] of Object.entries(tracksObj)) {
    const boneIdx = BONE_INDEX[boneId];
    if (boneIdx === undefined || !Array.isArray(keys) || keys.length === 0) continue;
    const sorted = [...keys].sort((a, b) => Number(a.t) - Number(b.t));
    const times = [];
    const rx = [], ry = [], rz = [];
    let hasPos = false;
    const px = [], py = [], pz = [];
    for (const k of sorted) {
      times.push(Number(k.t) || 0);
      const rot = Array.isArray(k.rot) ? k.rot : [0, 0, 0];
      rx.push((Number(rot[0]) || 0) * DEG2RAD);
      ry.push((Number(rot[1]) || 0) * DEG2RAD);
      rz.push((Number(rot[2]) || 0) * DEG2RAD);
      if (Array.isArray(k.pos)) {
        hasPos = true;
        px.push(Number(k.pos[0]) || 0);
        py.push(Number(k.pos[1]) || 0);
        pz.push(Number(k.pos[2]) || 0);
      } else {
        px.push(0); py.push(0); pz.push(0);
      }
    }
    compiledTracks.push({
      boneId,
      boneIdx,
      times,
      rx, ry, rz,
      hasPos,
      px, py, pz,
    });
  }

  const events = Array.isArray(def.events)
    ? def.events
        .filter((e) => e && typeof e.name === "string")
        .map((e) => ({ t: clamp(Number(e.t) || 0, 0, duration), name: e.name }))
        .sort((a, b) => a.t - b.t)
    : [];

  return {
    id,
    name,
    description: String(def.description || ""),
    duration,
    loop,
    mode,
    blendIn,
    blendOut,
    weight,
    mask,
    props,
    tracks: compiledTracks,
    events,
    source: def,
  };
}

/**
 * Sample a compiled clip at time `t` into a Pose (only bones present in the clip are overwritten).
 */
export function sampleClipPose(compiled, t, outPose = new Pose()) {
  outPose.reset();
  for (const tr of compiled.tracks) {
    const pitch = evalHermiteTrack(tr.times, tr.rx, t, compiled.loop, compiled.duration);
    const yaw = evalHermiteTrack(tr.times, tr.ry, t, compiled.loop, compiled.duration);
    const roll = evalHermiteTrack(tr.times, tr.rz, t, compiled.loop, compiled.duration);
    outPose.rot[tr.boneIdx] = Quat.fromEulerYXZ(pitch, yaw, roll);
    if (tr.hasPos) {
      outPose.posOffset[tr.boneIdx] = {
        x: evalHermiteTrack(tr.times, tr.px, t, compiled.loop, compiled.duration),
        y: evalHermiteTrack(tr.times, tr.py, t, compiled.loop, compiled.duration),
        z: evalHermiteTrack(tr.times, tr.pz, t, compiled.loop, compiled.duration),
      };
    }
  }
  return outPose;
}

/**
 * Runtime clip layer instance supporting smooth enter/exit fading, interruption
 * from current pose, and single-fire crossing detection for event markers.
 */
export class ClipInstance {
  constructor(compiled, { weight = compiled.weight } = {}) {
    this.clip = compiled;
    this.time = 0;
    this.prevTime = 0;
    this.fade = 0;
    this.prevFade = 0;
    this.stopping = false;
    this.finished = false;
    this.targetWeight = clamp(weight, 0, 1);
    this.poseBuf = new Pose();
    this.firedEvents = [];
  }

  requestStop() {
    this.stopping = true;
  }

  step(dt) {
    this.firedEvents = [];
    if (this.finished || dt <= 0) return;

    this.prevTime = this.time;
    this.prevFade = this.fade;

    const dur = this.clip.duration;
    let nextTime = this.time + dt;

    // Detect crossed event markers once per crossing (even across loop wrap or large step).
    if (this.clip.events.length > 0) {
      if (this.clip.loop && nextTime >= dur) {
        const wrapped = nextTime % dur;
        for (const ev of this.clip.events) {
          if ((ev.t > this.prevTime && ev.t <= dur) || (ev.t >= 0 && ev.t <= wrapped)) {
            this.firedEvents.push({ name: ev.name, clipId: this.clip.id, t: ev.t });
          }
        }
      } else {
        for (const ev of this.clip.events) {
          if (ev.t > this.prevTime && ev.t <= nextTime) {
            this.firedEvents.push({ name: ev.name, clipId: this.clip.id, t: ev.t });
          }
        }
      }
    }

    if (this.clip.loop) {
      this.time = nextTime % dur;
    } else {
      this.time = Math.min(dur, nextTime);
      // Automatically begin fade-out near end of one-shot clip.
      if (this.time >= dur - this.clip.blendOut) {
        this.stopping = true;
      }
    }

    if (this.stopping) {
      this.fade = Math.max(0, this.fade - dt / Math.max(0.02, this.clip.blendOut));
      if (this.fade <= 0.0001 && (this.clip.loop || this.time >= dur - 0.001)) {
        this.fade = 0;
        this.finished = true;
      }
    } else {
      this.fade = Math.min(1, this.fade + dt / Math.max(0.02, this.clip.blendIn));
    }
  }

  /** Apply this clip onto `targetPose` using smooth fade weight and its bone mask. */
  applyTo(targetPose, partial = 1) {
    const wFade = smoothstep(0, 1, this.prevFade + (this.fade - this.prevFade) * partial);
    const w = wFade * this.targetWeight;
    if (w <= 0.0005) return;

    // Interpolate clip time cleanly across loop boundary
    let sampleT = this.time;
    if (partial < 0.999) {
      const dur = this.clip.duration;
      let dt = this.time - this.prevTime;
      if (this.clip.loop && dt < 0) dt += dur;
      sampleT = (this.prevTime + dt * partial) % dur;
    }

    sampleClipPose(this.clip, sampleT, this.poseBuf);

    // Build effective mask: only bones actually authored in the clip!
    const authoredMask = new Float32Array(this.clip.mask.length);
    for (const tr of this.clip.tracks) {
      authoredMask[tr.boneIdx] = this.clip.mask[tr.boneIdx];
    }

    if (this.clip.mode === "additive") {
      targetPose.applyAdditive(this.poseBuf, w, authoredMask);
    } else {
      targetPose.blendOver(this.poseBuf, w, authoredMask);
    }
  }
}

/**
 * Built-in JSON clip library demonstrating hybrid layered animation on top of locomotion.
 * All clips follow Project Y animation guidelines: grounded mass, calm rhythm, clear silhouette.
 */
export const BUILTIN_CLIP_DEFS = Object.freeze({
  low_ready: {
    id: "low_ready",
    name: "Наизготовку (оружие)",
    description: "Тактическое удержание автомата наизготовку. Верх тела держит оружие, ноги и таз свободно идут, бегут и шагают по ступеням.",
    duration: 2.6,
    loop: true,
    mode: "override",
    blendIn: 0.28,
    blendOut: 0.30,
    weight: 1.0,
    mask: {
      spine: 0.30,
      chest: 0.65,
      clavicle_r: 1.0,
      upper_arm_r: 1.0,
      forearm_r: 1.0,
      hand_r: 1.0,
      clavicle_l: 1.0,
      upper_arm_l: 1.0,
      forearm_l: 1.0,
      hand_l: 1.0,
    },
    props: { rifle: true },
    tracks: {
      spine: [
        { t: 0.0, rot: [4, -6, 0] },
        { t: 1.3, rot: [5.0, -6.5, 0.4] },
        { t: 2.6, rot: [4, -6, 0] },
      ],
      chest: [
        { t: 0.0, rot: [6, -10, 0] },
        { t: 1.3, rot: [7.0, -10.5, 0.4] },
        { t: 2.6, rot: [6, -10, 0] },
      ],
      clavicle_r: [
        { t: 0.0, rot: [0, 8, -4] },
        { t: 1.3, rot: [0, 8, -5.0] },
        { t: 2.6, rot: [0, 8, -4] },
      ],
      upper_arm_r: [
        { t: 0.0, rot: [-29, 28, -11] },
        { t: 1.3, rot: [-30.5, 28, -11.5] },
        { t: 2.6, rot: [-29, 28, -11] },
      ],
      forearm_r: [
        { t: 0.0, rot: [-90, 27, 0] },
        { t: 1.3, rot: [-91.5, 27, 0] },
        { t: 2.6, rot: [-90, 27, 0] },
      ],
      hand_r: [
        { t: 0.0, rot: [8, 0, -6] },
        { t: 1.3, rot: [9, 0, -6] },
        { t: 2.6, rot: [8, 0, -6] },
      ],
      clavicle_l: [
        { t: 0.0, rot: [0, -16, 4] },
        { t: 1.3, rot: [0, -16, 5.0] },
        { t: 2.6, rot: [0, -16, 4] },
      ],
      upper_arm_l: [
        { t: 0.0, rot: [-53, -16, 8] },
        { t: 1.3, rot: [-54.5, -16, 8.5] },
        { t: 2.6, rot: [-53, -16, 8] },
      ],
      forearm_l: [
        { t: 0.0, rot: [-28, -19, 0] },
        { t: 1.3, rot: [-29.5, -19, 0] },
        { t: 2.6, rot: [-28, -19, 0] },
      ],
      hand_l: [
        { t: 0.0, rot: [-6, 8, 10] },
        { t: 1.3, rot: [-5, 8, 10] },
        { t: 2.6, rot: [-6, 8, 10] },
      ],
    },
    events: [],
  },

  tac_sprint: {
    id: "tac_sprint",
    name: "Тактический спринт (оружие)",
    description: "Автоматический бег с оружием поперёк груди: приклад у правого бока, ствол отведён вверх-влево и синхронно работает в ритме шага.",
    duration: 1.0,
    loop: true,
    mode: "override",
    blendIn: 0.22,
    blendOut: 0.24,
    weight: 1.0,
    mask: {
      spine: 0.22,
      chest: 0.55,
      clavicle_r: 1.0,
      upper_arm_r: 1.0,
      forearm_r: 1.0,
      hand_r: 1.0,
      clavicle_l: 1.0,
      upper_arm_l: 1.0,
      forearm_l: 1.0,
      hand_l: 1.0,
    },
    props: { rifle: true },
    tracks: {
      spine: [
        { t: 0.0, rot: [7, -6, 0] },
        { t: 0.5, rot: [8, -7, 0] },
        { t: 1.0, rot: [7, -6, 0] },
      ],
      chest: [
        { t: 0.0, rot: [9, -10, -1] },
        { t: 0.5, rot: [10, -11, -0.5] },
        { t: 1.0, rot: [9, -10, -1] },
      ],
      clavicle_r: [
        { t: 0.0, rot: [0, 6, -6] },
        { t: 0.5, rot: [0, 6, -7] },
        { t: 1.0, rot: [0, 6, -6] },
      ],
      upper_arm_r: [
        { t: 0.0, rot: [-32, 35, -11] },
        { t: 0.5, rot: [-36, 36, -12] },
        { t: 1.0, rot: [-32, 35, -11] },
      ],
      forearm_r: [
        { t: 0.0, rot: [-91, 26, 0] },
        { t: 0.5, rot: [-94, 27, 0] },
        { t: 1.0, rot: [-91, 26, 0] },
      ],
      hand_r: [
        { t: 0.0, rot: [10, 0, -8] },
        { t: 0.5, rot: [12, 0, -8] },
        { t: 1.0, rot: [10, 0, -8] },
      ],
      clavicle_l: [
        { t: 0.0, rot: [0, -20, 6] },
        { t: 0.5, rot: [0, -21, 7] },
        { t: 1.0, rot: [0, -20, 6] },
      ],
      upper_arm_l: [
        { t: 0.0, rot: [-49, -13, 12] },
        { t: 0.5, rot: [-53, -14, 13] },
        { t: 1.0, rot: [-49, -13, 12] },
      ],
      forearm_l: [
        { t: 0.0, rot: [-95, -11, 0] },
        { t: 0.5, rot: [-98, -12, 0] },
        { t: 1.0, rot: [-95, -11, 0] },
      ],
      hand_l: [
        { t: 0.0, rot: [-10, 10, 12] },
        { t: 0.5, rot: [-12, 10, 12] },
        { t: 1.0, rot: [-10, 10, 12] },
      ],
    },
    events: [],
  },

  ads: {
    id: "ads",
    name: "Прицеливание (ADS)",
    description: "Приклад в правом плече, ствол строго вдоль линии взгляда, голова наклонена к прицелу, качание шага ослаблено на 75%.",
    duration: 2.8,
    loop: true,
    mode: "override",
    blendIn: 0.18,
    blendOut: 0.22,
    weight: 1.0,
    mask: {
      spine: 0.45,
      chest: 0.85,
      neck: 0.35,
      head: 0.40,
      clavicle_r: 1.0,
      upper_arm_r: 1.0,
      forearm_r: 1.0,
      hand_r: 1.0,
      clavicle_l: 1.0,
      upper_arm_l: 1.0,
      forearm_l: 1.0,
      hand_l: 1.0,
    },
    props: { rifle: true, ads: true },
    tracks: {
      spine: [
        { t: 0.0, rot: [3, -10, 0] },
        { t: 1.4, rot: [3.5, -10, 0] },
        { t: 2.8, rot: [3, -10, 0] },
      ],
      chest: [
        { t: 0.0, rot: [4, -18, 0] },
        { t: 1.4, rot: [4.5, -18, 0] },
        { t: 2.8, rot: [4, -18, 0] },
      ],
      neck: [
        { t: 0.0, rot: [2, 10, -3] },
        { t: 1.4, rot: [2, 10, -3] },
        { t: 2.8, rot: [2, 10, -3] },
      ],
      head: [
        { t: 0.0, rot: [1, 18, -5] },
        { t: 1.4, rot: [1, 18, -5] },
        { t: 2.8, rot: [1, 18, -5] },
      ],
      clavicle_r: [
        { t: 0.0, rot: [0, 14, -4] },
        { t: 1.4, rot: [0, 14, -4.5] },
        { t: 2.8, rot: [0, 14, -4] },
      ],
      upper_arm_r: [
        { t: 0.0, rot: [-50, 31, -14] },
        { t: 1.4, rot: [-50.5, 31, -14] },
        { t: 2.8, rot: [-50, 31, -14] },
      ],
      forearm_r: [
        { t: 0.0, rot: [-98, 31, 0] },
        { t: 1.4, rot: [-98.5, 31, 0] },
        { t: 2.8, rot: [-98, 31, 0] },
      ],
      hand_r: [
        { t: 0.0, rot: [10, 0, -6] },
        { t: 1.4, rot: [10, 0, -6] },
        { t: 2.8, rot: [10, 0, -6] },
      ],
      clavicle_l: [
        { t: 0.0, rot: [0, -24, 4] },
        { t: 1.4, rot: [0, -24, 4.5] },
        { t: 2.8, rot: [0, -24, 4] },
      ],
      upper_arm_l: [
        { t: 0.0, rot: [-65, -16, 16] },
        { t: 1.4, rot: [-65.5, -16, 16] },
        { t: 2.8, rot: [-65, -16, 16] },
      ],
      forearm_l: [
        { t: 0.0, rot: [-53, -12, 0] },
        { t: 1.4, rot: [-53.5, -12, 0] },
        { t: 2.8, rot: [-53, -12, 0] },
      ],
      hand_l: [
        { t: 0.0, rot: [-6, 8, 12] },
        { t: 1.4, rot: [-6, 8, 12] },
        { t: 2.8, rot: [-6, 8, 12] },
      ],
    },
    events: [],
  },

  check_watch: {
    id: "check_watch",
    name: "Проверить часы",
    description: "Подъём левой руки для взгляда на наручные часы (работает даже на ходу; правая рука и шаг сохраняются).",
    duration: 2.1,
    loop: false,
    mode: "override",
    blendIn: 0.24,
    blendOut: 0.34,
    weight: 1.0,
    mask: "leftArmAndHead",
    tracks: {
      chest: [
        { t: 0.0, rot: [2, 0, 0] },
        { t: 0.45, rot: [5, -6, 1] },
        { t: 1.45, rot: [5, -6, 1] },
        { t: 2.1, rot: [2, 0, 0] },
      ],
      neck: [
        { t: 0.0, rot: [0, 0, 0] },
        { t: 0.42, rot: [12, 9, -2] },
        { t: 1.50, rot: [13, 10, -2] },
        { t: 2.1, rot: [0, 0, 0] },
      ],
      head: [
        { t: 0.0, rot: [0, 0, 0] },
        { t: 0.46, rot: [18, 12, -3] },
        { t: 1.52, rot: [19, 13, -3] },
        { t: 2.1, rot: [0, 0, 0] },
      ],
      clavicle_l: [
        { t: 0.0, rot: [0, 0, 0] },
        { t: 0.42, rot: [0, -10, 6] },
        { t: 1.55, rot: [0, -10, 6] },
        { t: 2.1, rot: [0, 0, 0] },
      ],
      upper_arm_l: [
        { t: 0.0, rot: [-10, 0, 8] },
        { t: 0.42, rot: [-54, -22, 18] },
        { t: 1.52, rot: [-56, -24, 19] },
        { t: 2.1, rot: [-10, 0, 8] },
      ],
      forearm_l: [
        { t: 0.0, rot: [-20, -10, 0] },
        { t: 0.45, rot: [-104, -52, 0] },
        { t: 1.52, rot: [-106, -54, 0] },
        { t: 2.1, rot: [-20, -10, 0] },
      ],
      hand_l: [
        { t: 0.0, rot: [0, 0, 0] },
        { t: 0.48, rot: [6, 18, 8] },
        { t: 1.52, rot: [6, 18, 8] },
        { t: 2.1, rot: [0, 0, 0] },
      ],
    },
    events: [
      { t: 0.45, name: "watch_read_start" },
      { t: 1.55, name: "watch_read_end" },
    ],
  },

  radio_call: {
    id: "radio_call",
    name: "Связь по рации",
    description: "NPC или игрок нажимает тангенту на левом плече во время патруля или стойки.",
    duration: 2.4,
    loop: false,
    mode: "override",
    blendIn: 0.22,
    blendOut: 0.30,
    weight: 1.0,
    mask: "leftArmAndHead",
    tracks: {
      neck: [
        { t: 0.0, rot: [0, 0, 0] },
        { t: 0.38, rot: [6, 10, -7] },
        { t: 1.85, rot: [7, 11, -8] },
        { t: 2.4, rot: [0, 0, 0] },
      ],
      head: [
        { t: 0.0, rot: [0, 0, 0] },
        { t: 0.40, rot: [8, 12, -10] },
        { t: 1.85, rot: [9, 13, -11] },
        { t: 2.4, rot: [0, 0, 0] },
      ],
      clavicle_l: [
        { t: 0.0, rot: [0, 0, 0] },
        { t: 0.36, rot: [0, -6, 10] },
        { t: 1.85, rot: [0, -6, 10] },
        { t: 2.4, rot: [0, 0, 0] },
      ],
      upper_arm_l: [
        { t: 0.0, rot: [-8, 0, 8] },
        { t: 0.38, rot: [-68, -28, 32] },
        { t: 1.85, rot: [-66, -28, 31] },
        { t: 2.4, rot: [-8, 0, 8] },
      ],
      forearm_l: [
        { t: 0.0, rot: [-18, -10, 0] },
        { t: 0.40, rot: [-126, -34, 0] },
        { t: 1.85, rot: [-128, -36, 0] },
        { t: 2.4, rot: [-18, -10, 0] },
      ],
      hand_l: [
        { t: 0.0, rot: [0, 0, 0] },
        { t: 0.42, rot: [-14, 15, 0] },
        { t: 1.85, rot: [-14, 15, 0] },
        { t: 2.4, rot: [0, 0, 0] },
      ],
    },
    events: [
      { t: 0.40, name: "radio_ptt_press" },
      { t: 1.88, name: "radio_ptt_release" },
    ],
  },

  wave_signal: {
    id: "wave_signal",
    name: "Жест «За мной»",
    description: "Короткий тактический сигнал правой рукой с подготовкой, рабочим махом и спокойным возвратом.",
    duration: 1.55,
    loop: false,
    mode: "override",
    blendIn: 0.16,
    blendOut: 0.26,
    weight: 1.0,
    mask: "rightArm",
    tracks: {
      chest: [
        { t: 0.0, rot: [0, 0, 0] },
        { t: 0.30, rot: [-2, -6, -2] },
        { t: 0.72, rot: [3, 5, 1] },
        { t: 1.15, rot: [-1, -4, -1] },
        { t: 1.55, rot: [0, 0, 0] },
      ],
      clavicle_r: [
        { t: 0.0, rot: [0, 0, 0] },
        { t: 0.30, rot: [0, 4, -14] },
        { t: 0.70, rot: [0, -10, -8] },
        { t: 1.05, rot: [0, 4, -13] },
        { t: 1.55, rot: [0, 0, 0] },
      ],
      upper_arm_r: [
        { t: 0.0, rot: [-8, 0, -8] },
        { t: 0.30, rot: [-128, -10, -22] },
        { t: 0.68, rot: [-78, 12, -16] },
        { t: 1.02, rot: [-122, -8, -20] },
        { t: 1.55, rot: [-8, 0, -8] },
      ],
      forearm_r: [
        { t: 0.0, rot: [-18, 12, 0] },
        { t: 0.30, rot: [-42, 18, 0] },
        { t: 0.68, rot: [-92, 26, 0] },
        { t: 1.02, rot: [-46, 18, 0] },
        { t: 1.55, rot: [-18, 12, 0] },
      ],
      hand_r: [
        { t: 0.0, rot: [0, 0, 0] },
        { t: 0.32, rot: [-16, 0, 0] },
        { t: 0.70, rot: [22, 0, -6] },
        { t: 1.04, rot: [-14, 0, 0] },
        { t: 1.55, rot: [0, 0, 0] },
      ],
    },
    events: [
      { t: 0.30, name: "signal_raise" },
      { t: 0.68, name: "signal_beckon" },
    ],
  },

  loot_corpse: {
    id: "loot_corpse",
    name: "Обыск НПС (лут трупа)",
    description: "Тактическое колено рядом с павшим бойцом: осмотр разгрузки, извлечение и убирание добычи в подсумок, короткая проверка периметра и обыск пояса (цикл 4.0 с = 80 тиков NpcScavengeGoal).",
    duration: 4.0,
    loop: true,
    mode: "override",
    blendIn: 0.38,
    blendOut: 0.30,
    weight: 1.0,
    mask: {
      spine: 0.90,
      chest: 1.0,
      neck: 1.0,
      head: 1.0,
      clavicle_l: 1.0,
      upper_arm_l: 1.0,
      forearm_l: 1.0,
      hand_l: 1.0,
      clavicle_r: 1.0,
      upper_arm_r: 1.0,
      forearm_r: 1.0,
      hand_r: 1.0,
    },
    props: { looting: true },
    tracks: {
      spine: [
        { t: 0.00, rot: [22, 2, -1] },
        { t: 0.55, rot: [25, 4, -2] },
        { t: 1.35, rot: [24, 1, -1] },
        { t: 1.90, rot: [12, -8, 2] },
        { t: 2.50, rot: [14, 7, -1] },
        { t: 3.15, rot: [26, -5, 2] },
        { t: 3.68, rot: [14, -4, 1] },
        { t: 4.00, rot: [22, 2, -1] },
      ],
      chest: [
        { t: 0.00, rot: [20, 3, -1] },
        { t: 0.55, rot: [24, 7, -3] },
        { t: 1.05, rot: [23, -2, -1] },
        { t: 1.40, rot: [23, 4, -2] },
        { t: 1.92, rot: [10, -13, 3] },
        { t: 2.50, rot: [12, 12, -2] },
        { t: 3.15, rot: [24, -8, 3] },
        { t: 3.68, rot: [12, -7, 2] },
        { t: 4.00, rot: [20, 3, -1] },
      ],
      neck: [
        { t: 0.00, rot: [-10, 2, 0] },
        { t: 0.65, rot: [-6, 5, -1] },
        { t: 1.40, rot: [-5, 2, 0] },
        { t: 1.92, rot: [2, -8, 2] },
        { t: 2.48, rot: [-24, 16, -2] },
        { t: 2.86, rot: [-16, 8, -1] },
        { t: 3.20, rot: [-4, -6, 2] },
        { t: 4.00, rot: [-10, 2, 0] },
      ],
      head: [
        { t: 0.00, rot: [-12, 4, -1] },
        { t: 0.65, rot: [-6, 8, -2] },
        { t: 1.40, rot: [-4, 4, -1] },
        { t: 1.92, rot: [6, -12, 3] },
        { t: 2.48, rot: [-34, 28, -5] },
        { t: 2.86, rot: [-20, 12, -2] },
        { t: 3.20, rot: [-4, -10, 3] },
        { t: 4.00, rot: [-12, 4, -1] },
      ],
      // Left arm: reaches cleanly down onto fallen NPC's chest/shoulder rig (tip y ~ 0.24..0.30m, z ~ 0.50..0.58m)
      clavicle_l: [
        { t: 0.00, rot: [0, -10, -3] },
        { t: 0.65, rot: [0, -14, -5] },
        { t: 1.50, rot: [0, -12, -4] },
        { t: 2.45, rot: [0, -14, -4] },
        { t: 3.20, rot: [0, -8, -2] },
        { t: 4.00, rot: [0, -10, -3] },
      ],
      upper_arm_l: [
        { t: 0.00, rot: [-74, -6, -3] },
        { t: 0.55, rot: [-82, -10, -5] },
        { t: 1.05, rot: [-76, -4, -2] },
        { t: 1.50, rot: [-80, -6, -3] },
        { t: 2.00, rot: [-62, -6, -1] },
        { t: 2.50, rot: [-68, -8, -4] },
        { t: 3.18, rot: [-74, -12, -5] },
        { t: 4.00, rot: [-74, -6, -3] },
      ],
      forearm_l: [
        { t: 0.00, rot: [-14, -8, 0] },
        { t: 0.55, rot: [-10, -10, 0] },
        { t: 1.05, rot: [-22, -6, 0] },
        { t: 1.50, rot: [-12, -10, 0] },
        { t: 2.00, rot: [-26, -8, 0] },
        { t: 2.50, rot: [-16, -12, 0] },
        { t: 3.18, rot: [-18, -14, 0] },
        { t: 4.00, rot: [-14, -8, 0] },
      ],
      hand_l: [
        { t: 0.00, rot: [14, 6, 6] },
        { t: 0.60, rot: [22, 10, 8] },
        { t: 1.50, rot: [16, 8, 6] },
        { t: 2.50, rot: [18, 10, 8] },
        { t: 3.20, rot: [12, 8, 6] },
        { t: 4.00, rot: [14, 6, 6] },
      ],
      // Right arm: active searching hand — reaches down onto corpse rig, grabs item, stows up into own pouch, checks belt
      clavicle_r: [
        { t: 0.00, rot: [0, 10, 3] },
        { t: 0.55, rot: [0, 16, 5] },
        { t: 1.40, rot: [0, 14, 4] },
        { t: 1.92, rot: [0, -4, -6] },
        { t: 2.50, rot: [0, 8, 3] },
        { t: 3.15, rot: [0, 14, 5] },
        { t: 3.68, rot: [0, -2, -5] },
        { t: 4.00, rot: [0, 10, 3] },
      ],
      upper_arm_r: [
        { t: 0.00, rot: [-76, 14, 10] },
        { t: 0.48, rot: [-84, 20, 14] },
        { t: 0.92, rot: [-72, 8, 8] },
        { t: 1.40, rot: [-84, 16, 12] },
        { t: 1.92, rot: [-26, 22, -10] },
        { t: 2.48, rot: [-64, 10, 8] },
        { t: 3.15, rot: [-82, 8, 8] },
        { t: 3.68, rot: [-30, 18, -8] },
        { t: 4.00, rot: [-76, 14, 10] },
      ],
      forearm_r: [
        { t: 0.00, rot: [-14, 10, 0] },
        { t: 0.48, rot: [-10, 14, 0] },
        { t: 0.92, rot: [-24, 8, 0] },
        { t: 1.40, rot: [-10, 12, 0] },
        { t: 1.92, rot: [-112, 34, 0] },
        { t: 2.48, rot: [-22, 8, 0] },
        { t: 3.15, rot: [-12, 10, 0] },
        { t: 3.68, rot: [-104, 30, 0] },
        { t: 4.00, rot: [-14, 10, 0] },
      ],
      hand_r: [
        { t: 0.00, rot: [16, -6, -6] },
        { t: 0.48, rot: [24, -12, -8] },
        { t: 1.40, rot: [-4, -8, -12] },
        { t: 1.92, rot: [-18, 8, 6] },
        { t: 2.48, rot: [14, -6, -6] },
        { t: 3.15, rot: [20, -8, -8] },
        { t: 3.68, rot: [-14, 6, 4] },
        { t: 4.00, rot: [16, -6, -6] },
      ],
    },
    events: [
      { t: 0.45, name: "loot_pat_chest" },
      { t: 1.40, name: "loot_grab_item" },
      { t: 1.92, name: "loot_stow_item" },
      { t: 2.48, name: "loot_scan_around" },
      { t: 3.15, name: "loot_search_pocket" },
      { t: 3.80, name: "loot_cycle_done" },
    ],
  },
});

/**
 * Build a grounded, natural fallen NPC corpse pose (supine on back, relaxed asymmetric limbs)
 * positioned in front of a looting NPC so studio & tests can verify real hand-to-rig reach!
 */
export function buildFallenNpcWorld(position, yaw = 0, terrain = null) {
  const pose = new Pose();
  const gy = terrain ? terrain.heightAt(position.x, position.z) : (position.y || 0);
  // Lying supine: torso depth is 4px = 0.234m, so pelvis center sits 2.1px (~0.123m) above ground.
  const supineY = gy + 2.15 * RIG_METRICS.px;

  pose.setOffset("root", position.x, 0, position.z);
  pose.setRot("root", Quat.fromAxisAngle({ x: 0, y: 1, z: 0 }, yaw));

  // Rotate pelvis -90 deg around X so +Y (head) points toward -Z and +Z (chest front) points UP (+Y)!
  pose.setOffset("pelvis", 0, supineY - RIG_METRICS.pelvisHeight, 0);
  pose.setEuler("pelvis", -Math.PI * 0.5, 0, 0.06);

  // Subtle relaxed spinal settling & head turned to the side
  pose.setEuler("spine", 0.04, 0.03, -0.04);
  pose.setEuler("chest", 0.04, -0.04, 0.03);
  pose.setEuler("neck", -0.06, 0.16, 0.08);
  pose.setEuler("head", -0.08, 0.28, 0.14);

  // Arms sprawled naturally on ground beside torso
  pose.setEuler("clavicle_l", 0, 0, 0.08);
  pose.setEuler("upper_arm_l", -0.10, 0.12, 0.72);
  pose.setEuler("forearm_l", -0.42, -0.28, 0);
  pose.setEuler("hand_l", 0.08, 0, 0.12);

  pose.setEuler("clavicle_r", 0, 0, -0.06);
  pose.setEuler("upper_arm_r", -0.08, -0.10, -0.44);
  pose.setEuler("forearm_r", -0.28, 0.34, 0);
  pose.setEuler("hand_r", 0.06, 0, -0.10);

  // Asymmetric relaxed legs (left slightly bent & turned out, right extended)
  pose.setEuler("thigh_l", -0.22, 0.08, 0.16);
  pose.setEuler("shin_l", 0.36, 0, 0);
  pose.setEuler("foot_l", 0.38, 0, 0.08);

  pose.setEuler("thigh_r", -0.05, -0.06, -0.10);
  pose.setEuler("shin_r", 0.10, 0, 0);
  pose.setEuler("foot_r", 0.44, 0, -0.06);

  return computeWorldTransforms(pose);
}

/**
 * Compute world placement for a fallen NPC lying across in front of a looting NPC so
 * the fallen torso/chest rig sits squarely beneath the looter's searching hands.
 */
export function computeCorpsePlacementForLooter(looterPos, looterYaw, diagYaw = 1.32) {
  const corpseYaw = looterYaw + diagYaw;
  // Supine chest sits ~0.41m along -Z in corpse space; place chest squarely at ~0.52m ahead of looter!
  const chestTargetX = looterPos.x + Math.sin(looterYaw) * 0.52;
  const chestTargetZ = looterPos.z + Math.cos(looterYaw) * 0.52;
  const chestOffX = -Math.sin(corpseYaw) * 0.41;
  const chestOffZ = -Math.cos(corpseYaw) * 0.41;
  return {
    pos: { x: chestTargetX - chestOffX, y: looterPos.y || 0, z: chestTargetZ - chestOffZ },
    yaw: corpseYaw,
  };
}
