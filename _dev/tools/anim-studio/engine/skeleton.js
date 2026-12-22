/**
 * Articulated 21-bone Minecraft-proportioned humanoid skeleton for Project Y.
 *
 * Authentic Minecraft PlayerModel proportions (1 px = 0.0586 m, total = 32 px = 1.875 m):
 *   Legs  : 12 px (0.703 m) — 4×12×4 px each, hip X = ±2.0 px (±0.117 m)
 *           thigh = 6.0 px (0.352 m), shin = 4.6 px (0.270 m), ankle/boot = 1.4 px (0.082 m)
 *   Torso : 12 px (0.703 m) — 8×12×4 px split into pelvis (4 px) + spine (3 px) + chest (5 px)
 *   Head  :  8 px (0.469 m) — 8×8×8 px cube (+ outer hat/helmet layer), neck pivot at Y = 24 px (1.406 m)
 *   Arms  : 12 px (0.703 m) — 4×12×4 px each, shoulder pivot at X = ±6.0 px (±0.352 m), Y = 22.0 px (1.289 m)
 *           upper_arm = 5.0 px (0.293 m), forearm = 3.8 px (0.223 m), hand = 1.2 px (0.070 m) + 2 px shoulder cap above pivot
 *
 * Right-handed axes: +X = character LEFT, +Y = UP, +Z = FORWARD.
 */

import { Quat, Vec3, clamp } from "./math.js";

export const MC_PX = 0.0586; // Exact Minecraft player scale (0.9375 / 16 blocks per pixel)

export const RIG_METRICS = Object.freeze({
  px: MC_PX,
  totalHeight: 32 * MC_PX,          // 1.875 m
  pelvisHeight: 12 * MC_PX,         // 0.703 m (hip pivot)
  hipHalfWidth: 2.0 * MC_PX,        // 0.117 m (legs touch cleanly at X = 0!)
  thighLength: 6.0 * MC_PX,         // 0.352 m
  shinLength: 4.6 * MC_PX,          // 0.270 m
  ankleHeight: 1.4 * MC_PX,         // 0.082 m (6.0 + 4.6 + 1.4 = 12.0 px!)
  footBack: 2.0 * MC_PX,            // 0.117 m (exact 4×4 px Minecraft boot!)
  footBallForward: 1.15 * MC_PX,    // 0.067 m (toe bend crease)
  footTipForward: 2.0 * MC_PX,      // 0.117 m (front of 4×4 px boot)
  footHalfWidth: 2.0 * MC_PX,       // 0.117 m
  upperArmLength: 5.0 * MC_PX,      // 0.293 m (shoulder pivot at Y=22px -> elbow at Y=17px)
  forearmLength: 3.8 * MC_PX,       // 0.223 m (elbow Y=17px -> wrist Y=13.2px)
  handLength: 1.2 * MC_PX,          // 0.070 m (wrist Y=13.2px -> bottom Y=12.0px)
  shoulderHalfWidth: 6.0 * MC_PX,   // 0.352 m (4 px chest half-width + 2 px arm half-width)
});

/**
 * Bone descriptors in strict topological parent-before-child order.
 * `restPos` is offset in parent bone space.
 * `dir` is the bone's visual axis in its own local space (used for debug bones & IK).
 */
