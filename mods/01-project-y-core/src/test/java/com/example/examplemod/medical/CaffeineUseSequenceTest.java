package com.example.examplemod.medical;

/** Offline choreography invariants; never starts Minecraft or a renderer. */
public final class CaffeineUseSequenceTest {
    public static void main(String[] args) {
        if (CaffeineUseSequence.at(0).tabletVisible()
                || CaffeineUseSequence.at(CaffeineUseSequence.SWALLOW_END).tabletVisible()) {
            throw new AssertionError("tablet must be hidden before release and after oral intake");
        }
        var released = CaffeineUseSequence.at(CaffeineUseSequence.DROP_START);
        var caught = CaffeineUseSequence.at(CaffeineUseSequence.DROP_END);
        var carried = CaffeineUseSequence.at(.60F);
        if (!released.tabletVisible() || released.turn() != 1 || released.lift() != 0
                || released.press() < .9F || released.cellCollapse() < .8F) {
            throw new AssertionError("turn and compress the blister before releasing the tablet");
        }
        if (released.tablet().y() <= caught.tablet().y()) {
            throw new AssertionError("the tablet must fall down from the blister into the waiting palm");
        }
        if (carried.palm().y() <= caught.palm().y() || carried.pack().x() <= caught.pack().x()) {
            throw new AssertionError("palm must rise while the blister hand withdraws");
        }
        var previous = CaffeineUseSequence.at(0);
        for (int i = 1; i <= 1000; i++) {
            float progress = i / 1000.0F;
            var frame = CaffeineUseSequence.at(progress);
            if (distance(previous.pack(), frame.pack()) > .015F
                    || distance(previous.packHand(), frame.packHand()) > .015F
                    || distance(previous.palm(), frame.palm()) > .015F
                    || distance(previous.tablet(), frame.tablet()) > .015F
                    || distance(previous.packRotation(), frame.packRotation()) > 2.0F
                    || distance(previous.palmRotation(), frame.palmRotation()) > 2.0F) {
                throw new AssertionError("motion jumps at frame " + i);
            }
            if (!Float.isFinite(frame.packRotation().x()) || !Float.isFinite(frame.palmRotation().z())
                    || frame.cellCollapse() < 0 || frame.cellCollapse() > 1
                    || frame.tabletScale() < 0 || frame.tabletScale() > 1) {
                throw new AssertionError("invalid articulated pose at frame " + i);
            }
            if (progress >= CaffeineUseSequence.DROP_START && progress <= CaffeineUseSequence.DROP_END) {
                double pitch = Math.toRadians(frame.packRotation().x());
                double roll = Math.toRadians(frame.packRotation().z());
                // The local +Y normal must face up, with the released tablet under the foil plane.
                double nx = -Math.sin(roll) * Math.cos(pitch);
                double ny = Math.cos(roll) * Math.cos(pitch);
                double nz = Math.sin(pitch);
                double height = nx * (frame.tablet().x() - frame.pack().x())
                        + ny * (frame.tablet().y() - frame.pack().y())
                        + nz * (frame.tablet().z() - frame.pack().z());
                double foilBottom = CaffeineUseSequence.FOIL_BOTTOM_Y * CaffeineUseSequence.PACK_SCALE;
                if (ny < .85 || height > foilBottom - .008) {
                    throw new AssertionError("domes must face up; tablet must exit below the foil at frame " + i);
                }
            }
            if (progress >= CaffeineUseSequence.DROP_END && progress <= CaffeineUseSequence.SWALLOW_START) {
                if (distance(frame.tablet(), CaffeineUseSequence.palmSurface(frame.palm(), frame.palmRotation())) > .00001F
                        || Math.abs(distance(frame.tablet(), frame.palm()) - .018F) > .00001F) {
                    throw new AssertionError("the tablet must remain on the rotating palm until oral intake");
                }
                float nx = frame.tablet().x() - frame.palm().x();
                float ny = frame.tablet().y() - frame.palm().y();
                float nz = frame.tablet().z() - frame.palm().z();
                if (-nx * frame.palm().x() - ny * frame.palm().y() - nz * frame.palm().z() <= 0) {
                    throw new AssertionError("the tablet-bearing palm must face the camera");
                }
            }
            if (frame.swallow() < previous.swallow() || (frame.swallow() > 0 && frame.lift() != 1)
                    || (frame.returnHand() > 0 && frame.tabletVisible())
                    || frame.cellCollapse() < previous.cellCollapse()) {
                throw new AssertionError("swallow once, return an empty hand and keep the pressed cell collapsed");
            }
            if (progress >= CaffeineUseSequence.LIFT_START && progress <= CaffeineUseSequence.SWALLOW_END
                    && frame.tablet().z() < previous.tablet().z() - .0001F) {
                throw new AssertionError("tablet must approach the mouth continuously");
            }
            previous = frame;
        }
        var mouth = CaffeineUseSequence.at(CaffeineUseSequence.SWALLOW_END);
        if (distance(mouth.tablet(), new CaffeineUseSequence.Point(0, -.03F, -.17F)) > .00001F
                || mouth.swallow() != 1 || CaffeineUseSequence.at(1).lower() != 1) {
            throw new AssertionError("oral intake must finish at the mouth before lowering the hands");
        }
        float swallowSound = CaffeineUseSequence.SWALLOW_TICK / (float) MedicalBalance.CAFFEINE_USE_TICKS;
        if (CaffeineUseSequence.POP_TICK >= CaffeineUseSequence.SWALLOW_TICK
                || swallowSound < CaffeineUseSequence.SWALLOW_START
                || swallowSound >= CaffeineUseSequence.SWALLOW_END) {
            throw new AssertionError("foley must match tablet release and oral intake");
        }
        if (!CaffeineUseSequence.at(-1).equals(CaffeineUseSequence.at(0))
                || !CaffeineUseSequence.at(2).equals(CaffeineUseSequence.at(1))) {
            throw new AssertionError("partial-tick overshoot must clamp to the action endpoints");
        }
        System.out.println("Caffeine sequence passed: articulated motion, blister pressure, palm contact, single oral intake, empty-hand return and synchronized foley.");
    }

    private static float distance(CaffeineUseSequence.Point a, CaffeineUseSequence.Point b) {
        float x = a.x() - b.x(), y = a.y() - b.y(), z = a.z() - b.z();
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
