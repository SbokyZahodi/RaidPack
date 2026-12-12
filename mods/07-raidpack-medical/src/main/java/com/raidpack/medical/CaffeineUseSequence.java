package com.raidpack.medical;

import static com.raidpack.medical.MedicalMotionTrack.*;

/**
 * One deliberate blister / palm / mouth action, shared by both camera perspectives.
 *
 * <p>Uses C1-continuous cubic Hermite tracks so the palm catches the falling pill,
 * cushions it, sweeps smoothly to the lips and tilts it in without robotic step
 * stops between phases.</p>
 */
public final class CaffeineUseSequence {
    public static final int POP_TICK = 14;
    public static final int SWALLOW_TICK = 31;
    public static final float DROP_START = POP_TICK / (float) MedicalBalance.CAFFEINE_USE_TICKS;
    public static final float DROP_END = .45F;
    public static final float LIFT_START = .51F;
    public static final float LIFT_END = .69F;
    public static final float SWALLOW_START = .71F;
    public static final float SWALLOW_END = .80F;
    public static final float RETURN_START = .82F;
    public static final float PACK_SCALE = .48F;
    /** Foil underside in centered item-model units; domes occupy the positive-Y side. */
    public static final float FOIL_BOTTOM_Y = 7.0F / 16.0F - .5F;
    private static final float TABLET_HALF_HEIGHT = .22F / 16.0F * .65F;

    /** Blister position track: curved presentation -> press -> early casual retract -> lower. */
    private static final VecTrack PACK_POS = new VecTrack(
            stop(0.00F, .540F, -.510F, -.730F),
            pass(0.11F, .265F, -.335F, -.865F),
            mono(0.24F, .105F, -.290F, -.915F),
            mono(0.35F, .102F, -.292F, -.918F),
            pass(0.45F, .132F, -.310F, -.915F),
            pass(0.58F, .355F, -.428F, -.898F),
            pass(0.76F, .425F, -.472F, -.882F),
            pass(0.90F, .455F, -.530F, -.850F),
            stop(1.00F, .530F, -.845F, -.775F));

    /** Blister angles (pitch, yaw, roll): levels cleanly over palm (yaw=0 during drop), then relaxes. */
    private static final VecTrack PACK_ROT = new VecTrack(
            stop(0.00F, -2.0F, -16.0F, 10.0F),
            pass(0.12F, -14.0F, -6.0F, -3.0F),
            mono(0.25F, -21.0F, 0.0F, -8.0F),
            mono(0.45F, -20.0F, 0.0F, -8.5F),
            pass(0.62F, -9.0F, -9.0F, -14.0F),
            pass(0.86F, -7.0F, -12.0F, -14.5F),
            stop(1.00F, -5.0F, -14.0F, -11.0F));

    /** Blister-holding wrist angles: natural inward forearm angle (yaw) and press tension. */
    private static final VecTrack PACK_HAND_ROT = new VecTrack(
            stop(0.00F, -14.0F, -14.0F, 18.0F),
            pass(0.14F, -6.0F, -10.0F, 26.0F),
            mono(0.26F, 0.0F, -6.0F, 31.0F),
            mono(0.44F, -1.0F, -6.0F, 30.0F),
            pass(0.64F, -6.0F, -12.0F, 22.0F),
            pass(0.88F, -8.0F, -14.0F, 20.0F),
            stop(1.00F, -12.0F, -15.0F, 18.0F));

    /**
     * Receiving palm position: rises naturally under the foil, cushions the landing pill,
     * then sweeps in one continuous arc straight to the lips and back down.
     */
    private static final VecTrack PALM_POS = new VecTrack(
            stop(0.00F, -.320F, -.700F, -.620F),
            pass(0.06F, -.285F, -.625F, -.665F),
            pass(0.16F, -.145F, -.465F, -.765F),
            mono(0.27F, -.052F, -.415F, -.796F),
            mono(0.38F, -.046F, -.418F, -.796F),
            pass(0.45F, -.045F, -.422F, -.792F),
            pass(0.485F, -.050F, -.434F, -.786F),
            mono(0.51F, -.048F, -.414F, -.776F),
            pass(0.60F, -.060F, -.228F, -.582F),
            mono(0.69F, -.040F, -.086F, -.366F),
            mono(0.71F, -.034F, -.072F, -.324F),
            pass(0.76F, -.021F, -.055F, -.252F),
            stop(0.80F, -.016F, -.054F, -.230F),
            pass(0.86F, -.112F, -.215F, -.475F),
            pass(0.93F, -.235F, -.465F, -.675F),
            stop(1.00F, -.345F, -.800F, -.605F));

    /** Receiving palm angles (pitch, yaw, roll): open palm facing camera, natural tilt at lips. */
    private static final VecTrack PALM_ROT = new VecTrack(
            stop(0.00F, -18.0F, 16.0F, -50.0F),
            pass(0.14F, 0.0F, 14.0F, -48.0F),
            mono(0.27F, 16.0F, 11.0F, -46.0F),
            mono(0.44F, 16.0F, 10.0F, -45.0F),
            pass(0.485F, 13.0F, 11.0F, -43.0F),
            mono(0.51F, 15.0F, 12.0F, -41.0F),
            pass(0.60F, 15.0F, 15.0F, -32.0F),
            mono(0.69F, 11.0F, 16.0F, -24.0F),
            mono(0.71F, 8.0F, 15.0F, -21.0F),
            pass(0.76F, -2.0F, 12.0F, -12.0F),
            stop(0.80F, -4.0F, 10.0F, -10.0F),
            pass(0.87F, 4.0F, 13.0F, -29.0F),
            pass(0.94F, -8.0F, 15.0F, -44.0F),
            stop(1.00F, -18.0F, 16.0F, -50.0F));

