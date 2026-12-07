package com.example.examplemod.medical;

/** One deliberate blister / palm / mouth action, shared by both camera perspectives. */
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
        progress = Math.max(0.0F, Math.min(1.0F, progress));
        float bring = phase(progress, .0F, .16F);
        float turn = phase(progress, .10F, .25F);
        float press = phase(progress, .25F, DROP_START) * (1.0F - phase(progress, .37F, .46F));
        float drop = phase(progress, DROP_START, DROP_END);
        float retract = phase(progress, .46F, .64F);
        float lift = phase(progress, LIFT_START, LIFT_END);
        float swallow = phase(progress, SWALLOW_START, SWALLOW_END);
        float returnHand = phase(progress, RETURN_START, .93F);
        float lower = phase(progress, .92F, 1.0F);
        float catchPack = pulse(progress, .035F, .09F, .17F);
        float regrip = pulse(progress, .17F, .23F, .29F);
        float tension = pulse(progress, .26F, .32F, .38F);
        float release = recoil(progress, DROP_START, .10F);
        float catchTablet = pulse(progress, .43F, .46F, .51F);
        float settlePalm = pulse(progress, .47F, .50F, .55F);
        float oral = lift * (1.0F - returnHand);
        float hold = bring * (1.0F - lower);
        float breath = (float) Math.sin(progress * Math.PI * 5.0) * hold;
        float drift = (float) Math.sin(progress * Math.PI * 9.0 + .7) * hold;

        Point pack = arc(new Point(.56F, -.52F, -.72F), new Point(.10F, -.29F, -.92F), bring, .025F);
        pack = arc(pack, new Point(.40F, -.46F, -.91F), retract, .018F);
        pack = pack.offset(-regrip * .008F + drift * .002F,
                catchPack * .012F - tension * .012F + release * .008F + breath * .0025F,
                regrip * .009F - tension * .008F);
        pack = pack.offset(lower * .10F, -lower * .38F, lower * .10F);
        // Keep the domes up and the foil down: a small wrist tilt, never an inversion.
        Point packRotation = new Point(-turn * 22.0F + tension * 5.0F - release * 3.0F
                + retract * 14.0F + breath * .5F,
                0.0F, -15.0F + turn * 7.0F + regrip * 5.0F - tension * 3.0F + drift * .6F);
        // The gripping fist follows the same rotation as the blister's right edge.
        Point grip = rotate(new Point(.20F, -.04F, .0F), packRotation);
        Point packHand = pack.offset(grip.x, grip.y, grip.z);
        Point packHandRotation = new Point(-12.0F + turn * 12.0F - tension * 6.0F + release * 3.0F,
                0.0F, 22.0F + turn * 9.0F + regrip * 4.0F - retract * 8.0F);

        Point palm = arc(new Point(-.30F, -.68F, -.64F), new Point(-.045F, -.42F, -.79F),
                phase(progress, .035F, .25F), .035F);
        palm = palm.offset(-settlePalm * .008F, -catchTablet * .009F + settlePalm * .006F,
                0.0F);
        // Pause to feel the tablet land, then bring the palm to the lips without a throw.
        palm = arc(palm, new Point(-.04F, -.075F, -.36F), lift, .025F);
        palm = mix(palm, new Point(-.015F, -.055F, -.23F), swallow);
        palm = arc(palm, new Point(-.23F, -.42F, -.69F), returnHand, .025F);
        palm = palm.offset(-lower * .12F, -lower * .40F, lower * .10F);
        Point palmRotation = new Point(-18.0F + turn * 35.0F - catchTablet * 4.0F
                + settlePalm * 5.0F - oral * 5.0F - swallow * (1.0F - returnHand) * 12.0F,
                0.0F, -48.0F + oral * 25.0F + swallow * (1.0F - returnHand) * 14.0F
                + catchTablet * 3.0F + drift * .7F);
        Point surface = palmSurface(palm, palmRotation);
        // Push through the foil under the near-left cell, clearing it by the tablet's half-height.
        Point cell = rotate(new Point(-3.0F / 16.0F * PACK_SCALE,
                FOIL_BOTTOM_Y * PACK_SCALE - TABLET_HALF_HEIGHT,
                4.0F / 16.0F * PACK_SCALE), packRotation);
        Point released = pack.offset(cell.x, cell.y, cell.z);
        Point tablet = progress < DROP_END ? mix(released, surface, drop)
                : mix(surface, new Point(0.0F, -.03F, -.17F), swallow);
        float tabletScale = progress >= DROP_START ? 1.0F - swallow : 0.0F;
        return new Pose(pack, packHand, palm, tablet, packRotation, packHandRotation, palmRotation,
                turn, press, drop, lift, swallow, returnHand, lower,
                phase(progress, .27F, .37F), tabletScale);
    }

    public static Point mix(Point from, Point to, float amount) {
        return new Point(from.x + (to.x - from.x) * amount,
                from.y + (to.y - from.y) * amount, from.z + (to.z - from.z) * amount);
    }

    public static Point palmSurface(Point palm, Point rotation) {
        Point normal = rotate(new Point(0.0F, .018F, 0.0F), rotation);
        return palm.offset(normal.x, normal.y, normal.z);
    }

    /** Matches the renderer's Z then X transforms (local X rotates first). */
    private static Point rotate(Point point, Point rotation) {
        double pitch = Math.toRadians(rotation.x), roll = Math.toRadians(rotation.z);
        float y = point.y * (float) Math.cos(pitch) - point.z * (float) Math.sin(pitch);
        float z = point.y * (float) Math.sin(pitch) + point.z * (float) Math.cos(pitch);
        return new Point(point.x * (float) Math.cos(roll) - y * (float) Math.sin(roll),
                point.x * (float) Math.sin(roll) + y * (float) Math.cos(roll), z);
    }

    private static Point arc(Point from, Point to, float amount, float height) {
        return mix(from, to, amount).offset(0.0F, 4.0F * amount * (1.0F - amount) * height, 0.0F);
    }

    private static float recoil(float progress, float start, float length) {
        float t = (progress - start) / length;
        if (t <= 0.0F || t >= 1.0F) return 0.0F;
        return (float) Math.sin(t * Math.PI * 3.0) * 4.0F * t * (1.0F - t) * (1.0F - t);
    }

    private static float pulse(float progress, float start, float peak, float end) {
        return phase(progress, start, peak) * (1.0F - phase(progress, peak, end));
    }

    private static float phase(float progress, float start, float end) {
        float value = Math.max(0.0F, Math.min(1.0F, (progress - start) / (end - start)));
        return value * value * (3.0F - 2.0F * value);
    }
}
