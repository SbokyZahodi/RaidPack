package com.raidpack.content.food;

/**
 * Deterministic, tick-based choreography shared by first- and third-person views.
 *
 * <p>Each food has its own holding posture, mass, wrist grip and audio-synced
 * choreography built on C1-continuous Hermite curves with monotone tangents at
 * asymmetric transitions so hands never pause robotically or overshoot:</p>
 * <ul>
 *   <li><b>Bread</b>: natural raise and grip settle at chest, curved arc to the
 *       mouth, crisp tear-off bite with wrist twist, organic chew rhythm and an
 *       adjusted higher arc for the shortened second bite.</li>
 *   <li><b>Sausage</b>: relaxed one-handed raise, angled side-bite approach,
 *       springy casing tug on both bites, subtle chew shift between them and a
 *       clean lowering arc.</li>
 *   <li><b>Energy drink</b>: curved free-hand approach to the pull-tab with a
 *       two-stage crack/pop and tin recoil, smooth sweep to the lips and three
 *       living sips that continuously tilt deeper instead of freezing in place.</li>
 *   <li><b>Stew</b>: weighty tin held steady while bracing against the stiff
 *       lid peel; curved transfer to the field spoon (clearing the open lid),
 *       three varied scoops with reactive tin counter-tilt, upright carry to
 *       the mouth and a calm curved stow.</li>
 * </ul>
 */
public final class FoodUseMotion {
    public enum Kind { BREAD, SAUSAGE, STEW, ENERGY }
    public static final float SCALE = .75F;
    public static final float RETURN_TICKS = 6, EQUIP_TICKS = 8;

    /** Camera-space translation; rotations are degrees in renderer order Y, X, Z. */
    public record Pose(float x, float y, float z, float pitch, float yaw, float roll) {
        public Pose add(Pose p) { return new Pose(x+p.x, y+p.y, z+p.z, pitch+p.pitch, yaw+p.yaw, roll+p.roll); }
        public Pose scale(float k) { return new Pose(x*k, y*k, z*k, pitch*k, yaw*k, roll*k); }
        public Pose subtract(Pose p) { return add(p.scale(-1)); }

        /** Mirrors a right-hand pose into the left-hand scene without scaling geometry negatively. */
        public Pose mirror() { return new Pose(-x, y, z, pitch, -yaw, -roll); }

        public Pose offset(float dx, float dy, float dz) { return add(new Pose(dx, dy, dz, 0, 0, 0)); }

        /** Same transform as PoseStack.translate / Y / X / Z / scale, without a renderer. */
        public Pose anchor(float localX, float localY, float localZ) {
            double rz = Math.toRadians(roll), rx = Math.toRadians(pitch), ry = Math.toRadians(yaw);
            double px = SCALE * (localX * Math.cos(rz) - localY * Math.sin(rz));
            double py = SCALE * (localX * Math.sin(rz) + localY * Math.cos(rz));
            double pz = SCALE * localZ;
            double qy = py * Math.cos(rx) - pz * Math.sin(rx);
            double qz = py * Math.sin(rx) + pz * Math.cos(rx);
            return new Pose(x + (float)(px * Math.cos(ry) + qz * Math.sin(ry)), y + (float)qy,
                    z + (float)(-px * Math.sin(ry) + qz * Math.cos(ry)), 0, 0, 0);
        }
    }

    /**
     * Complete frame of the first-person food scene.
     * For bread and sausage {@code bites} counts bitten meshes (0..2); for stew
     * {@code bites} tracks progressive open-can depletion stages (0..2).
     */
    public record Scene(Pose item, Pose helper, Pose spoon, float open, float help, float utensil,
                        int bites, boolean full) {
        public Scene add(Scene s) {
            return new Scene(item.add(s.item), helper.add(s.helper), spoon.add(s.spoon),
                    open+s.open, help+s.help, utensil+s.utensil, bites, full);
        }
        public Scene scale(float k) {
            return new Scene(item.scale(k), helper.scale(k), spoon.scale(k), open*k, help*k, utensil*k, bites, full);
        }
        public Scene subtract(Scene s) { return add(s.scale(-1)); }
        public Scene mirror() {
            return new Scene(item.mirror(), helper.mirror(), spoon.mirror(),
                    open, help, utensil, bites, full);
        }
    }

    public record Arm(float pitch, float yaw, float roll) { }
    public record Body(Arm holding, Arm helping, Arm head, Arm torso) { }

    private enum KeyMode { STOP, PASS, MONO }

    private record Key(float time, Pose pose, KeyMode mode) { }
    private record ScalarKey(float time, float value, KeyMode mode) { }

    private static final Pose ZERO = new Pose(0, 0, 0, 0, 0, 0);

    private FoodUseMotion() { }

    /**
     * Cubic Hermite track supporting passing Catmull-Rom tangents, monotone Fritsch-Carlson
     * tangents (no overshoot across unequal segment lengths) and explicit stops.
     */
    private static final class Track {
        private final Key[] keys;

        Track(Key... keys) { this.keys = keys; }

