/**
 * Analytical Two-Bone Inverse Kinematics with soft extension damping (anti-knee-pop)
 * and anatomically grounded foot-to-surface alignment.
 *
 * Right-handed coordinates: +X = left, +Y = up, +Z = forward.
 * Limbs hang along local -Y; knee bends backwards (+rotX > 0), elbow bends forwards (-rotX < 0).
 */

import { EPS, Quat, Vec3, clamp } from "./math.js";
import { BONE_INDEX, RIG_METRICS } from "./skeleton.js";

/**
 * Softly compresses target distance near full extension so the knee/elbow
 * smoothly decelerates instead of snapping ("popping") into a straight line.
 */
function softClampReach(dist, maxReach, minComfortable, softZone = 0.008) {
  const hardLimit = maxReach * 0.9993;
  const softStart = maxReach * (1 - softZone);
  if (dist > softStart) {
    const excess = dist - softStart;
    const span = hardLimit - softStart;
    return softStart + span * (1 - Math.exp(-excess / span));
  }
  const lowSoftStart = minComfortable * 1.10;
  if (dist < lowSoftStart) {
    const deficit = lowSoftStart - dist;
    const span = Math.max(0.02, lowSoftStart - minComfortable);
    return lowSoftStart - span * (1 - Math.exp(-deficit / span));
  }
  return dist;
}

/**
 * Solve world-space orientations for a 2-bone downward chain (thigh->shin or upper_arm->forearm)
 * given:
 *   rootPos   - world position of hip or shoulder joint
 *   targetPos - desired world position of ankle or wrist
 *   poleDir   - desired world direction of knee (forward) or elbow (backward) bend
 *   len1      - upper bone length
 *   len2      - lower bone length
 *   bendSign  - +1 when positive local X bends joint toward -pole (knee: shin goes back, pole is forward -> bendSign = +1)
 *               -1 when negative local X bends joint (elbow: forearm goes forward, pole is backward -> bendSign = -1)
 *
 * Returns { upperWorldRot, lowerLocalRot, jointWorldPos, endWorldPos, bendAngle, stretchRatio }.
 */
