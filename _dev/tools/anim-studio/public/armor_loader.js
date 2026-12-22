/**
 * Project Y Real OBJ Armor Loader & Automatic 21-Bone Linear Blend Skinner!
 *
 * Loads genuine Stalcraft 2019 armor .obj meshes & textures directly from
 * `mods/05-raidpack-content/src/main/resources/assets/raidpack/` and builds
 * GPU-ready skinned vertex buffers in two comparable modes:
 *   1. 'skinned' (21-bone articulated LBS): smoothly weights vertices across
 *      pelvis/spine/chest, upper_arm/forearm/hand, and thigh/shin/foot/toe so
 *      armor like Bulat bends naturally at the knees, elbows, waist, and boots!
 *   2. 'rigid6' (current 6-part rigid Minecraft mode): binds each OBJ group to a
 *      single bone (head, chest, upper_arm, thigh) for direct side-by-side comparison.
 */

import { smoothstep, clamp } from "/engine/math.js";
import { BONE_INDEX, MC_PX, RIG_METRICS } from "/engine/skeleton.js";

// Armor OBJ meshes are authored at 1/16 block scale (height 0..2.0m = 32 * 0.0625m).
// Scaling by 0.9375 matches Minecraft's PlayerModel & our exact MC_PX = 0.0586m skeleton!
const ARMOR_TO_RIG_SCALE = MC_PX / 0.0625; // = 0.9376

/**
 * Parse a Project Y armor .obj file into grouped triangles with positions, normals, UVs.
 */
export function parseArmorObj(text) {
  const positions = [];
  const uvs = [];
  const normals = [];
  const groups = new Map();
  let currentName = "body";

  const getGroup = (name) => {
    const key = name.toLowerCase();
    if (!groups.has(key)) groups.set(key, []);
    return groups.get(key);
  };

  const lines = text.split(/\r?\n/);
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i].trim();
    if (!line || line.startsWith("#")) continue;
    if (line.startsWith("v ")) {
      const p = line.split(/\s+/);
      positions.push([
        parseFloat(p[1]) * ARMOR_TO_RIG_SCALE,
        parseFloat(p[2]) * ARMOR_TO_RIG_SCALE,
        parseFloat(p[3]) * ARMOR_TO_RIG_SCALE,
      ]);
    } else if (line.startsWith("vt ")) {
      const p = line.split(/\s+/);
      // OBJ V is bottom-origin; our WebGL textures use top-origin (UNPACK_FLIP_Y_WEBGL = false).
      uvs.push([parseFloat(p[1]), 1.0 - parseFloat(p[2])]);
    } else if (line.startsWith("vn ")) {
      const p = line.split(/\s+/);
      normals.push([parseFloat(p[1]), parseFloat(p[2]), parseFloat(p[3])]);
    } else if (line.startsWith("o ") || line.startsWith("g ")) {
      currentName = line.slice(2).trim() || "body";
    } else if (line.startsWith("f ")) {
      const tokens = line.split(/\s+/).slice(1);
      if (tokens.length < 3) continue;
      const faceVerts = tokens.map((tok) => {
        const parts = tok.split("/");
        const vi = parseInt(parts[0], 10);
        const ti = parts[1] ? parseInt(parts[1], 10) : 0;
        const ni = parts[2] ? parseInt(parts[2], 10) : 0;
        const pos = positions[vi < 0 ? positions.length + vi : vi - 1] || [0, 0, 0];
        const uv = ti ? (uvs[ti < 0 ? uvs.length + ti : ti - 1] || [0, 0]) : [0, 0];
        const norm = ni ? (normals[ni < 0 ? normals.length + ni : ni - 1] || [0, 1, 0]) : null;
        return { pos, uv, norm };
      });
      const grp = getGroup(currentName);
      // Fan triangulate quads/ngons
      for (let k = 1; k + 1 < faceVerts.length; k++) {
        const a = faceVerts[0], b = faceVerts[k], c = faceVerts[k + 1];
        let fn = null;
        if (!a.norm || !b.norm || !c.norm) {
          const e1x = b.pos[0] - a.pos[0], e1y = b.pos[1] - a.pos[1], e1z = b.pos[2] - a.pos[2];
          const e2x = c.pos[0] - a.pos[0], e2y = c.pos[1] - a.pos[1], e2z = c.pos[2] - a.pos[2];
          const nx = e1y * e2z - e1z * e2y;
          const ny = e1z * e2x - e1x * e2z;
          const nz = e1x * e2y - e1y * e2x;
          const l = Math.hypot(nx, ny, nz) || 1;
          fn = [nx / l, ny / l, nz / l];
        }
        grp.push(
          { pos: a.pos, norm: a.norm || fn, uv: a.uv },
          { pos: b.pos, norm: b.norm || fn, uv: b.uv },
          { pos: c.pos, norm: c.norm || fn, uv: c.uv }
        );
      }
    }
  }

  return groups;
}