        Pose at(float time) {
            if (keys.length == 0) return ZERO;
            if (time <= keys[0].time) return keys[0].pose;
            if (time >= keys[keys.length-1].time) return keys[keys.length-1].pose;
            int i = 0;
            while (i < keys.length-2 && time > keys[i+1].time) i++;
            Key a = keys[i], b = keys[i+1];
            float dt = b.time-a.time, u = (time-a.time)/dt;
            Pose m0 = tangent(i).scale(dt);
            Pose m1 = tangent(i+1).scale(dt);
            float u2 = u*u, u3 = u2*u;
            float h00 = 2*u3-3*u2+1, h10 = u3-2*u2+u, h01 = -2*u3+3*u2, h11 = u3-u2;
            return a.pose.scale(h00).add(m0.scale(h10)).add(b.pose.scale(h01)).add(m1.scale(h11));
        }

        private Pose tangent(int index) {
            Key cur = keys[index];
            if (cur.mode == KeyMode.STOP || index == 0 || index == keys.length - 1) return ZERO;
            Key prev = keys[index - 1], next = keys[index + 1];
            if (cur.mode == KeyMode.MONO) {
                Pose p0 = prev.pose, p1 = cur.pose, p2 = next.pose;
                return new Pose(
                        monoSlope(prev.time, p0.x, cur.time, p1.x, next.time, p2.x),
                        monoSlope(prev.time, p0.y, cur.time, p1.y, next.time, p2.y),
                        monoSlope(prev.time, p0.z, cur.time, p1.z, next.time, p2.z),
                        monoSlope(prev.time, p0.pitch, cur.time, p1.pitch, next.time, p2.pitch),
                        monoSlope(prev.time, p0.yaw, cur.time, p1.yaw, next.time, p2.yaw),
                        monoSlope(prev.time, p0.roll, cur.time, p1.roll, next.time, p2.roll));
            }
            float span = next.time - prev.time;
            return span <= 0 ? ZERO : next.pose.subtract(prev.pose).scale(1 / span);
        }
    }

    private static final class Scalar {
        private final ScalarKey[] keys;

        Scalar(ScalarKey... keys) { this.keys = keys; }

        float at(float time) {
            if (keys.length == 0) return 0;
            if (time <= keys[0].time) return keys[0].value;
            if (time >= keys[keys.length-1].time) return keys[keys.length-1].value;
            int i = 0;
            while (i < keys.length-2 && time > keys[i+1].time) i++;
            ScalarKey a = keys[i], b = keys[i+1];
            float dt = b.time-a.time, u = (time-a.time)/dt;
            float m0 = tangent(i)*dt, m1 = tangent(i+1)*dt;
            float u2 = u*u, u3 = u2*u;
            return a.value*(2*u3-3*u2+1) + m0*(u3-2*u2+u)
                    + b.value*(-2*u3+3*u2) + m1*(u3-u2);
        }

        private float tangent(int index) {
            ScalarKey cur = keys[index];
            if (cur.mode == KeyMode.STOP || index == 0 || index == keys.length - 1) return 0;
            ScalarKey prev = keys[index - 1], next = keys[index + 1];
            if (cur.mode == KeyMode.MONO) {
                return monoSlope(prev.time, prev.value, cur.time, cur.value, next.time, next.value);
            }
            float span = next.time - prev.time;
            return span <= 0 ? 0 : (next.value - prev.value) / span;
        }
    }

    private static float monoSlope(float t0, float y0, float t1, float y1, float t2, float y2) {
        float h0 = t1 - t0, h1 = t2 - t1;
        if (h0 <= 0 || h1 <= 0) return 0;
        float d0 = (y1 - y0) / h0, d1 = (y2 - y1) / h1;
        if (d0 * d1 <= 0) return 0;
        float w0 = 2 * h1 + h0, w1 = h1 + 2 * h0;
        return (w0 + w1) / (w0 / d0 + w1 / d1);
    }

    private static Key key(float time, float x, float y, float z, float pitch, float yaw, float roll) {
        return new Key(time, new Pose(x, y, z, pitch, yaw, roll), KeyMode.PASS);
    }

    private static Key mono(float time, float x, float y, float z, float pitch, float yaw, float roll) {
        return new Key(time, new Pose(x, y, z, pitch, yaw, roll), KeyMode.MONO);
    }

    private static Key stop(float time, float x, float y, float z, float pitch, float yaw, float roll) {
        return new Key(time, new Pose(x, y, z, pitch, yaw, roll), KeyMode.STOP);
    }

    // ---- Per-food right-hand idle poses & physical weight ----

    private static Pose idleItemRight(Kind kind) {
        return switch (kind) {
            case BREAD -> new Pose(.41F, -.47F, -.76F, 8, -20, -14);
            case SAUSAGE -> new Pose(.39F, -.46F, -.74F, 10, -18, -10);
            case STEW -> new Pose(.38F, -.50F, -.72F, 2, -14, -5);
            case ENERGY -> new Pose(.39F, -.48F, -.73F, 3, -16, -6);
        };
    }

    /** Turn-inertia spring frequency per food: heavier stew tin lags more calmly than a light can. */
    public static float inertiaFrequency(Kind kind) {
        return switch (kind) {
            case BREAD -> .52F;
            case SAUSAGE -> .56F;
            case STEW -> .38F;
            case ENERGY -> .58F;
        };
    }