export function solveTwoBoneLimb(rootPos, targetPos, poleDir, len1, len2, bendSign = 1, maxBendRad = 1.82) {
  const toTarget = Vec3.sub(targetPos, rootPos);
  const rawDist = Vec3.len(toTarget);
  const maxReach = len1 + len2;
  // Soft anatomical flexion limit (default ~104 deg for gait; expanded to ~124 deg for half-kneel looting).
  const minComfortable = Math.sqrt(len1 * len1 + len2 * len2 - 2 * len1 * len2 * Math.cos(Math.PI - maxBendRad));
  const minReach = Math.max(Math.abs(len1 - len2) + 0.02, minComfortable);
  const effDist = clamp(softClampReach(rawDist, maxReach, minReach, 0.008), minReach, maxReach * 0.9993);

  const dir = rawDist > EPS ? Vec3.scale(toTarget, 1 / rawDist) : { x: 0, y: -1, z: 0 };

  // Law of cosines for interior hip angle (alpha) and exterior knee bend angle (beta).
  const cosAlpha = clamp((len1 * len1 + effDist * effDist - len2 * len2) / (2 * len1 * effDist), -1, 1);
  const alpha = Math.acos(cosAlpha);

  const cosKneeInner = clamp((len1 * len1 + len2 * len2 - effDist * effDist) / (2 * len1 * len2), -1, 1);
  const kneeBend = Math.PI - Math.acos(cosKneeInner); // 0 = straight, >0 = bent

  // Orthonormalize pole direction perpendicular to root->target axis.
  const poleNorm = Vec3.normalize(poleDir, { x: 0, y: 0, z: 1 });
  let poleOrtho = Vec3.sub(poleNorm, Vec3.scale(dir, Vec3.dot(poleNorm, dir)));
  if (Vec3.lenSq(poleOrtho) < 1e-5) {
    poleOrtho = Vec3.sub({ x: 0, y: 0, z: 1 }, Vec3.scale(dir, dir.z));
    if (Vec3.lenSq(poleOrtho) < 1e-5) {
      poleOrtho = { x: 1, y: 0, z: 0 };
    }
  }
  poleOrtho = Vec3.normalize(poleOrtho);

  // Upper bone direction tilts by +alpha toward poleOrtho (so knee pushes forward along pole).
  const upperDown = Vec3.normalize(
    Vec3.add(Vec3.scale(dir, Math.cos(alpha)), Vec3.scale(poleOrtho, Math.sin(alpha)))
  );

  // Build upper bone world basis:
  //   local -Y = upperDown  => local +Y = -upperDown
  //   For knee (bendSign = +1): local +Z aligns with poleOrtho (forward)
  //   For elbow (bendSign = -1): local +Z aligns with -poleOrtho (forward, while elbow pole points back)
  const localY = Vec3.scale(upperDown, -1);
  const forwardRef = bendSign > 0 ? poleOrtho : Vec3.scale(poleOrtho, -1);
  // Make forward orthogonal to localY, then right (+X) = Y x Z.
  const localX = Vec3.normalize(Vec3.cross(localY, forwardRef), { x: 1, y: 0, z: 0 });
  const localZ = Vec3.normalize(Vec3.cross(localX, localY));
  const upperWorldRot = Quat.fromBasis(localX, localY, localZ);

  // Lower bone rotates purely around local +X by bendSign * kneeBend:
  //   Knee: +kneeBend rotates (0,-1,0) toward -Z (shin bends backward!)
  //   Elbow: -kneeBend rotates (0,-1,0) toward +Z (forearm bends forward!)
  const lowerLocalRot = Quat.fromAxisAngle({ x: 1, y: 0, z: 0 }, bendSign * kneeBend);

  const jointWorldPos = Vec3.addScaled(rootPos, upperDown, len1);
  const lowerWorldRot = Quat.mul(upperWorldRot, lowerLocalRot);
  const lowerDown = Quat.rotateVec3(lowerWorldRot, { x: 0, y: -1, z: 0 });
  const endWorldPos = Vec3.addScaled(jointWorldPos, lowerDown, len2);

  return {
    upperWorldRot,
    lowerLocalRot,
    lowerWorldRot,
    jointWorldPos,
    endWorldPos,
    bendAngle: kneeBend,
    stretchRatio: rawDist / maxReach,
  };
}

/**
 * Apply 2-bone IK to a character leg directly in `pose`, given already-evaluated
 * pelvis world transform, desired ankle world position, foot yaw, surface normal,
 * and heel-to-toe roll pitch.
 *
 * `footPitch` convention:
 *   < 0 : toes lifted (heel strike / dorsiflexion)
 *   > 0 : heel lifted (toe push-off / plantarflexion)
 */