/**
 * Compute smooth 2-bone skin weights [b0, b1, w0, w1] for a vertex belonging to an OBJ group.
 * Joint heights directly derive from RIG_METRICS so weights align accurately with the skeleton!
 */
function computeVertexWeights(groupName, pos, mode) {
  const y = pos[1];
  const z = pos[2];

  // Rigid 6-part mode (matches LegacyArmorModel in game for side-by-side comparison)
  if (mode === "rigid6") {
    if (groupName === "head") return [BONE_INDEX.head, BONE_INDEX.head, 1, 0];
    if (groupName === "arm_l" || groupName === "servo_l") return [BONE_INDEX.upper_arm_l, BONE_INDEX.upper_arm_l, 1, 0];
    if (groupName === "arm_r" || groupName === "servo_r") return [BONE_INDEX.upper_arm_r, BONE_INDEX.upper_arm_r, 1, 0];
    if (groupName === "leg_l" || groupName === "servo_leg_l") return [BONE_INDEX.thigh_l, BONE_INDEX.thigh_l, 1, 0];
    if (groupName === "leg_r" || groupName === "servo_leg_r") return [BONE_INDEX.thigh_r, BONE_INDEX.thigh_r, 1, 0];
    return [BONE_INDEX.chest, BONE_INDEX.chest, 1, 0];
  }

  // Articulated 21-bone smooth Dual Quaternion Skinning!
  // Helmet, gas mask, filter canister, visor, and hood are rigid headwear: bind 100% to `head`
  // so steep torso leans (crouch, sprint, corpse looting) NEVER stretch the mask or filter!
  if (groupName === "head") {
    return [BONE_INDEX.head, BONE_INDEX.head, 1, 0];
  }

  if (groupName === "body" || groupName === "servo" || groupName === "hoses" || groupName === "default") {
    // Pelvis (12..16 px) -> Spine (16..19 px) -> Chest (19..24 px)
    const pelvisTop = 15.8 * MC_PX;
    const spineTop = 19.2 * MC_PX;
    if (y < pelvisTop) {
      const t = smoothstep(pelvisTop - 1.3 * MC_PX, pelvisTop + 0.8 * MC_PX, y);
      return [BONE_INDEX.pelvis, BONE_INDEX.spine, 1 - t, t];
    }
    if (y < spineTop + 0.9 * MC_PX) {
      const t = smoothstep(spineTop - 1.0 * MC_PX, spineTop + 0.9 * MC_PX, y);
      return [BONE_INDEX.spine, BONE_INDEX.chest, 1 - t, t];
    }
    return [BONE_INDEX.chest, BONE_INDEX.chest, 1, 0];
  }

  if (groupName === "arm_l" || groupName === "servo_l" || groupName === "arm_r" || groupName === "servo_r") {
    const isLeft = groupName.endsWith("_l");
    const upper = isLeft ? BONE_INDEX.upper_arm_l : BONE_INDEX.upper_arm_r;
    const fore = isLeft ? BONE_INDEX.forearm_l : BONE_INDEX.forearm_r;
    const hand = isLeft ? BONE_INDEX.hand_l : BONE_INDEX.hand_r;
    const shoulderBlendStart = 21.4 * MC_PX;
    const elbowY = 17.0 * MC_PX;
    const wristY = 13.2 * MC_PX;
    if (y >= shoulderBlendStart) {
      const wChest = smoothstep(shoulderBlendStart, 24.0 * MC_PX, y) * 0.44;
      return [upper, BONE_INDEX.chest, 1 - wChest, wChest];
    }
    if (y >= elbowY - 1.05 * MC_PX) {
      const wUpper = smoothstep(elbowY - 1.05 * MC_PX, elbowY + 1.05 * MC_PX, y);
      return [upper, fore, wUpper, 1 - wUpper];
    }
    if (y >= wristY - 0.65 * MC_PX) {
      const wFore = smoothstep(wristY - 0.65 * MC_PX, wristY + 0.65 * MC_PX, y);
      return [fore, hand, wFore, 1 - wFore];
    }
    return [hand, hand, 1, 0];
  }

  if (groupName === "leg_l" || groupName === "servo_leg_l" || groupName === "leg_r" || groupName === "servo_leg_r") {
    const isLeft = groupName.endsWith("_l");
    const thigh = isLeft ? BONE_INDEX.thigh_l : BONE_INDEX.thigh_r;
    const shin = isLeft ? BONE_INDEX.shin_l : BONE_INDEX.shin_r;
    const foot = isLeft ? BONE_INDEX.foot_l : BONE_INDEX.foot_r;
    const toe = isLeft ? BONE_INDEX.toe_l : BONE_INDEX.toe_r;
    const kneeY = 6.0 * MC_PX;
    const ankleY = 1.4 * MC_PX;
    const toeZ = RIG_METRICS.footBallForward;

    if (y >= 10.85 * MC_PX) {
      const t = smoothstep(10.85 * MC_PX, 12.2 * MC_PX, y) * 0.42;
      return [thigh, BONE_INDEX.pelvis, 1 - t, t];
    }
    if (y >= kneeY - 1.15 * MC_PX) {
      const wThigh = smoothstep(kneeY - 1.15 * MC_PX, kneeY + 1.15 * MC_PX, y);
      return [thigh, shin, wThigh, 1 - wThigh];
    }
    if (y >= ankleY + 0.55 * MC_PX) {
      return [shin, shin, 1, 0];
    }
    if (y >= ankleY - 0.45 * MC_PX) {
      const wShin = smoothstep(ankleY - 0.45 * MC_PX, ankleY + 0.55 * MC_PX, y);
      return [shin, foot, wShin, 1 - wShin];
    }
    if (z > toeZ - 0.35 * MC_PX) {
      const wToe = clamp(smoothstep(toeZ - 0.35 * MC_PX, toeZ + 0.45 * MC_PX, z), 0, 1);
      return [foot, toe, 1 - wToe, wToe];
    }
    return [foot, foot, 1, 0];
  }

  return [BONE_INDEX.chest, BONE_INDEX.chest, 1, 0];
}

