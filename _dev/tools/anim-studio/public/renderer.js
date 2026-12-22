/**
 * Pure WebGL2 3D Renderer for Project Y Character Animation Studio.
 *
 * Features:
 * - Authentic blocky Minecraft 64×64 pixel-art character (8×8×8 head, 8×12×4 torso,
 *   4×12×4 arms & legs, plus 2nd overlay layer: hat, jacket, sleeves, pants) with
 *   seamless GPU Linear Blend Skinning (LBS) across knees, elbows, waist, and toes!
 * - Direct GPU-skinned rendering of real Project Y Stalcraft 2019 armor OBJ models
 *   (Bulat, Zarya, SEVA, Berill, Albatross, etc.) in both 21-bone articulated LBS
 *   and 6-part rigid Minecraft comparison mode!
 * - Metric asphalt arena + test-course terrain (ramp, stairs, curb, uneven rubble),
 *   scrolling treadmill belt for 0%-slide verification, soft contact shadows,
 *   X-ray skeleton, IK foot locks, 3D foot trails, CoM plumb line, and onion-skin ghosts.
 */

import { Mat4, Quat, Vec3, clamp, smoothstep } from "/engine/math.js";
import { BONE_COUNT, BONE_DEFS, BONE_INDEX, MC_PX, Pose, RIG_METRICS, computeWorldTransforms } from "/engine/skeleton.js";
import { LADDER_METRICS } from "/engine/ladder.js";
import { TEST_COURSE_FEATURES } from "/engine/terrain.js";
import { generateMinecraftSkinCanvas } from "/mc_skins.js";

const SOLID_VS = `#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec3 aColor;

uniform mat4 uViewProj;
uniform mat4 uModel;
uniform mat3 uNormalMat;
uniform vec3 uTint;

out vec3 vWorldPos;
out vec3 vNormal;
out vec3 vColor;

void main() {
  vec4 wp = uModel * vec4(aPos, 1.0);
  vWorldPos = wp.xyz;
  vNormal = normalize(uNormalMat * aNormal);
  vColor = aColor * uTint;
  gl_Position = uViewProj * wp;
}`;

const SOLID_FS = `#version 300 es
precision highp float;
in vec3 vWorldPos;
in vec3 vNormal;
in vec3 vColor;

uniform vec3 uCamPos;
uniform float uAlpha;
uniform float uGridMode;
uniform vec2 uScrollOffset;
uniform float uEmissive;

out vec4 outColor;

void main() {
  vec3 N = normalize(vNormal);
  vec3 V = normalize(uCamPos - vWorldPos);
  vec3 L1 = normalize(vec3(0.55, 0.85, 0.45));
  vec3 L2 = normalize(vec3(-0.65, 0.35, -0.55));

  float diff1 = max(dot(N, L1), 0.0);
  float diff2 = max(dot(N, L2), 0.0) * 0.28;
  float hemi = N.y * 0.5 + 0.5;
  vec3 ambient = mix(vec3(0.12, 0.14, 0.15), vec3(0.27, 0.31, 0.34), hemi);

  vec3 H = normalize(L1 + V);
  float spec = pow(max(dot(N, H), 0.0), 28.0) * 0.14;
  float rim = pow(1.0 - max(dot(N, V), 0.0), 3.0) * 0.18;

  vec3 base = vColor;

  if (uGridMode > 0.5) {
    // 1.0m Minecraft block grid + 0.25m subgrid scrolling with treadmill belt
    vec2 p = vWorldPos.xz + uScrollOffset;
    vec2 major = abs(fract(p - 0.5) - 0.5) / max(fwidth(p), vec2(0.0005));
    float majorLine = 1.0 - min(min(major.x, major.y), 1.0);
    vec2 minorP = p * 4.0;
    vec2 minor = abs(fract(minorP - 0.5) - 0.5) / max(fwidth(minorP), vec2(0.0005));
    float minorLine = 1.0 - min(min(minor.x, minor.y), 1.0);

    // Subtle pixel-block asphalt/stone checker variation
    vec2 tile = floor(p * 4.0);
    float grain = fract(sin(dot(tile, vec2(12.9898, 78.233))) * 43758.5453);
    base *= 0.92 + grain * 0.11;
    base = mix(base, vec3(0.24, 0.28, 0.30), minorLine * 0.20);
    base = mix(base, vec3(0.46, 0.50, 0.49), majorLine * 0.46);

    if (uGridMode > 0.5 && uGridMode < 1.5) {
      if (abs(p.x) < 0.025 && length(vWorldPos.xz) < 11.5) {
        base = mix(base, vec3(0.78, 0.56, 0.24), 0.55);
      }
      if (abs(p.y) < 0.025 && length(vWorldPos.xz) < 11.5) {
        base = mix(base, vec3(0.38, 0.58, 0.65), 0.45);
      }
    }
  }

  vec3 lit = base * (ambient + diff1 * vec3(1.02, 0.98, 0.92) * 0.82 + diff2 * vec3(0.65, 0.78, 0.92))
           + vec3(spec) + vec3(0.85, 0.76, 0.62) * rim + base * uEmissive;

  float dist = length(uCamPos - vWorldPos);
  float fog = clamp((dist - 14.0) / 28.0, 0.0, 1.0);
  vec3 fogColor = vec3(0.075, 0.092, 0.105);
  lit = mix(lit, fogColor, fog * fog);

  lit = lit / (lit + vec3(0.75)) * 1.48;
  outColor = vec4(lit, uAlpha);
}`;

/**
 * GPU Dual Quaternion Skinning (DQS — Kavan et al. 2008) shader!
 * Preserves 100% joint volume at knees, elbows, and waist even at deep sprint flexion
 * (eliminates LBS candy-wrapper collapse on the back of knees and armor sleeves).
 */
const SKINNED_VS = `#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
layout(location = 3) in vec3 aColor;
layout(location = 4) in vec2 aBones;
layout(location = 5) in vec2 aWeights;

uniform mat4 uViewProj;
uniform vec4 uDualReal[24];
uniform vec4 uDualDual[24];

out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vUv;
out vec3 vColor;

vec3 qrot(vec4 q, vec3 v) {
  vec3 t = 2.0 * cross(q.xyz, v);
  return v + q.w * t + cross(q.xyz, t);
}

void main() {
  int b0 = int(aBones.x + 0.5);
  int b1 = int(aBones.y + 0.5);
  vec4 r0 = uDualReal[b0];
  vec4 d0 = uDualDual[b0];
  vec4 r1 = uDualReal[b1];
  vec4 d1 = uDualDual[b1];

  // Shortest-arc antipodality handling
  if (dot(r0, r1) < 0.0) {
    r1 = -r1;
    d1 = -d1;
  }

  vec4 r = r0 * aWeights.x + r1 * aWeights.y;
  vec4 d = d0 * aWeights.x + d1 * aWeights.y;
  float invLen = 1.0 / max(length(r), 1e-6);
  r *= invLen;
  d *= invLen;

  // Recover rigid translation: t = 2 * (d * conj(r)).xyz
  vec3 trans = 2.0 * (r.w * d.xyz - d.w * r.xyz + cross(r.xyz, d.xyz));
  vec3 wp = qrot(r, aPos) + trans;
  vWorldPos = wp;
  vNormal = normalize(qrot(r, aNormal));
  vUv = aUv;
  vColor = aColor;
  gl_Position = uViewProj * vec4(wp, 1.0);
}`;

const SKINNED_FS = `#version 300 es
precision highp float;
in vec3 vWorldPos;
in vec3 vNormal;
in vec2 vUv;
in vec3 vColor;

uniform sampler2D uTex;
uniform float uUseTex;
uniform vec3 uCamPos;
uniform vec3 uTint;
uniform float uAlpha;
uniform float uEmissive;

out vec4 outColor;

void main() {
  vec4 tex = uUseTex > 0.5 ? texture(uTex, vUv) : vec4(1.0);
  if (tex.a < 0.15) discard;

  vec3 N = normalize(gl_FrontFacing ? vNormal : -vNormal);
  vec3 V = normalize(uCamPos - vWorldPos);
  vec3 L1 = normalize(vec3(0.52, 0.86, 0.48));
  vec3 L2 = normalize(vec3(-0.62, 0.38, -0.58));

  float diff1 = max(dot(N, L1), 0.0);
  float diff2 = max(dot(N, L2), 0.0) * 0.34;
  float hemi = N.y * 0.5 + 0.5;
  vec3 ambient = mix(vec3(0.19, 0.21, 0.22), vec3(0.36, 0.39, 0.41), hemi);

  vec3 H = normalize(L1 + V);
  float spec = pow(max(dot(N, H), 0.0), 22.0) * 0.11;
  float rim = pow(1.0 - max(dot(N, V), 0.0), 3.2) * 0.16;

  vec3 base = tex.rgb * vColor * uTint;
  vec3 lit = base * (ambient + diff1 * vec3(1.02, 0.99, 0.94) * 0.78 + diff2 * vec3(0.72, 0.82, 0.94))
           + vec3(spec) + vec3(0.86, 0.78, 0.66) * rim + base * uEmissive;

  float dist = length(uCamPos - vWorldPos);
  float fog = clamp((dist - 15.0) / 30.0, 0.0, 1.0);
  lit = mix(lit, vec3(0.075, 0.092, 0.105), fog * fog);

  lit = lit / (lit + vec3(0.78)) * 1.44;
  outColor = vec4(lit, tex.a * uAlpha);
}`;

const LINE_VS = `#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aColor;
uniform mat4 uViewProj;
out vec3 vColor;
void main() {
  vColor = aColor;
  gl_Position = uViewProj * vec4(aPos, 1.0);
}`;

const LINE_FS = `#version 300 es
precision highp float;
in vec3 vColor;
uniform float uAlpha;
out vec4 outColor;
void main() {
  outColor = vec4(vColor, uAlpha);
}`;

