package com.example.examplemod.content.food;

/**
 * Deterministic, tick-based choreography shared by both camera views.
 *
 * <p>The four use recordings are single continuous takes, so the action is cut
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

    /** Camera-space contact centre used by the authored mouth keys. */
    static final float MOUTH_X = .07F, MOUTH_Y = -.14F, MOUTH_Z = -.16F;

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

    private static final Track BREAD_ITEM = new Track(
            stop(0.00F, .43F, -.49F, -.78F, 5, -15, -12),
            key (0.18F, .38F, -.52F, -.74F, 2, -18, -13),
            key (0.62F, .31F, -.40F, -.60F, 12, -20, -10),
            key (1.18F, .23F, -.32F, -.49F, 28, -14, -7),
            key (1.46F, .16F, -.28F, -.42F, 45, -12, -5),
            stop(1.60F, .10F, -.230F, -.360F, 60, -10, -4),
            stop(1.66F, .11F, -.232F, -.345F, 62, -10, -4),
            key (1.78F, .14F, -.30F, -.42F, 48, -14, -6),
            key (2.02F, .16F, -.33F, -.46F, 42, -16, -6),
            key (2.10F, .15F, -.32F, -.45F, 45, -15, -6),
            key (2.14F, .12F, -.25F, -.37F, 55, -11, -4),
            stop(2.18F, .10F, -.202F, -.324F, 60, -10, -4),
            stop(2.22F, .11F, -.204F, -.310F, 62, -10, -4),
            key (2.36F, .15F, -.29F, -.40F, 48, -14, -6),
            key (2.60F, .17F, -.34F, -.47F, 40, -16, -6),
            key (2.90F, .18F, -.35F, -.48F, 38, -16, -6),
            key (3.10F, .25F, -.44F, -.57F, 22, -18, -9),
            key (3.42F, .36F, -.62F, -.70F, 10, -20, -11),
            stop(3.60F, .40F, -.72F, -.73F, 6, -18, -12));

    private static final Track SAUSAGE_ITEM = new Track(
            stop(0.00F, .43F, -.49F, -.78F, 5, -15, -12),
            key (0.25F, .40F, -.50F, -.76F, 3, -17, -13),
            key (0.90F, .32F, -.41F, -.61F, 10, -20, -10),
            key (1.50F, .23F, -.31F, -.47F, 28, -14, -7),
            key (1.86F, .13F, -.24F, -.38F, 52, -11, -5),
            stop(1.96F, .09F, -.194F, -.376F, 60, -9, -4),
            stop(2.02F, .10F, -.196F, -.362F, 62, -9, -4),
            key (2.14F, .14F, -.30F, -.43F, 48, -14, -6),
            key (2.40F, .16F, -.33F, -.46F, 42, -16, -6),
            key (2.55F, .15F, -.32F, -.45F, 45, -15, -6),
            key (2.85F, .23F, -.33F, -.50F, 30, -15, -7),
            key (3.28F, .13F, -.24F, -.39F, 52, -11, -5),
            stop(3.38F, .10F, -.166F, -.328F, 60, -9, -4),
            stop(3.45F, .10F, -.168F, -.314F, 62, -9, -4),
            key (3.58F, .18F, -.34F, -.48F, 40, -15, -7),
            key (3.76F, .30F, -.52F, -.64F, 15, -19, -10),
            stop(3.90F, .38F, -.67F, -.71F, 8, -18, -12));

    private static final Track ENERGY_ITEM = new Track(
            stop(0.00F, .43F, -.49F, -.78F, 5, -15, -12),
            key (0.30F, .34F, -.46F, -.68F, 0, -20, -10),
            stop(0.58F, .24F, -.42F, -.52F, 0, -24, -8),
            stop(0.98F, .23F, -.40F, -.50F, 2, -24, -8),
            key (1.18F, .22F, -.38F, -.48F, 6, -22, -8),
            key (1.60F, .18F, -.30F, -.44F, 25, -16, -6),
            key (2.20F, .10F, -.22F, -.36F, 55, -10, -3),
            stop(2.85F, .07F, -.170F, -.315F, 70, -8, -2),
            stop(3.08F, .07F, -.172F, -.307F, 72, -8, -2),
            stop(3.25F, .07F, -.172F, -.307F, 72, -8, -2),
            key (3.38F, .10F, -.21F, -.35F, 58, -10, -3),
            key (3.72F, .08F, -.18F, -.32F, 68, -8, -2),
            stop(3.84F, .07F, -.170F, -.315F, 70, -8, -2),
            stop(3.92F, .07F, -.172F, -.307F, 72, -8, -2),
            key (4.00F, .13F, -.25F, -.40F, 48, -12, -4),
            stop(4.10F, .24F, -.42F, -.54F, 28, -18, -8));

    private static final Track ENERGY_SOLO_ITEM = new Track(
            stop(0.00F, .43F, -.49F, -.78F, 5, -15, -12),
            key (0.30F, .34F, -.46F, -.68F, 0, -20, -10),
            key (0.60F, .22F, -.34F, -.52F, 20, -20, -8),
            key (0.95F, .16F, -.28F, -.45F, 40, -16, -5),
            key (1.20F, .13F, -.24F, -.40F, 55, -13, -4),
            key (1.60F, .10F, -.21F, -.36F, 60, -10, -3),
            key (2.20F, .08F, -.19F, -.33F, 66, -9, -2),
            stop(2.85F, .07F, -.170F, -.315F, 70, -8, -2),
            stop(3.08F, .07F, -.172F, -.307F, 72, -8, -2),
            stop(3.25F, .07F, -.172F, -.307F, 72, -8, -2),
            key (3.38F, .10F, -.21F, -.35F, 58, -10, -3),
            key (3.72F, .08F, -.18F, -.32F, 68, -8, -2),
            stop(3.84F, .07F, -.170F, -.315F, 70, -8, -2),
            stop(3.92F, .07F, -.172F, -.307F, 72, -8, -2),
            key (4.00F, .13F, -.25F, -.40F, 48, -12, -4),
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
        float end = Math.max(0, duration)/20F;
        float time = Math.min(Math.max(0, elapsed)/20F, end);
        Scene authored = switch (food) {
            case BREAD -> bread(time);
            case SAUSAGE -> sausage(time);
            case STEW -> stew(time, support, retainedOpening);
            case ENERGY -> energy(time, support, retainedOpening);
        };
        return right ? authored : authored.mirror();
    }

    private static Scene bread(float time) {
        Scene rest = idle(true);
        return new Scene(BREAD_ITEM.at(time), rest.helper, rest.spoon, 0, 0, 0, bites(Kind.BREAD, time), false);
    }

    private static Scene sausage(float time) {
        Scene rest = idle(true);
        return new Scene(SAUSAGE_ITEM.at(time), rest.helper, rest.spoon, 0, 0, 0, bites(Kind.SAUSAGE, time), false);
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
                bites(Kind.STEW, time), full);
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
            case BREAD -> time >= 2.22F ? 2 : time >= 1.66F ? 1 : 0;
            case SAUSAGE -> time >= 3.45F ? 2 : time >= 2.02F ? 1 : 0;
            case STEW, ENERGY -> 0;
        };
    }

    private static boolean spoonFull(float time) {
        return time >= 1.80F && time < 2.28F
                || time >= 2.95F && time < 3.28F
                || time >= 4.25F && time < 4.75F;
    }

    /** Front top rim of the partially eaten loaf; used by the offline contact checks. */
    static Pose biteRim(Kind kind, Pose item, int bites) {
        float y = kind == Kind.BREAD
                ? switch (bites) { case 0 -> .2904F; case 1 -> .2184F; default -> .1464F; }
                : switch (bites) { case 0 -> .274F; case 1 -> .199F; default -> .124F; };
        float z = kind == Kind.BREAD ? .0312F : .0753F;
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
        // The stew can stays at chest level; only the spoon travels to the mouth.
        float contact = kind == Kind.STEW && support ? 0 : contact(kind, time, support);
        Arm holding = new Arm((-0.20F - 1.05F*hold - .22F*contact)*rise,
                side*.10F*rise, side*(.12F + .10F*hold)*rise);
        float helpPitch = 0, helpRoll = 0;
        if (support && (kind == Kind.STEW || kind == Kind.ENERGY)) {
            float helping = help(kind, time);
            float open = opening(kind, time);
            if (kind == Kind.STEW) {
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
            case BREAD -> window(time, 1.25F, 1.55F, 2.55F, 3.10F);
            case SAUSAGE -> window(time, 1.40F, 1.60F, 3.55F, 3.85F);
            case ENERGY -> window(time, .95F, 1.25F, 4.00F, 4.20F);
            case STEW -> window(time, .45F, .75F, 5.10F, 5.40F);
        };
    }

    private static float help(Kind kind, float time) {
        return kind == Kind.STEW
                ? window(time, .48F, .70F, 5.15F, 5.40F)
                : window(time, .45F, .58F, .98F, 1.20F);
    }

    private static float contact(Kind kind, float time, boolean support) {
        return switch (kind) {
            case BREAD -> mouth(time, 1.60F, 2.18F);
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
        return switch (kind) { case BREAD -> 3.10F; case SAUSAGE -> 3.55F; case STEW -> 5.15F; case ENERGY -> 3.85F; };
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
