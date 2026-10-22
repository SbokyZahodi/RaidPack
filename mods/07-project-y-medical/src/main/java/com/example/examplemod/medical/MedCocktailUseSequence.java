package com.example.examplemod.medical;

/** One syringe application. All positions are camera-space, for a right-handed user. */
public final class MedCocktailUseSequence {
    public static final float INSERT_START = .32F;
    public static final float INSERT_END = .40F;
    public static final float PRESS_START = .44F;
    public static final float PRESS_END = .72F;
    public static final float WITHDRAW_START = .78F;
    public static final float WITHDRAW_END = .90F;
    public static final float SCALE = .50F;
    public static final float NEEDLE_DEPTH = .014F;
    public static final float PLUNGER_TRAVEL = 2.5F / 16.0F;
    /** Needle tip in the centered, unscaled item model; needle points along local -X. */
    private static final Point MODEL_TIP = new Point((.1F - 8.0F) / 16.0F * SCALE, 0, 0);

    public record Point(float x, float y, float z) {
        public Point offset(float x, float y, float z) {
            return new Point(this.x + x, this.y + y, this.z + z);
        }
    }

    public record Pose(Point syringe, Point targetHand, Point workingHand, Point needle, Point contact,
                       Point syringeRotation, Point targetRotation, Point handRotation,
                       float draw, float align, float insert, float dose, float withdraw, float lower) {
    }

    private MedCocktailUseSequence() {
    }

    public static Pose at(float progress) {
        progress = Math.max(0, Math.min(1, progress));
        float draw = phase(progress, .0F, .20F);
        float align = phase(progress, .16F, .32F);
        float insert = phase(progress, INSERT_START, INSERT_END);
        float dose = phase(progress, PRESS_START, PRESS_END);
        float withdraw = phase(progress, WITHDRAW_START, WITHDRAW_END);
        float lower = phase(progress, .91F, 1.0F);
        float regrip = pulse(progress, .12F, .20F, .29F);
        float brace = pulse(progress, .29F, .35F, .43F);
        float flinch = pulse(progress, .36F, .405F, .46F);
        float pressure = pulse(progress, PRESS_START, .59F, .75F);
        float relief = pulse(progress, .86F, .91F, .97F);
        float hold = draw * (1.0F - lower);
        float breath = (float) Math.sin(progress * Math.PI * 3.0) * hold;

        Point targetRotation = new Point(-12.0F + regrip * 4.0F - brace * 2.0F + relief * 3.0F,
                0, -65.0F + brace * 3.0F - flinch * 2.0F + relief * 4.0F);
        Point targetHand = arc(new Point(-.33F, -.72F, -.67F),
                new Point(-.035F, -.52F, -.95F), draw, .025F);
        targetHand = targetHand.offset(-brace * .004F, -flinch * .006F + breath * .002F,
                flinch * .003F);
        // Exposed upper side of the 4px arm mesh after its .8 width scale, behind the fist.
        Point surface = rotate(new Point(-.10F, -.12F, 0), targetRotation);
        Point contact = targetHand.offset(surface.x, surface.y, surface.z);

        Point rotation = new Point(-8.0F * (1.0F - align), 0,
                48.0F + align * 30.0F - regrip * 5.0F + relief * 5.0F);
        Point axis = rotate(new Point(-1, 0, 0), rotation);
        Point tip = arc(new Point(.23F, -.43F, -.71F),
                contact.offset(-axis.x * .055F, -axis.y * .055F, -axis.z * .055F), align, .010F);
        tip = mix(tip, contact.offset(axis.x * NEEDLE_DEPTH, axis.y * NEEDLE_DEPTH,
                axis.z * NEEDLE_DEPTH), insert);
        // Lock the needle to the moving wrist while the plunger moves; extract only afterwards.
        tip = arc(tip, contact.offset(-axis.x * .045F + .012F, -axis.y * .045F, .035F), withdraw, .010F);
        Point lowered = new Point(lower * .15F, -lower * .44F, lower * .08F);
        tip = tip.offset(lowered.x, lowered.y, lowered.z);
        targetHand = targetHand.offset(-lower * .20F, lowered.y, lowered.z);
        contact = contact.offset(-lower * .20F, lowered.y, lowered.z);
        Point needleOffset = rotate(MODEL_TIP, rotation);
        Point syringe = tip.offset(-needleOffset.x, -needleOffset.y, -needleOffset.z);
        // Grip beside the rear collar, on the camera-facing side of the barrel.
        Point grip = rotate(new Point(3.3F / 16.0F * SCALE,
                -pressure * .008F, 2.5F / 16.0F * SCALE), rotation);
        Point workingHand = syringe.offset(grip.x, grip.y, grip.z);
        Point handRotation = new Point(-12.0F - regrip * 5.0F - pressure * 4.0F + relief * 3.0F,
                0, 32.0F + align * 8.0F + regrip * 6.0F - pressure * 3.0F + relief * 4.0F);
        return new Pose(syringe, targetHand, workingHand, tip, contact, rotation, targetRotation,
                handRotation, draw, align, insert, dose, withdraw, lower);
    }

    /** Uses the exact same transform order as the renderer: Z, then X. */
    public static Point needleAt(Point syringe, Point rotation) {
        Point tip = rotate(MODEL_TIP, rotation);
        return syringe.offset(tip.x, tip.y, tip.z);
    }

    public static Point mix(Point from, Point to, float amount) {
        return new Point(from.x + (to.x - from.x) * amount,
                from.y + (to.y - from.y) * amount, from.z + (to.z - from.z) * amount);
    }

    private static Point rotate(Point point, Point rotation) {
        double pitch = Math.toRadians(rotation.x), roll = Math.toRadians(rotation.z);
        float y = point.y * (float) Math.cos(pitch) - point.z * (float) Math.sin(pitch);
        float z = point.y * (float) Math.sin(pitch) + point.z * (float) Math.cos(pitch);
        return new Point(point.x * (float) Math.cos(roll) - y * (float) Math.sin(roll),
                point.x * (float) Math.sin(roll) + y * (float) Math.cos(roll), z);
    }

    private static Point arc(Point from, Point to, float amount, float height) {
        return mix(from, to, amount).offset(0, 4.0F * amount * (1.0F - amount) * height, 0);
    }

    private static float pulse(float progress, float start, float peak, float end) {
        return phase(progress, start, peak) * (1.0F - phase(progress, peak, end));
    }

    private static float phase(float progress, float start, float end) {
        float value = Math.max(0, Math.min(1, (progress - start) / (end - start)));
        return value * value * (3.0F - 2.0F * value);
    }
}