function compileShader(gl, type, src) {
  const s = gl.createShader(type);
  gl.shaderSource(s, src);
  gl.compileShader(s);
  if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) {
    throw new Error(`Shader error: ${gl.getShaderInfoLog(s)}`);
  }
  return s;
}

function createProgram(gl, vsSrc, fsSrc) {
  const p = gl.createProgram();
  gl.attachShader(p, compileShader(gl, gl.VERTEX_SHADER, vsSrc));
  gl.attachShader(p, compileShader(gl, gl.FRAGMENT_SHADER, fsSrc));
  gl.linkProgram(p);
  if (!gl.getProgramParameter(p, gl.LINK_STATUS)) {
    throw new Error(`Program link error: ${gl.getProgramInfoLog(p)}`);
  }
  return p;
}

/** Static non-skinned mesh builder (terrain, props, shadows). */
class SolidMeshBuilder {
  constructor() {
    this.verts = [];
  }
  tri(p0, p1, p2, col, normalOverride = null) {
    let n = normalOverride;
    if (!n) {
      const e1 = [p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]];
      const e2 = [p2[0] - p0[0], p2[1] - p0[1], p2[2] - p0[2]];
      const nx = e1[1] * e2[2] - e1[2] * e2[1];
      const ny = e1[2] * e2[0] - e1[0] * e2[2];
      const nz = e1[0] * e2[1] - e1[1] * e2[0];
      const l = Math.hypot(nx, ny, nz) || 1;
      n = [nx / l, ny / l, nz / l];
    }
    for (const p of [p0, p1, p2]) {
      this.verts.push(p[0], p[1], p[2], n[0], n[1], n[2], col[0], col[1], col[2]);
    }
  }
  quad(p0, p1, p2, p3, col) {
    this.tri(p0, p1, p2, col);
    this.tri(p0, p2, p3, col);
  }
  box(cx, cy, cz, sx, sy, sz, col) {
    const hx = sx * 0.5, hy = sy * 0.5, hz = sz * 0.5;
    const b0 = [cx - hx, cy - hy, cz - hz], b1 = [cx + hx, cy - hy, cz - hz];
    const b2 = [cx + hx, cy - hy, cz + hz], b3 = [cx - hx, cy - hy, cz + hz];
    const t0 = [cx - hx, cy + hy, cz - hz], t1 = [cx + hx, cy + hy, cz - hz];
    const t2 = [cx + hx, cy + hy, cz + hz], t3 = [cx - hx, cy + hy, cz + hz];
    this.quad(t3, t2, t1, t0, col);
    this.quad(b0, b1, b2, b3, col);
    this.quad(b3, b2, t2, t3, col);
    this.quad(b1, b0, t0, t1, col);
    this.quad(b2, b1, t1, t2, col);
    this.quad(b0, b3, t3, t0, col);
  }
  sphere(cx, cy, cz, r, col, lat = 5, lon = 8) {
    const pt = (la, lo) => {
      const th = (la / lat) * Math.PI, ph = (lo / lon) * Math.PI * 2;
      const sx = Math.sin(th) * Math.cos(ph), sy = Math.cos(th), sz = Math.sin(th) * Math.sin(ph);
      return [cx + sx * r, cy + sy * r, cz + sz * r, sx, sy, sz];
    };
    for (let i = 0; i < lat; i++) {
      for (let j = 0; j < lon; j++) {
        const p00 = pt(i, j), p10 = pt(i + 1, j), p11 = pt(i + 1, j + 1), p01 = pt(i, j + 1);
        const pushV = (p) => this.verts.push(p[0], p[1], p[2], p[3], p[4], p[5], col[0], col[1], col[2]);
        pushV(p00); pushV(p10); pushV(p11);
        pushV(p00); pushV(p11); pushV(p01);
      }
    }
  }
  upload(gl) {
    const data = new Float32Array(this.verts);
    const vao = gl.createVertexArray();
    const vbo = gl.createBuffer();
    gl.bindVertexArray(vao);
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bufferData(gl.ARRAY_BUFFER, data, gl.STATIC_DRAW);
    const stride = 9 * 4;
    gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 3, gl.FLOAT, false, stride, 0);
    gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1, 3, gl.FLOAT, false, stride, 3 * 4);
    gl.enableVertexAttribArray(2); gl.vertexAttribPointer(2, 3, gl.FLOAT, false, stride, 6 * 4);
    gl.bindVertexArray(null);
    return { vao, vbo, count: data.length / 9 };
  }
}

/**
 * Skinned Minecraft UV-box builder (15 floats/vertex):
 * [pos(3), normal(3), uv(2), color(3), boneIdx(2), boneWeight(2)]
 *
 * Supports vertical subdivision (`subY`) and Z subdivision (`subZ`) so classic blocky
 * Minecraft boxes bend smoothly around elbows, knees, waist, and toes while preserving
 * razor-sharp 64×64 Minecraft skin UVs!
 */
class SkinnedMcBuilder {
  constructor() {
    this.verts = [];
  }

  _push(pos, norm, uv, weightFn, col = [1, 1, 1]) {
    const [b0, b1, w0, w1] = weightFn(pos[0], pos[1], pos[2]);
    this.verts.push(
      pos[0], pos[1], pos[2],
      norm[0], norm[1], norm[2],
      uv[0], uv[1],
      col[0], col[1], col[2],
      b0, b1, w0, w1
    );
  }

  _quadUV(p0, p1, p2, p3, uv0, uv1, uv2, uv3, norm, weightFn, col = [1, 1, 1]) {
    this._push(p0, norm, uv0, weightFn, col);
    this._push(p1, norm, uv1, weightFn, col);
    this._push(p2, norm, uv2, weightFn, col);
    this._push(p0, norm, uv0, weightFn, col);
    this._push(p2, norm, uv2, weightFn, col);
    this._push(p3, norm, uv3, weightFn, col);
  }

  /**
   * Build a standard 64×64 Minecraft textured cube at world-rest bounds [x0..x1, y0..y1, z0..z1]
   * with standard Minecraft box UV origin (u, v) and pixel size (pw, ph, pd).
   *
   * Coordinate check (+X = character LEFT, +Y = UP, +Z = FORWARD):
   *   Front (+Z): x0 (-X, right cheek) -> u+d, x1 (+X, left cheek) -> u+d+w
   *   Back  (-Z): x1 (+X) -> u+d+w+d, x0 (-X) -> u+d+w+d+w
   *   Right (-X): z0 (-Z) -> u,       z1 (+Z) -> u+d
   *   Left  (+X): z1 (+Z) -> u+d+w,   z0 (-Z) -> u+d+w+d
   *   Top   (+Y): x0->u+d..x1->u+d+w, z0->v..z1->v+d
   *   Bot   (-Y): x0->u+d+w..x1->u+d+2w, z0->v..z1->v+d
   */
  addMcBox({ x0, x1, y0, y1, z0, z1, u, v, pw, ph, pd, subY = 1, subZ = 1, weightFn }) {
    const U = (px) => px / 64;
    const V = (px) => px / 64;

    // 1. Four vertical side faces subdivided into `subY` rings (seamless bend at waist/knee/elbow!)
    for (let iy = 0; iy < subY; iy++) {
      const f0 = iy / subY;
      const f1 = (iy + 1) / subY;
      // Note: y1 is TOP (v + pd), y0 is BOTTOM (v + pd + ph)
      const ya = y0 + (y1 - y0) * f0;
      const yb = y0 + (y1 - y0) * f1;
      const va = V(v + pd + ph * (1 - f0));
      const vb = V(v + pd + ph * (1 - f1));

      // Front (+Z): CCW looking from +Z -> (x0,ya,z1), (x1,ya,z1), (x1,yb,z1), (x0,yb,z1)
      this._quadUV(
        [x0, ya, z1], [x1, ya, z1], [x1, yb, z1], [x0, yb, z1],
        [U(u + pd), va], [U(u + pd + pw), va], [U(u + pd + pw), vb], [U(u + pd), vb],
        [0, 0, 1], weightFn
      );
      // Back (-Z): CCW looking from -Z -> (x1,ya,z0), (x0,ya,z0), (x0,yb,z0), (x1,yb,z0)
      this._quadUV(
        [x1, ya, z0], [x0, ya, z0], [x0, yb, z0], [x1, yb, z0],
        [U(u + pd + pw + pd), va], [U(u + pd + pw + pd + pw), va], [U(u + pd + pw + pd + pw), vb], [U(u + pd + pw + pd), vb],
        [0, 0, -1], weightFn
      );
      // Right (-X) & Left (+X): optionally subdivided along Z for toe flex on boots!
      for (let iz = 0; iz < subZ; iz++) {
        const g0 = iz / subZ, g1 = (iz + 1) / subZ;
        const za = z0 + (z1 - z0) * g0;
        const zb = z0 + (z1 - z0) * g1;
        // Right (-X): u..u+pd as z goes z0 -> z1; CCW from -X -> (x0,ya,za), (x0,ya,zb), (x0,yb,zb), (x0,yb,za)
        this._quadUV(
          [x0, ya, za], [x0, ya, zb], [x0, yb, zb], [x0, yb, za],
          [U(u + pd * g0), va], [U(u + pd * g1), va], [U(u + pd * g1), vb], [U(u + pd * g0), vb],
          [-1, 0, 0], weightFn
        );
        // Left (+X): u+pd+pw..u+pd+pw+pd as z goes z1 -> z0; CCW from +X -> (x1,ya,zb), (x1,ya,za), (x1,yb,za), (x1,yb,zb)
        this._quadUV(
          [x1, ya, zb], [x1, ya, za], [x1, yb, za], [x1, yb, zb],
          [U(u + pd + pw + pd * (1 - g1)), va], [U(u + pd + pw + pd * (1 - g0)), va],
          [U(u + pd + pw + pd * (1 - g0)), vb], [U(u + pd + pw + pd * (1 - g1)), vb],
          [1, 0, 0], weightFn
        );
      }
    }

    // 2. Top (+Y) and Bottom (-Y) caps (subdivided along Z for toe flex!)
    for (let iz = 0; iz < subZ; iz++) {
      const g0 = iz / subZ, g1 = (iz + 1) / subZ;
      const za = z0 + (z1 - z0) * g0;
      const zb = z0 + (z1 - z0) * g1;
      const vTopA = V(v + pd * g0), vTopB = V(v + pd * g1);
      // Top (+Y): CCW from +Y -> (x0,y1,zb), (x1,y1,zb), (x1,y1,za), (x0,y1,za)
      this._quadUV(
        [x0, y1, zb], [x1, y1, zb], [x1, y1, za], [x0, y1, za],
        [U(u + pd), vTopB], [U(u + pd + pw), vTopB], [U(u + pd + pw), vTopA], [U(u + pd), vTopA],
        [0, 1, 0], weightFn
      );
      // Bottom (-Y): CCW from -Y -> (x0,y0,za), (x1,y0,za), (x1,y0,zb), (x0,y0,zb)
      this._quadUV(
        [x0, y0, za], [x1, y0, za], [x1, y0, zb], [x0, y0, zb],
        [U(u + pd + pw), vTopA], [U(u + pd + pw + pw), vTopA], [U(u + pd + pw + pw), vTopB], [U(u + pd + pw), vTopB],
        [0, -1, 0], weightFn
      );
    }
  }