    /** Dynamic precision weight (0..1): damps camera lag and gait bob near real contacts. */
    public static float precision(Kind kind, float time) {
        return switch (kind) {
            case BREAD -> Math.min(1.0F, 0.28F + 0.72F * Math.max(
                    window(time, 1.48F, 1.76F, 1.92F, 2.18F),
                    window(time, 2.82F, 3.08F, 3.24F, 3.44F)));
            case SAUSAGE -> Math.min(1.0F, 0.28F + 0.72F * Math.max(
                    window(time, 1.62F, 1.90F, 2.08F, 2.34F),
                    window(time, 3.08F, 3.34F, 3.52F, 3.72F)));
            case ENERGY -> Math.min(1.0F, 0.30F + 0.70F * Math.max(
                    window(time, 0.48F, 0.62F, 0.96F, 1.15F),
                    window(time, 1.70F, 1.94F, 3.88F, 4.04F)));
            case STEW -> Math.min(1.0F, 0.32F + 0.68F * Math.max(
                    window(time, 0.56F, 0.72F, 1.56F, 1.74F),
                    Math.max(window(time, 1.92F, 2.16F, 2.34F, 2.55F),
                            Math.max(window(time, 2.94F, 3.16F, 3.34F, 3.55F),
                                    window(time, 4.42F, 4.66F, 4.84F, 5.05F)))));
        };
    }

    /** Local wrist grip point in item space so each food is held cleanly on its actual body. */
    public static Pose holdingGripLocal(Kind kind, boolean right) {
        float side = right ? 1 : -1;
        return switch (kind) {
            case BREAD -> new Pose(side * .086F, -.135F, .018F, 0, 0, 0);
            case SAUSAGE -> new Pose(side * .072F, -.125F, .022F, 0, 0, 0);
            case STEW -> new Pose(side * .124F, -.055F, .036F, 0, 0, 0);
            case ENERGY -> new Pose(side * .078F, -.080F, .024F, 0, 0, 0);
        };
    }

    /** Camera-space holding wrist pose attached rigidly to the held food's grip point. */
    public static Pose holdingWrist(Kind kind, Pose item, boolean right) {
        float side = right ? 1 : -1;
        Pose local = holdingGripLocal(kind, right);
        Pose grip = item.anchor(local.x(), local.y(), local.z());
        boolean can = kind == Kind.STEW || kind == Kind.ENERGY;
        float basePitch = can ? -13F : -17F;
        float baseRoll = side * (can ? 15F : 19F);
        return new Pose(
                grip.x(), grip.y(), grip.z(),
                basePitch + item.pitch() * .74F,
                item.yaw() * .56F,
                baseRoll + item.roll() * .74F);
    }

    // ---- Authored right-hand scenes. Left-hand use mirrors the whole result. ----

    private static final float BREAD_FIRST_CONTACT = 1.81F, BREAD_SECOND_CONTACT = 3.12F;
    private static final float BREAD_FIRST_BITE = 1.86F, BREAD_SECOND_BITE = 3.18F;

    // Bread: organic pickup & subtle grip turn at chest, purposeful curved swing to the teeth,
    // continuous bite-and-tear pull (no robotic freeze at contact), relaxed chew settle,
    // confident higher second bite and curved lower.
    private static final Track BREAD_ITEM = new Track(
            stop(0.00F, .410F, -.470F, -.760F,  8, -20, -14),
            key (0.28F, .335F, -.482F, -.670F,  5, -26, -19),
            mono(0.66F, .248F, -.405F, -.545F, 18, -21, -11),
            key (1.02F, .232F, -.398F, -.532F, 22, -18,  -8),
            mono(1.32F, .205F, -.368F, -.502F, 28, -17,  -9),
            key (1.58F, .128F, -.272F, -.408F, 50, -14,  -6),
            mono(BREAD_FIRST_CONTACT, .089F, -.228F, -.360F, 60, -12, -6),
            key (BREAD_FIRST_BITE,    .097F, -.236F, -.350F, 65, -10, -12),
            key (2.00F, .136F, -.284F, -.404F, 51, -15, -18),
            key (2.28F, .168F, -.328F, -.454F, 37, -18, -12),
            mono(2.50F, .182F, -.344F, -.474F, 33, -19,  -9),
            key (2.72F, .166F, -.318F, -.448F, 39, -17,  -8),
            key (2.94F, .114F, -.232F, -.356F, 56, -13,  -5),
            mono(BREAD_SECOND_CONTACT, .086F, -.193F, -.316F, 63, -11, -5),
            key (BREAD_SECOND_BITE,    .096F, -.201F, -.308F, 68,  -9, -12),
            key (3.31F, .148F, -.268F, -.382F, 48, -15, -17),
            key (3.47F, .258F, -.478F, -.588F, 21, -19, -13),
            stop(3.60F, .380F, -.670F, -.710F,  8, -20, -14));

    // Sausage: natural grip lift & angle adjustment, curved approach into a snappy casing bite
    // with springy downward-right tug, organic chew sway, higher second bite, clean arc down.
    private static final Track SAUSAGE_ITEM = new Track(
            stop(0.00F, .390F, -.460F, -.740F, 10, -18, -10),
            key (0.30F, .340F, -.484F, -.678F,  7, -22, -13),
            mono(0.72F, .248F, -.398F, -.562F, 20, -21, -11),
            key (1.14F, .222F, -.376F, -.528F, 25, -19,  -9),
            mono(1.44F, .178F, -.312F, -.464F, 35, -19, -11),
            key (1.72F, .116F, -.234F, -.394F, 51, -17, -10),
            mono(1.96F, .088F, -.199F, -.364F, 58, -15, -10),
            key (2.02F, .098F, -.208F, -.354F, 63, -12, -21),
            key (2.18F, .142F, -.268F, -.414F, 48, -18, -22),
            key (2.48F, .172F, -.318F, -.458F, 36, -21, -13),
            mono(2.78F, .178F, -.324F, -.464F, 34, -21, -11),
            key (3.02F, .148F, -.272F, -.418F, 46, -18, -10),
            key (3.22F, .104F, -.190F, -.348F, 58, -15,  -9),
            mono(3.38F, .085F, -.159F, -.318F, 62, -14,  -9),
            key (3.45F, .097F, -.168F, -.310F, 67, -11, -21),
            key (3.61F, .150F, -.248F, -.384F, 46, -17, -19),
            key (3.78F, .258F, -.475F, -.588F, 21, -19, -12),
            stop(3.90F, .380F, -.670F, -.710F,  8, -18, -10));

