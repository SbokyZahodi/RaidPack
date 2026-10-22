package com.example.examplemod.medical;

/** Normalized treatment choreography shared by both camera perspectives. */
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
        progress = Math.max(0.0F, Math.min(1.0F, progress));
        float open = phase(progress, 0.12F, 0.25F);
        float reach = phase(progress, 0.25F, 0.33F);
        float extract = phase(progress, 0.33F, EXTRACT_END);
        float lift = phase(progress, LIFT_START, LIFT_END);
        float swallow = phase(progress, SWALLOW_START, SWALLOW_END);
        float returnHand = phase(progress, .70F, .82F);
        float close = phase(progress, 0.80F, 0.92F);
        float lower = phase(progress, 0.92F, 1.0F);
        // Deliberate actions lead the motion; secondary motion settles after each action.
        float catchCase = pulse(progress, .055F, .10F, .16F);
        float unlatch = pulse(progress, .12F, .155F, .21F);
        float regrip = pulse(progress, .28F, .315F, .35F);
        float pull = pulse(progress, .34F, .385F, .44F);
        float latch = pulse(progress, .895F, .92F, .96F);
        float settle = recoil(progress, .25F, .085F) + recoil(progress, .92F, .065F);
        float hold = phase(progress, 0.0F, .10F) * (1.0F - lower);
        float breath = (float) Math.sin(progress * Math.PI * 7.0) * hold;
        float drift = (float) Math.sin(progress * Math.PI * 11.0 + .7) * hold;
        float retracted = phase(progress, .42F, .49F) * (1.0F - close);
        Point kit = mix(new Point(0.18F, -0.30F, -1.05F),
                new Point(0.24F, -0.36F, -1.03F), retracted);
        kit = kit.offset(catchCase * -.018F + drift * .0025F,
                catchCase * .016F - unlatch * .010F + breath * .003F,
                unlatch * .009F - pull * .008F + latch * .009F);
        Point kitRotation = new Point(KIT_PITCH + retracted * 8.0F + catchCase * 4.0F
                - unlatch * 2.0F + settle * 1.4F + breath * .6F,
                KIT_YAW + retracted * 5.0F - pull * 3.0F + drift * .6F,
                -5.0F - catchCase * 3.0F + unlatch * 2.0F - latch * 2.0F);
        Point supportRotation = new Point(-14.0F + (kitRotation.x() - KIT_PITCH) * .45F,
                0.0F, 20.0F + retracted * 5.0F + kitRotation.z() + 5.0F);

        // The free hand first meets the front clasp, then follows the lid upward.
        Point clasp = kit.offset(-.05F, -.095F, .17F);
        Point hand = arc(new Point(-.20F, -.48F, -.77F), clasp,
                phase(progress, .035F, .14F), .035F);
        hand = arc(hand, new Point(.13F, -.28F, -.95F), open, .035F);
        hand = arc(hand, kit.offset(-.02F, .015F, -.005F), reach, .018F);
        hand = arc(hand, new Point(-.095F, -.28F, -.83F), extract, .035F);
        hand = hand.offset(regrip * .009F * (1.0F - lift),
                pull * .008F * (1.0F - lift), unlatch * -.012F * (1.0F - lift));
        // Continue directly from extraction to the mouth, with no inspection hold.
        hand = arc(hand, new Point(-.04F, -.075F, -.36F), lift, .020F);
        hand = mix(hand, new Point(-.015F, -.055F, -.23F), swallow);
        hand = arc(hand, new Point(.15F, -.34F, -.91F), returnHand, .025F);
        hand = arc(hand, clasp, close, .035F);
        hand = hand.offset(0.0F, -latch * .012F, -latch * .008F);
        hand = hand.offset(-lower * 0.32F, -lower * 0.55F, lower * 0.12F);
        kit = kit.offset(lower * 0.16F, -lower * 0.42F, lower * 0.10F);
        // Support the near side from below; the forearm must not cross the open tray.
        Point support = kit.offset(.23F, -.06F, .09F);
        float oral = lift * (1.0F - returnHand);
        Point handRotation = new Point(-18.0F - open * 8.0F + regrip * 7.0F
                - pull * 8.0F + extract * 46.0F * (1.0F - close) - oral * 6.0F
                - swallow * (1.0F - returnHand) * 12.0F,
                0.0F, -48.0F + oral * 25.0F + swallow * (1.0F - returnHand) * 14.0F
                + unlatch * 7.0F - pull * 8.0F + drift);
        Point palm = palmSurface(hand, handRotation);
        Point tablet = mix(palm, new Point(0.0F, -.03F, -.17F), swallow);
        float lid = open * (1.0F - close);
        lid *= 1.0F - pulse(progress, .25F, .275F, .32F) * .025F;
        float tabletScale = phase(progress, .33F, .365F) * (1.0F - swallow);
        return new Pose(kit, support, hand, tablet, kitRotation, handRotation, supportRotation,
                lid, reach, extract, lift, swallow, returnHand, close, lower, tabletScale);
    }

    public static Point mix(Point from, Point to, float amount) {
        return new Point(from.x + (to.x - from.x) * amount,
                from.y + (to.y - from.y) * amount, from.z + (to.z - from.z) * amount);
    }

    private static Point palmSurface(Point hand, Point rotation) {
        float pitch = rotation.x * (float) Math.PI / 180.0F;
        float roll = rotation.z * (float) Math.PI / 180.0F;
        float sr = (float) Math.sin(roll), cr = (float) Math.cos(roll);
        float sp = (float) Math.sin(pitch), cp = (float) Math.cos(pitch);
        return hand.offset(-sr * cp * .018F, cr * cp * .018F, sp * .018F);
    }

    private static Point arc(Point from, Point to, float amount, float height) {
        return mix(from, to, amount).offset(0.0F, 4.0F * amount * (1.0F - amount) * height, 0.0F);
    }

    private static float recoil(float progress, float start, float length) {
        float t = (progress - start) / length;
        if (t <= 0.0F || t >= 1.0F) {
            return 0.0F;
        }
        return (float) Math.sin(t * Math.PI * 4.0) * t * 4.0F * (1.0F - t) * (1.0F - t);
    }

    private static float pulse(float progress, float start, float peak, float end) {
        return phase(progress, start, peak) * (1.0F - phase(progress, peak, end));
    }

    private static float phase(float progress, float start, float end) {
        float value = Math.max(0.0F, Math.min(1.0F, (progress - start) / (end - start)));
        return value * value * (3.0F - 2.0F * value);
    }
}