  upload(gl) {
    const data = new Float32Array(this.verts);
    const vao = gl.createVertexArray();
    const vbo = gl.createBuffer();
    gl.bindVertexArray(vao);
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bufferData(gl.ARRAY_BUFFER, data, gl.STATIC_DRAW);
    const stride = 15 * 4;
    gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 3, gl.FLOAT, false, stride, 0);
    gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1, 3, gl.FLOAT, false, stride, 3 * 4);
    gl.enableVertexAttribArray(2); gl.vertexAttribPointer(2, 2, gl.FLOAT, false, stride, 6 * 4);
    gl.enableVertexAttribArray(3); gl.vertexAttribPointer(3, 3, gl.FLOAT, false, stride, 8 * 4);
    gl.enableVertexAttribArray(4); gl.vertexAttribPointer(4, 2, gl.FLOAT, false, stride, 11 * 4);
    gl.enableVertexAttribArray(5); gl.vertexAttribPointer(5, 2, gl.FLOAT, false, stride, 13 * 4);
    gl.bindVertexArray(null);
    return { vao, vbo, count: data.length / 15 };
  }
}

/**
 * Build the complete articulated Minecraft player mesh (base skin + optional 2nd overlay layer).
 * Parts are returned individually so armor suits can cleanly hide covered body/overlay layers
 * while keeping exposed hands/head visible (matching ArmorPlayerSkin in Project Y!).
 */
function buildMinecraftCharacterMeshes(gl, { slimArms = false } = {}) {
  const P = MC_PX;
  const armPxW = slimArms ? 3 : 4;
  const ov = 0.28 * P; // Classic Minecraft 2nd-layer inflation (+0.28 px on each side)

  // Smooth anatomical weights matching the exact 22-bone skeleton
  const headW = () => [BONE_INDEX.head, BONE_INDEX.head, 1, 0];
  const torsoW = (_x, y) => {
    const pelvisTop = 15.8 * P;
    const spineTop = 19.2 * P;
    if (y < pelvisTop) {
      const t = smoothstep(pelvisTop - 1.3 * P, pelvisTop + 0.8 * P, y);
      return [BONE_INDEX.pelvis, BONE_INDEX.spine, 1 - t, t];
    }
    if (y < spineTop + 0.9 * P) {
      const t = smoothstep(spineTop - 1.0 * P, spineTop + 0.9 * P, y);
      return [BONE_INDEX.spine, BONE_INDEX.chest, 1 - t, t];
    }
    return [BONE_INDEX.chest, BONE_INDEX.chest, 1, 0];
  };
  const makeArmW = (isLeft) => {
    const upper = isLeft ? BONE_INDEX.upper_arm_l : BONE_INDEX.upper_arm_r;
    const fore = isLeft ? BONE_INDEX.forearm_l : BONE_INDEX.forearm_r;
    const hand = isLeft ? BONE_INDEX.hand_l : BONE_INDEX.hand_r;
    const shoulderBlendStart = 21.4 * P;
    const elbowY = 17.0 * P;
    const wristY = 13.2 * P;
    return (_x, y) => {
      // Exact mirror of ArticulatedSkinMesh.java deltoid shoulder blend (prevents pointy shoulder spikes!)
      if (y >= shoulderBlendStart) {
        const wChest = smoothstep(shoulderBlendStart, 24.0 * P, y) * 0.44;
        return [upper, BONE_INDEX.chest, 1 - wChest, wChest];
      }
      if (y >= elbowY - 1.05 * P) {
        const w = smoothstep(elbowY - 1.05 * P, elbowY + 1.05 * P, y);
        return [upper, fore, w, 1 - w];
      }
      if (y >= wristY - 0.65 * P) {
        const w = smoothstep(wristY - 0.65 * P, wristY + 0.65 * P, y);
        return [fore, hand, w, 1 - w];
      }
      return [hand, hand, 1, 0];
    };
  };
  const makeLegW = (isLeft) => {
    const thigh = isLeft ? BONE_INDEX.thigh_l : BONE_INDEX.thigh_r;
    const shin = isLeft ? BONE_INDEX.shin_l : BONE_INDEX.shin_r;
    const foot = isLeft ? BONE_INDEX.foot_l : BONE_INDEX.foot_r;
    const toe = isLeft ? BONE_INDEX.toe_l : BONE_INDEX.toe_r;
    const kneeY = 6.0 * P;
    const ankleY = 1.4 * P;
    const toeZ = RIG_METRICS.footBallForward;
    return (_x, y, z) => {
      // Exact mirror of ArticulatedSkinMesh.java hip-rim stitch toward PELVIS
      if (y >= 10.85 * P) {
        const t = smoothstep(10.85 * P, 12.0 * P, y) * 0.36;
        return [thigh, BONE_INDEX.pelvis, 1 - t, t];
      }
      if (y >= kneeY - 1.15 * P) {
        const w = smoothstep(kneeY - 1.15 * P, kneeY + 1.15 * P, y);
        return [thigh, shin, w, 1 - w];
      }
      if (y >= ankleY + 0.55 * P) {
        return [shin, shin, 1, 0];
      }
      if (y >= ankleY - 0.45 * P) {
        const w = smoothstep(ankleY - 0.45 * P, ankleY + 0.55 * P, y);
        return [shin, foot, w, 1 - w];
      }
      if (z > toeZ - 0.35 * P) {
        const wToe = clamp(smoothstep(toeZ - 0.35 * P, toeZ + 0.45 * P, z), 0, 1);
        return [foot, toe, 1 - wToe, wToe];
      }
      return [foot, foot, 1, 0];
    };
  };

  const makePart = (fn) => {
    const b = new SkinnedMcBuilder();
    fn(b);
    return b.upload(gl);
  };

  // Base skin parts
  const headBase = makePart((b) => {
    b.addMcBox({ x0: -4 * P, x1: 4 * P, y0: 24 * P, y1: 32 * P, z0: -4 * P, z1: 4 * P, u: 0, v: 0, pw: 8, ph: 8, pd: 8, weightFn: headW });
  });
  const headOverlay = makePart((b) => {
    const hov = 0.42 * P;
    b.addMcBox({ x0: -4 * P - hov, x1: 4 * P + hov, y0: 24 * P - hov, y1: 32 * P + hov, z0: -4 * P - hov, z1: 4 * P + hov, u: 32, v: 0, pw: 8, ph: 8, pd: 8, weightFn: headW });
  });

  // Compact base head fitted to Stalcraft 2019 open headwear cavities (hoods, open helmets, caps, hats)
  const headUnderHood = makePart((b) => {
    const s = 2.92 * P;
    b.addMcBox({ x0: -s, x1: s, y0: 24.0 * P, y1: 30.55 * P, z0: -s, z1: s, u: 0, v: 0, pw: 8, ph: 8, pd: 8, weightFn: headW });
  });

  const bodyBase = makePart((b) => {
    b.addMcBox({ x0: -4 * P, x1: 4 * P, y0: 12 * P, y1: 24 * P, z0: -2 * P, z1: 2 * P, u: 16, v: 16, pw: 8, ph: 12, pd: 4, subY: 12, weightFn: torsoW });
  });
  const bodyOverlay = makePart((b) => {
    b.addMcBox({ x0: -4 * P - ov, x1: 4 * P + ov, y0: 12 * P - ov, y1: 24 * P + ov, z0: -2 * P - ov, z1: 2 * P + ov, u: 16, v: 32, pw: 8, ph: 12, pd: 4, subY: 12, weightFn: torsoW });
  });

  const armBase = makePart((b) => {
    // Left arm (+X: 4..4+armPxW)
    b.addMcBox({ x0: 4 * P, x1: (4 + armPxW) * P, y0: 12 * P, y1: 24 * P, z0: -2 * P, z1: 2 * P, u: 32, v: 48, pw: armPxW, ph: 12, pd: 4, subY: 12, weightFn: makeArmW(true) });
    // Right arm (-X: -(4+armPxW)..-4)
    b.addMcBox({ x0: -(4 + armPxW) * P, x1: -4 * P, y0: 12 * P, y1: 24 * P, z0: -2 * P, z1: 2 * P, u: 40, v: 16, pw: armPxW, ph: 12, pd: 4, subY: 12, weightFn: makeArmW(false) });
  });
  const armOverlay = makePart((b) => {
    b.addMcBox({ x0: 4 * P - ov, x1: (4 + armPxW) * P + ov, y0: 12 * P - ov, y1: 24 * P + ov, z0: -2 * P - ov, z1: 2 * P + ov, u: 48, v: 48, pw: armPxW, ph: 12, pd: 4, subY: 12, weightFn: makeArmW(true) });
    b.addMcBox({ x0: -(4 + armPxW) * P - ov, x1: -4 * P + ov, y0: 12 * P - ov, y1: 24 * P + ov, z0: -2 * P - ov, z1: 2 * P + ov, u: 40, v: 32, pw: armPxW, ph: 12, pd: 4, subY: 12, weightFn: makeArmW(false) });
  });
  // Compact hands-only mesh (only drawn when armor sleeves have open cuffs, never poking through tapered gauntlets!)
  const handsOnly = makePart((b) => {
    const cx = (4 + armPxW * 0.5) * P;
    const hw = (armPxW * 0.36) * P;
    const hd = 1.42 * P;
    // Sample lower hand pixels (y offset +12 in arm UV block => bottom 3px of arm)
    b.addMcBox({ x0: cx - hw, x1: cx + hw, y0: 12.0 * P, y1: 14.2 * P, z0: -hd, z1: hd, u: 32, v: 56, pw: armPxW, ph: 3, pd: 4, subY: 2, weightFn: makeArmW(true) });
    b.addMcBox({ x0: -cx - hw, x1: -cx + hw, y0: 12.0 * P, y1: 14.2 * P, z0: -hd, z1: hd, u: 40, v: 24, pw: armPxW, ph: 3, pd: 4, subY: 2, weightFn: makeArmW(false) });
  });

  const legBase = makePart((b) => {
    // Left leg (+X: 0..4 px)
    b.addMcBox({ x0: 0, x1: 4 * P, y0: 0, y1: 12 * P, z0: -2 * P, z1: 2 * P, u: 16, v: 48, pw: 4, ph: 12, pd: 4, subY: 12, subZ: 4, weightFn: makeLegW(true) });
    // Right leg (-X: -4..0 px)
    b.addMcBox({ x0: -4 * P, x1: 0, y0: 0, y1: 12 * P, z0: -2 * P, z1: 2 * P, u: 0, v: 16, pw: 4, ph: 12, pd: 4, subY: 12, subZ: 4, weightFn: makeLegW(false) });
  });
  const legOverlay = makePart((b) => {
    b.addMcBox({ x0: -ov, x1: 4 * P + ov, y0: -ov * 0.2, y1: 12 * P + ov, z0: -2 * P - ov, z1: 2 * P + ov, u: 0, v: 48, pw: 4, ph: 12, pd: 4, subY: 12, subZ: 4, weightFn: makeLegW(true) });
    b.addMcBox({ x0: -4 * P - ov, x1: ov, y0: -ov * 0.2, y1: 12 * P + ov, z0: -2 * P - ov, z1: 2 * P + ov, u: 0, v: 32, pw: 4, ph: 12, pd: 4, subY: 12, subZ: 4, weightFn: makeLegW(false) });
  });

  return { headBase, headOverlay, headUnderHood, bodyBase, bodyOverlay, armBase, armOverlay, handsOnly, legBase, legOverlay };
}