function lerpArmorVert(a, b, t) {
  let nx = a.norm[0] + (b.norm[0] - a.norm[0]) * t;
  let ny = a.norm[1] + (b.norm[1] - a.norm[1]) * t;
  let nz = a.norm[2] + (b.norm[2] - a.norm[2]) * t;
  const l = Math.hypot(nx, ny, nz);
  if (l > 1e-6) { nx /= l; ny /= l; nz /= l; }
  return {
    pos: [
      a.pos[0] + (b.pos[0] - a.pos[0]) * t,
      a.pos[1] + (b.pos[1] - a.pos[1]) * t,
      a.pos[2] + (b.pos[2] - a.pos[2]) * t,
    ],
    norm: [nx, ny, nz],
    uv: [a.uv[0] + (b.uv[0] - a.uv[0]) * t, a.uv[1] + (b.uv[1] - a.uv[1]) * t],
  };
}

function sliceTrianglesAlongPlanes(verts, axis, planes, maxYLimit = Infinity) {
  let cur = verts;
  for (const plane of planes) {
    const next = [];
    for (let i = 0; i + 2 < cur.length; i += 3) {
      const v0 = cur[i], v1 = cur[i + 1], v2 = cur[i + 2];
      if (axis === 2 && Math.min(v0.pos[1], v1.pos[1], v2.pos[1]) > maxYLimit) {
        next.push(v0, v1, v2);
        continue;
      }
      const d0 = v0.pos[axis] - plane;
      const d1 = v1.pos[axis] - plane;
      const d2 = v2.pos[axis] - plane;
      const pos = (d0 > 1e-5 ? 1 : 0) + (d1 > 1e-5 ? 1 : 0) + (d2 > 1e-5 ? 1 : 0);
      const neg = (d0 < -1e-5 ? 1 : 0) + (d1 < -1e-5 ? 1 : 0) + (d2 < -1e-5 ? 1 : 0);
      if (pos === 0 || neg === 0) {
        next.push(v0, v1, v2);
        continue;
      }
      const soloPos = pos === 1;
      let a, b, c, da, db, dc;
      if ((soloPos && d0 > 1e-5) || (!soloPos && d0 < -1e-5)) {
        a = v0; b = v1; c = v2; da = d0; db = d1; dc = d2;
      } else if ((soloPos && d1 > 1e-5) || (!soloPos && d1 < -1e-5)) {
        a = v1; b = v2; c = v0; da = d1; db = d2; dc = d0;
      } else {
        a = v2; b = v0; c = v1; da = d2; db = d0; dc = d1;
      }
      const mAB = lerpArmorVert(a, b, da / (da - db));
      const mAC = lerpArmorVert(a, c, da / (da - dc));
      next.push(a, mAB, mAC);
      if (Math.abs(db) > 1e-5) next.push(mAB, b, c);
      if (Math.abs(dc) > 1e-5) next.push(mAB, c, mAC);
    }
    cur = next;
  }
  return cur;
}