export function solveLegIK(pose, world, side, target) {
  const isLeft = side > 0;
  const thighId = isLeft ? "thigh_l" : "thigh_r";
  const shinId = isLeft ? "shin_l" : "shin_r";
  const footId = isLeft ? "foot_l" : "foot_r";
  const toeId = isLeft ? "toe_l" : "toe_r";

  const pelvisIdx = BONE_INDEX.pelvis;
  const thighIdx = BONE_INDEX[thighId];
  const shinIdx = BONE_INDEX[shinId];
  const footIdx = BONE_INDEX[footId];
  const toeIdx = BONE_INDEX[toeId];

  const pelvisPos = world.worldPos[pelvisIdx];
  const pelvisRot = world.worldRot[pelvisIdx];
  const invPelvisRot = Quat.conjugate(pelvisRot);

  // Exact world hip socket position from current pelvis transform.
  const hipLocal = { x: side * RIG_METRICS.hipHalfWidth, y: 0, z: 0 };
  const hipWorldPos = Vec3.add(pelvisPos, Quat.rotateVec3(pelvisRot, hipLocal));

  // Knee pole vector: strictly forward along foot yaw (slight ~3.5 deg outward toe alignment).
  // Kept horizontal (y = 0) so steep uphill/downhill leg angles never twist knees inward or sideways!
  const poleYaw = target.footYaw + side * 0.06;
  const poleDir = { x: Math.sin(poleYaw), y: 0.0, z: Math.cos(poleYaw) };

  // Anatomical height safety guard: ankle can never rise close to or above the hip socket!
  const safeAnkle = Vec3.clone(target.anklePos);
  const maxAnkleY = hipWorldPos.y - 0.16;
  if (safeAnkle.y > maxAnkleY) {
    safeAnkle.y = maxAnkleY;
  }

  const solved = solveTwoBoneLimb(
    hipWorldPos,
    safeAnkle,
    poleDir,
    RIG_METRICS.thighLength,
    RIG_METRICS.shinLength,
    +1,
    target.maxBendRad ?? 1.82
  );

  // Convert upper-leg world rotation into pelvis-local rotation.
  pose.rot[thighIdx] = Quat.normalize(Quat.mul(invPelvisRot, solved.upperWorldRot));
  pose.rot[shinIdx] = solved.lowerLocalRot;

  // Compute target foot world orientation:
  // Align foot +Y to terrain normal, foot +Z to projected footYaw, then apply pitch (heel/toe roll).
  const normal = Vec3.normalize(target.groundNormal || { x: 0, y: 1, z: 0 });
  const rawForward = { x: Math.sin(target.footYaw), y: 0, z: Math.cos(target.footYaw) };
  // Project forward onto ground plane defined by `normal`.
  const flatForward = Vec3.normalize(
    Vec3.sub(rawForward, Vec3.scale(normal, Vec3.dot(rawForward, normal))),
    rawForward
  );
  const footRight = Vec3.normalize(Vec3.cross(normal, flatForward), { x: 1, y: 0, z: 0 });
  const footForward = Vec3.normalize(Vec3.cross(footRight, normal));
  const groundRot = Quat.fromBasis(footRight, normal, footForward);

  const pitchQ = Quat.fromAxisAngle({ x: 1, y: 0, z: 0 }, target.footPitch || 0);
  const rollQ = Quat.fromAxisAngle({ x: 0, y: 0, z: 1 }, target.footRoll || 0);
  const footWorldRot = Quat.normalize(Quat.mul(Quat.mul(groundRot, pitchQ), rollQ));

  pose.rot[footIdx] = Quat.normalize(Quat.mul(Quat.conjugate(solved.lowerWorldRot), footWorldRot));

  // Toe stays flat on ground during heel-lift push-off (counter-rotates against positive footPitch).
  const toeCounter = target.toeBend !== undefined ? target.toeBend : -Math.max(0, target.footPitch || 0) * 0.85;
  pose.rot[toeIdx] = Quat.fromAxisAngle({ x: 1, y: 0, z: 0 }, clamp(toeCounter, -1.15, 0.35));

  return {
    hipWorldPos,
    kneeWorldPos: solved.jointWorldPos,
    ankleWorldPos: solved.endWorldPos,
    kneeBend: solved.bendAngle,
    stretchRatio: solved.stretchRatio,
  };
}

/**
 * Apply 2-bone IK to a character arm directly in `pose`, given already-evaluated
 * clavicle world transform, desired wrist world position, elbow pole direction,
 * and optional hand local/world orientation.
 *
 * `side`: +1 = left arm (+X), -1 = right arm (-X).
 */
