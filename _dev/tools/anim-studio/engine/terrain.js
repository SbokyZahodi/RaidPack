/**
 * Analytical test-course terrain for terrain-aware Foot IK verification.
 *
 * Includes:
 * - Flat central asphalt arena around origin (radius ~4.5m)
 * - Smooth sloped concrete ramp on +Z side (x in [-4.5, -1.5], z in [3.5, 9.5])
 * - Concrete staircase on +Z side (x in [1.5, 4.5], z in [3.5, 8.3])
 * - Low curb / concrete slab obstacle on -X side (x in [-7.0, -4.5], z in [-2.0, 2.0])
 * - Gentle undulating rubble strip on +X side (x in [4.8, 8.8], z in [-3.0, 3.0])
 *
 * Also supports `flatOnly` mode for clean treadmill / showcase evaluation.
 */

import { Vec3, clamp } from "./math.js";

export const TEST_COURSE_FEATURES = Object.freeze({
  ramp: { xMin: -4.2, xMax: -1.4, zStart: 3.4, zTop: 7.8, zEnd: 10.0, height: 1.05 },
  stairs: { xMin: 1.4, xMax: 4.2, zStart: 3.4, stepCount: 6, stepDepth: 0.46, stepHeight: 0.175, landingLen: 2.2 },
  curb: { xMin: -6.4, xMax: -4.4, zMin: -2.0, zMax: 2.0, height: 0.22 },
  uneven: { xMin: 4.8, xMax: 8.6, zMin: -2.8, zMax: 2.8 },
});

export class TestTerrain {
  constructor({ flatOnly = false } = {}) {
    this.flatOnly = flatOnly;
  }

  heightAt(x, z) {
    if (this.flatOnly) return 0;
    let h = 0;

    // 1. Sloped concrete ramp + upper landing
    const r = TEST_COURSE_FEATURES.ramp;
    if (x >= r.xMin && x <= r.xMax && z >= r.zStart && z <= r.zEnd) {
      if (z <= r.zTop) {
        const t = clamp((z - r.zStart) / (r.zTop - r.zStart), 0, 1);
        h = Math.max(h, t * r.height);
      } else {
        h = Math.max(h, r.height);
      }
    }

    // 2. Concrete stairs + upper landing
    const s = TEST_COURSE_FEATURES.stairs;
    const stairsEnd = s.zStart + s.stepCount * s.stepDepth;
    if (x >= s.xMin && x <= s.xMax && z >= s.zStart && z <= stairsEnd + s.landingLen) {
      if (z < stairsEnd) {
        const stepIdx = Math.floor((z - s.zStart) / s.stepDepth) + 1;
        h = Math.max(h, clamp(stepIdx, 0, s.stepCount) * s.stepHeight);
      } else {
        h = Math.max(h, s.stepCount * s.stepHeight);
      }
    }

    // 3. Low concrete slab / curb
    const c = TEST_COURSE_FEATURES.curb;
    if (x >= c.xMin && x <= c.xMax && z >= c.zMin && z <= c.zMax) {
      h = Math.max(h, c.height);
    }

    // 4. Undulating rubble / uneven ground strip (smooth cosine hills)
    const u = TEST_COURSE_FEATURES.uneven;
    if (x >= u.xMin && x <= u.xMax && z >= u.zMin && z <= u.zMax) {
      const fx = Math.sin(((x - u.xMin) / (u.xMax - u.xMin)) * Math.PI);
      const fz = Math.sin(((z - u.zMin) / (u.zMax - u.zMin)) * Math.PI);
      const env = Math.max(0, fx * fz);
      const wave = 0.16 * (0.5 + 0.5 * Math.sin(z * 1.9 + x * 0.7)) + 0.08 * Math.cos(x * 2.4 - z * 1.1);
      h = Math.max(h, Math.max(0, env * (0.06 + wave)));
    }

    return h;
  }