    public record Point(float x, float y, float z) {
        public Point offset(float x, float y, float z) {
            return new Point(this.x + x, this.y + y, this.z + z);
        }
    }

    public record Pose(Point pack, Point packHand, Point palm, Point tablet,
                       Point packRotation, Point packHandRotation, Point palmRotation,
                       float turn, float press, float drop, float lift, float swallow,
                       float returnHand, float lower, float cellCollapse, float tabletScale) {
        public boolean tabletVisible() {
            return tabletScale > 0.0F;
        }
    }

    private CaffeineUseSequence() {
    }

    public static Pose at(float progress) {
        progress = clamp(progress);
        float turn = phase(progress, .10F, .25F);
        float press = phase(progress, .24F, DROP_START) * (1.0F - phase(progress, .365F, .46F));
        float drop = gravityDrop(progress, DROP_START, DROP_END);
        float lift = phase(progress, LIFT_START, LIFT_END);
        float swallow = phase(progress, SWALLOW_START, SWALLOW_END);
        float returnHand = phase(progress, RETURN_START, .93F);
        float lower = phase(progress, .92F, 1.0F);

        // Functional micro-impulses tied to physical effort: grip shift, thumb push, foil pop recoil.
        float regrip = pulse(progress, .16F, .225F, .29F);
        float tension = pulse(progress, .255F, .325F, .385F);
        float popRecoil = dampedKick(progress, DROP_START, .11F);

        Vec3 packV = PACK_POS.sample(progress);
        Point pack = new Point(
                packV.x() - regrip * .007F,
                packV.y() - tension * .011F + popRecoil * .009F,
                packV.z() + regrip * .007F - tension * .007F + popRecoil * .004F);

        Vec3 packRotV = PACK_ROT.sample(progress);
        Point packRotation = new Point(
                packRotV.x() + tension * 4.5F - popRecoil * 3.2F,
                packRotV.y(),
                packRotV.z() + regrip * 3.5F - tension * 2.5F + popRecoil * 1.5F);

        // Gripping fist stays rigidly attached to the blister's right edge.
        Point grip = rotate(new Point(.20F, -.04F, 0.0F), packRotation);
        Point packHand = pack.offset(grip.x, grip.y, grip.z);
        Vec3 packHandRotV = PACK_HAND_ROT.sample(progress);
        Point packHandRotation = new Point(
                packHandRotV.x() - tension * 5.0F + popRecoil * 3.0F,
                packHandRotV.y(),
                packHandRotV.z() + regrip * 3.5F - tension * 2.0F);

        Vec3 palmV = PALM_POS.sample(progress);
        Point palm = new Point(palmV.x(), palmV.y(), palmV.z());
        Vec3 palmRotV = PALM_ROT.sample(progress);
        Point palmRotation = new Point(palmRotV.x(), palmRotV.y(), palmRotV.z());

        Point surface = palmSurface(palm, palmRotation);
        // Push through the foil under the near-left cell, clearing it by the tablet's half-height.
        Point cell = rotate(new Point(-3.0F / 16.0F * PACK_SCALE,
                FOIL_BOTTOM_Y * PACK_SCALE - TABLET_HALF_HEIGHT - .0015F,
                4.0F / 16.0F * PACK_SCALE), packRotation);
        Point released = pack.offset(cell.x, cell.y, cell.z);

        Point tablet;
        if (progress < DROP_END) {
            // Accelerating fall with a slight lateral ease toward the center of the palm.
            tablet = mix(released, surface, drop);
        } else {
            // Soft wrist-toss arc from the tilting palm into the lips.
            Point mouth = new Point(0.0F, -.03F, -.17F);
            float hop = 4.0F * swallow * (1.0F - swallow) * .009F;
            tablet = mix(surface, mouth, swallow).offset(0.0F, hop, 0.0F);
        }

        // Keep full physical size until the pill is almost at the lips, then disappear cleanly.
        float swallowHide = phase(progress, SWALLOW_START + .028F, SWALLOW_END);
        float tabletScale = progress >= DROP_START ? 1.0F - swallowHide : 0.0F;
        return new Pose(pack, packHand, palm, tablet, packRotation, packHandRotation, palmRotation,
                turn, press, drop, lift, swallow, returnHand, lower,
                phase(progress, .265F, .365F), tabletScale);
    }

    public static Point mix(Point from, Point to, float amount) {
        return new Point(from.x + (to.x - from.x) * amount,
                from.y + (to.y - from.y) * amount, from.z + (to.z - from.z) * amount);
    }

    public static Point palmSurface(Point palm, Point rotation) {
        Point normal = rotate(new Point(0.0F, .018F, 0.0F), rotation);
        return palm.offset(normal.x, normal.y, normal.z);
    }

    /** Matches the renderer's Y, Z, X PoseStack order (local X rotates first, then Z, then Y). */
    private static Point rotate(Point point, Point rotation) {
        double pitch = Math.toRadians(rotation.x);
        double yaw = Math.toRadians(rotation.y);
        double roll = Math.toRadians(rotation.z);
        float cp = (float) Math.cos(pitch), sp = (float) Math.sin(pitch);
        float y1 = point.y * cp - point.z * sp;
        float z1 = point.y * sp + point.z * cp;
        float cr = (float) Math.cos(roll), sr = (float) Math.sin(roll);
        float x2 = point.x * cr - y1 * sr;
        float y2 = point.x * sr + y1 * cr;
        float cy = (float) Math.cos(yaw), sy = (float) Math.sin(yaw);
        float x3 = x2 * cy + z1 * sy;
        float z3 = -x2 * sy + z1 * cy;
        return new Point(x3, y2, z3);
    }
}
