package com.example.examplemod.content.food;

/**
 * Deterministic, tick-based choreography shared by both camera views.
 *
 * <p>The base use recordings are single continuous takes, so the action is cut
 * into the moments the recording actually contains: wrapper, first bite, chew,
 * second bite, lower. Times below are seconds from the start of use and match
 * the runtime OGG files in {@code sounds/food}. The spoon and the drink can use
 * the same markers, which keeps contact geometry, bite models and audio on one
 * clock.</p>
 *
 * <p>Motion is authored as keys with Catmull-Rom tangents. A key marked as a
 * stop has zero tangents on both sides, which is used only for real contacts
 * (mouth, lid hold, end of use); free segments keep their incoming speed.</p>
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
    public record Body(Arm holding, Arm helping) { }

    /** Authored key with optional zero tangents (real contacts only). */
    private record Key(float time, Pose pose, boolean stop) { }
    private record ScalarKey(float time, float value, boolean stop) { }

    private static final Pose ZERO = new Pose(0, 0, 0, 0, 0, 0);

    private FoodUseMotion() { }

    /** Cubic Hermite through authored poses. Tangents are Catmull-Rom except at contacts. */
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
            Pose m0 = a.stop ? ZERO : tangent(i).scale(dt);
            Pose m1 = b.stop ? ZERO : tangent(i+1).scale(dt);
            float u2 = u*u, u3 = u2*u;
            float h00 = 2*u3-3*u2+1, h10 = u3-2*u2+u, h01 = -2*u3+3*u2, h11 = u3-u2;
            return a.pose.scale(h00).add(m0.scale(h10)).add(b.pose.scale(h01)).add(m1.scale(h11));
        }

        private Pose tangent(int index) {
            Key previous = keys[Math.max(0, index-1)], next = keys[Math.min(keys.length-1, index+1)];
            float span = next.time-previous.time;
            return span <= 0 ? ZERO : next.pose.subtract(previous.pose).scale(1/span);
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
            float m0 = a.stop ? 0 : tangent(i)*dt, m1 = b.stop ? 0 : tangent(i+1)*dt;
            float u2 = u*u, u3 = u2*u;
            return a.value*(2*u3-3*u2+1) + m0*(u3-2*u2+u)
                    + b.value*(-2*u3+3*u2) + m1*(u3-u2);
        }

        private float tangent(int index) {
            ScalarKey previous = keys[Math.max(0, index-1)], next = keys[Math.min(keys.length-1, index+1)];
            float span = next.time-previous.time;
            return span <= 0 ? 0 : (next.value-previous.value)/span;
        }
    }

    private static Key key(float time, float x, float y, float z, float pitch, float yaw, float roll) {
        return new Key(time, new Pose(x, y, z, pitch, yaw, roll), false);
    }

    private static Key stop(float time, float x, float y, float z, float pitch, float yaw, float roll) {
        return new Key(time, new Pose(x, y, z, pitch, yaw, roll), true);
    }

    // ---- Authored right-hand scenes. Left-hand use mirrors the whole result. ----

    private static final float BREAD_FIRST_CONTACT = 1.81F, BREAD_SECOND_CONTACT = 3.12F;
    private static final float BREAD_FIRST_BITE = 1.86F, BREAD_SECOND_BITE = 3.18F;

    // The sausage rhythm fitted to 72 ticks, with the mouth poses placed for the loaf's rim.
    private static final Track BREAD_ITEM = new Track(
            stop(0.00F, .43F, -.49F, -.78F, 5, -15, -12),
            key (0.17F, .40F, -.53F, -.76F, 1, -17, -13),
            key (0.51F, .30F, -.45F, -.63F, 9, -20, -10),
            key (0.88F, .19F, -.34F, -.49F, 27, -16, -7),
            key (1.25F, .14F, -.28F, -.415F, 45, -13, -5),
            key (1.50F, .106F, -.249F, -.382F, 54, -11, -4),
            key (1.66F, .094F, -.234F, -.366F, 58, -10, -4),
            stop(BREAD_FIRST_CONTACT, .090F, -.228F, -.360F, 60, -10, -4),
            stop(BREAD_FIRST_BITE, .098F, -.230F, -.349F, 62, -10, -4),
            key (2.02F, .115F, -.255F, -.385F, 57, -10, -4),
            key (2.23F, .140F, -.295F, -.420F, 47, -13, -6),
            key (2.46F, .155F, -.321F, -.440F, 41, -15, -7),
            key (2.62F, .160F, -.315F, -.445F, 40, -15, -7),
            key (2.79F, .145F, -.289F, -.418F, 44, -14, -6),
            key (2.96F, .112F, -.230F, -.354F, 54, -11, -5),
            stop(BREAD_SECOND_CONTACT, .086F, -.202F, -.315F, 60, -10, -4),
            stop(BREAD_SECOND_BITE, .095F, -.204F, -.304F, 62, -10, -4),
            key (3.34F, .135F, -.255F, -.366F, 52, -11, -5),
            key (3.49F, .245F, -.480F, -.590F, 22, -18, -9),
            stop(3.60F, .38F, -.67F, -.71F, 8, -18, -12));

    // The sausage pauses mid-chest between the two recorded bites and returns to
    // the lips over a full half second, so the second bite is a press, not a dive.
    private static final Track SAUSAGE_ITEM = new Track(
            stop(0.00F, .43F, -.49F, -.78F, 5, -15, -12),
            key (0.18F, .40F, -.53F, -.76F, 1, -17, -13),
            key (0.55F, .30F, -.45F, -.63F, 9, -20, -10),
            key (0.95F, .19F, -.33F, -.49F, 27, -16, -7),
            key (1.35F, .14F, -.265F, -.415F, 45, -13, -5),
            key (1.62F, .105F, -.230F, -.385F, 54, -11, -4),
            key (1.80F, .095F, -.200F, -.378F, 58, -10, -4),
            stop(1.96F, .09F, -.194F, -.376F, 60, -9, -4),
            stop(2.02F, .10F, -.196F, -.362F, 62, -9, -4),
            key (2.18F, .115F, -.238F, -.385F, 57, -10, -4),
            key (2.42F, .140F, -.285F, -.420F, 47, -13, -6),
            key (2.66F, .155F, -.310F, -.440F, 41, -15, -7),
            key (2.84F, .160F, -.305F, -.445F, 40, -15, -7),
            key (3.02F, .150F, -.285F, -.435F, 44, -14, -6),
            key (3.20F, .115F, -.225F, -.395F, 54, -11, -5),
            stop(3.28F, .10F, -.196F, -.372F, 58, -10, -4),
            stop(3.38F, .10F, -.166F, -.328F, 60, -9, -4),
            stop(3.45F, .10F, -.168F, -.314F, 62, -9, -4),
            key (3.62F, .135F, -.235F, -.360F, 52, -11, -5),
            key (3.78F, .245F, -.480F, -.590F, 22, -18, -9),
            stop(3.90F, .38F, -.67F, -.71F, 8, -18, -12));

    // After the tab opens the can climbs in one steady raise, waits at the spout,
    // and leaves the mouth peel-first instead of the old one-gulp yank away.
    private static final Track ENERGY_ITEM = new Track(
            stop(0.00F, .43F, -.49F, -.78F, 5, -15, -12),
            key (0.30F, .34F, -.46F, -.68F, 0, -20, -10),
            stop(0.58F, .24F, -.42F, -.52F, 0, -24, -8),
            stop(0.98F, .23F, -.40F, -.50F, 2, -24, -8),
            key (1.24F, .225F, -.395F, -.495F, 8, -23, -8),
            key (1.52F, .19F, -.34F, -.47F, 22, -19, -6),
            key (1.80F, .15F, -.29F, -.455F, 36, -17, -5),
            key (2.08F, .12F, -.255F, -.43F, 46, -15, -4),
            key (2.32F, .095F, -.215F, -.38F, 58, -12, -3),
            key (2.55F, .078F, -.188F, -.35F, 66, -10, -3),
            key (2.72F, .072F, -.176F, -.328F, 69, -9, -2),
            stop(2.85F, .07F, -.170F, -.315F, 70, -8, -2),
            stop(3.08F, .07F, -.172F, -.307F, 72, -8, -2),
            stop(3.25F, .07F, -.172F, -.307F, 72, -8, -2),
            key (3.38F, .095F, -.205F, -.348F, 62, -10, -3),
            key (3.62F, .08F, -.185F, -.322F, 68, -9, -2),
            stop(3.84F, .07F, -.170F, -.315F, 70, -8, -2),
            stop(3.92F, .07F, -.172F, -.307F, 72, -8, -2),
            key (3.96F, .075F, -.183F, -.318F, 68, -9, -2),
            key (4.03F, .115F, -.265F, -.415F, 46, -14, -6),
            stop(4.10F, .24F, -.42F, -.54F, 28, -18, -8));

    private static final Track ENERGY_SOLO_ITEM = new Track(
            stop(0.00F, .43F, -.49F, -.78F, 5, -15, -12),
            key (0.30F, .34F, -.46F, -.68F, 0, -20, -10),
            key (0.60F, .22F, -.34F, -.52F, 20, -20, -8),
            key (0.95F, .16F, -.28F, -.45F, 40, -16, -5),
            key (1.20F, .13F, -.24F, -.40F, 55, -13, -4),
            key (1.30F, .115F, -.212F, -.372F, 58, -12, -3),
            key (1.62F, .095F, -.192F, -.352F, 63, -11, -3),
            key (2.00F, .082F, -.180F, -.332F, 67, -10, -2),
            key (2.45F, .074F, -.174F, -.322F, 69, -9, -2),
            key (2.70F, .071F, -.171F, -.318F, 70, -8, -2),
            stop(2.85F, .07F, -.170F, -.315F, 70, -8, -2),
            stop(3.08F, .07F, -.172F, -.307F, 72, -8, -2),
            stop(3.25F, .07F, -.172F, -.307F, 72, -8, -2),
            key (3.38F, .095F, -.205F, -.348F, 62, -10, -3),
            key (3.62F, .08F, -.185F, -.322F, 68, -9, -2),
            stop(3.84F, .07F, -.170F, -.315F, 70, -8, -2),
            stop(3.92F, .07F, -.172F, -.307F, 72, -8, -2),
            key (3.96F, .075F, -.183F, -.318F, 68, -9, -2),
            key (4.03F, .115F, -.265F, -.415F, 46, -14, -6),
            stop(4.10F, .24F, -.42F, -.54F, 28, -18, -8));

    private static final Track STEW_ITEM = new Track(
            stop(0.00F, .43F, -.49F, -.78F, 5, -15, -12),
            key (0.30F, .36F, -.48F, -.68F, 0, -20, -10),
            key (0.58F, .26F, -.44F, -.54F, 3, -22, -8),
            stop(0.70F, .24F, -.43F, -.50F, 4, -22, -8),
            stop(1.55F, .23F, -.42F, -.49F, 5, -22, -8),
            stop(2.20F, .23F, -.42F, -.49F, 5, -22, -8),
            stop(2.32F, .23F, -.421F, -.489F, 6, -22, -8),
            stop(2.60F, .23F, -.42F, -.49F, 5, -22, -8),
            stop(3.20F, .23F, -.42F, -.49F, 5, -22, -8),
            stop(3.32F, .23F, -.421F, -.489F, 6, -22, -8),
            stop(3.60F, .23F, -.42F, -.49F, 5, -22, -8),
            stop(4.70F, .23F, -.42F, -.49F, 5, -22, -8),
            stop(4.82F, .23F, -.421F, -.489F, 6, -22, -8),
            stop(5.10F, .23F, -.42F, -.49F, 5, -22, -8),
            key (5.25F, .26F, -.47F, -.54F, 8, -21, -9),
            stop(5.50F, .32F, -.58F, -.62F, 10, -20, -10));

    private static final Track STEW_SOLO_ITEM = new Track(
            stop(0.00F, .43F, -.49F, -.78F, 5, -15, -12),
            key (0.30F, .36F, -.48F, -.68F, 0, -20, -10),
            key (0.58F, .26F, -.44F, -.54F, 3, -22, -8),
            key (0.85F, .18F, -.35F, -.46F, 25, -20, -7),
            key (1.20F, .12F, -.27F, -.40F, 45, -16, -5),
            key (1.55F, .09F, -.17F, -.34F, 48, -14, -4),
            stop(2.20F, .08F, -.145F, -.320F, 52, -12, -3),
            stop(2.32F, .08F, -.147F, -.313F, 54, -12, -3),
            key (2.60F, .10F, -.20F, -.36F, 48, -14, -4),
            stop(3.20F, .08F, -.145F, -.320F, 52, -12, -3),
            stop(3.32F, .08F, -.147F, -.313F, 54, -12, -3),
            key (3.60F, .10F, -.20F, -.36F, 48, -14, -4),
            stop(4.70F, .08F, -.145F, -.320F, 52, -12, -3),
            stop(4.82F, .08F, -.147F, -.313F, 54, -12, -3),
            key (5.10F, .12F, -.25F, -.42F, 35, -16, -6),
            key (5.30F, .22F, -.44F, -.54F, 18, -19, -8),
            stop(5.50F, .32F, -.58F, -.62F, 10, -20, -10));

    /** Helper-hand spoon. Bowl is at negative model Y; the wrist follows the handle. */
    private static final Track STEW_SPOON = new Track(
            stop(0.00F, .23F, -.30F, -.47F, -25, -10, 15),
            stop(1.66F, .23F, -.30F, -.47F, -25, -10, 15),
            key (1.80F, .23F, -.31F, -.47F, -32, -10, 10),
            key (1.95F, .21F, -.28F, -.42F, -70, -8, 0),
            key (2.10F, .08F, -.19F, -.30F, -120, -5, -8),
            stop(2.20F, .04F, -.17F, -.25F, -140, -5, -15),
            stop(2.26F, .04F, -.172F, -.245F, -142, -5, -15),
            key (2.45F, .10F, -.23F, -.34F, -105, -6, -8),
            key (2.70F, .22F, -.30F, -.46F, -40, -10, 8),
            stop(2.85F, .23F, -.30F, -.47F, -25, -10, 15),
            stop(2.95F, .23F, -.30F, -.47F, -25, -10, 15),
            key (3.02F, .16F, -.24F, -.36F, -85, -6, -2),
            key (3.12F, .08F, -.19F, -.30F, -120, -5, -8),
            stop(3.20F, .04F, -.17F, -.25F, -140, -5, -15),
            stop(3.26F, .04F, -.172F, -.245F, -142, -5, -15),
            key (3.45F, .10F, -.23F, -.34F, -105, -6, -8),
            key (3.70F, .22F, -.30F, -.46F, -40, -10, 8),
            stop(3.85F, .23F, -.30F, -.47F, -25, -10, 15),
            stop(4.05F, .23F, -.30F, -.47F, -25, -10, 15),
            key (4.25F, .16F, -.24F, -.36F, -85, -6, -2),
            key (4.45F, .08F, -.19F, -.30F, -120, -5, -8),
            key (4.60F, .04F, -.17F, -.25F, -140, -5, -15),
            stop(4.70F, .04F, -.172F, -.245F, -142, -5, -15),
            key (4.95F, .20F, -.28F, -.42F, -60, -10, 5),
            key (5.15F, .23F, -.30F, -.47F, -25, -10, 15),
            stop(5.50F, .23F, -.30F, -.47F, -25, -10, 15));

    private static final Scalar OPEN_STEW = new Scalar(
            new ScalarKey(0.00F, 0, true),
            new ScalarKey(0.68F, 0, true),
            new ScalarKey(0.80F, .18F, true),
            new ScalarKey(0.95F, .18F, true),
            new ScalarKey(1.30F, .70F, false),
            new ScalarKey(1.55F, 1, true),
            new ScalarKey(10.0F, 1, true));

    private static final Scalar OPEN_ENERGY = new Scalar(
            new ScalarKey(0.00F, 0, true),
            new ScalarKey(0.58F, 0, true),
            new ScalarKey(0.68F, .20F, true),
            new ScalarKey(0.78F, .20F, true),
            new ScalarKey(0.98F, 1, true),
            new ScalarKey(10.0F, 1, true));

    public static Pose mix(Pose a, Pose b, float t) { return a.add(b.subtract(a).scale(t)); }

    public static Scene idle(boolean right) {
        float side = right ? 1 : -1;
        Pose park = new Pose(-side*.48F, -.98F, -.68F, -12, 0, -side*28);
        return new Scene(new Pose(side*.43F, -.49F, -.78F, 5, -side*15, -side*12),
                park, park, 0, 0, 0, 0, false);
    }

    public static Scene stowed(boolean right) {
        Scene rest = idle(right);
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
            case STEW -> stew(time, support, retainedOpening);
            case ENERGY -> energy(time, support, retainedOpening);
        };
        return right ? authored : authored.mirror();
    }

    /** A bar eaten down from its top end: only the bite count tells the kinds apart. */
    private static Scene bar(Kind kind, Track track, float time) {
        Scene rest = idle(true);
        return new Scene(track.at(time), rest.helper, rest.spoon, 0, 0, 0, bites(kind, time), false);
    }

    private static Scene energy(float time, boolean support, float retainedOpening) {
        Pose item = (support ? ENERGY_ITEM : ENERGY_SOLO_ITEM).at(time);
        float open = Math.max(clamp(retainedOpening), OPEN_ENERGY.at(time));
        Pose park = idle(true).helper;
        Pose helper = park;
        float help = 0;
        if (support && retainedOpening < .85F) {
            float reach = smooth((time-.45F)/.13F);
            float withdraw = smooth((time-.98F)/.22F);
            Pose contact = openingContact(item, Kind.ENERGY, open);
            helper = mix(park, contact, reach);
            helper = mix(helper, park, withdraw);
            help = reach*(1-withdraw);
        }
        return new Scene(item, helper, park, clamp(open), clamp(help), 0, 0, false);
    }

    private static Scene stew(float time, boolean support, float retainedOpening) {
        Pose item = (support ? STEW_ITEM : STEW_SOLO_ITEM).at(time);
        float open = Math.max(clamp(retainedOpening), OPEN_STEW.at(time));
        Pose park = idle(true).helper;
        Pose helper = park, spoon = STEW_SPOON.at(time);
        float help = 0, utensil = 0;
        boolean full = false;
        if (support) {
            boolean reopened = retainedOpening >= .85F;
            Pose grip = spoonWrist(spoon);
            if (!reopened) {
                if (time < 1.55F) {
                    float reach = smooth((time-.48F)/.16F);
                    helper = mix(park, openingContact(item, Kind.STEW, open), reach);
                    help = reach;
                } else if (time < 1.72F) {
                    Pose released = openingContact(STEW_ITEM.at(1.55F), Kind.STEW, 1);
                    float transfer = smooth((time-1.55F)/.17F);
                    helper = mix(released, grip, transfer);
                    help = 1;
                } else {
                    helper = grip;
                    help = 1;
                }
            } else {
                float arrive = smooth((time-1.48F)/.24F);
                helper = mix(park, grip, arrive);
                help = arrive;
            }
            if (time >= 1.72F) {
                helper = grip;
                help = 1;
                utensil = smooth((time-1.72F)/.10F)*(1-smooth((time-5.05F)/.15F));
                full = spoonFull(time);
            }
            if (time >= 5.15F) {
                Pose held = spoonWrist(STEW_SPOON.at(5.15F));
                float leaving = smooth((time-5.15F)/.25F);
                helper = mix(held, park, leaving);
                help = 1-leaving;
            }
        }
        return new Scene(item, helper, spoon, clamp(open), clamp(help), clamp(utensil),
                0, full);
    }

    private static Pose spoonWrist(Pose spoon) {
        Pose grip = spoon.anchor(0, .14F, 0);
        // The fist stays upright around the handle. Following the spoon's full
        // -140 degree mouth rotation would turn the forearm upside down.
        float lift = clamp((-spoon.pitch()-30)/110F);
        return new Pose(grip.x(), grip.y(), grip.z(), -12-10*lift, 0, -28-12*lift);
    }

    public static Pose openingContact(Pose item, Kind food, float open) {
        // Lid meshes use these same local hinges and rotations in FoodFirstPersonAnimator.
        double angle = Math.toRadians(food == Kind.STEW ? -112*open : 38*open);
        float y = food == Kind.STEW ? .145F : .212F;
        float z = food == Kind.STEW ? -.132F : -.012F;
        float edge = food == Kind.STEW ? .24F : -.038F;
        Pose at = item.anchor(0, y - (float)Math.sin(angle)*edge, z + (float)Math.cos(angle)*edge);
        // The opener's wrist rolls with the lid instead of staying at a fixed claw angle.
        float lidPitch = (float)Math.toDegrees(angle)*.30F;
        return new Pose(at.x, at.y, at.z, -12 + lidPitch, 0, (item.x() > 0 ? -1 : 1)*28);
    }

    public static float opening(Kind kind, float time) {
        return kind == Kind.STEW ? OPEN_STEW.at(time)
                : kind == Kind.ENERGY ? OPEN_ENERGY.at(time) : 0;
    }

    public static int bites(Kind kind, float time) {
        return switch (kind) {
            case BREAD -> time >= BREAD_SECOND_BITE ? 2 : time >= BREAD_FIRST_BITE ? 1 : 0;
            case SAUSAGE -> time >= 3.45F ? 2 : time >= 2.02F ? 1 : 0;
            case STEW, ENERGY -> 0;
        };
    }

    private static boolean spoonFull(float time) {
        return time >= 1.80F && time < 2.28F
                || time >= 2.95F && time < 3.28F
                || time >= 4.25F && time < 4.75F;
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
        float rise = smooth(time/.4F)*(1-stow);
        float hold = hold(kind, time);
        // The tinned meal stays at chest level; only the spoon travels to the mouth.
        boolean spoonMeal = kind == Kind.STEW;
        float contact = spoonMeal && support ? 0 : contact(kind, time, support);
        Arm holding = new Arm((-0.20F - 1.05F*hold - .22F*contact)*rise,
                side*.10F*rise, side*(.12F + .10F*hold)*rise);
        float helpPitch = 0, helpRoll = 0;
        if (support && (spoonMeal || kind == Kind.ENERGY)) {
            float helping = help(kind, time);
            float open = opening(kind, time);
            if (spoonMeal) {
                float spoon = spoonContact(time);
                helpPitch = (-.95F - .55F*spoon - .18F*open)*helping*rise;
                helpRoll = -side*(.30F + .15F*spoon)*helping*rise;
            } else {
                helpPitch = (-.90F - .35F*open)*helping*rise;
                helpRoll = -side*.28F*helping*rise;
            }
        }
        return new Body(holding, new Arm(helpPitch, 0, helpRoll));
    }

    private static float hold(Kind kind, float time) {
        return switch (kind) {
            case BREAD -> window(time, 1.29F, 1.48F, 3.28F, 3.55F);
            case SAUSAGE -> window(time, 1.40F, 1.60F, 3.55F, 3.85F);
            case STEW -> window(time, .45F, .75F, 5.10F, 5.40F);
            case ENERGY -> window(time, .95F, 1.25F, 4.00F, 4.20F);
        };
    }

    private static float help(Kind kind, float time) {
        return kind == Kind.STEW
                ? window(time, .48F, .70F, 5.15F, 5.40F)
                : window(time, .45F, .58F, .98F, 1.20F);
    }

    private static float contact(Kind kind, float time, boolean support) {
        return switch (kind) {
            case BREAD -> mouth(time, BREAD_FIRST_CONTACT, BREAD_SECOND_CONTACT);
            case SAUSAGE -> mouth(time, 1.96F, 3.38F);
            case ENERGY -> Math.max(window(time, 2.95F, 3.10F, 3.20F, 3.32F),
                    window(time, 3.78F, 3.88F, 3.95F, 4.05F));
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
        return Math.max(Math.max(window(time, 2.10F, 2.22F, 2.30F, 2.48F),
                        window(time, 3.10F, 3.22F, 3.30F, 3.48F)),
                window(time, 4.60F, 4.72F, 4.80F, 4.98F));
    }

    private static float stowStart(Kind kind) {
        return switch (kind) {
            case BREAD -> 3.28F;
            case SAUSAGE -> 3.55F;
            case STEW -> 5.15F;
            case ENERGY -> 3.85F;
        };
    }

    public static float smooth(float value) {
        float t = clamp(value);
        return t * t * t * (t * (6*t - 15) + 10);
    }

    public static float window(float t, float start, float peak, float hold, float end) {
        return smooth((t - start) / (peak - start)) * (1 - smooth((t - hold) / (end - hold)));
    }

    public static float clamp(float value) { return Math.max(0, Math.min(1, value)); }
}