function buildPropsMeshes(gl) {
  const P = MC_PX;
  const make = (fn) => {
    const b = new SolidMeshBuilder();
    fn(b);
    return b.upload(gl);
  };

  // Blocky Minecraft-style stalker backpack (attached to chest with secondary spring bounce)
  const backpack = make((b) => {
    const pack = [0.35, 0.33, 0.25];
    const pocket = [0.28, 0.26, 0.20];
    const strap = [0.18, 0.17, 0.15];
    const brass = [0.64, 0.50, 0.24];
    b.box(0, 0.5 * P, -3.7 * P, 6.2 * P, 7.6 * P, 3.0 * P, pack);
    b.box(0, -1.2 * P, -5.4 * P, 4.8 * P, 3.2 * P, 1.0 * P, pocket);
    b.box(0, 4.6 * P, -3.5 * P, 5.4 * P, 1.5 * P, 2.4 * P, strap);
    b.box(-2.0 * P, 1.2 * P, -5.25 * P, 0.7 * P, 2.2 * P, 0.3 * P, brass);
    b.box(2.0 * P, 1.2 * P, -5.25 * P, 0.7 * P, 2.2 * P, 0.3 * P, brass);
  });

  // Crisp blocky voxel AK-74M rifle (matches Minecraft / TaCZ aesthetic!)
  const rifle = make((b) => {
    const gunMetal = [0.18, 0.20, 0.21];
    const gunPolymer = [0.12, 0.13, 0.14];
    const wood = [0.42, 0.29, 0.18];
    // Receiver
    b.box(0, 0.032, 0.10, 0.052, 0.070, 0.28, gunMetal);
    // Pistol grip
    b.box(0, -0.044, -0.005, 0.036, 0.095, 0.044, gunPolymer);
    // Compact folding stock (tucked cleanly into shoulder pocket, never clips helmet!)
    b.box(0, 0.012, -0.115, 0.038, 0.064, 0.16, gunPolymer);
    b.box(0, 0.004, -0.200, 0.042, 0.076, 0.022, [0.16, 0.16, 0.16]);
    // Wooden handguard
    b.box(0, 0.032, 0.34, 0.048, 0.058, 0.22, wood);
    // Barrel & gas tube
    b.box(0, 0.042, 0.54, 0.024, 0.024, 0.24, gunMetal);
    b.box(0, 0.060, 0.42, 0.020, 0.020, 0.14, gunMetal);
    b.box(0, 0.068, 0.61, 0.018, 0.040, 0.024, gunMetal);
    // Magazine
    b.box(0, -0.070, 0.16, 0.034, 0.155, 0.066, gunPolymer);
    // Optic
    b.box(0, 0.084, 0.09, 0.034, 0.036, 0.072, gunMetal);
  });

  // Crisp muzzle flash voxel star (rendered briefly at rifle barrel tip when firing!)
  const muzzleFlash = make((b) => {
    const core = [1.0, 0.96, 0.72];
    const outer = [1.0, 0.65, 0.16];
    b.box(0, 0.042, 0.74, 0.070, 0.070, 0.18, core);
    b.box(0, 0.042, 0.71, 0.21, 0.040, 0.065, outer);
    b.box(0, 0.042, 0.71, 0.040, 0.21, 0.065, outer);
  });

  // Ground contact shadow disc
  const shadowDisc = make((b) => {
    const segs = 16;
    const col = [0.02, 0.03, 0.035];
    for (let i = 0; i < segs; i++) {
      const a0 = (i / segs) * Math.PI * 2;
      const a1 = ((i + 1) / segs) * Math.PI * 2;
      b.tri([0, 0, 0], [Math.cos(a1), 0, Math.sin(a1)], [Math.cos(a0), 0, Math.sin(a0)], col, [0, 1, 0]);
    }
  });

  // Compact blocky tactical wristwatch mounted on FOREARM_L (matches WristwatchRenderer in-game!)
  const wristwatch = make((b) => {
    const strap = [0.16, 0.17, 0.16];
    const bezel = [0.34, 0.37, 0.36];
    const dial = [0.20, 0.72, 0.45];
    // Strap wrapping around 4px sleeve
    b.box(0, -3.0 * P, 0, 4.35 * P, 0.95 * P, 4.35 * P, strap);
    // Watch case & glowing green dial on dorsal/outer (+Z / +X) wrist face
    b.box(0.5 * P, -3.0 * P, 2.25 * P, 1.8 * P, 1.35 * P, 0.45 * P, bezel);
    b.box(0.5 * P, -3.0 * P, 2.48 * P, 1.25 * P, 0.90 * P, 0.10 * P, dial);
  });

  const jointMarker = make((b) => b.sphere(0, 0, 0, 1, [1, 1, 1], 5, 8));

  // Industrial vertical ladder + bunker concrete shaft wall (exact 0.25m Minecraft / FramedBlocks rung spacing).
  // Built to tile seamlessly every 2.0m vertically so climbing scrolls infinitely with 0.0mm rung slip!
  const ladderShaft = make((b) => {
    const railX = LADDER_METRICS.railHalfWidth;
    const rungZ = LADDER_METRICS.rungZ;
    const wallZ = LADDER_METRICS.wallZ;
    const rungStep = LADDER_METRICS.rungSpacing;

    const railCol = [0.22, 0.25, 0.26];
    const bracketCol = [0.16, 0.18, 0.19];
    const rungCol = [0.44, 0.46, 0.45];
    const rungAccent = [0.54, 0.46, 0.34]; // Worn/rust accent every 4th rung (1.0m Minecraft block mark)
    const wallCol = [0.24, 0.26, 0.27];
    const wallJoint = [0.16, 0.18, 0.19];
    const pilasterCol = [0.20, 0.22, 0.23];
    const stripeCol = [0.58, 0.43, 0.19];

    const yMin = -6.0;
    const yMax = 10.0;
    const totalH = yMax - yMin;
    const midY = (yMin + yMax) * 0.5;

    // Continuous vertical side rails
    b.box(-railX, midY, rungZ, 0.048, totalH, 0.052, railCol);
    b.box(+railX, midY, rungZ, 0.048, totalH, 0.052, railCol);

    // Rungs at exact (k + 0.5) * 0.25 m
    for (let k = -24; k < 40; k++) {
      const ry = (k + 0.5) * rungStep;
      const col = ((k % 4) + 4) % 4 === 0 ? rungAccent : rungCol;
      b.box(0, ry, rungZ, railX * 2 - 0.02, 0.032, 0.032, col);
    }

    // Wall standoff brackets & concrete slab joints every 1.0m / 2.0m
    for (let m = -6; m <= 10; m += 1) {
      const depth = wallZ - rungZ;
      const bz = rungZ + depth * 0.5 + 0.01;
      b.box(-railX, m, bz, 0.042, 0.045, depth, bracketCol);
      b.box(+railX, m, bz, 0.042, 0.045, depth, bracketCol);
      if (((m % 2) + 2) % 2 === 0) {
        // Horizontal concrete panel joint & subtle side hazard ticks for clear vertical motion parallax
        b.box(0, m, wallZ + 0.008, 2.75, 0.035, 0.02, wallJoint);
        b.box(-1.05, m + 0.5, wallZ + 0.006, 0.22, 0.07, 0.016, stripeCol);
        b.box(+1.05, m + 0.5, wallZ + 0.006, 0.22, 0.07, 0.016, stripeCol);
      }
    }

    // Bunker shaft concrete back wall & framing side pilasters (visible when glancing +-78 deg in 1P!)
    b.box(0, midY, wallZ + 0.18, 2.8, totalH, 0.36, wallCol);
    b.box(-1.32, midY, wallZ - 0.08, 0.24, totalH, 0.36, pilasterCol);
    b.box(+1.32, midY, wallZ - 0.08, 0.24, totalH, 0.36, pilasterCol);
  });

  return { backpack, rifle, muzzleFlash, wristwatch, shadowDisc, jointMarker, ladderShaft };
}

