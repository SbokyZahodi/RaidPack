/**
 * Core 3D math utilities for the Project Y Character Animation Engine.
 *
 * Coordinate convention (right-handed, OpenGL/WebGL standard):
 *   +Y = up
 *   +Z = forward (character facing direction at yaw = 0)
 *   +X = character's left (right-hand rule: X x Y = Z)
 *
 * Pure JS, zero browser dependencies — designed for direct porting to Java.
 */

export const DEG2RAD = Math.PI / 180;
export const RAD2DEG = 180 / Math.PI;
export const TAU = Math.PI * 2;
export const EPS = 1e-6;

export function clamp(v, min, max) {
  return v < min ? min : v > max ? max : v;
}

export function lerp(a, b, t) {
  return a + (b - a) * t;
}

export function inverseLerp(a, b, v) {
  const denom = b - a;
  if (Math.abs(denom) < EPS) return 0;
  return clamp((v - a) / denom, 0, 1);
}

export function smoothstep(edge0, edge1, x) {
  const t = inverseLerp(edge0, edge1, x);
  return t * t * (3 - 2 * t);
}

export function smootherstep(edge0, edge1, x) {
  const t = inverseLerp(edge0, edge1, x);
  return t * t * t * (t * (t * 6 - 15) + 10);
}

export function wrapAngle(rad) {
  let a = (rad + Math.PI) % TAU;
  if (a < 0) a += TAU;
  return a - Math.PI;
}

export function angleDelta(from, to) {
  return wrapAngle(to - from);
}

export function lerpAngle(a, b, t) {
  return wrapAngle(a + angleDelta(a, b) * t);
}

/**
 * Cubic Hermite spline evaluation between p0 (tangent m0) and p1 (tangent m1).
 */
export function hermite(p0, m0, p1, m1, t) {
  const t2 = t * t;
  const t3 = t2 * t;
  const h00 = 2 * t3 - 3 * t2 + 1;
  const h10 = t3 - 2 * t2 + t;
  const h01 = -2 * t3 + 3 * t2;
  const h11 = t3 - t2;
  return h00 * p0 + h10 * m0 + h01 * p1 + h11 * m1;
}

/**
 * Catmull-Rom / finite-difference tangent for non-uniform keyframes.
 * Guarantees continuous velocity across keyframes (no staircase stops).
 */
export function evalHermiteTrack(times, values, t, loop = false, duration = 1) {
  const n = times.length;
  if (n === 0) return 0;
  if (n === 1) return values[0];

  let q = t;
  if (loop && duration > EPS) {
    q = ((t % duration) + duration) % duration;
  } else {
    if (q <= times[0]) return values[0];
    if (q >= times[n - 1]) return values[n - 1];
  }

  let i = 0;
  while (i < n - 2 && times[i + 1] <= q) i++;

  const t0 = times[i];
  const t1 = times[i + 1];
  const dt = Math.max(EPS, t1 - t0);
  const u = clamp((q - t0) / dt, 0, 1);

  const p0 = values[i];
  const p1 = values[i + 1];

  const tangentAt = (idx) => {
    if (idx === 0) {
      if (loop && n >= 3 && Math.abs(values[0] - values[n - 1]) < 1e-4) {
        const dtPrev = Math.max(EPS, times[n - 1] - times[n - 2]);
        const dtNext = Math.max(EPS, times[1] - times[0]);
        return 0.5 * ((values[0] - values[n - 2]) / dtPrev + (values[1] - values[0]) / dtNext);
      }
      return (values[1] - values[0]) / Math.max(EPS, times[1] - times[0]);
    }
    if (idx === n - 1) {
      if (loop && n >= 3 && Math.abs(values[0] - values[n - 1]) < 1e-4) {
        const dtPrev = Math.max(EPS, times[n - 1] - times[n - 2]);
        const dtNext = Math.max(EPS, times[1] - times[0]);
        return 0.5 * ((values[n - 1] - values[n - 2]) / dtPrev + (values[1] - values[0]) / dtNext);
      }
      return (values[n - 1] - values[n - 2]) / Math.max(EPS, times[n - 1] - times[n - 2]);
    }
    const dtPrev = Math.max(EPS, times[idx] - times[idx - 1]);
    const dtNext = Math.max(EPS, times[idx + 1] - times[idx]);
    return 0.5 * ((values[idx] - values[idx - 1]) / dtPrev + (values[idx + 1] - values[idx]) / dtNext);
  };

  const m0 = tangentAt(i) * dt;
  const m1 = tangentAt(i + 1) * dt;
  return hermite(p0, m0, p1, m1, u);
}

