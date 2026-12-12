package com.raidpack.medical;

import static com.raidpack.medical.MedicalMotionTrack.*;

/**
 * One syringe application. All positions are camera-space, for a right-handed user.
 *
 * <p>Smooth Hermite arcs carry the target forearm and syringe into alignment without
 * stop-start pauses, drive a crisp controlled needle entry, lock the needle at shallow
 * depth while viscous plunger pressure builds, then withdraw cleanly before lowering.</p>
 */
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
    private static final Point MODEL_TIP = new Point((.1F - 8.0F) / 16.0F * SCALE, 0.0F, 0.0F);

    /** Target forearm track: sweeps up smoothly, holds steady with subtle flinch, lowers calmly. */
    private static final VecTrack TARGET_POS = new VecTrack(
            stop(0.00F, -.330F, -.720F, -.670F),
            pass(0.11F, -.150F, -.575F, -.835F),
            mono(0.24F, -.038F, -.522F, -.948F),
            mono(0.36F, -.036F, -.520F, -.950F),
            mono(0.78F, -.036F, -.522F, -.950F),
            pass(0.89F, -.045F, -.532F, -.942F),
            stop(1.00F, -.235F, -.960F, -.870F));

    /** Target forearm angles (pitch, 0, roll): yaw stays 0 so contact plane matches the injection axis. */
    private static final VecTrack TARGET_ROT = new VecTrack(
            stop(0.00F, -14.0F, 0.0F, -67.0F),
            pass(0.18F, -10.5F, 0.0F, -65.0F),
            mono(0.34F, -13.0F, 0.0F, -63.0F),
            mono(0.76F, -12.0F, 0.0F, -65.0F),
            pass(0.89F, -9.5F, 0.0F, -62.0F),
            stop(1.00F, -11.0F, 0.0F, -61.0F));

    /** Syringe orientation (pitch, 0, roll): arcs smoothly into the injection angle. */
    private static final VecTrack SYRINGE_ROT = new VecTrack(
            stop(0.00F, -8.0F, 0.0F, 48.0F),
            pass(0.14F, -5.0F, 0.0F, 61.0F),
            mono(0.30F, 0.0F, 0.0F, 78.0F),
            mono(0.78F, 0.0F, 0.0F, 78.0F),
            pass(0.90F, -1.5F, 0.0F, 82.0F),
            stop(1.00F, -4.0F, 0.0F, 83.0F));

    /** Working wrist angles (pitch, yaw, roll): ergonomic inward wrist posture while thumb presses. */
    private static final VecTrack HAND_ROT = new VecTrack(
            stop(0.00F, -12.0F, -12.0F, 32.0F),
            pass(0.16F, -15.5F, -14.0F, 39.0F),
            mono(0.32F, -12.0F, -15.0F, 40.0F),
            pass(0.58F, -16.5F, -16.0F, 37.0F),
            mono(0.76F, -12.5F, -15.0F, 40.0F),
            pass(0.90F, -9.5F, -13.0F, 43.0F),
            stop(1.00F, -11.0F, -12.0F, 43.0F));

    /** Viscous plunger travel: deliberate thumb push with slight initial resistance and clean stop. */
    private static final ScalarTrack DOSE_CURVE = new ScalarTrack(
            sStop(PRESS_START, 0.0F),
            sMono(0.52F, .24F),
            sMono(0.64F, .78F),
            sStop(PRESS_END, 1.0F));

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
        progress = clamp(progress);
        float draw = phase(progress, .0F, .20F);
        float align = phase(progress, .12F, INSERT_START);
        float insert = crispInsert(progress, INSERT_START, INSERT_END);
        float dose = progress <= PRESS_START ? 0.0F
                : progress >= PRESS_END ? 1.0F : clamp(DOSE_CURVE.sample(progress));
        float withdraw = phase(progress, WITHDRAW_START, WITHDRAW_END);
        float lower = phase(progress, .91F, 1.0F);

        float brace = pulse(progress, .27F, .34F, .42F);
        float flinch = pulse(progress, .355F, .395F, .455F);
        float pressure = pulse(progress, PRESS_START, .58F, .75F);
        float withdrawRelief = dampedKick(progress, WITHDRAW_START, .12F);

        Vec3 targetRotV = TARGET_ROT.sample(progress);
        Point targetRotation = new Point(
                targetRotV.x() - brace * 1.5F,
                0.0F,
                targetRotV.z() + brace * 2.0F - flinch * 1.8F);

        Vec3 targetPosV = TARGET_POS.sample(progress);
        Point targetHand = new Point(
                targetPosV.x() - brace * .0035F,
                targetPosV.y() - flinch * .0055F,
                targetPosV.z() + flinch * .0025F);

        // Exposed upper side of the 4px arm mesh after its .8 width scale, behind the fist.
        Point surface = rotate(new Point(-.10F, -.12F, 0.0F), targetRotation);
        Point contact = targetHand.offset(surface.x, surface.y, surface.z);

        Vec3 syrRotV = SYRINGE_ROT.sample(progress);
        Point rotation = new Point(syrRotV.x(), 0.0F, syrRotV.z() + withdrawRelief * 1.8F);
        Point axis = rotate(new Point(-1.0F, 0.0F, 0.0F), rotation);

        // Approach along a soft curved arc, then drive crisply along the needle axis.
        Point hover = contact.offset(-axis.x * .054F, -axis.y * .054F, -axis.z * .054F);
        Point tip;
        if (progress < INSERT_START) {
            float arcLift = 4.0F * align * (1.0F - align) * .016F;
            float arcOut = 4.0F * align * (1.0F - align) * .014F;
            tip = mix(new Point(.23F, -.43F, -.71F), hover, align).offset(arcOut, arcLift, 0.0F);
        } else if (progress < WITHDRAW_START) {
            // Crisp axial entry, then rock-solid anchor at NEEDLE_DEPTH throughout dosing.
            float axial = lerp(-.054F, NEEDLE_DEPTH, insert);
            tip = contact.offset(axis.x * axial, axis.y * axial, axis.z * axial);
        } else {
            // Smooth axial withdrawal out of the skin, then diverge calmly to the right as both arms lower.
            Point inserted = contact.offset(axis.x * NEEDLE_DEPTH, axis.y * NEEDLE_DEPTH, axis.z * NEEDLE_DEPTH);
            Point cleared = contact.offset(-axis.x * .048F + .014F, -axis.y * .048F, .036F);
            float clearArc = 4.0F * withdraw * (1.0F - withdraw) * .009F;
            tip = mix(inserted, cleared, withdraw).offset(0.0F, clearArc, 0.0F);
            tip = tip.offset(lower * .34F, lower * .02F, lower * .01F);
        }

        Point needleOffset = rotate(MODEL_TIP, rotation);
        Point syringe = tip.offset(-needleOffset.x, -needleOffset.y, -needleOffset.z);

        // Grip beside the rear collar, shifting subtly as the thumb drives the plunger home.
        Point grip = rotate(new Point((3.3F - pressure * .25F) / 16.0F * SCALE,
                -pressure * .007F, 2.5F / 16.0F * SCALE), rotation);
        Point workingHand = syringe.offset(grip.x, grip.y, grip.z);

        Vec3 handRotV = HAND_ROT.sample(progress);
        Point handRotation = new Point(
                handRotV.x() - pressure * 2.5F,
                handRotV.y(),
                handRotV.z() + withdrawRelief * 2.0F);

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

    /** Decisive axial jab: swift controlled entry that settles cleanly at NEEDLE_DEPTH. */
    private static float crispInsert(float progress, float start, float end) {
        float u = clamp((progress - start) / (end - start));
        // Ease-in-out skewed slightly toward a brisk initial break-in and calm settle at depth.
        float smooth = smoother(u);
        float brisk = 1.0F - (1.0F - u) * (1.0F - u) * (1.0F - u);
        return clamp(smooth * .55F + brisk * .45F);
    }

    private static Point rotate(Point point, Point rotation) {
        double pitch = Math.toRadians(rotation.x), roll = Math.toRadians(rotation.z);
        float y = point.y * (float) Math.cos(pitch) - point.z * (float) Math.sin(pitch);
        float z = point.y * (float) Math.sin(pitch) + point.z * (float) Math.cos(pitch);
        return new Point(point.x * (float) Math.cos(roll) - y * (float) Math.sin(roll),
                point.x * (float) Math.sin(roll) + y * (float) Math.cos(roll), z);
    }
}