    // Energy can: brisk raise to chest, active counter-brace on tab crack (0.60s) & pop-hiss (0.80s),
    // fluid curved sweep to the lips and three living sips that keep tilting gently during each gulp
    // instead of freezing at zero velocity.
    private static final Track ENERGY_ITEM = new Track(
            stop(0.00F, .390F, -.480F, -.730F,  3, -16, -6),
            key (0.28F, .295F, -.435F, -.612F,  5, -21, -8),
            mono(0.58F, .230F, -.410F, -.510F,  7, -22, -8),
            key (0.68F, .232F, -.420F, -.507F, 10, -22, -9),
            key (0.82F, .227F, -.409F, -.503F,  5, -22, -6),
            mono(0.98F, .225F, -.402F, -.500F,  8, -22, -7),
            key (1.30F, .182F, -.330F, -.450F, 28, -18, -6),
            key (1.62F, .120F, -.230F, -.370F, 53, -12, -4),
            mono(1.96F, .086F, -.167F, -.313F, 70,  -8, -2),
            key (2.18F, .084F, -.159F, -.309F, 74,  -7, -1),
            mono(2.38F, .086F, -.163F, -.313F, 72,  -8, -2),
            mono(2.66F, .112F, -.218F, -.364F, 55, -12, -4),
            key (2.90F, .092F, -.174F, -.326F, 68,  -9, -2),
            mono(3.08F, .086F, -.158F, -.314F, 73,  -8, -2),
            key (3.18F, .084F, -.153F, -.310F, 76,  -7, -1),
            mono(3.26F, .086F, -.156F, -.314F, 75,  -8, -2),
            mono(3.48F, .106F, -.204F, -.354F, 60, -11, -4),
            key (3.68F, .090F, -.162F, -.322F, 72,  -9, -2),
            mono(3.84F, .086F, -.148F, -.315F, 77,  -8, -2),
            key (3.92F, .085F, -.144F, -.313F, 80,  -7, -1),
            key (3.99F, .112F, -.215F, -.372F, 59, -12, -5),
            key (4.05F, .168F, -.330F, -.470F, 37, -15, -6),
            stop(4.10F, .250F, -.450F, -.560F, 22, -17, -7));

    // Energy can (occupied off-hand): single-handed thumb flick at 0.60-0.90s, same fluid 3-sip rhythm.
    private static final Track ENERGY_SOLO_ITEM = new Track(
            stop(0.00F, .390F, -.480F, -.730F,  3, -16, -6),
            key (0.30F, .295F, -.428F, -.608F,  8, -20, -8),
            key (0.62F, .232F, -.396F, -.518F, 15, -20, -12),
            key (0.82F, .210F, -.368F, -.498F, 19, -18,  -5),
            key (1.16F, .175F, -.312F, -.442F, 35, -15,  -5),
            key (1.56F, .118F, -.226F, -.368F, 55, -11,  -3),
            mono(1.96F, .086F, -.167F, -.313F, 70,  -8,  -2),
            key (2.18F, .084F, -.159F, -.309F, 74,  -7,  -1),
            mono(2.38F, .086F, -.163F, -.313F, 72,  -8,  -2),
            mono(2.66F, .112F, -.218F, -.364F, 55, -12,  -4),
            key (2.90F, .092F, -.174F, -.326F, 68,  -9,  -2),
            mono(3.08F, .086F, -.158F, -.314F, 73,  -8,  -2),
            key (3.18F, .084F, -.153F, -.310F, 76,  -7,  -1),
            mono(3.26F, .086F, -.156F, -.314F, 75,  -8,  -2),
            mono(3.48F, .106F, -.204F, -.354F, 60, -11,  -4),
            key (3.68F, .090F, -.162F, -.322F, 72,  -9,  -2),
            mono(3.84F, .086F, -.148F, -.315F, 77,  -8,  -2),
            key (3.92F, .085F, -.144F, -.313F, 80,  -7,  -1),
            key (3.99F, .112F, -.215F, -.372F, 59, -12,  -5),
            key (4.05F, .168F, -.330F, -.470F, 37, -15,  -6),
            stop(4.10F, .250F, -.450F, -.560F, 22, -17,  -7));

