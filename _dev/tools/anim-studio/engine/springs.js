/**
 * Exact analytical damped springs for frame-rate-independent inertia.
 *
 * Follows Project Y animation-guidelines.md Section 4:
 * - Retains velocity across sudden target reversals (no snap/teleport).
 * - Uses analytical closed-form integration (unconditionally stable for any dt).
 * - Supports fixed-tick advance + analytical partialTick sampling.
 */

import { angleDelta, wrapAngle } from "./math.js";

/**
 * Critically damped scalar spring (zeta = 1.0): fastest settling without oscillation.
 * Natural angular frequency `omega` is in rad/s (higher = snappier, e.g. 6..18).
 */
export class CriticalSpring {
  constructor(omega = 10, initial = 0) {
    this.omega = omega;
    this.value = initial;
    this.velocity = 0;
    this.prevValue = initial;
    this.prevVelocity = 0;
    this.target = initial;
    this.lastDt = 0.05;
  }

  reset(initial = 0) {
    this.value = initial;
    this.prevValue = initial;
    this.target = initial;
    this.velocity = 0;
    this.prevVelocity = 0;
  }

  step(target, dt) {
    this.prevValue = this.value;
    this.prevVelocity = this.velocity;
    this.target = target;
    this.lastDt = dt;
    if (dt <= 0) return this.value;

    const w = this.omega;
    const x0 = this.value - target;
    const c2 = this.velocity + w * x0;
    const exp = Math.exp(-w * dt);
    this.value = target + (x0 + c2 * dt) * exp;
    this.velocity = (this.velocity - w * c2 * dt) * exp;
    return this.value;
  }

  /** Analytical sub-tick sample for partial in [0, 1]. */
  sample(partial) {
    const dt = this.lastDt * partial;
    const w = this.omega;
    const x0 = this.prevValue - this.target;
    const c2 = this.prevVelocity + w * x0;
    const exp = Math.exp(-w * dt);
    return this.target + (x0 + c2 * dt) * exp;
  }
}

/**
 * Underdamped / general damped spring (0 < zeta <= 1.0) for controlled follow-through
 * such as backpack bounce, subtle breathing inertia, or secondary limb follow-through.
 */
export class DampedSpring {
  constructor(omega = 10, zeta = 0.82, initial = 0) {
    this.omega = omega;
    this.zeta = zeta;
    this.value = initial;
    this.velocity = 0;
    this.prevValue = initial;
    this.prevVelocity = 0;
    this.target = initial;
    this.lastDt = 0.05;
  }

  reset(initial = 0) {
    this.value = initial;
    this.prevValue = initial;
    this.target = initial;
    this.velocity = 0;
    this.prevVelocity = 0;
  }

  _eval(x0, v0, target, dt) {
    const w = this.omega;
    const z = this.zeta;
    if (z >= 0.999) {
      const c2 = v0 + w * x0;
      const exp = Math.exp(-w * dt);
      return {
        value: target + (x0 + c2 * dt) * exp,
        velocity: (v0 - w * c2 * dt) * exp,
      };
    }
    const wd = w * Math.sqrt(1 - z * z);
    const exp = Math.exp(-z * w * dt);
    const cos = Math.cos(wd * dt);
    const sin = Math.sin(wd * dt);
    const c2 = (v0 + z * w * x0) / wd;
    const disp = (x0 * cos + c2 * sin) * exp;
    const vel = ((-z * w * x0 + wd * c2) * cos + (-z * w * c2 - wd * x0) * sin) * exp;
    return { value: target + disp, velocity: vel };
  }

  step(target, dt) {
    this.prevValue = this.value;
    this.prevVelocity = this.velocity;
    this.target = target;
    this.lastDt = dt;
    if (dt <= 0) return this.value;
    const next = this._eval(this.value - target, this.velocity, target, dt);
    this.value = next.value;
    this.velocity = next.velocity;
    return this.value;
  }

  sample(partial) {
    return this._eval(this.prevValue - this.target, this.prevVelocity, this.target, this.lastDt * partial).value;
  }
}

/**
 * Critically damped angular spring taking the shortest path across +-PI.
 */
export class AngleSpring {
  constructor(omega = 10, initial = 0) {
    this.omega = omega;
    this.value = wrapAngle(initial);
    this.velocity = 0;
    this.prevValue = this.value;
    this.prevVelocity = 0;
    this.target = this.value;
    this.lastDt = 0.05;
  }

  reset(initial = 0) {
    const a = wrapAngle(initial);
    this.value = a;
    this.prevValue = a;
    this.target = a;
    this.velocity = 0;
    this.prevVelocity = 0;
  }

  step(target, dt) {
    this.prevValue = this.value;
    this.prevVelocity = this.velocity;
    const shortestTarget = this.value + angleDelta(this.value, target);
    this.target = shortestTarget;
    this.lastDt = dt;
    if (dt <= 0) return this.value;

    const w = this.omega;
    const x0 = this.value - shortestTarget;
    const c2 = this.velocity + w * x0;
    const exp = Math.exp(-w * dt);
    this.value = wrapAngle(shortestTarget + (x0 + c2 * dt) * exp);
    this.velocity = (this.velocity - w * c2 * dt) * exp;
    return this.value;
  }

  sample(partial) {
    const dt = this.lastDt * partial;
    const w = this.omega;
    const x0 = this.prevValue - this.target;
    const c2 = this.prevVelocity + w * x0;
    const exp = Math.exp(-w * dt);
    return wrapAngle(this.target + (x0 + c2 * dt) * exp);
  }
}

/** 3D critically damped vector spring. */
export class Vec3Spring {
  constructor(omega = 10, initial = { x: 0, y: 0, z: 0 }) {
    this.x = new CriticalSpring(omega, initial.x);
    this.y = new CriticalSpring(omega, initial.y);
    this.z = new CriticalSpring(omega, initial.z);
  }

  setOmega(omega) {
    this.x.omega = omega;
    this.y.omega = omega;
    this.z.omega = omega;
  }

  reset(v = { x: 0, y: 0, z: 0 }) {
    this.x.reset(v.x);
    this.y.reset(v.y);
    this.z.reset(v.z);
  }

  step(target, dt) {
    return {
      x: this.x.step(target.x, dt),
      y: this.y.step(target.y, dt),
      z: this.z.step(target.z, dt),
    };
  }

  sample(partial) {
    return {
      x: this.x.sample(partial),
      y: this.y.sample(partial),
      z: this.z.sample(partial),
    };
  }
}
