package com.raidpack.medical;

import static com.raidpack.medical.MedicalMotionTrack.*;

/**
 * Normalized treatment choreography shared by both camera perspectives.
 *
 * <p>Uses continuous Hermite arcs so the free hand unlatches the case, dips into the tray,
 * sweeps straight to the mouth without a robotic stop, and snaps the lid shut with weight.</p>
 */
public final class MedkitUseSequence {
    public static final float HELD_PITCH = -12.0F;
    public static final float KIT_PITCH = -30.0F;
    public static final float KIT_YAW = 165.0F;
    public static final float OPEN_AT = .15F;
    public static final float TAKE_AT = .36F;
    public static final float EXTRACT_END = .43F;
    public static final float LIFT_START = EXTRACT_END;
    public static final float LIFT_END = .59F;
    public static final float SWALLOW_START = LIFT_END;
    public static final float SWALLOW_END = .69F;
    public static final float SWALLOW_AT = .65F;
    public static final float CLOSE_AT = .91F;

    /** Plastic case position: steady hold, slight retract during oral intake, weighty lower. */
    private static final VecTrack KIT_POS = new VecTrack(
            stop(0.00F, .180F, -.300F, -1.050F),
            pass(0.14F, .178F, -.304F, -1.048F),
            mono(0.36F, .182F, -.302F, -1.050F),
            pass(0.46F, .225F, -.345F, -1.036F),
            mono(0.56F, .242F, -.362F, -1.030F),
            mono(0.72F, .240F, -.360F, -1.030F),
            mono(0.83F, .182F, -.304F, -1.048F),
            mono(0.92F, .180F, -.302F, -1.050F),
            stop(1.00F, .340F, -.720F, -.950F));

    /** Case angles (pitch, yaw, roll). */
    private static final VecTrack KIT_ROT = new VecTrack(
            stop(0.00F, KIT_PITCH, KIT_YAW, -5.0F),
            pass(0.15F, KIT_PITCH - 1.5F, KIT_YAW, -3.5F),
            mono(0.36F, KIT_PITCH, KIT_YAW - 1.5F, -5.0F),
            pass(0.52F, KIT_PITCH + 7.5F, KIT_YAW + 5.0F, -6.5F),
            mono(0.72F, KIT_PITCH + 7.5F, KIT_YAW + 4.5F, -6.5F),
            mono(0.84F, KIT_PITCH + 0.5F, KIT_YAW, -5.0F),
            mono(0.92F, KIT_PITCH, KIT_YAW, -5.0F),
            stop(1.00F, KIT_PITCH + 5.0F, KIT_YAW + 4.0F, -7.0F));

    /**
     * Free working hand trajectory: curved sweep to clasp -> lid lift -> arc into tray ->
     * continuous sweep straight to lips -> tilt swallow -> return to lid -> snap shut -> lower.
     */
    private static final VecTrack HAND_POS = new VecTrack(
            stop(0.00F, -.210F, -.500F, -.760F),
            pass(0.075F, -.065F, -.405F, -.830F),
            mono(0.14F, .130F, -.395F, -.880F),
            pass(0.20F, .135F, -.290F, -.915F),
            pass(0.255F, .142F, -.262F, -.955F),
            mono(0.33F, .160F, -.286F, -1.052F),
            pass(0.375F, .072F, -.268F, -.985F),
            mono(0.43F, -.078F, -.258F, -.822F),
            pass(0.51F, -.068F, -.156F, -.592F),
            mono(0.59F, -.038F, -.076F, -.354F),
            pass(0.645F, -.021F, -.056F, -.252F),
            stop(0.69F, -.015F, -.054F, -.230F),
            pass(0.755F, .062F, -.188F, -.580F),
            pass(0.815F, .148F, -.322F, -.902F),
            mono(0.915F, .130F, -.398F, -.880F),
            pass(0.955F, -.020F, -.550F, -.835F),
            stop(1.00F, -.190F, -.920F, -.760F));

    /** Working hand angles (pitch, yaw, roll): palm turns smoothly up toward camera on extraction. */
    private static final VecTrack HAND_ROT = new VecTrack(
            stop(0.00F, -18.0F, 14.0F, -48.0F),
            pass(0.14F, -20.0F, 10.0F, -44.0F),
            pass(0.25F, -26.0F, 8.0F, -48.0F),
            mono(0.33F, -24.0F, 6.0F, -52.0F),
            pass(0.38F, -6.0F, 9.0F, -49.0F),
            mono(0.43F, 20.0F, 12.0F, -46.0F),
            pass(0.51F, 19.0F, 15.0F, -35.0F),
            mono(0.59F, 13.0F, 16.0F, -24.0F),
            pass(0.65F, 2.0F, 13.0F, -13.0F),
            stop(0.69F, -1.0F, 11.0F, -10.0F),
            pass(0.76F, 4.0F, 11.0F, -32.0F),
            pass(0.83F, -14.0F, 10.0F, -46.0F),
            mono(0.92F, -20.0F, 11.0F, -47.0F),
            stop(1.00F, -18.0F, 14.0F, -48.0F));

    public enum Cue { OPEN, TAKE, SWALLOW, CLOSE }

    /** Discrete, server-tick cues use the same timeline as the rendered motion. */
    public static Cue cueAt(int elapsed, int duration) {
        if (elapsed == Math.round(duration * OPEN_AT)) return Cue.OPEN;
        if (elapsed == Math.round(duration * TAKE_AT)) return Cue.TAKE;
        if (elapsed == Math.round(duration * SWALLOW_AT)) return Cue.SWALLOW;
        if (elapsed == Math.round(duration * CLOSE_AT)) return Cue.CLOSE;
        return null;
    }