    // Stew tin (with free helper hand): weighty raise, tangible bracing against the stiff lid
    // peel (0.70-1.55s), reactive dip & counter-tilt as each spoon digs in, weighty lower.
    private static final Track STEW_ITEM = new Track(
            stop(0.00F, .380F, -.500F, -.720F,  2, -14, -5),
            key (0.30F, .318F, -.468F, -.618F,  3, -18, -6),
            key (0.56F, .248F, -.428F, -.518F,  7, -21, -7),
            mono(0.68F, .235F, -.422F, -.496F,  9, -22, -7),
            key (0.82F, .240F, -.435F, -.493F, 13, -22, -9),
            key (1.16F, .232F, -.425F, -.492F, 10, -21, -7),
            key (1.42F, .239F, -.436F, -.487F, 14, -22, -10),
            mono(1.55F, .230F, -.417F, -.492F,  7, -22, -6),
            // Scoop 1: tin leans slightly into the spoon then levels cleanly
            key (1.88F, .223F, -.428F, -.486F, 12, -19, -3),
            key (2.06F, .230F, -.418F, -.492F,  7, -22, -7),
            mono(2.38F, .234F, -.424F, -.496F,  6, -22, -8),
            // Scoop 2
            key (2.90F, .222F, -.430F, -.486F, 13, -19, -2),
            key (3.10F, .230F, -.418F, -.492F,  7, -22, -7),
            mono(3.48F, .235F, -.425F, -.496F,  6, -22, -8),
            // Scoop 3: deeper scrape counter-tilt to gather the last meat
            key (4.20F, .218F, -.432F, -.484F, 16, -18, -1),
            key (4.50F, .230F, -.418F, -.492F,  7, -22, -7),
            mono(4.96F, .236F, -.428F, -.498F,  7, -22, -8),
            key (5.26F, .274F, -.486F, -.560F,  8, -20, -8),
            stop(5.50F, .330F, -.590F, -.640F,  8, -18, -8));

    // Stew tin (occupied off-hand): brings open tin smoothly to the mouth for 3 continuous eating beats.
    private static final Track STEW_SOLO_ITEM = new Track(
            stop(0.00F, .380F, -.500F, -.720F,  2, -14, -5),
            key (0.30F, .318F, -.468F, -.618F,  3, -18, -6),
            key (0.58F, .248F, -.428F, -.518F,  6, -21, -7),
            key (0.98F, .178F, -.328F, -.448F, 24, -19, -6),
            key (1.42F, .122F, -.215F, -.366F, 43, -15, -4),
            key (1.84F, .104F, -.152F, -.330F, 48, -13, -3),
            mono(2.20F, .096F, -.121F, -.310F, 52, -12, -3),
            key (2.32F, .095F, -.120F, -.306F, 56, -11, -2),
            mono(2.70F, .122F, -.198F, -.362F, 42, -14, -5),
            mono(3.20F, .096F, -.121F, -.310F, 52, -12, -3),
            key (3.32F, .095F, -.120F, -.306F, 56, -11, -2),
            mono(3.86F, .128F, -.212F, -.370F, 41, -14, -5),
            key (4.35F, .108F, -.152F, -.330F, 49, -13, -3),
            mono(4.70F, .096F, -.121F, -.310F, 52, -12, -3),
            key (4.82F, .095F, -.120F, -.306F, 56, -11, -2),
            key (5.14F, .146F, -.265F, -.426F, 33, -16, -5),
            key (5.34F, .240F, -.450F, -.550F, 16, -18, -7),
            stop(5.50F, .330F, -.590F, -.640F,  8, -18, -8));

    /**
     * Helper-hand ergonomic field spoon.
     * Concave bowl (+Z) is at local (0, -0.06, 0), handle extends along +Y (grip at (0, 0.14, 0)).
     * With yaw ~ +55..+78 and pitch ~ -78..-84, the bowl stays horizontal & UPRIGHT (meat on top!)
     * while the handle extends naturally to the left (-X) into the helper fist.
     * Passing/monotone keys eliminate the mechanical stop-and-go at the mouth and rim.
     */
    private static final Track STEW_SPOON = new Track(
            stop(0.00F, .190F, -.240F, -.460F, -28, 46, 14),
            mono(1.72F, .190F, -.240F, -.460F, -28, 46, 14),
            // Scoop 1: plunge into tin -> curved wrist scoop -> upright carry -> slight tip into lips
            key (1.84F, .202F, -.308F, -.474F, -36, 52, 14),
            key (1.96F, .202F, -.316F, -.468F, -65, 66, 11),
            key (2.09F, .110F, -.206F, -.350F, -78, 73,  9),
            mono(2.20F, -.004F, -.129F, -.225F, -82, 76,  8),
            key (2.29F, -.006F, -.132F, -.220F, -87, 76,  7),
            key (2.50F, .108F, -.208F, -.354F, -65, 65, 10),
            mono(2.72F, .192F, -.254F, -.460F, -32, 48, 14),
            // Scoop 2: slightly deeper & wider scoop arc
            key (2.86F, .205F, -.324F, -.476F, -39, 53, 14),
            key (2.97F, .199F, -.332F, -.467F, -67, 67, 11),
            key (3.10F, .104F, -.204F, -.346F, -78, 73,  9),
            mono(3.20F, -.004F, -.129F, -.225F, -82, 76,  8),
            key (3.29F, -.006F, -.132F, -.220F, -87, 76,  7),
            key (3.54F, .110F, -.212F, -.358F, -64, 65, 10),
            mono(3.84F, .192F, -.258F, -.460F, -31, 48, 14),
            // Scoop 3: deliberate scrape along bottom corner -> carry -> final mouthful -> smooth park
            key (4.08F, .206F, -.338F, -.476F, -41, 55, 14),
            key (4.30F, .196F, -.344F, -.466F, -69, 67, 11),
            key (4.51F, .098F, -.200F, -.338F, -79, 74,  9),
            mono(4.70F, -.004F, -.129F, -.225F, -82, 76,  8),
            key (4.79F, -.006F, -.132F, -.220F, -87, 76,  7),
            key (4.99F, .118F, -.224F, -.378F, -54, 60, 12),
            mono(5.15F, .190F, -.260F, -.460F, -30, 48, 14),
            stop(5.50F, .190F, -.260F, -.460F, -30, 48, 14));