function buildArenaMeshes(gl, terrain) {
  const groundB = new SolidMeshBuilder();
  const s = 16;
  groundB.quad([-s, 0, -s], [-s, 0, s], [s, 0, s], [s, 0, -s], [0.22, 0.25, 0.26]);
  const ground = groundB.upload(gl);

  const featB = new SolidMeshBuilder();
  const concrete = [0.34, 0.36, 0.35];
  const concreteTop = [0.40, 0.42, 0.40];
  const hazard = [0.68, 0.49, 0.20];

  const r = TEST_COURSE_FEATURES.ramp;
  const rx0 = r.xMin, rx1 = r.xMax;
  featB.quad([rx0, 0, r.zStart], [rx0, r.height, r.zTop], [rx1, r.height, r.zTop], [rx1, 0, r.zStart], concreteTop);
  featB.quad([rx0, r.height, r.zTop], [rx0, r.height, r.zEnd], [rx1, r.height, r.zEnd], [rx1, r.height, r.zTop], concreteTop);
  featB.tri([rx0, 0, r.zStart], [rx0, 0, r.zTop], [rx0, r.height, r.zTop], concrete);
  featB.quad([rx0, 0, r.zTop], [rx0, 0, r.zEnd], [rx0, r.height, r.zEnd], [rx0, r.height, r.zTop], concrete);
  featB.tri([rx1, 0, r.zStart], [rx1, r.height, r.zTop], [rx1, 0, r.zTop], concrete);
  featB.quad([rx1, 0, r.zTop], [rx1, r.height, r.zTop], [rx1, r.height, r.zEnd], [rx1, 0, r.zEnd], concrete);
  featB.quad([rx0, 0, r.zEnd], [rx1, 0, r.zEnd], [rx1, r.height, r.zEnd], [rx0, r.height, r.zEnd], concrete);
  featB.box((rx0 + rx1) * 0.5, r.height + 0.006, r.zTop + 0.06, rx1 - rx0, 0.012, 0.08, hazard);

  const st = TEST_COURSE_FEATURES.stairs;
  for (let i = 0; i < st.stepCount; i++) {
    const h = (i + 1) * st.stepHeight;
    const z0 = st.zStart + i * st.stepDepth;
    const z1 = z0 + st.stepDepth;
    featB.box((st.xMin + st.xMax) * 0.5, h * 0.5, (z0 + z1) * 0.5, st.xMax - st.xMin, h, st.stepDepth, concrete);
    featB.box((st.xMin + st.xMax) * 0.5, h + 0.004, z0 + 0.025, st.xMax - st.xMin, 0.008, 0.045, hazard);
  }
  const stEnd = st.zStart + st.stepCount * st.stepDepth;
  const stTopH = st.stepCount * st.stepHeight;
  featB.box((st.xMin + st.xMax) * 0.5, stTopH * 0.5, stEnd + st.landingLen * 0.5, st.xMax - st.xMin, stTopH, st.landingLen, concreteTop);

  const c = TEST_COURSE_FEATURES.curb;
  featB.box((c.xMin + c.xMax) * 0.5, c.height * 0.5, (c.zMin + c.zMax) * 0.5, c.xMax - c.xMin, c.height, c.zMax - c.zMin, concreteTop);

  const u = TEST_COURSE_FEATURES.uneven;
  const nx = 14, nz = 20;
  const prevFlat = terrain.flatOnly;
  terrain.flatOnly = false;
  for (let ix = 0; ix < nx; ix++) {
    for (let iz = 0; iz < nz; iz++) {
      const x0 = u.xMin + (ix / nx) * (u.xMax - u.xMin);
      const x1 = u.xMin + ((ix + 1) / nx) * (u.xMax - u.xMin);
      const z0 = u.zMin + (iz / nz) * (u.zMax - u.zMin);
      const z1 = u.zMin + ((iz + 1) / nz) * (u.zMax - u.zMin);
      const h00 = terrain.heightAt(x0, z0);
      const h10 = terrain.heightAt(x1, z0);
      const h11 = terrain.heightAt(x1, z1);
      const h01 = terrain.heightAt(x0, z1);
      featB.quad([x0, h00 + 0.003, z0], [x0, h01 + 0.003, z1], [x1, h11 + 0.003, z1], [x1, h10 + 0.003, z0], [0.33, 0.34, 0.31]);
    }
  }
  terrain.flatOnly = prevFlat;

  return { ground, features: featB.upload(gl) };
}

function uploadPixelTexture(gl, source) {
  const tex = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D, tex);
  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, source);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
  return tex;
}

function normalMatFromMat4(m) {
  const a00 = m[0], a01 = m[1], a02 = m[2];
  const a10 = m[4], a11 = m[5], a12 = m[6];
  const a20 = m[8], a21 = m[9], a22 = m[10];
  const b01 = a22 * a11 - a12 * a21;
  const b11 = -a22 * a10 + a12 * a20;
  const b21 = a21 * a10 - a11 * a20;
  let det = a00 * b01 + a01 * b11 + a02 * b21;
  if (Math.abs(det) < 1e-8) det = 1;
  const inv = 1 / det;
  return new Float32Array([
    b01 * inv, (-a22 * a01 + a02 * a21) * inv, (a12 * a01 - a02 * a11) * inv,
    b11 * inv, (a22 * a00 - a02 * a20) * inv, (-a12 * a00 + a02 * a10) * inv,
    b21 * inv, (-a21 * a00 + a01 * a20) * inv, (a11 * a00 - a01 * a10) * inv,
  ]);
}

function scaleMat4(m, sx, sy, sz) {
  const out = new Float32Array(m);
  out[0] *= sx; out[1] *= sx; out[2] *= sx;
  out[4] *= sy; out[5] *= sy; out[6] *= sy;
  out[8] *= sz; out[9] *= sz; out[10] *= sz;
  return out;
}