  sample(x, z) {
    const height = this.heightAt(x, z);
    if (this.flatOnly) {
      return { height: 0, normal: { x: 0, y: 1, z: 0 } };
    }
    // Check if on flat step tread (stairs have vertical risers -> keep foot horizontal on treads).
    const s = TEST_COURSE_FEATURES.stairs;
    const stairsEnd = s.zStart + s.stepCount * s.stepDepth;
    if (x >= s.xMin && x <= s.xMax && z >= s.zStart && z <= stairsEnd + s.landingLen) {
      return { height, normal: { x: 0, y: 1, z: 0 } };
    }
    // Check curb flat top.
    const c = TEST_COURSE_FEATURES.curb;
    if (x >= c.xMin + 0.04 && x <= c.xMax - 0.04 && z >= c.zMin + 0.04 && z <= c.zMax - 0.04) {
      return { height, normal: { x: 0, y: 1, z: 0 } };
    }
    // Finite difference for smooth slopes / uneven ground, clamped to avoid wild step-edge tilt.
    const d = 0.09;
    const hx1 = this.heightAt(x + d, z);
    const hx0 = this.heightAt(x - d, z);
    const hz1 = this.heightAt(x, z + d);
    const hz0 = this.heightAt(x, z - d);
    let dx = (hx1 - hx0) / (2 * d);
    let dz = (hz1 - hz0) / (2 * d);
    // Reject sheer vertical cliffs (> ~38 deg) from tilting the boot vertically.
    if (Math.abs(dx) > 0.75) dx = 0;
    if (Math.abs(dz) > 0.75) dz = 0;
    const normal = Vec3.normalize({ x: -dx, y: 1, z: -dz });
    return { height, normal };
  }

  /** Returns the highest terrain point along the horizontal segment A -> B (for step clearance). */
  maxHeightAlongSegment(ax, az, bx, bz, samples = 5) {
    if (this.flatOnly) return 0;
    let best = -Infinity;
    for (let i = 0; i <= samples; i++) {
      const t = i / samples;
      const h = this.heightAt(ax + (bx - ax) * t, az + (bz - az) * t);
      if (h > best) best = h;
    }
    return best;
  }

  /**
   * Capsule collision against sheer vertical ledges (> maxStepHeight, e.g. side walls of the ramp/stairs).
   * Respects current actor elevation `curY` so jumping onto a 1.05m ledge succeeds cleanly once airborne!
   */
  resolveHorizontalMove(fromX, fromZ, toX, toZ, radius = 0.38, maxStepHeight = 0.30, arenaLimit = 10.5, curY = null) {
    const cx = clamp(toX, -arenaLimit, arenaLimit);
    const cz = clamp(toZ, -arenaLimit, arenaLimit);
    if (this.flatOnly) return { x: cx, z: cz, blocked: false };

    const curH = curY !== null ? Math.max(curY, this.heightAt(fromX, fromZ)) : this.heightAt(fromX, fromZ);
    const canStandAt = (px, pz) => {
      const centerH = this.heightAt(px, pz);
      if (centerH - curH > maxStepHeight) return false;
      const dirs = [
        [radius, 0], [-radius, 0], [0, radius], [0, -radius],
        [radius * 0.72, radius * 0.72], [-radius * 0.72, radius * 0.72],
        [radius * 0.72, -radius * 0.72], [-radius * 0.72, -radius * 0.72],
      ];
      for (const [ox, oz] of dirs) {
        const edgeH = this.heightAt(px + ox, pz + oz);
        if (edgeH - Math.max(curH, centerH) > maxStepHeight) {
          return false;
        }
      }
      return true;
    };

    if (canStandAt(cx, cz)) return { x: cx, z: cz, blocked: false };
    if (canStandAt(cx, fromZ)) return { x: cx, z: fromZ, blocked: true };
    if (canStandAt(fromX, cz)) return { x: fromX, z: cz, blocked: true };
    return { x: fromX, z: fromZ, blocked: true };
  }
}