    private static final Scalar OPEN_STEW = new Scalar(
            new ScalarKey(0.00F, 0, KeyMode.STOP),
            new ScalarKey(0.68F, 0, KeyMode.STOP),
            new ScalarKey(0.80F, .18F, KeyMode.MONO),
            new ScalarKey(0.95F, .18F, KeyMode.MONO),
            new ScalarKey(1.32F, .74F, KeyMode.PASS),
            new ScalarKey(1.55F, 1, KeyMode.STOP),
            new ScalarKey(10.0F, 1, KeyMode.STOP));

    private static final Scalar OPEN_ENERGY = new Scalar(
            new ScalarKey(0.00F, 0, KeyMode.STOP),
            new ScalarKey(0.58F, 0, KeyMode.STOP),
            new ScalarKey(0.68F, .24F, KeyMode.MONO),
            new ScalarKey(0.77F, .24F, KeyMode.MONO),
            new ScalarKey(0.94F, 1, KeyMode.STOP),
            new ScalarKey(10.0F, 1, KeyMode.STOP));

    public static Pose mix(Pose a, Pose b, float t) { return a.add(b.subtract(a).scale(t)); }

    /** Smooth curved arc interpolation so helper-hand approaches and transfers never move on straight rails. */
    private static Pose arcMix(Pose a, Pose b, float t, float dx, float dy, float dz) {
        float bell = 4.0F * t * (1.0F - t);
        return mix(a, b, t).offset(dx * bell, dy * bell, dz * bell);
    }

    public static Scene idle(boolean right) { return idle(Kind.BREAD, right); }

    public static Scene idle(Kind kind, boolean right) {
        Pose item = idleItemRight(kind);
        Pose park = new Pose(-.48F, -.98F, -.68F, -12, 0, -28);
        Scene base = new Scene(item, park, park, 0, 0, 0, 0, false);
        return right ? base : base.mirror();
    }

    public static Scene stowed(boolean right) { return stowed(Kind.BREAD, right); }

    public static Scene stowed(Kind kind, boolean right) {
        Scene rest = idle(kind, right);
        return new Scene(rest.item.offset(0, -.72F, 0), rest.helper, rest.spoon, 0, 0, 0, 0, false);
    }

    public static Scene scene(Kind food, float elapsed, float duration, boolean right, boolean support) {
        return scene(food, elapsed, duration, right, support, 0);
    }

    public static Scene scene(Kind food, float elapsed, float duration, boolean right, boolean support,
                              float retainedOpening) {
        return scene(food, elapsed, duration, right, support, retainedOpening, 0);
    }

    public static Scene scene(Kind food, float elapsed, float duration, boolean right, boolean support,
                              float retainedOpening, int retainedBites) {
        float end = Math.max(0, duration)/20F;
        float time = Math.min(Math.max(0, elapsed)/20F, end);
        Scene authored = switch (food) {
            case BREAD -> bar(Kind.BREAD, BREAD_ITEM, time);
            case SAUSAGE -> bar(Kind.SAUSAGE, SAUSAGE_ITEM, time);
            case STEW -> stew(time, support, retainedOpening, retainedBites);
            case ENERGY -> energy(time, support, retainedOpening);
        };
        return right ? authored : authored.mirror();
    }

    private static Scene bar(Kind kind, Track track, float time) {
        Scene rest = idle(kind, true);
        return new Scene(track.at(time), rest.helper, rest.spoon, 0, 0, 0, bites(kind, time), false);
    }

    private static Scene energy(float time, boolean support, float retainedOpening) {
        Pose item = (support ? ENERGY_ITEM : ENERGY_SOLO_ITEM).at(time);
        float open = Math.max(clamp(retainedOpening), OPEN_ENERGY.at(time));
        Pose park = idle(Kind.ENERGY, true).helper;
        Pose helper = park;
        float help = 0;
        if (support && retainedOpening < .85F) {
            float reach = smooth((time - .40F) / .18F);
            float withdraw = smooth((time - .98F) / .26F);
            Pose contact = openingContact(item, Kind.ENERGY, open);
            if (time < .58F) {
                helper = arcMix(park, contact, reach, -.045F, .040F, .025F);
            } else if (time <= .98F) {
                helper = contact;
            } else {
                helper = arcMix(contact, park, withdraw, -.055F, .025F, .030F);
            }
            help = reach * (1 - withdraw);
        }
        return new Scene(item, helper, park, clamp(open), clamp(help), 0, 0, false);
    }