/** Immutable-style 3D vector helper (plain {x, y, z} objects). */
export const Vec3 = {
  create(x = 0, y = 0, z = 0) {
    return { x, y, z };
  },
  clone(v) {
    return { x: v.x, y: v.y, z: v.z };
  },
  add(a, b) {
    return { x: a.x + b.x, y: a.y + b.y, z: a.z + b.z };
  },
  sub(a, b) {
    return { x: a.x - b.x, y: a.y - b.y, z: a.z - b.z };
  },
  scale(v, s) {
    return { x: v.x * s, y: v.y * s, z: v.z * s };
  },
  addScaled(a, b, s) {
    return { x: a.x + b.x * s, y: a.y + b.y * s, z: a.z + b.z * s };
  },
  dot(a, b) {
    return a.x * b.x + a.y * b.y + a.z * b.z;
  },
  cross(a, b) {
    return {
      x: a.y * b.z - a.z * b.y,
      y: a.z * b.x - a.x * b.z,
      z: a.x * b.y - a.y * b.x,
    };
  },
  lenSq(v) {
    return v.x * v.x + v.y * v.y + v.z * v.z;
  },
  len(v) {
    return Math.hypot(v.x, v.y, v.z);
  },
  dist(a, b) {
    return Math.hypot(a.x - b.x, a.y - b.y, a.z - b.z);
  },
  normalize(v, fallback = { x: 0, y: 1, z: 0 }) {
    const l = Math.hypot(v.x, v.y, v.z);
    if (l < EPS) return { x: fallback.x, y: fallback.y, z: fallback.z };
    const inv = 1 / l;
    return { x: v.x * inv, y: v.y * inv, z: v.z * inv };
  },
  lerp(a, b, t) {
    return {
      x: a.x + (b.x - a.x) * t,
      y: a.y + (b.y - a.y) * t,
      z: a.z + (b.z - a.z) * t,
    };
  },
  rotateY(v, yaw) {
    const c = Math.cos(yaw);
    const s = Math.sin(yaw);
    return {
      x: v.x * c + v.z * s,
      y: v.y,
      z: -v.x * s + v.z * c,
    };
  },
};

