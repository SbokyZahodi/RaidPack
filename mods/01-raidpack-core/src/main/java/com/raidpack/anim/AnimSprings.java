package com.raidpack.anim;

import com.raidpack.anim.AnimMath.Vec3d;

/**
 * Exact analytical critically-damped and underdamped springs.
 *
 * <p>FPS-invariant and velocity-preserving across abrupt reversals, supporting both
 * 20 Hz Minecraft ticks and higher studio rates without numeric instability.</p>
 */
public final class AnimSprings {
    private AnimSprings() {
    }

    /** Exact critically-damped 1D spring (zero overshoot, smooth momentum carry). */
    public static final class CriticalSpring {
        public double omega;
        public double value;
        public double velocity;

        public CriticalSpring(double omega, double initial) {
            this.omega = omega;
            this.value = initial;
            this.velocity = 0.0;
        }

        public void reset(double value) {
            this.value = value;
            this.velocity = 0.0;
        }

        public double step(double target, double dt) {
            if (dt <= 0.0) {
                return value;
            }
            double w = omega;
            double x0 = value - target;
            double v0 = velocity;
            double e = Math.exp(-w * dt);
            double c1 = x0;
            double c2 = v0 + w * x0;
            value = target + (c1 + c2 * dt) * e;
            velocity = (c2 - w * (c1 + c2 * dt)) * e;
            return value;
        }
    }

    /** Underdamped / damped second-order spring for natural physical mass bounce and recoil. */
    public static final class DampedSpring {
        public double omega;
        public double zeta;
        public double value;
        public double velocity;

        public DampedSpring(double omega, double zeta, double initial) {
            this.omega = omega;
            this.zeta = AnimMath.clamp(zeta, 0.05, 1.5);
            this.value = initial;
            this.velocity = 0.0;
        }

        public void reset(double value) {
            this.value = value;
            this.velocity = 0.0;
        }

        public double step(double target, double dt) {
            if (dt <= 0.0) {
                return value;
            }
            double w = omega;
            double z = zeta;
            double x0 = value - target;
            double v0 = velocity;

            if (z < 0.999) {
                double wd = w * Math.sqrt(1.0 - z * z);
                double e = Math.exp(-z * w * dt);
                double c = Math.cos(wd * dt);
                double s = Math.sin(wd * dt);
                double a = x0;
                double b = (v0 + z * w * x0) / wd;
                value = target + e * (a * c + b * s);
                velocity = e * ((b * wd - a * z * w) * c - (a * wd + b * z * w) * s);
            } else {
                double e = Math.exp(-w * dt);
                double c2 = v0 + w * x0;
                value = target + (x0 + c2 * dt) * e;
                velocity = (c2 - w * (x0 + c2 * dt)) * e;
            }
            return value;
        }
    }

    /** Shortest-arc critically-damped angular spring across the +-PI seam. */
    public static final class AngleSpring {
        public double omega;
        public double value;
        public double velocity;

        public AngleSpring(double omega, double initial) {
            this.omega = omega;
            this.value = AnimMath.wrapAngle(initial);
            this.velocity = 0.0;
        }

        public void reset(double value) {
            this.value = AnimMath.wrapAngle(value);
            this.velocity = 0.0;
        }

        public double step(double targetAngle, double dt) {
            if (dt <= 0.0) {
                return value;
            }
            double delta = AnimMath.angleDelta(targetAngle, value);
            double w = omega;
            double e = Math.exp(-w * dt);
            double c2 = velocity + w * delta;
            double nextDelta = (delta + c2 * dt) * e;
            value = AnimMath.wrapAngle(targetAngle + nextDelta);
            velocity = (c2 - w * (delta + c2 * dt)) * e;
            return value;
        }
    }

    /** 3D critically-damped vector spring. */
    public static final class Vec3Spring {
        public final CriticalSpring x;
        public final CriticalSpring y;
        public final CriticalSpring z;

        public Vec3Spring(double omega, Vec3d initial) {
            this.x = new CriticalSpring(omega, initial.x());
            this.y = new CriticalSpring(omega, initial.y());
            this.z = new CriticalSpring(omega, initial.z());
        }

        public void setOmega(double omega) {
            x.omega = omega;
            y.omega = omega;
            z.omega = omega;
        }

        public void reset(Vec3d v) {
            x.reset(v.x());
            y.reset(v.y());
            z.reset(v.z());
        }

        public Vec3d step(Vec3d target, double dt) {
            return new Vec3d(
                    x.step(target.x(), dt),
                    y.step(target.y(), dt),
                    z.step(target.z(), dt));
        }

        public Vec3d value() {
            return new Vec3d(x.value, y.value, z.value);
        }
    }
}