    private static Scene stew(float time, boolean support, float retainedOpening, int retainedBites) {
        Pose item = (support ? STEW_ITEM : STEW_SOLO_ITEM).at(time);
        float open = Math.max(clamp(retainedOpening), OPEN_STEW.at(time));
        Pose park = idle(Kind.STEW, true).helper;
        Pose helper = park, spoon = STEW_SPOON.at(time);
        float help = 0, utensil = 0;
        boolean full = false;
        if (support) {
            boolean reopened = retainedOpening >= .85F;
            Pose grip = spoonWrist(spoon);
            if (!reopened) {
                if (time < .70F) {
                    float reach = smooth((time - .46F) / .22F);
                    helper = arcMix(park, openingContact(item, Kind.STEW, open), reach, -.05F, .045F, .025F);
                    help = reach;
                } else if (time < 1.55F) {
                    helper = openingContact(item, Kind.STEW, open);
                    help = 1;
                } else if (time < 1.72F) {
                    Pose released = openingContact(STEW_ITEM.at(1.55F), Kind.STEW, 1);
                    float transfer = smooth((time - 1.55F) / .17F);
                    // Sweep gracefully around the open lid rim into the spoon handle grip.
                    helper = arcMix(released, grip, transfer, -.042F, .030F, .022F);
                    help = 1;
                } else {
                    helper = grip;
                    help = 1;
                }
            } else {
                float arrive = smooth((time - 1.46F) / .26F);
                helper = arcMix(park, grip, arrive, -.045F, .035F, .020F);
                help = arrive;
            }
            if (time >= 1.72F) {
                helper = grip;
                help = 1;
                utensil = smooth((time - 1.72F) / .10F) * (1 - smooth((time - 5.05F) / .15F));
                full = spoonFull(time);
            }
            if (time >= 5.15F) {
                Pose held = spoonWrist(STEW_SPOON.at(5.15F));
                float leaving = smooth((time - 5.15F) / .28F);
                helper = arcMix(held, park, leaving, -.05F, -.02F, .03F);
                help = 1 - leaving;
            }
        }
        int stage = Math.max(retainedBites, bites(Kind.STEW, time));
        return new Scene(item, helper, spoon, clamp(open), clamp(help), clamp(utensil),
                stage, full);
    }

    private static Pose spoonWrist(Pose spoon) {
        Pose grip = spoon.anchor(0, .14F, 0);
        // Helper fist follows both the pitch lift and the yaw turn of the handle naturally.
        float lift = clamp((-spoon.pitch() - 28F) / 58F);
        float turn = clamp((spoon.yaw() - 46F) / 30F);
        return new Pose(grip.x(), grip.y(), grip.z(),
                -14 - 16 * lift, 4 + 12 * turn, -28 - 11 * lift);
    }

    public static Pose openingContact(Pose item, Kind food, float open) {
        // Lid meshes use these exact local hinges and rotations in FoodFirstPersonAnimator.
        double angle = Math.toRadians(food == Kind.STEW ? -115 * open : 42 * open);
        float y = food == Kind.STEW ? .145F : .199F;
        float z = food == Kind.STEW ? -.132F : -.012F;
        float edge = food == Kind.STEW ? .235F : -.036F;
        Pose at = item.anchor(0, y - (float)Math.sin(angle)*edge, z + (float)Math.cos(angle)*edge);
        float lidPitch = (float)Math.toDegrees(angle)*.28F;
        return new Pose(at.x, at.y, at.z, -12 + lidPitch, 0, (item.x() > 0 ? -1 : 1)*28);
    }

    public static float opening(Kind kind, float time) {
        return kind == Kind.STEW ? OPEN_STEW.at(time)
                : kind == Kind.ENERGY ? OPEN_ENERGY.at(time) : 0;
    }

    /** Bite stage for bread/sausage (0..2) and progressive scoop depletion stage for stew (0..2). */
    public static int bites(Kind kind, float time) {
        return switch (kind) {
            case BREAD -> time >= BREAD_SECOND_BITE ? 2 : time >= BREAD_FIRST_BITE ? 1 : 0;
            case SAUSAGE -> time >= 3.45F ? 2 : time >= 2.02F ? 1 : 0;
            case STEW -> time >= 3.05F ? 2 : time >= 2.02F ? 1 : 0;
            case ENERGY -> 0;
        };
    }

    private static boolean spoonFull(float time) {
        return time >= 1.92F && time < 2.30F
                || time >= 2.94F && time < 3.30F
                || time >= 4.26F && time < 4.80F;
    }

    /** Front top rim of the partially eaten bar; used by the offline contact checks. */
    static Pose biteRim(Kind kind, Pose item, int bites) {
        float y, z;
        switch (kind) {
            case BREAD -> { y = switch (bites) { case 0 -> .2904F; case 1 -> .2184F; default -> .1464F; }; z = .0312F; }
            default -> { y = switch (bites) { case 0 -> .274F; case 1 -> .199F; default -> .124F; }; z = .0753F; }
        }
        return item.anchor(0, y, z);
    }

    /** Drinking aperture of the energy can. */
    static Pose energySpout(Pose item) { return item.anchor(0, .205F, .037F); }

    /** Near rim of the open stew can when the can itself is used without a free hand. */
    static Pose stewRim(Pose item) { return item.anchor(0, .145F, .145F); }

    /** Bowl centre of the stew spoon. */
    static Pose spoonBowl(Pose spoon) { return spoon.anchor(0, -.06F, 0); }

    /** True while the helper hand is expected to sit exactly on the lid edge. */
    static boolean holdsLid(Kind kind, float time) {
        return kind == Kind.STEW ? time >= .70F && time <= 1.55F
                : kind == Kind.ENERGY ? time >= .58F && time <= .98F : false;
    }