export function solveArmIK(pose, world, side, target) {
  const isLeft = side > 0;
  const clavIdx = isLeft ? BONE_INDEX.clavicle_l : BONE_INDEX.clavicle_r;
  const upperIdx = isLeft ? BONE_INDEX.upper_arm_l : BONE_INDEX.upper_arm_r;
  const foreIdx = isLeft ? BONE_INDEX.forearm_l : BONE_INDEX.forearm_r;
  const handIdx = isLeft ? BONE_INDEX.hand_l : BONE_INDEX.hand_r;

  const clavPos = world.worldPos[clavIdx];
  const clavRot = world.worldRot[clavIdx];
  const invClavRot = Quat.conjugate(clavRot);

  // Exact world shoulder pivot (restPos of upper_arm in clavicle space = [±2px, 0, 0]).
  const shoulderLocal = { x: side * 2.0 * RIG_METRICS.px, y: 0, z: 0 };
  const shoulderWorldPos = Vec3.add(clavPos, Quat.rotateVec3(clavRot, shoulderLocal));

  const poleDir = target.poleDir || { x: side * 0.52, y: -0.42, z: -0.74 };
  const solved = solveTwoBoneLimb(
    shoulderWorldPos,
    target.wristPos,
    poleDir,
    RIG_METRICS.upperArmLength,
    RIG_METRICS.forearmLength,
    -1,
    target.maxBendRad ?? 2.35
  );

  // Convert upper-arm world rotation into clavicle-local rotation.
  pose.rot[upperIdx] = Quat.normalize(Quat.mul(invClavRot, solved.upperWorldRot));
  pose.rot[foreIdx] = solved.lowerLocalRot;

  if (target.handWorldRot) {
    pose.rot[handIdx] = Quat.normalize(Quat.mul(Quat.conjugate(solved.lowerWorldRot), target.handWorldRot));
  } else if (target.handLocalEuler) {
    pose.rot[handIdx] = Quat.fromEulerYXZ(
      target.handLocalEuler.pitch || 0,
      target.handLocalEuler.yaw || 0,
      target.handLocalEuler.roll || 0
    );
  } else {
    pose.rot[handIdx] = Quat.identity();
  }

  return {
    shoulderWorldPos,
    elbowWorldPos: solved.jointWorldPos,
    wristWorldPos: solved.endWorldPos,
    elbowBend: solved.bendAngle,
    stretchRatio: solved.stretchRatio,
  };
}

/**
 * Given a desired ground contact point under the foot center, ground normal, yaw,
 * and heel-to-toe pitch, compute the exact world position of the ankle joint so
 * the lowest point of the boot (heel or ball of foot) stays flush with the ground
 * without sinking or floating!
 */
export function computeAnklePosForGroundContact(groundPos, groundNormal, footYaw, footPitch, footLift = 0) {
  const n = Vec3.normalize(groundNormal || { x: 0, y: 1, z: 0 });
  const rawFwd = { x: Math.sin(footYaw), y: 0, z: Math.cos(footYaw) };
  const fwd = Vec3.normalize(Vec3.sub(rawFwd, Vec3.scale(n, Vec3.dot(rawFwd, n))), rawFwd);

  const h = RIG_METRICS.ankleHeight;
  const ballZ = RIG_METRICS.footBallForward;
  const heelZ = RIG_METRICS.footBack;

  if (footPitch >= 0) {
    // Heel lifting / pushing off on the ball of the foot:
    // Pivot around the ball at (0, 0, +ballZ) in foot-flat frame.
    const c = Math.cos(footPitch);
    const s = Math.sin(footPitch);
    // Vector from ball pivot to ankle in flat foot frame is (0, +h, -ballZ).
    // Rotate by +footPitch around +X: y' = y*c - z*s, z' = y*s + z*c
    const dy = h * c + ballZ * s;
    const dz = ballZ + (h * s - ballZ * c);
    return Vec3.add(
      Vec3.addScaled(groundPos, n, dy + footLift),
      Vec3.scale(fwd, dz)
    );
  } else {
    // Heel strike / toes lifted (footPitch < 0):
    // Pivot around heel at (0, 0, -heelZ).
    const c = Math.cos(footPitch);
    const s = Math.sin(footPitch);
    // Vector from heel pivot to ankle is (0, +h, +heelZ).
    const dy = h * c - heelZ * s;
    const dz = -heelZ + (h * s + heelZ * c);
    return Vec3.add(
      Vec3.addScaled(groundPos, n, dy + footLift),
      Vec3.scale(fwd, dz)
    );
  }
}