export class StudioRenderer {
  constructor(canvas, terrain) {
    this.canvas = canvas;
    const gl = canvas.getContext("webgl2", { antialias: true, alpha: false, preserveDrawingBuffer: true });
    if (!gl) throw new Error("WebGL2 is not supported in this browser");
    this.gl = gl;

    this.solidProg = createProgram(gl, SOLID_VS, SOLID_FS);
    this.skinnedProg = createProgram(gl, SKINNED_VS, SKINNED_FS);
    this.lineProg = createProgram(gl, LINE_VS, LINE_FS);

    this.uSolid = {
      viewProj: gl.getUniformLocation(this.solidProg, "uViewProj"),
      model: gl.getUniformLocation(this.solidProg, "uModel"),
      normalMat: gl.getUniformLocation(this.solidProg, "uNormalMat"),
      tint: gl.getUniformLocation(this.solidProg, "uTint"),
      camPos: gl.getUniformLocation(this.solidProg, "uCamPos"),
      alpha: gl.getUniformLocation(this.solidProg, "uAlpha"),
      gridMode: gl.getUniformLocation(this.solidProg, "uGridMode"),
      scrollOffset: gl.getUniformLocation(this.solidProg, "uScrollOffset"),
      emissive: gl.getUniformLocation(this.solidProg, "uEmissive"),
    };
    this.uSkinned = {
      viewProj: gl.getUniformLocation(this.skinnedProg, "uViewProj"),
      dualReal: gl.getUniformLocation(this.skinnedProg, "uDualReal[0]"),
      dualDual: gl.getUniformLocation(this.skinnedProg, "uDualDual[0]"),
      tex: gl.getUniformLocation(this.skinnedProg, "uTex"),
      useTex: gl.getUniformLocation(this.skinnedProg, "uUseTex"),
      camPos: gl.getUniformLocation(this.skinnedProg, "uCamPos"),
      tint: gl.getUniformLocation(this.skinnedProg, "uTint"),
      alpha: gl.getUniformLocation(this.skinnedProg, "uAlpha"),
      emissive: gl.getUniformLocation(this.skinnedProg, "uEmissive"),
    };
    this.uLine = {
      viewProj: gl.getUniformLocation(this.lineProg, "uViewProj"),
      alpha: gl.getUniformLocation(this.lineProg, "uAlpha"),
    };

    // Dynamic line buffer
    this.lineVao = gl.createVertexArray();
    this.lineVbo = gl.createBuffer();
    gl.bindVertexArray(this.lineVao);
    gl.bindBuffer(gl.ARRAY_BUFFER, this.lineVbo);
    gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 6 * 4, 0);
    gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1, 3, gl.FLOAT, false, 6 * 4, 3 * 4);
    gl.bindVertexArray(null);

    // Precompute rest bind positions for exact GPU Dual Quaternion Skinning!
    this.bindWorld = computeWorldTransforms(new Pose());
    this.dualRealBuf = new Float32Array(24 * 4);
    this.dualDualBuf = new Float32Array(24 * 4);

    // Build authentic blocky Minecraft meshes (Classic 4px + Slim 3px) + props + arena
    this.mcMeshesClassic = buildMinecraftCharacterMeshes(gl, { slimArms: false });
    this.mcMeshesSlim = buildMinecraftCharacterMeshes(gl, { slimArms: true });
    this.props = buildPropsMeshes(gl);
    this.arena = buildArenaMeshes(gl, terrain);

    // Pre-generate crisp 64×64 Minecraft pixel skins
    this.skinTextures = {};
    for (const id of ["mc_test", "stalker", "heavy", "wounded", "cautious", "steve"]) {
      this.skinTextures[id] = uploadPixelTexture(gl, generateMinecraftSkinCanvas(id));
    }
    this.customSkinTexture = null;

    // Orbit / chase camera
    this.camYaw = 0.62;
    this.camPitch = 0.24;
    this.camDist = 3.45;
    this.camTarget = { x: 0, y: 0.94, z: 0 };
    this.camPos = { x: 2.2, y: 1.8, z: 2.8 };
    this.lineVerts = [];
  }

  setCustomSkinImage(image) {
    const gl = this.gl;
    if (this.customSkinTexture) gl.deleteTexture(this.customSkinTexture);
    this.customSkinTexture = uploadPixelTexture(gl, image);
  }

  /**
   * Fill Dual Quaternions for each bone:
   *   real = worldRot[i]
   *   trans = worldPos[i] - rotate(worldRot[i], bindWorldPos[i])
   *   dual = 0.5 * Quat(trans.x, trans.y, trans.z, 0) * real
   */
  _fillDualQuaternions(world) {
    const rBuf = this.dualRealBuf;
    const dBuf = this.dualDualBuf;
    for (let i = 0; i < BONE_COUNT; i++) {
      const q = world.worldRot[i];
      const bindP = this.bindWorld.worldPos[i];
      const rotatedNeg = Quat.rotateVec3(q, { x: -bindP.x, y: -bindP.y, z: -bindP.z });
      const tx = world.worldPos[i].x + rotatedNeg.x;
      const ty = world.worldPos[i].y + rotatedNeg.y;
      const tz = world.worldPos[i].z + rotatedNeg.z;

      const o = i * 4;
      rBuf[o] = q.x;
      rBuf[o + 1] = q.y;
      rBuf[o + 2] = q.z;
      rBuf[o + 3] = q.w;

      // 0.5 * (tx, ty, tz, 0) * (qx, qy, qz, qw)
      dBuf[o]     = 0.5 * ( tx * q.w + ty * q.z - tz * q.y);
      dBuf[o + 1] = 0.5 * (-tx * q.z + ty * q.w + tz * q.x);
      dBuf[o + 2] = 0.5 * ( tx * q.y - ty * q.x + tz * q.w);
      dBuf[o + 3] = 0.5 * (-tx * q.x - ty * q.y - tz * q.z);
    }
  }

  resize() {
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const w = Math.max(1, Math.floor(this.canvas.clientWidth * dpr));
    const h = Math.max(1, Math.floor(this.canvas.clientHeight * dpr));
    if (this.canvas.width !== w || this.canvas.height !== h) {
      this.canvas.width = w;
      this.canvas.height = h;
    }
    this.gl.viewport(0, 0, w, h);
    return w / h;
  }

  _drawSolid(mesh, modelMat, { tint = [1, 1, 1], alpha = 1, gridMode = 0, scroll = [0, 0], emissive = 0 } = {}) {
    const gl = this.gl;
    gl.uniformMatrix4fv(this.uSolid.model, false, modelMat);
    gl.uniformMatrix3fv(this.uSolid.normalMat, false, normalMatFromMat4(modelMat));
    gl.uniform3fv(this.uSolid.tint, tint);
    gl.uniform1f(this.uSolid.alpha, alpha);
    gl.uniform1f(this.uSolid.gridMode, gridMode);
    gl.uniform2fv(this.uSolid.scrollOffset, scroll);
    gl.uniform1f(this.uSolid.emissive, emissive);
    gl.bindVertexArray(mesh.vao);
    gl.drawArrays(gl.TRIANGLES, 0, mesh.count);
  }

  _drawSkinned(mesh, texture, { tint = [1, 1, 1], alpha = 1, emissive = 0, doubleSided = false } = {}) {
    const gl = this.gl;
    if (doubleSided) gl.disable(gl.CULL_FACE);
    else gl.enable(gl.CULL_FACE);
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, texture);
    gl.uniform1i(this.uSkinned.tex, 0);
    gl.uniform1f(this.uSkinned.useTex, texture ? 1.0 : 0.0);
    gl.uniform3fv(this.uSkinned.tint, tint);
    gl.uniform1f(this.uSkinned.alpha, alpha);
    gl.uniform1f(this.uSkinned.emissive, emissive);
    gl.bindVertexArray(mesh.vao);
    gl.drawArrays(gl.TRIANGLES, 0, mesh.count);
    if (doubleSided) gl.enable(gl.CULL_FACE);
  }

  _pushLine(a, b, col) {
    this.lineVerts.push(a.x, a.y, a.z, col[0], col[1], col[2], b.x, b.y, b.z, col[0], col[1], col[2]);
  }

  _pushCircle(center, normal, radius, col, segs = 22) {
    const n = Vec3.normalize(normal || { x: 0, y: 1, z: 0 });
    let t1 = Vec3.cross(n, { x: 0, y: 0, z: 1 });
    if (Vec3.lenSq(t1) < 1e-4) t1 = Vec3.cross(n, { x: 1, y: 0, z: 0 });
    t1 = Vec3.normalize(t1);
    const t2 = Vec3.cross(n, t1);
    const lifted = Vec3.addScaled(center, n, 0.016);
    for (let i = 0; i < segs; i++) {
      const a0 = (i / segs) * Math.PI * 2;
      const a1 = ((i + 1) / segs) * Math.PI * 2;
      const p0 = Vec3.add(lifted, Vec3.add(Vec3.scale(t1, Math.cos(a0) * radius), Vec3.scale(t2, Math.sin(a0) * radius)));
      const p1 = Vec3.add(lifted, Vec3.add(Vec3.scale(t1, Math.cos(a1) * radius), Vec3.scale(t2, Math.sin(a1) * radius)));
      this._pushLine(p0, p1, col);
    }
  }

  render({
    characters,
    fallenNpcs = [],
    terrain,
    scrollOffset = { x: 0, z: 0 },
    showTerrainFeatures = true,
    overlays = {},
    trails = null,
    ghosts = [],
    slimArms = false,
    showBackpack = true,
    armorSkinMode = "skinned", // "skinned" (21-bone DQS) | "rigid6" (6-part Minecraft rigid)
    firstPersonCam = null,     // { eyePos, yaw, pitch, roll, fovDeg } — exact Minecraft Bodycam FPM view!
    ladderScene = null,        // { scrollY, yawConeDeg, softConeDeg, headYawDeg }
  }) {
    const gl = this.gl;
    const aspect = this.resize();

    let proj;
    let view;
    if (firstPersonCam) {
      const { eyePos, yaw, pitch, roll = 0, fovDeg = 70 } = firstPersonCam;
      this.camPos = { x: eyePos.x, y: eyePos.y, z: eyePos.z };
      const cp = Math.cos(pitch);
      const sp = Math.sin(pitch);
      // Forward ray in right-handed engine space (+Z forward at yaw=0, +pitch looks DOWN)
      const fwd = { x: Math.sin(yaw) * cp, y: -sp, z: Math.cos(yaw) * cp };
      const target = Vec3.add(eyePos, fwd);
      // Avoid lookAt gimbal singularity when looking nearly straight down (88 deg)
      let up = Math.abs(sp) > 0.985
        ? { x: Math.sin(yaw), y: 0, z: Math.cos(yaw) }
        : { x: 0, y: 1, z: 0 };
      if (Math.abs(roll) > 1e-4) {
        const right0 = Vec3.normalize(Vec3.cross(fwd, up), { x: 1, y: 0, z: 0 });
        const up0 = Vec3.normalize(Vec3.cross(right0, fwd), up);
        const cr = Math.cos(roll);
        const sr = Math.sin(roll);
        up = Vec3.normalize(Vec3.add(Vec3.scale(up0, cr), Vec3.scale(right0, sr)), up0);
      }
      proj = Mat4.perspective((fovDeg * Math.PI) / 180, aspect, 0.04, 90);
      view = Mat4.lookAt(this.camPos, target, up);
    } else {
      const cp = Math.cos(this.camPitch);
      const sp = Math.sin(this.camPitch);
      this.camPos = {
        x: this.camTarget.x + Math.sin(this.camYaw) * cp * this.camDist,
        y: Math.max(0.18, this.camTarget.y + sp * this.camDist),
        z: this.camTarget.z + Math.cos(this.camYaw) * cp * this.camDist,
      };
      proj = Mat4.perspective((46 * Math.PI) / 180, aspect, 0.08, 90);
      view = Mat4.lookAt(this.camPos, this.camTarget);
    }
    const viewProj = Mat4.mul(proj, view);

    gl.clearColor(0.075, 0.092, 0.105, 1.0);
    gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    gl.enable(gl.DEPTH_TEST);
    gl.enable(gl.CULL_FACE);
    gl.cullFace(gl.BACK);
    gl.disable(gl.BLEND);

    // 1. Arena ground & obstacles (solid shader)
    gl.useProgram(this.solidProg);
    gl.uniformMatrix4fv(this.uSolid.viewProj, false, viewProj);
    gl.uniform3f(this.uSolid.camPos, this.camPos.x, this.camPos.y, this.camPos.z);

    const ident = Mat4.create();
    if (ladderScene) {
      // Lower shaft pit floor so looking down in 1P Bodycam reveals genuine vertical shaft depth!
      const pitMat = Quat.toMat4(Quat.identity(), { x: 0, y: -3.6, z: 0 });
      this._drawSolid(this.arena.ground, pitMat, {
        gridMode: 1,
        scroll: [0, 0],
        tint: [0.55, 0.60, 0.62],
      });
      const scrollMod = ((ladderScene.scrollY % 2.0) + 2.0) % 2.0;
      const ladderMat = Quat.toMat4(Quat.identity(), { x: 0, y: -scrollMod, z: 0 });
      this._drawSolid(this.props.ladderShaft, ladderMat, { gridMode: 0 });
    } else {
      this._drawSolid(this.arena.ground, ident, {
        gridMode: firstPersonCam ? 2 : 1,
        scroll: [scrollOffset.x, scrollOffset.z],
      });
      if (showTerrainFeatures) {
        this._drawSolid(this.arena.features, ident, { gridMode: 0 });
      }
    }

    // 2. Soft ground contact shadows (skip on vertical ladder shaft)
    if (!ladderScene) {
      gl.enable(gl.BLEND);
      gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
      gl.depthMask(false);
      for (const ch of characters) {
        const { world, feet } = ch.renderState;
        const pelvPos = world.worldPos[BONE_INDEX.pelvis];
        const gy = terrain.heightAt(pelvPos.x, pelvPos.z);
        const airHeight = Math.max(0, pelvPos.y - gy - RIG_METRICS.pelvisHeight);
        const pelvAlpha = clamp(0.30 - airHeight * 0.16, 0.08, 0.30);
        const pelvScale = 1 + airHeight * 0.28;
        const pelvShadow = Quat.toMat4(Quat.identity(), { x: pelvPos.x, y: gy + 0.006, z: pelvPos.z });
        this._drawSolid(this.props.shadowDisc, scaleMat4(pelvShadow, 0.40 * pelvScale, 1, 0.34 * pelvScale), { alpha: pelvAlpha });

        for (const f of [feet.left, feet.right]) {
          const fGy = terrain.heightAt(f.currentPos.x, f.currentPos.z);
          const totalLift = clamp(Math.max(0, f.currentPos.y - fGy) + f.liftHeight, 0, 1.4);
          const radius = 0.135 + Math.min(0.45, totalLift * 0.18);
          const alpha = clamp(0.46 - totalLift * 0.55, 0.04, 0.46);
          const fMat = Quat.toMat4(Quat.identity(), { x: f.currentPos.x, y: fGy + 0.008, z: f.currentPos.z });
          this._drawSolid(this.props.shadowDisc, scaleMat4(fMat, radius, 1, radius * 1.15), { alpha });
        }
      }
      for (const corpse of fallenNpcs) {
        const cPos = corpse.world.worldPos[BONE_INDEX.pelvis];
        const gy = terrain.heightAt(cPos.x, cPos.z);
        const cRot = Quat.fromAxisAngle({ x: 0, y: 1, z: 0 }, corpse.yaw || 0);
        const cMat = Quat.toMat4(cRot, { x: cPos.x, y: gy + 0.006, z: cPos.z });
        this._drawSolid(this.props.shadowDisc, scaleMat4(cMat, 0.44, 1, 0.92), { alpha: 0.34 });
      }
      gl.depthMask(true);
    }

    // 3. Onion-Skin Ghost silhouettes
    if (overlays.ghosts && ghosts.length > 0) {
      gl.depthMask(false);
      for (let g = 0; g < ghosts.length; g++) {
        const ghost = ghosts[g];
        const alpha = 0.10 + (g / Math.max(1, ghosts.length)) * 0.14;
        this._drawCharacter(viewProj, ghost.world, ghost.skinId, ghost.armor, ghost.telemetry, ghost.hasRifle, {
          slimArms,
          showBackpack: false,
          armorSkinMode,
          tint: [0.92, 0.76, 0.44],
          alpha,
          emissive: 0.28,
        });
      }
      gl.depthMask(true);
    }

    // 4. Main Minecraft Characters (+ Project Y Real Armor if equipped!) & Fallen NPC Corpses
    const bodyAlpha = overlays.xraySkeleton ? 0.46 : 1.0;
    if (bodyAlpha >= 0.99) gl.disable(gl.BLEND);
    else gl.enable(gl.BLEND);

    for (const corpse of fallenNpcs) {
      this._drawCharacter(
        viewProj,
        corpse.world,
        corpse.skinId || "wounded",
        corpse.armor || null,
        null,
        false,
        {
          slimArms: false,
          showBackpack: false,
          armorSkinMode,
          tint: [0.90, 0.90, 0.88],
          alpha: 1.0,
          emissive: 0,
          rifleSlung: false,
          muzzleFlash: false,
        }
      );
    }

    for (const ch of characters) {
      this._drawCharacter(
        viewProj,
        ch.renderState.world,
        ch.skinId,
        ch.armor || null,
        ch.renderState.telemetry,
        ch.renderState.hasRifle,
        {
          slimArms,
          showBackpack: showBackpack && !ch.armor && !firstPersonCam,
          hideHead: Boolean(firstPersonCam),
          showWatch: true,
          armorSkinMode,
          tint: [1, 1, 1],
          alpha: bodyAlpha,
          emissive: 0,
          rifleSlung: Boolean(ch.renderState.rifleSlung),
          muzzleFlash: ch.renderState.muzzleFlash,
        }
      );
    }

    // 5. Debug Lines (Skeleton, Foot IK Lock Rings, CoM, 3D Foot Trails)
    this.lineVerts = [];
    for (const ch of characters) {
      const { world, feet, telemetry } = ch.renderState;
      if (overlays.skeleton || overlays.xraySkeleton) {
        this._buildSkeletonOverlay(world);
      }
      if (overlays.ik) {
        if (ch.renderState.hands) {
          // Ladder mode: show rung lock rings for BOTH hands and BOTH feet + anatomical +-78 deg head cone!
          for (const h of [ch.renderState.hands.left, ch.renderState.hands.right]) {
            const col = h.locked ? [0.28, 0.88, 0.54] : [0.96, 0.66, 0.24];
            this._pushCircle(h.currentPos, { x: 0, y: 0, z: 1 }, h.locked ? 0.075 : 0.055, col, 16);
          }
          for (const f of [feet.left, feet.right]) {
            const col = f.planted ? [0.28, 0.86, 0.50] : [0.95, 0.65, 0.22];
            this._pushCircle(f.currentPos, { x: 0, y: 1, z: 0 }, f.planted ? 0.095 : 0.07, col, 16);
          }
          if (ladderScene) {
            const headPos = world.worldPos[BONE_INDEX.head];
            const eyeC = { x: headPos.x, y: headPos.y + 0.24, z: headPos.z + 0.02 };
            const r = 0.43; // Fits cleanly between head and ladder rungs without slicing into concrete wall!
            const maxRad = ((ladderScene.yawConeDeg ?? LADDER_METRICS.camYawMaxDeg) * Math.PI) / 180;
            const softRad = ((ladderScene.softConeDeg ?? LADDER_METRICS.camYawSoftDeg) * Math.PI) / 180;
            const steps = 28;
            let prev = null;
            for (let i = 0; i <= steps; i++) {
              const a = -maxRad + (i / steps) * (2 * maxRad);
              const pt = { x: eyeC.x + Math.sin(a) * r, y: eyeC.y, z: eyeC.z + Math.cos(a) * r };
              if (prev) {
                const inSoft = Math.abs(a) > softRad;
                this._pushLine(prev, pt, inSoft ? [0.96, 0.64, 0.22] : [0.30, 0.82, 0.94]);
              }
              prev = pt;
            }
            // Boundary radial lines (+-78 deg hard stop)
            this._pushLine(eyeC, { x: eyeC.x + Math.sin(maxRad) * r, y: eyeC.y, z: eyeC.z + Math.cos(maxRad) * r }, [0.95, 0.42, 0.34]);
            this._pushLine(eyeC, { x: eyeC.x - Math.sin(maxRad) * r, y: eyeC.y, z: eyeC.z + Math.cos(maxRad) * r }, [0.95, 0.42, 0.34]);
            // Current gaze direction ray
            const curYaw = ((ladderScene.headYawDeg || 0) * Math.PI) / 180;
            this._pushLine(eyeC, { x: eyeC.x + Math.sin(curYaw) * (r * 1.12), y: eyeC.y, z: eyeC.z + Math.cos(curYaw) * (r * 1.12) }, [0.32, 0.95, 0.56]);
          }
        } else {
          for (const f of [feet.left, feet.right]) {
            const col = f.planted ? [0.28, 0.86, 0.50] : [0.95, 0.65, 0.22];
            this._pushCircle(f.currentPos, f.currentNormal, f.planted ? 0.135 : 0.09, col, 20);
            if (f.liftHeight > 0.01) {
              const lifted = Vec3.addScaled(f.currentPos, f.currentNormal, f.liftHeight);
              this._pushLine(f.currentPos, lifted, [0.95, 0.65, 0.22]);
            }
          }
        }
      }
      if (overlays.com) {
        const pelv = world.worldPos[BONE_INDEX.pelvis];
        const ground = telemetry.comGroundPos;
        this._pushLine(pelv, ground, [0.95, 0.76, 0.26]);
        this._pushCircle(ground, { x: 0, y: 1, z: 0 }, 0.07, [0.95, 0.76, 0.26], 16);
        const velTip = { x: ground.x + ch.velocity.x * 0.28, y: ground.y + 0.04, z: ground.z + ch.velocity.z * 0.28 };
        this._pushLine({ x: ground.x, y: ground.y + 0.04, z: ground.z }, velTip, [0.35, 0.82, 0.96]);
      }
    }

    for (const corpse of fallenNpcs) {
      if (corpse.showRing) {
        const chestP = corpse.world.worldPos[BONE_INDEX.chest];
        const gy = terrain.heightAt(chestP.x, chestP.z);
        this._pushCircle({ x: chestP.x, y: gy, z: chestP.z }, { x: 0, y: 1, z: 0 }, 0.62, [0.92, 0.66, 0.24], 28);
      }
    }

    if (overlays.trails && trails) {
      const drawTrail = (pts, col) => {
        for (let i = 1; i < pts.length; i++) this._pushLine(pts[i - 1], pts[i], col);
      };
      drawTrail(trails.left, [0.34, 0.86, 0.66]);
      drawTrail(trails.right, [0.95, 0.64, 0.28]);
    }

    if (this.lineVerts.length > 0) {
      gl.useProgram(this.lineProg);
      gl.uniformMatrix4fv(this.uLine.viewProj, false, viewProj);
      gl.uniform1f(this.uLine.alpha, 0.94);
      gl.disable(gl.DEPTH_TEST);
      gl.bindVertexArray(this.lineVao);
      gl.bindBuffer(gl.ARRAY_BUFFER, this.lineVbo);
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(this.lineVerts), gl.DYNAMIC_DRAW);
      gl.drawArrays(gl.LINES, 0, this.lineVerts.length / 6);
      gl.enable(gl.DEPTH_TEST);
    }

    // Joint spheres when skeleton overlay is active
    if (overlays.skeleton || overlays.xraySkeleton) {
      gl.useProgram(this.solidProg);
      gl.uniformMatrix4fv(this.uSolid.viewProj, false, viewProj);
      gl.disable(gl.DEPTH_TEST);
      gl.disable(gl.BLEND);
      for (const ch of characters) {
        const { world } = ch.renderState;
        for (let i = 1; i < BONE_DEFS.length; i++) {
          const id = BONE_DEFS[i].id;
          const isImportant = id.startsWith("shin_") || id.startsWith("forearm_") || id === "pelvis" || id.startsWith("foot_");
          const rad = isImportant ? 0.025 : 0.017;
          const tint = isImportant ? [1.0, 0.72, 0.24] : [0.58, 0.86, 0.96];
          const m = Quat.toMat4(Quat.identity(), world.worldPos[i]);
          this._drawSolid(this.props.jointMarker, scaleMat4(m, rad, rad, rad), { tint, emissive: 0.75 });
        }
      }
      gl.enable(gl.DEPTH_TEST);
    }
  }

  _drawCharacter(viewProj, world, skinId, armor, telemetry, hasRifle, opts) {
    const gl = this.gl;
    this._fillDualQuaternions(world);
    const mc = opts.slimArms ? this.mcMeshesSlim : this.mcMeshesClassic;
    const skinTex = (skinId === "custom" && this.customSkinTexture)
      ? this.customSkinTexture
      : (this.skinTextures[skinId] || this.skinTextures.stalker);

    gl.useProgram(this.skinnedProg);
    gl.uniformMatrix4fv(this.uSkinned.viewProj, false, viewProj);
    gl.uniform3f(this.uSkinned.camPos, this.camPos.x, this.camPos.y, this.camPos.z);
    gl.uniform4fv(this.uSkinned.dualReal, this.dualRealBuf);
    gl.uniform4fv(this.uSkinned.dualDual, this.dualDualBuf);

    const drawStyle = { tint: opts.tint, alpha: opts.alpha, emissive: opts.emissive };

    const hideHead = Boolean(opts.hideHead);
    if (!armor) {
      // Pure Minecraft blocky character (base skin + crisp 2nd outer overlay layer)
      if (!hideHead) this._drawSkinned(mc.headBase, skinTex, drawStyle);
      this._drawSkinned(mc.bodyBase, skinTex, drawStyle);
      this._drawSkinned(mc.armBase, skinTex, drawStyle);
      this._drawSkinned(mc.legBase, skinTex, drawStyle);

      // 2nd layer overlays drawn double-sided (alpha-cutout preserves transparent cutouts!)
      if (!hideHead) this._drawSkinned(mc.headOverlay, skinTex, { ...drawStyle, doubleSided: true });
      this._drawSkinned(mc.bodyOverlay, skinTex, { ...drawStyle, doubleSided: true });
      this._drawSkinned(mc.armOverlay, skinTex, { ...drawStyle, doubleSided: true });
      this._drawSkinned(mc.legOverlay, skinTex, { ...drawStyle, doubleSided: true });
    } else {
      // Real Project Y Armor Suit! Show exposed Minecraft skin parts underneath (mirrors ArmorPlayerSkin in-game)
      if (!hideHead) {
        if (!armor.hasHead) {
          this._drawSkinned(mc.headBase, skinTex, drawStyle);
          this._drawSkinned(mc.headOverlay, skinTex, { ...drawStyle, doubleSided: true });
        } else if (!armor.coversFace) {
          this._drawSkinned(mc.headUnderHood, skinTex, drawStyle);
        }
      }
      if (!armor.hasBody) this._drawSkinned(mc.bodyBase, skinTex, drawStyle);
      if (!armor.hasArms) this._drawSkinned(mc.armBase, skinTex, drawStyle);
      else if (!armor.hasClosedHands) this._drawSkinned(mc.handsOnly, skinTex, drawStyle);
      if (!armor.hasLegs) this._drawSkinned(mc.legBase, skinTex, drawStyle);

      // Draw real Project Y OBJ armor with either 21-bone articulated DQS or 6-part rigid mode!
      const armorMesh = opts.armorSkinMode === "rigid6"
        ? (hideHead ? armor.rigidBodyMesh : armor.rigidMesh)
        : (hideHead ? armor.skinnedBodyMesh : armor.skinnedMesh);
      this._drawSkinned(armorMesh, armor.texture, { ...drawStyle, doubleSided: true });
    }

    // Solid props attached to skeleton (wristwatch on FOREARM_L + Minecraft backpack + blocky rifle)
    if (opts.showWatch || opts.showBackpack || hasRifle) {
      gl.useProgram(this.solidProg);
      gl.uniformMatrix4fv(this.uSolid.viewProj, false, viewProj);
      gl.uniform3f(this.uSolid.camPos, this.camPos.x, this.camPos.y, this.camPos.z);

      if (opts.showWatch && this.props.wristwatch && !armor) {
        const fIdx = BONE_INDEX.forearm_l;
        const watchMat = Quat.toMat4(world.worldRot[fIdx], world.worldPos[fIdx]);
        this._drawSolid(this.props.wristwatch, watchMat, drawStyle);
      }

      if (opts.showBackpack) {
        const chestIdx = BONE_INDEX.chest;
        const bounce = telemetry ? (telemetry.backpackBounce || 0) : 0;
        const roll = telemetry ? (telemetry.backpackRoll || 0) : 0;
        const localDelta = Quat.rotateVec3(world.worldRot[chestIdx], { x: 0, y: bounce, z: 0 });
        const packPos = Vec3.add(world.worldPos[chestIdx], localDelta);
        const packRot = Quat.mul(world.worldRot[chestIdx], Quat.fromEulerYXZ(bounce * 1.4, 0, roll));
        this._drawSolid(this.props.backpack, Quat.toMat4(packRot, packPos), drawStyle);
      }

      if (hasRifle) {
        if (opts.rifleSlung) {
          // Sling rifle diagonally across the back strap, angled clear of helmet/head and Bulat back armor!
          const chestIdx = BONE_INDEX.chest;
          const chestPos = world.worldPos[chestIdx];
          const chestRot = world.worldRot[chestIdx];
          const backZ = opts.showBackpack ? -0.36 : (armor ? -0.305 : -0.258);
          const slingOffset = Quat.rotateVec3(chestRot, { x: -0.04, y: -0.08, z: backZ });
          const slingPos = Vec3.add(chestPos, slingOffset);
          const barrelLocal = Vec3.normalize({ x: 0.78, y: 0.54, z: -0.16 });
          const backNormal = { x: 0, y: 0, z: -1 };
          const upLocal = Vec3.normalize(Vec3.cross(barrelLocal, backNormal));
          const rightLocal = Vec3.normalize(Vec3.cross(upLocal, barrelLocal));
          const slingRot = Quat.normalize(Quat.mul(chestRot, Quat.fromBasis(rightLocal, upLocal, barrelLocal)));
          this._drawSolid(this.props.rifle, Quat.toMat4(slingRot, slingPos), drawStyle);
        } else {
          const handRIdx = BONE_INDEX.hand_r;
          const handLIdx = BONE_INDEX.hand_l;
          const gripPos = Vec3.add(world.worldPos[handRIdx], Quat.rotateVec3(world.worldRot[handRIdx], { x: 0.005, y: -0.050, z: 0.032 }));
          const supportPos = Vec3.add(world.worldPos[handLIdx], Quat.rotateVec3(world.worldRot[handLIdx], { x: -0.010, y: -0.045, z: 0.028 }));
          const barrelDir = Vec3.normalize(Vec3.sub(supportPos, gripPos), { x: 0, y: 0, z: 1 });
          const chestUp = Quat.rotateVec3(world.worldRot[BONE_INDEX.chest], { x: 0, y: 1, z: 0 });
          const gunRight = Vec3.normalize(Vec3.cross(chestUp, barrelDir), { x: 1, y: 0, z: 0 });
          const gunUp = Vec3.normalize(Vec3.cross(barrelDir, gunRight));
          const gunRot = Quat.fromBasis(gunRight, gunUp, barrelDir);
          const gunMat = Quat.toMat4(gunRot, gripPos);
          this._drawSolid(this.props.rifle, gunMat, drawStyle);
          if (opts.muzzleFlash && this.props.muzzleFlash) {
            this._drawSolid(this.props.muzzleFlash, gunMat, { tint: [1.3, 1.2, 1.0], alpha: 1.0, emissive: 2.2 });
          }
        }
      }
    }
  }

  _buildSkeletonOverlay(world) {
    for (let i = 1; i < BONE_DEFS.length; i++) {
      const def = BONE_DEFS[i];
      if (def.parent && def.parent !== "root") {
        const pIdx = BONE_INDEX[def.parent];
        const col = def.group.startsWith("leg") ? [0.98, 0.72, 0.25] : [0.42, 0.85, 0.96];
        this._pushLine(world.worldPos[pIdx], world.worldPos[i], col);
      }
      if (def.id === "head" || def.id.startsWith("hand_") || def.id.startsWith("toe_")) {
        const dir = { x: def.dir[0] * def.length, y: def.dir[1] * def.length, z: def.dir[2] * def.length };
        const tip = Vec3.add(world.worldPos[i], Quat.rotateVec3(world.worldRot[i], dir));
        this._pushLine(world.worldPos[i], tip, [0.85, 0.92, 0.96]);
      }
    }
  }
}