    public static Body body(Kind kind, float elapsed, float duration, boolean right, boolean support) {
        float end = Math.max(0, duration)/20F;
        float time = Math.min(Math.max(0, elapsed)/20F, end);
        float side = right ? 1 : -1;
        float stow = smooth((time-stowStart(kind))/(end-stowStart(kind)));
        float rise = smooth(time/.38F)*(1-stow);
        float hold = hold(kind, time);
        boolean spoonMeal = kind == Kind.STEW;
        float contact = spoonMeal && support ? 0 : contact(kind, time, support);
        Arm holding = new Arm((-0.22F - 1.02F*hold - .24F*contact)*rise,
                side*(.10F + .06F*contact)*rise, side*(.12F + .10F*hold)*rise);
        float helpPitch = 0, helpRoll = 0, spoon = 0, open = 0;
        if (support && (spoonMeal || kind == Kind.ENERGY)) {
            float helping = help(kind, time);
            open = opening(kind, time);
            if (spoonMeal) {
                spoon = spoonContact(time);
                helpPitch = (-.95F - .58F*spoon - .20F*open)*helping*rise;
                helpRoll = -side*(.30F + .16F*spoon)*helping*rise;
            } else {
                helpPitch = (-.90F - .38F*open)*helping*rise;
                helpRoll = -side*.28F*helping*rise;
            }
        }
        // Subtle living head & torso accompaniment: look down while opening/scooping, tilt back to drink,
        // nod gently into bites and spoons so third-person eating feels human rather than robotic.
        float openFocus = (spoonMeal || kind == Kind.ENERGY) ? window(time, .45F, .72F, 1.45F, 1.75F) : 0;
        float headPitch;
        float headYaw;
        float torsoPitch;
        float torsoYaw;
        if (kind == Kind.ENERGY) {
            headPitch = (.20F * openFocus - .28F * contact) * rise;
            headYaw = -side * .04F * contact * rise;
            torsoPitch = (.05F * openFocus - .04F * contact) * rise;
            torsoYaw = side * (.04F * hold - .03F * openFocus) * rise;
        } else if (spoonMeal) {
            float eatBeat = support ? spoon : contact;
            headPitch = (.24F * openFocus + .18F * hold - .12F * eatBeat) * rise;
            headYaw = side * (.04F * eatBeat - .03F * openFocus) * rise;
            torsoPitch = (.07F * hold + .03F * eatBeat) * rise;
            torsoYaw = side * (.04F * hold - .04F * eatBeat) * rise;
        } else {
            // Bread & sausage: subtle forward lean into the bite, natural slight head nod.
            headPitch = (.10F * hold + .08F * contact) * rise;
            headYaw = -side * .05F * contact * rise;
            torsoPitch = (.04F * hold + .03F * contact) * rise;
            torsoYaw = side * .05F * contact * rise;
        }
        return new Body(holding, new Arm(helpPitch, 0, helpRoll),
                new Arm(headPitch, headYaw, 0), new Arm(torsoPitch, torsoYaw, 0));
    }

    private static float hold(Kind kind, float time) {
        return switch (kind) {
            case BREAD -> window(time, 1.18F, 1.48F, 3.28F, 3.55F);
            case SAUSAGE -> window(time, 1.15F, 1.52F, 3.55F, 3.85F);
            case STEW -> window(time, .42F, .70F, 5.10F, 5.42F);
            case ENERGY -> window(time, .95F, 1.55F, 3.92F, 4.10F);
        };
    }

    private static float help(Kind kind, float time) {
        return switch (kind) {
            case STEW -> window(time, .48F, .70F, 5.15F, 5.40F);
            case ENERGY -> window(time, .44F, .58F, .98F, 1.20F);
            case BREAD, SAUSAGE -> 0;
        };
    }

    private static float contact(Kind kind, float time, boolean support) {
        return switch (kind) {
            case BREAD -> mouth(time, BREAD_FIRST_CONTACT, BREAD_SECOND_CONTACT);
            case SAUSAGE -> mouth(time, 1.96F, 3.38F);
            case ENERGY -> Math.max(
                    window(time, 1.85F, 1.96F, 2.38F, 2.58F),
                    Math.max(window(time, 2.94F, 3.08F, 3.24F, 3.40F),
                            window(time, 3.72F, 3.84F, 3.92F, 4.02F)));
            case STEW -> support ? spoonContact(time)
                    : Math.max(mouth(time, 2.20F, 4.70F),
                    window(time, 3.10F, 3.22F, 3.30F, 3.48F));
        };
    }

    /** Raised-arm weight while both bite contacts stay at the mouth. */
    private static float mouth(float time, float first, float second) {
        return Math.max(window(time, first-.10F, first+.02F, first+.08F, first+.24F),
                window(time, second-.10F, second+.02F, second+.08F, second+.24F));
    }

    private static float spoonContact(float time) {
        return Math.max(Math.max(window(time, 2.10F, 2.20F, 2.30F, 2.48F),
                        window(time, 3.10F, 3.20F, 3.30F, 3.48F)),
                window(time, 4.58F, 4.70F, 4.80F, 4.98F));
    }

    private static float stowStart(Kind kind) {
        return switch (kind) {
            case BREAD -> 3.28F;
            case SAUSAGE -> 3.55F;
            case STEW -> 5.15F;
            case ENERGY -> 3.92F;
        };
    }

    public static float smooth(float value) {
        float t = clamp(value);
        return clamp(t * t * t * (t * (6*t - 15) + 10));
    }

    public static float window(float t, float start, float peak, float hold, float end) {
        return smooth((t - start) / (peak - start)) * (1 - smooth((t - hold) / (end - hold)));
    }

    public static float clamp(float value) { return Math.max(0, Math.min(1, value)); }
}