/** Unit quaternion helper ({x, y, z, w}). */
export const Quat = {
  identity() {
    return { x: 0, y: 0, z: 0, w: 1 };
  },
  clone(q) {
    return { x: q.x, y: q.y, z: q.z, w: q.w };
  },
  normalize(q) {
    const l = Math.hypot(q.x, q.y, q.z, q.w);
    if (l < EPS) return { x: 0, y: 0, z: 0, w: 1 };
    const inv = 1 / l;
    return { x: q.x * inv, y: q.y * inv, z: q.z * inv, w: q.w * inv };
  },
  conjugate(q) {
    return { x: -q.x, y: -q.y, z: -q.z, w: q.w };
  },
  mul(a, b) {
    return {
      x: a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
      y: a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
      z: a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
      w: a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z,
    };
  },
  rotateVec3(q, v) {
    // v' = v + 2 * cross(q.xyz, cross(q.xyz, v) + q.w * v)
    const tx = 2 * (q.y * v.z - q.z * v.y);
    const ty = 2 * (q.z * v.x - q.x * v.z);
    const tz = 2 * (q.x * v.y - q.y * v.x);
    return {
      x: v.x + q.w * tx + (q.y * tz - q.z * ty),
      y: v.y + q.w * ty + (q.z * tx - q.x * tz),
      z: v.z + q.w * tz + (q.x * ty - q.y * tx),
    };
  },
  fromAxisAngle(axis, rad) {
    const half = rad * 0.5;
    const s = Math.sin(half);
    const n = Vec3.normalize(axis, { x: 1, y: 0, z: 0 });
    return { x: n.x * s, y: n.y * s, z: n.z * s, w: Math.cos(half) };
  },
  /**
   * Intrinsic Y-X-Z Euler order: yaw around Y, then pitch around X, then roll around Z.
   * q = Ry(yaw) * Rx(pitch) * Rz(roll)
   */
  fromEulerYXZ(pitch, yaw, roll) {
    const cx = Math.cos(pitch * 0.5);
    const sx = Math.sin(pitch * 0.5);
    const cy = Math.cos(yaw * 0.5);
    const sy = Math.sin(yaw * 0.5);
    const cz = Math.cos(roll * 0.5);
    const sz = Math.sin(roll * 0.5);
    return {
      x: cy * sx * cz + sy * cx * sz,
      y: sy * cx * cz - cy * sx * sz,
      z: cy * cx * sz - sy * sx * cz,
      w: cy * cx * cz + sy * sx * sz,
    };
  },
  /**
   * Shortest rotation mapping unit vector `from` to unit vector `to`.
   */
  fromTo(from, to) {
    const a = Vec3.normalize(from, { x: 0, y: 1, z: 0 });
    const b = Vec3.normalize(to, { x: 0, y: 1, z: 0 });
    const dot = clamp(Vec3.dot(a, b), -1, 1);
    if (dot > 1 - 1e-6) return Quat.identity();
    if (dot < -1 + 1e-6) {
      let ortho = Vec3.cross({ x: 1, y: 0, z: 0 }, a);
      if (Vec3.lenSq(ortho) < 1e-5) ortho = Vec3.cross({ x: 0, y: 0, z: 1 }, a);
      return Quat.fromAxisAngle(ortho, Math.PI);
    }
    const c = Vec3.cross(a, b);
    return Quat.normalize({ x: c.x, y: c.y, z: c.z, w: 1 + dot });
  },
  /**
   * Build orientation quaternion from orthogonal basis columns (right/+X, up/+Y, forward/+Z).
   */
  fromBasis(right, up, forward) {
    const m00 = right.x, m01 = up.x, m02 = forward.x;
    const m10 = right.y, m11 = up.y, m12 = forward.y;
    const m20 = right.z, m21 = up.z, m22 = forward.z;
    const trace = m00 + m11 + m22;
    let x, y, z, w;
    if (trace > 0) {
      const s = 0.5 / Math.sqrt(trace + 1.0);
      w = 0.25 / s;
      x = (m21 - m12) * s;
      y = (m02 - m20) * s;
      z = (m10 - m01) * s;
    } else if (m00 > m11 && m00 > m22) {
      const s = 2.0 * Math.sqrt(1.0 + m00 - m11 - m22);
      w = (m21 - m12) / s;
      x = 0.25 * s;
      y = (m01 + m10) / s;
      z = (m02 + m20) / s;
    } else if (m11 > m22) {
      const s = 2.0 * Math.sqrt(1.0 + m11 - m00 - m22);
      w = (m02 - m20) / s;
      x = (m01 + m10) / s;
      y = 0.25 * s;
      z = (m12 + m21) / s;
    } else {
      const s = 2.0 * Math.sqrt(1.0 + m22 - m00 - m11);
      w = (m10 - m01) / s;
      x = (m02 + m20) / s;
      y = (m12 + m21) / s;
      z = 0.25 * s;
    }
    return Quat.normalize({ x, y, z, w });
  },
  slerp(a, b, t) {
    let bx = b.x, by = b.y, bz = b.z, bw = b.w;
    let dot = a.x * bx + a.y * by + a.z * bz + a.w * bw;
    if (dot < 0) {
      dot = -dot;
      bx = -bx; by = -by; bz = -bz; bw = -bw;
    }
    if (dot > 0.9995) {
      return Quat.normalize({
        x: a.x + (bx - a.x) * t,
        y: a.y + (by - a.y) * t,
        z: a.z + (bz - a.z) * t,
        w: a.w + (bw - a.w) * t,
      });
    }
    const theta0 = Math.acos(clamp(dot, -1, 1));
    const sinTheta0 = Math.sin(theta0);
    const theta = theta0 * t;
    const s0 = Math.cos(theta) - dot * Math.sin(theta) / sinTheta0;
    const s1 = Math.sin(theta) / sinTheta0;
    return {
      x: a.x * s0 + bx * s1,
      y: a.y * s0 + by * s1,
      z: a.z * s0 + bz * s1,
      w: a.w * s0 + bw * s1,
    };
  },
  /** Scale a delta rotation quaternion by scalar weight in [0, 1]. */
  scaleAngle(q, weight) {
    return Quat.slerp(Quat.identity(), q, weight);
  },
  toMat4(q, pos, out = new Float32Array(16)) {
    const x = q.x, y = q.y, z = q.z, w = q.w;
    const x2 = x + x, y2 = y + y, z2 = z + z;
    const xx = x * x2, xy = x * y2, xz = x * z2;
    const yy = y * y2, yz = y * z2, zz = z * z2;
    const wx = w * x2, wy = w * y2, wz = w * z2;

    out[0] = 1 - (yy + zz);
    out[1] = xy + wz;
    out[2] = xz - wy;
    out[3] = 0;
    out[4] = xy - wz;
    out[5] = 1 - (xx + zz);
    out[6] = yz + wx;
    out[7] = 0;
    out[8] = xz + wy;
    out[9] = yz - wx;
    out[10] = 1 - (xx + yy);
    out[11] = 0;
    out[12] = pos.x;
    out[13] = pos.y;
    out[14] = pos.z;
    out[15] = 1;
    return out;
  },
};