function sliceArmorGroupsForArticulation(parsedGroups) {
  const out = new Map();
  for (const [groupName, verts] of parsedGroups.entries()) {
    if (groupName === "head") {
      out.set(groupName, verts);
    } else if (groupName === "arm_l" || groupName === "arm_r" || groupName === "servo_l" || groupName === "servo_r") {
      out.set(groupName, sliceTrianglesAlongPlanes(verts, 1,
        [13.2, 14.8, 16.2, 17.0, 17.8, 19.6, 21.4, 22.8].map((p) => p * MC_PX)));
    } else if (groupName === "leg_l" || groupName === "leg_r" || groupName === "servo_leg_l" || groupName === "servo_leg_r") {
      const ySliced = sliceTrianglesAlongPlanes(verts, 1,
        [1.4, 2.4, 4.4, 5.2, 6.0, 6.8, 8.8, 10.85].map((p) => p * MC_PX));
      out.set(groupName, sliceTrianglesAlongPlanes(ySliced, 2, [RIG_METRICS.footBallForward], 2.2 * MC_PX));
    } else if (groupName === "body" || groupName === "servo" || groupName === "hoses") {
      out.set(groupName, sliceTrianglesAlongPlanes(verts, 1,
        [14.0, 15.8, 17.5, 19.2, 20.8].map((p) => p * MC_PX)));
    } else {
      out.set(groupName, verts);
    }
  }
  return out;
}

/**
 * Pack parsed OBJ groups into an interleaved Float32Array matching our WebGL2 LBS layout:
 * [pos(3), normal(3), uv(2), color(3), boneIdx(2), boneWeight(2)] = 15 floats/vertex.
 */
export function buildSkinnedArmorBuffer(gl, parsedGroups, mode = "skinned", excludeHead = false) {
  let totalVerts = 0;
  for (const [groupName, list] of parsedGroups.entries()) {
    if (excludeHead && groupName === "head") continue;
    totalVerts += list.length;
  }

  const data = new Float32Array(totalVerts * 15);
  let off = 0;
  for (const [groupName, verts] of parsedGroups.entries()) {
    if (excludeHead && groupName === "head") continue;
    for (let i = 0; i < verts.length; i++) {
      const v = verts[i];
      const [b0, b1, w0, w1] = computeVertexWeights(groupName, v.pos, mode);
      data[off++] = v.pos[0];
      data[off++] = v.pos[1];
      data[off++] = v.pos[2];
      data[off++] = v.norm[0];
      data[off++] = v.norm[1];
      data[off++] = v.norm[2];
      data[off++] = v.uv[0];
      data[off++] = v.uv[1];
      data[off++] = 1.0;
      data[off++] = 1.0;
      data[off++] = 1.0;
      data[off++] = b0;
      data[off++] = b1;
      data[off++] = w0;
      data[off++] = w1;
    }
  }

  const vao = gl.createVertexArray();
  const vbo = gl.createBuffer();
  gl.bindVertexArray(vao);
  gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
  gl.bufferData(gl.ARRAY_BUFFER, data, gl.STATIC_DRAW);

  const stride = 15 * 4;
  gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 3, gl.FLOAT, false, stride, 0);      // aPos
  gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1, 3, gl.FLOAT, false, stride, 3 * 4);  // aNormal
  gl.enableVertexAttribArray(2); gl.vertexAttribPointer(2, 2, gl.FLOAT, false, stride, 6 * 4);  // aUv
  gl.enableVertexAttribArray(3); gl.vertexAttribPointer(3, 3, gl.FLOAT, false, stride, 8 * 4);  // aColor
  gl.enableVertexAttribArray(4); gl.vertexAttribPointer(4, 2, gl.FLOAT, false, stride, 11 * 4); // aBones
  gl.enableVertexAttribArray(5); gl.vertexAttribPointer(5, 2, gl.FLOAT, false, stride, 13 * 4); // aWeights
  gl.bindVertexArray(null);

  return { vao, vbo, count: totalVerts };
}