export const BONE_DEFS = Object.freeze([
  { id: "root",        parent: null,          restPos: [0, 0, 0],                             length: 0.10,            dir: [0, 0, 1],  group: "root" },
  { id: "pelvis",      parent: "root",        restPos: [0, 12.0 * MC_PX, 0],                  length: 4.0 * MC_PX,     dir: [0, 1, 0],  group: "pelvis" },
  { id: "spine",       parent: "pelvis",      restPos: [0, 4.0 * MC_PX, 0],                   length: 3.0 * MC_PX,     dir: [0, 1, 0],  group: "torso" },
  { id: "chest",       parent: "spine",       restPos: [0, 3.0 * MC_PX, 0],                   length: 5.0 * MC_PX,     dir: [0, 1, 0],  group: "torso" },
  { id: "neck",        parent: "chest",       restPos: [0, 5.0 * MC_PX, 0],                   length: 0.3 * MC_PX,     dir: [0, 1, 0],  group: "head" },
  { id: "head",        parent: "neck",        restPos: [0, 0.0, 0],                           length: 8.0 * MC_PX,     dir: [0, 1, 0],  group: "head" },

  // Left arm (+X): clavicle runs from torso side edge (±4 px) to arm center (±6 px) at Y = 22 px (3 px above chest base Y=19px)
  { id: "clavicle_l",  parent: "chest",       restPos: [4.0 * MC_PX, 3.0 * MC_PX, 0],         length: 2.0 * MC_PX,     dir: [1, 0, 0],  group: "arm_l" },
  { id: "upper_arm_l", parent: "clavicle_l",  restPos: [2.0 * MC_PX, 0.0, 0],                 length: 5.0 * MC_PX,     dir: [0, -1, 0], group: "arm_l" },
  { id: "forearm_l",   parent: "upper_arm_l", restPos: [0, -5.0 * MC_PX, 0],                  length: 3.8 * MC_PX,     dir: [0, -1, 0], group: "arm_l" },
  { id: "hand_l",      parent: "forearm_l",   restPos: [0, -3.8 * MC_PX, 0],                  length: 1.2 * MC_PX,     dir: [0, -1, 0], group: "arm_l" },

  // Right arm (-X)
  { id: "clavicle_r",  parent: "chest",       restPos: [-4.0 * MC_PX, 3.0 * MC_PX, 0],        length: 2.0 * MC_PX,     dir: [-1, 0, 0], group: "arm_r" },
  { id: "upper_arm_r", parent: "clavicle_r",  restPos: [-2.0 * MC_PX, 0.0, 0],                length: 5.0 * MC_PX,     dir: [0, -1, 0], group: "arm_r" },
  { id: "forearm_r",   parent: "upper_arm_r", restPos: [0, -5.0 * MC_PX, 0],                  length: 3.8 * MC_PX,     dir: [0, -1, 0], group: "arm_r" },
  { id: "hand_r",      parent: "forearm_r",   restPos: [0, -3.8 * MC_PX, 0],                  length: 1.2 * MC_PX,     dir: [0, -1, 0], group: "arm_r" },

  // Left leg (+X)
  { id: "thigh_l",     parent: "pelvis",      restPos: [2.0 * MC_PX, 0, 0],                   length: 6.0 * MC_PX,     dir: [0, -1, 0], group: "leg_l" },
  { id: "shin_l",      parent: "thigh_l",     restPos: [0, -6.0 * MC_PX, 0],                  length: 4.6 * MC_PX,     dir: [0, -1, 0], group: "leg_l" },
  { id: "foot_l",      parent: "shin_l",      restPos: [0, -4.6 * MC_PX, 0],                  length: 1.15 * MC_PX,    dir: [0, 0, 1],  group: "leg_l" },
  { id: "toe_l",       parent: "foot_l",      restPos: [0, -1.4 * MC_PX, 1.15 * MC_PX],       length: 0.85 * MC_PX,    dir: [0, 0, 1],  group: "leg_l" },

  // Right leg (-X)
  { id: "thigh_r",     parent: "pelvis",      restPos: [-2.0 * MC_PX, 0, 0],                  length: 6.0 * MC_PX,     dir: [0, -1, 0], group: "leg_r" },
  { id: "shin_r",      parent: "thigh_r",     restPos: [0, -6.0 * MC_PX, 0],                  length: 4.6 * MC_PX,     dir: [0, -1, 0], group: "leg_r" },
  { id: "foot_r",      parent: "shin_r",      restPos: [0, -4.6 * MC_PX, 0],                  length: 1.15 * MC_PX,    dir: [0, 0, 1],  group: "leg_r" },
  { id: "toe_r",       parent: "foot_r",      restPos: [0, -1.4 * MC_PX, 1.15 * MC_PX],       length: 0.85 * MC_PX,    dir: [0, 0, 1],  group: "leg_r" },
]);

export const BONE_INDEX = Object.freeze(
  Object.fromEntries(BONE_DEFS.map((b, i) => [b.id, i]))
);

export const BONE_COUNT = BONE_DEFS.length;

/** Reusable anatomical bone masks for layered animation blending. */
export const BONE_MASKS = Object.freeze({
  fullBody: createMask(() => 1),
  lowerBody: createMask((b) => (b.group === "pelvis" || b.group === "leg_l" || b.group === "leg_r" ? 1 : 0)),
  upperBody: createMask((b) =>
    b.group === "torso" || b.group === "head" || b.group === "arm_l" || b.group === "arm_r" ? 1 : 0
  ),
  upperBodySoftSpine: createMask((b) => {
    if (b.id === "spine") return 0.55;
    if (b.id === "chest") return 0.85;
    if (b.group === "head") return 0.45;
    if (b.group === "arm_l" || b.group === "arm_r") return 1.0;
    return 0;
  }),
  rightArm: createMask((b) => (b.group === "arm_r" ? 1 : b.id === "chest" ? 0.25 : 0)),
  leftArm: createMask((b) => (b.group === "arm_l" ? 1 : b.id === "chest" ? 0.25 : 0)),
  leftArmAndHead: createMask((b) => {
    if (b.group === "arm_l") return 1;
    if (b.id === "neck") return 0.45;
    if (b.id === "head") return 0.7;
    if (b.id === "chest") return 0.2;
    return 0;
  }),
  headOnly: createMask((b) => (b.group === "head" ? 1 : 0)),
});

export function createMask(fn) {
  const weights = new Float32Array(BONE_COUNT);
  for (let i = 0; i < BONE_COUNT; i++) {
    weights[i] = clamp(fn(BONE_DEFS[i], i), 0, 1);
  }
  return weights;
}

/**
 * Resolve a clip mask specification (preset name or { boneId/group: weight }) to a Float32Array.
 */