/** Minimal column-major Mat4 helpers for camera and rendering. */
export const Mat4 = {
  create() {
    const m = new Float32Array(16);
    m[0] = m[5] = m[10] = m[15] = 1;
    return m;
  },
  mul(a, b, out = new Float32Array(16)) {
    for (let col = 0; col < 4; col++) {
      const b0 = b[col * 4];
      const b1 = b[col * 4 + 1];
      const b2 = b[col * 4 + 2];
      const b3 = b[col * 4 + 3];
      out[col * 4] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3;
      out[col * 4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3;
      out[col * 4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3;
      out[col * 4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3;
    }
    return out;
  },
  perspective(fovRad, aspect, near, far) {
    const f = 1 / Math.tan(fovRad * 0.5);
    const nf = 1 / (near - far);
    const m = new Float32Array(16);
    m[0] = f / aspect;
    m[5] = f;
    m[10] = (far + near) * nf;
    m[11] = -1;
    m[14] = 2 * far * near * nf;
    return m;
  },
  lookAt(eye, target, up = { x: 0, y: 1, z: 0 }) {
    const z = Vec3.normalize(Vec3.sub(eye, target), { x: 0, y: 0, z: 1 });
    const x = Vec3.normalize(Vec3.cross(up, z), { x: 1, y: 0, z: 0 });
    const y = Vec3.cross(z, x);
    const m = new Float32Array(16);
    m[0] = x.x; m[4] = x.y; m[8] = x.z; m[12] = -Vec3.dot(x, eye);
    m[1] = y.x; m[5] = y.y; m[9] = y.z; m[13] = -Vec3.dot(y, eye);
    m[2] = z.x; m[6] = z.y; m[10] = z.z; m[14] = -Vec3.dot(z, eye);
    m[3] = 0;   m[7] = 0;   m[11] = 0;  m[15] = 1;
    return m;
  },
};
