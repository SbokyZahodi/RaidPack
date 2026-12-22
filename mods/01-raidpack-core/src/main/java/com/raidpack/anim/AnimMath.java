package com.raidpack.anim;

/**
 * Pure 3D math primitives for the Project Y humanoid animation engine.
 *
 * <p>Right-handed coordinate convention matching both the offline animation studio
 * and Minecraft world space (with {@code engineYaw = -Math.toRadians(mcYaw)}):
 * {@code +X} = character LEFT, {@code +Y} = UP, {@code +Z} = FORWARD.</p>
 */
public final class AnimMath {
    public static final double DEG2RAD = Math.PI / 180.0;
    public static final double RAD2DEG = 180.0 / Math.PI;
    public static final double TAU = Math.PI * 2.0;
    public static final double EPS = 1.0e-6;

    private AnimMath() {
    }

    public static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    public static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    public static double smoothstep(double edge0, double edge1, double x) {
        if (Math.abs(edge1 - edge0) < EPS) {
            return x >= edge1 ? 1.0 : 0.0;
        }
        double t = clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    public static double smootherstep(double edge0, double edge1, double x) {
        if (Math.abs(edge1 - edge0) < EPS) {
            return x >= edge1 ? 1.0 : 0.0;
        }
        double t = clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
    }

    public static double wrapAngle(double a) {
        double r = (a + Math.PI) % TAU;
        if (r < 0.0) {
            r += TAU;
        }
        return r - Math.PI;
    }

    public static double angleDelta(double from, double to) {
        return wrapAngle(to - from);
    }

    public static double lerpAngle(double a, double b, double t) {
        return wrapAngle(a + angleDelta(a, b) * t);
    }

    /**
     * Evaluate a 1D C1-continuous Catmull-Rom / Cubic Hermite track at time {@code t}.
     */
    public static double evalHermiteTrack(double[] times, double[] values, double t, boolean loop, double duration) {
        int n = times.length;
        if (n == 0) {
            return 0.0;
        }
        if (n == 1) {
            return values[0];
        }

        double q = t;
        if (loop && duration > EPS) {
            q = ((t % duration) + duration) % duration;
        } else {
            if (q <= times[0]) {
                return values[0];
            }
            if (q >= times[n - 1]) {
                return values[n - 1];
            }
        }

        int i = 0;
        for (int k = 0; k < n - 1; k++) {
            if (q >= times[k] && q <= times[k + 1]) {
                i = k;
                break;
            }
        }

        double t0 = times[i];
        double t1 = times[i + 1];
        double h = Math.max(EPS, t1 - t0);
        double u = clamp((q - t0) / h, 0.0, 1.0);

        double m0 = keySlope(times, values, i, loop, duration);
        double m1 = keySlope(times, values, i + 1, loop, duration);

        double u2 = u * u;
        double u3 = u2 * u;
        double h00 = 2.0 * u3 - 3.0 * u2 + 1.0;
        double h10 = u3 - 2.0 * u2 + u;
        double h01 = -2.0 * u3 + 3.0 * u2;
        double h11 = u3 - u2;
        return h00 * values[i] + h10 * h * m0 + h01 * values[i + 1] + h11 * h * m1;
    }

    private static double keySlope(double[] times, double[] values, int idx, boolean loop, double duration) {
        int n = times.length;
        if (idx == 0) {
            if (loop && n >= 3 && Math.abs(values[0] - values[n - 1]) < 1.0e-3) {
                double dtPrev = Math.max(EPS, duration - times[n - 2]);
                double dtNext = Math.max(EPS, times[1] - times[0]);
                return (values[1] - values[n - 2]) / (dtPrev + dtNext);
            }
            return (values[1] - values[0]) / Math.max(EPS, times[1] - times[0]);
        }
        if (idx == n - 1) {
            if (loop && n >= 3 && Math.abs(values[0] - values[n - 1]) < 1.0e-3) {
                double dtPrev = Math.max(EPS, duration - times[n - 2]);
                double dtNext = Math.max(EPS, times[1] - times[0]);
                return (values[1] - values[n - 2]) / (dtPrev + dtNext);
            }
            return (values[n - 1] - values[n - 2]) / Math.max(EPS, times[n - 1] - times[n - 2]);
        }
        return (values[idx + 1] - values[idx - 1]) / Math.max(EPS, times[idx + 1] - times[idx - 1]);
    }

    /** Immutable double-precision 3D vector for world-accurate bone & foot calculations. */
    public record Vec3d(double x, double y, double z) {
        public static final Vec3d ZERO = new Vec3d(0.0, 0.0, 0.0);
        public static final Vec3d UP = new Vec3d(0.0, 1.0, 0.0);
        public static final Vec3d FORWARD = new Vec3d(0.0, 0.0, 1.0);
        public static final Vec3d LEFT = new Vec3d(1.0, 0.0, 0.0);

        public Vec3d add(Vec3d o) {
            return new Vec3d(x + o.x, y + o.y, z + o.z);
        }

        public Vec3d addScaled(Vec3d o, double s) {
            return new Vec3d(x + o.x * s, y + o.y * s, z + o.z * s);
        }

        public Vec3d sub(Vec3d o) {
            return new Vec3d(x - o.x, y - o.y, z - o.z);
        }

        public Vec3d scale(double s) {
            return new Vec3d(x * s, y * s, z * s);
        }

        public double dot(Vec3d o) {
            return x * o.x + y * o.y + z * o.z;
        }

        public Vec3d cross(Vec3d o) {
            return new Vec3d(
                    y * o.z - z * o.y,
                    z * o.x - x * o.z,
                    x * o.y - y * o.x);
        }

        public double lenSq() {
            return x * x + y * y + z * z;
        }

        public double len() {
            return Math.sqrt(lenSq());
        }

        public double dist(Vec3d o) {
            return Math.sqrt((x - o.x) * (x - o.x) + (y - o.y) * (y - o.y) + (z - o.z) * (z - o.z));
        }

        public Vec3d normalize(Vec3d fallback) {
            double l = len();
            return l > EPS ? new Vec3d(x / l, y / l, z / l) : fallback;
        }

        public Vec3d normalize() {
            return normalize(UP);
        }

        public Vec3d lerpTo(Vec3d o, double t) {
            return new Vec3d(x + (o.x - x) * t, y + (o.y - y) * t, z + (o.z - z) * t);
        }

        public Vec3d rotateY(double yaw) {
            double c = Math.cos(yaw);
            double s = Math.sin(yaw);
            return new Vec3d(x * c + z * s, y, -x * s + z * c);
        }
    }

    /** Unit quaternion with right-handed Y-X-Z Euler and basis construction helpers. */
    public record Quatd(double x, double y, double z, double w) {
        public static final Quatd IDENTITY = new Quatd(0.0, 0.0, 0.0, 1.0);

        public Quatd normalize() {
            double l = Math.sqrt(x * x + y * y + z * z + w * w);
            return l > EPS ? new Quatd(x / l, y / l, z / l, w / l) : IDENTITY;
        }

        public Quatd conjugate() {
            return new Quatd(-x, -y, -z, w);
        }

        public Quatd mul(Quatd b) {
            return new Quatd(
                    w * b.x + x * b.w + y * b.z - z * b.y,
                    w * b.y - x * b.z + y * b.w + z * b.x,
                    w * b.z + x * b.y - y * b.x + z * b.w,
                    w * b.w - x * b.x - y * b.y - z * b.z);
        }

        public Vec3d rotate(Vec3d v) {
            double tx = 2.0 * (y * v.z - z * v.y);
            double ty = 2.0 * (z * v.x - x * v.z);
            double tz = 2.0 * (x * v.y - y * v.x);
            return new Vec3d(
                    v.x + w * tx + (y * tz - z * ty),
                    v.y + w * ty + (z * tx - x * tz),
                    v.z + w * tz + (x * ty - y * tx));
        }

        public static Quatd fromAxisAngle(Vec3d axis, double angle) {
            double half = angle * 0.5;
            double s = Math.sin(half);
            Vec3d a = axis.normalize();
            return new Quatd(a.x * s, a.y * s, a.z * s, Math.cos(half));
        }

        /** Intrinsic Y-X-Z Euler: yaw around +Y, then pitch around +X, then roll around +Z. */
        public static Quatd fromEulerYXZ(double pitch, double yaw, double roll) {
            double cx = Math.cos(pitch * 0.5);
            double sx = Math.sin(pitch * 0.5);
            double cy = Math.cos(yaw * 0.5);
            double sy = Math.sin(yaw * 0.5);
            double cz = Math.cos(roll * 0.5);
            double sz = Math.sin(roll * 0.5);
            return new Quatd(
                    cy * sx * cz + sy * cx * sz,
                    sy * cx * cz - cy * sx * sz,
                    cy * cx * sz - sy * sx * cz,
                    cy * cx * cz + sy * sx * sz).normalize();
        }

        /** Build quaternion from orthonormal columns (right = +X, up = +Y, fwd = +Z). */
        public static Quatd fromBasis(Vec3d right, Vec3d up, Vec3d fwd) {
            double m00 = right.x, m01 = up.x, m02 = fwd.x;
            double m10 = right.y, m11 = up.y, m12 = fwd.y;
            double m20 = right.z, m21 = up.z, m22 = fwd.z;
            double tr = m00 + m11 + m22;
            double qx, qy, qz, qw;
            if (tr > 0.0) {
                double s = Math.sqrt(tr + 1.0) * 2.0;
                qw = 0.25 * s;
                qx = (m21 - m12) / s;
                qy = (m02 - m20) / s;
                qz = (m10 - m01) / s;
            } else if (m00 > m11 && m00 > m22) {
                double s = Math.sqrt(1.0 + m00 - m11 - m22) * 2.0;
                qw = (m21 - m12) / s;
                qx = 0.25 * s;
                qy = (m01 + m10) / s;
                qz = (m02 + m20) / s;
            } else if (m11 > m22) {
                double s = Math.sqrt(1.0 + m11 - m00 - m22) * 2.0;
                qw = (m02 - m20) / s;
                qx = (m01 + m10) / s;
                qy = 0.25 * s;
                qz = (m12 + m21) / s;
            } else {
                double s = Math.sqrt(1.0 + m22 - m00 - m11) * 2.0;
                qw = (m10 - m01) / s;
                qx = (m02 + m20) / s;
                qy = (m12 + m21) / s;
                qz = 0.25 * s;
            }
            return new Quatd(qx, qy, qz, qw).normalize();
        }

        public static Quatd slerp(Quatd a, Quatd b, double t) {
            if (t <= 0.0) {
                return a;
            }
            if (t >= 1.0) {
                return b;
            }
            double bx = b.x, by = b.y, bz = b.z, bw = b.w;
            double dot = a.x * bx + a.y * by + a.z * bz + a.w * bw;
            if (dot < 0.0) {
                dot = -dot;
                bx = -bx;
                by = -by;
                bz = -bz;
                bw = -bw;
            }
            if (dot > 0.9995) {
                return new Quatd(
                        a.x + (bx - a.x) * t,
                        a.y + (by - a.y) * t,
                        a.z + (bz - a.z) * t,
                        a.w + (bw - a.w) * t).normalize();
            }
            double theta0 = Math.acos(clamp(dot, -1.0, 1.0));
            double sin0 = Math.sin(theta0);
            double s0 = Math.sin((1.0 - t) * theta0) / sin0;
            double s1 = Math.sin(t * theta0) / sin0;
            return new Quatd(
                    a.x * s0 + bx * s1,
                    a.y * s0 + by * s1,
                    a.z * s0 + bz * s1,
                    a.w * s0 + bw * s1);
        }

        public Quatd scaleAngle(double scale) {
            return slerp(IDENTITY, this, clamp(scale, 0.0, 1.0));
        }

        public boolean isFinite() {
            return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z) && Double.isFinite(w);
        }
    }
}