    public record Point(float x, float y, float z) {
        public Point offset(float x, float y, float z) {
            return new Point(this.x + x, this.y + y, this.z + z);
        }
    }

    public record Pose(Point kit, Point supportHand, Point workingHand, Point tablet,
                       Point kitRotation, Point handRotation, Point supportRotation,
                       float open, float reach, float extract, float lift, float swallow,
                       float returnHand, float close, float lower, float tabletScale) {
        public boolean tabletVisible() {
            return tabletScale > 0.0F;
        }
    }

    private MedkitUseSequence() {
    }

    public static Pose at(float progress) {
        progress = clamp(progress);
        float open = phase(progress, 0.12F, 0.25F);
        float reach = phase(progress, 0.25F, 0.33F);
        float extract = phase(progress, 0.33F, EXTRACT_END);
        float lift = phase(progress, LIFT_START, LIFT_END);
        float swallow = phase(progress, SWALLOW_START, SWALLOW_END);
        float returnHand = phase(progress, .70F, .82F);
        float close = phase(progress, 0.80F, 0.92F);
        float lower = phase(progress, 0.92F, 1.0F);

        // Grounded physical reactions: unlatch nudge, tray pickup tug, lid-stop settle, latch snap.
        float catchCase = pulse(progress, .045F, .095F, .155F);
        float unlatch = pulse(progress, .12F, .155F, .21F);
        float pull = pulse(progress, .34F, .38F, .435F);
        float latch = pulse(progress, .89F, .918F, .96F);
        float lidSettle = dampedKick(progress, .25F, .08F) + dampedKick(progress, .92F, .065F);

        Vec3 kitV = KIT_POS.sample(progress);
        Point kit = new Point(
                kitV.x() - catchCase * .014F,
                kitV.y() + catchCase * .012F - unlatch * .009F - latch * .007F,
                kitV.z() + unlatch * .008F - pull * .007F + latch * .009F);

        Vec3 kitRotV = KIT_ROT.sample(progress);
        Point kitRotation = new Point(
                kitRotV.x() + catchCase * 3.0F - unlatch * 2.0F + lidSettle * 1.4F,
                kitRotV.y() - pull * 2.5F,
                kitRotV.z() - catchCase * 2.5F + unlatch * 2.0F - latch * 2.2F);

        // Support fist stays securely under the near-right edge of the plastic tray.
        Point support = kit.offset(.23F, -.06F, .09F);
        float retracted = phase(progress, .42F, .50F) * (1.0F - close);
        Point supportRotation = new Point(
                -14.0F + (kitRotation.x() - KIT_PITCH) * .45F,
                -10.0F - retracted * 4.0F,
                20.0F + retracted * 5.0F + kitRotation.z() + 5.0F);

        Vec3 handV = HAND_POS.sample(progress);
        Point hand = new Point(
                handV.x(),
                handV.y() + pull * .007F * (1.0F - lift) - latch * .011F,
                handV.z() - unlatch * .010F * (1.0F - lift) - latch * .007F);

        Vec3 handRotV = HAND_ROT.sample(progress);
        Point handRotation = new Point(
                handRotV.x() - pull * 4.0F,
                handRotV.y(),
                handRotV.z() + unlatch * 4.5F - pull * 4.0F);

        Point palm = palmSurface(hand, handRotation);
        Point mouth = new Point(0.0F, -.03F, -.17F);
        float hop = 4.0F * swallow * (1.0F - swallow) * .009F;
        Point tablet = mix(palm, mouth, swallow).offset(0.0F, hop, 0.0F);

        float lid = open * (1.0F - close);
        // Slight damped hinge settle against the open mechanical stop (never exceeds 1).
        lid *= 1.0F - pulse(progress, .25F, .275F, .32F) * .022F;
        float swallowHide = phase(progress, SWALLOW_START + .032F, SWALLOW_END);
        float tabletScale = phase(progress, .33F, .375F) * (1.0F - swallowHide);
        return new Pose(kit, support, hand, tablet, kitRotation, handRotation, supportRotation,
                lid, reach, extract, lift, swallow, returnHand, close, lower, tabletScale);
    }

    public static Point mix(Point from, Point to, float amount) {
        return new Point(from.x + (to.x - from.x) * amount,
                from.y + (to.y - from.y) * amount, from.z + (to.z - from.z) * amount);
    }

    /** Matches renderer order Y, Z, X (local X first, then Z, then Y). */
    public static Point palmSurface(Point hand, Point rotation) {
        double pitch = Math.toRadians(rotation.x);
        double yaw = Math.toRadians(rotation.y);
        double roll = Math.toRadians(rotation.z);
        float cp = (float) Math.cos(pitch), sp = (float) Math.sin(pitch);
        float cr = (float) Math.cos(roll), sr = (float) Math.sin(roll);
        float cy = (float) Math.cos(yaw), sy = (float) Math.sin(yaw);
        float y1 = .018F * cp;
        float z1 = .018F * sp;
        float x2 = -y1 * sr;
        float y2 = y1 * cr;
        float x3 = x2 * cy + z1 * sy;
        float z3 = -x2 * sy + z1 * cy;
        return hand.offset(x3, y2, z3);
    }
}