/**
 * Fetch an armor suit (OBJ + texture) from the local studio server and upload both
 * articulated ('skinned') and 6-part rigid ('rigid6') GPU buffers.
 */
export async function loadProjectYArmor(gl, entry) {
  const [objResp, img] = await Promise.all([
    fetch(entry.modelUrl).then((r) => {
      if (!r.ok) throw new Error(`Failed to fetch armor OBJ (${r.status})`);
      return r.text();
    }),
    new Promise((resolve, reject) => {
      const image = new Image();
      image.crossOrigin = "anonymous";
      image.onload = () => resolve(image);
      image.onerror = () => reject(new Error(`Failed to load armor texture ${entry.textureUrl}`));
      image.src = entry.textureUrl;
    }),
  ]);

  const rawGroups = parseArmorObj(objResp);
  const groups = sliceArmorGroupsForArticulation(rawGroups);
  const skinnedMesh = buildSkinnedArmorBuffer(gl, groups, "skinned", false);
  const skinnedBodyMesh = buildSkinnedArmorBuffer(gl, groups, "skinned", true);
  const rigidMesh = buildSkinnedArmorBuffer(gl, rawGroups, "rigid6", false);
  const rigidBodyMesh = buildSkinnedArmorBuffer(gl, rawGroups, "rigid6", true);

  const texture = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D, texture);
  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, img);
  gl.generateMipmap(gl.TEXTURE_2D);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);

  const headVerts = groups.get("head") || [];
  // Detect whether head geometry covers the face (gas mask / visor like Bulat/SEVA)
  // vs an open hood/cap (like Zarya/Kyrtka/Gorka) — mirrors LegacyArmorModel.coversFace().
  let faceHits = 0;
  for (let i = 0; i < headVerts.length; i += 3) {
    const a = headVerts[i].pos, b = headVerts[i + 1].pos, c = headVerts[i + 2].pos;
    const cz = (a[2] + b[2] + c[2]) / 3;
    const cy = (a[1] + b[1] + c[1]) / 3;
    const cx = (a[0] + b[0] + c[0]) / 3;
    if (cz > 0.14 && Math.abs(cx) < 0.14 && cy > 25.0 * MC_PX && cy < 29.8 * MC_PX) {
      faceHits++;
    }
  }
  const coversFace = faceHits >= 12;

  // Detect whether armor sleeves have closed glove end-caps (downward-facing triangles near armMinY).
  const armVerts = [...(rawGroups.get("arm_l") || []), ...(rawGroups.get("arm_r") || [])];
  let armMinY = Infinity;
  for (const v of armVerts) {
    if (v.pos[1] < armMinY) armMinY = v.pos[1];
  }
  let endCapTris = 0;
  for (let i = 0; i + 2 < armVerts.length; i += 3) {
    const a = armVerts[i], b = armVerts[i + 1], c = armVerts[i + 2];
    const maxY = Math.max(a.pos[1], b.pos[1], c.pos[1]);
    if (maxY <= armMinY + 0.6 * MC_PX) endCapTris++;
  }
  const hasClosedHands = armVerts.length > 0 && (armMinY <= 12.8 * MC_PX || endCapTris >= 4);

  // Measure extra chest forward thickness beyond bare skin (2px) for 1P Bodycam clearance!
  let maxBodyZ = 0;
  for (const v of (rawGroups.get("body") || [])) {
    if (v.pos[1] >= 14.0 * MC_PX && v.pos[2] > maxBodyZ) maxBodyZ = v.pos[2];
  }
  const chestFrontOvershoot = clamp(maxBodyZ - 2.0 * MC_PX, 0, 0.12);

  return {
    id: entry.id,
    source: entry.source,
    name: entry.name,
    groups: Array.from(groups.keys()),
    hasHead: headVerts.length > 0,
    coversFace,
    hasBody: (groups.get("body")?.length || 0) > 0,
    hasArms: armVerts.length > 0,
    hasClosedHands,
    hasLegs: (groups.get("leg_l")?.length || 0) > 0 || (groups.get("leg_r")?.length || 0) > 0,
    chestFrontOvershoot,
    skinnedMesh,
    skinnedBodyMesh,
    rigidMesh,
    rigidBodyMesh,
    texture,
    vertexCount: skinnedMesh.count,
  };
}