export function resolveMask(spec) {
  if (!spec) return BONE_MASKS.fullBody;
  if (spec instanceof Float32Array) return spec;
  if (typeof spec === "string" && BONE_MASKS[spec]) return BONE_MASKS[spec];
  if (typeof spec === "object") {
    return createMask((b) => {
      if (typeof spec[b.id] === "number") return spec[b.id];
      if (typeof spec[b.group] === "number") return spec[b.group];
      return typeof spec.default === "number" ? spec.default : 0;
    });
  }
  return BONE_MASKS.fullBody;
}

/**
 * Local skeletal pose: each bone has a rotation quaternion and an optional
 * local position offset (added on top of restPos, mainly used by root & pelvis).
 */
export class Pose {
  constructor() {
    this.rot = Array.from({ length: BONE_COUNT }, () => Quat.identity());
    this.posOffset = Array.from({ length: BONE_COUNT }, () => Vec3.create(0, 0, 0));
  }

  reset() {
    for (let i = 0; i < BONE_COUNT; i++) {
      this.rot[i] = Quat.identity();
      this.posOffset[i] = Vec3.create(0, 0, 0);
    }
    return this;
  }

  clone() {
    const p = new Pose();
    for (let i = 0; i < BONE_COUNT; i++) {
      p.rot[i] = Quat.clone(this.rot[i]);
      p.posOffset[i] = Vec3.clone(this.posOffset[i]);
    }
    return p;
  }

  setRot(boneId, q) {
    const idx = BONE_INDEX[boneId];
    if (idx !== undefined) this.rot[idx] = q;
  }

  setEuler(boneId, pitch, yaw = 0, roll = 0) {
    const idx = BONE_INDEX[boneId];
    if (idx !== undefined) this.rot[idx] = Quat.fromEulerYXZ(pitch, yaw, roll);
  }

  mulEuler(boneId, pitch, yaw = 0, roll = 0) {
    const idx = BONE_INDEX[boneId];
    if (idx !== undefined) {
      this.rot[idx] = Quat.normalize(Quat.mul(this.rot[idx], Quat.fromEulerYXZ(pitch, yaw, roll)));
    }
  }

  setOffset(boneId, x, y, z) {
    const idx = BONE_INDEX[boneId];
    if (idx !== undefined) this.posOffset[idx] = { x, y, z };
  }

  /** Blend `other` over `this` in-place using global weight and optional bone mask. */
  blendOver(other, weight, mask = BONE_MASKS.fullBody) {
    if (weight <= 0) return this;
    const wGlobal = clamp(weight, 0, 1);
    for (let i = 0; i < BONE_COUNT; i++) {
      const w = wGlobal * mask[i];
      if (w <= 0) continue;
      this.rot[i] = Quat.slerp(this.rot[i], other.rot[i], w);
      this.posOffset[i] = Vec3.lerp(this.posOffset[i], other.posOffset[i], w);
    }
    return this;
  }

  /** Apply `additive` delta rotations & offsets on top of `this` in-place. */
  applyAdditive(additive, weight, mask = BONE_MASKS.fullBody) {
    if (weight <= 0) return this;
    const wGlobal = clamp(weight, 0, 1);
    for (let i = 0; i < BONE_COUNT; i++) {
      const w = wGlobal * mask[i];
      if (w <= 0) continue;
      const deltaQ = Quat.scaleAngle(additive.rot[i], w);
      this.rot[i] = Quat.normalize(Quat.mul(this.rot[i], deltaQ));
      this.posOffset[i] = Vec3.addScaled(this.posOffset[i], additive.posOffset[i], w);
    }
    return this;
  }
}

/**
 * Forward kinematics: evaluates world position and orientation for every bone.
 */
export function computeWorldTransforms(pose) {
  const worldPos = new Array(BONE_COUNT);
  const worldRot = new Array(BONE_COUNT);

  for (let i = 0; i < BONE_COUNT; i++) {
    const def = BONE_DEFS[i];
    const localPos = {
      x: def.restPos[0] + pose.posOffset[i].x,
      y: def.restPos[1] + pose.posOffset[i].y,
      z: def.restPos[2] + pose.posOffset[i].z,
    };
    if (def.parent === null) {
      worldPos[i] = localPos;
      worldRot[i] = Quat.normalize(pose.rot[i]);
    } else {
      const p = BONE_INDEX[def.parent];
      const rotated = Quat.rotateVec3(worldRot[p], localPos);
      worldPos[i] = Vec3.add(worldPos[p], rotated);
      worldRot[i] = Quat.normalize(Quat.mul(worldRot[p], pose.rot[i]));
    }
  }
  return { worldPos, worldRot };
}

/**
 * Helper to compute the world position of a point attached to a specific bone.
 */
export function bonePointToWorld(world, boneId, localPoint) {
  const idx = BONE_INDEX[boneId];
  return Vec3.add(world.worldPos[idx], Quat.rotateVec3(world.worldRot[idx], localPoint));
}
