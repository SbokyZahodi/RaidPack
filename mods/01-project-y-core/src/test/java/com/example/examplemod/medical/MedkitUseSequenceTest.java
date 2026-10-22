package com.example.examplemod.medical;

/** Offline choreography invariants; never starts Minecraft or a renderer. */
public final class MedkitUseSequenceTest {
    public static void main(String[] args) {
        checkPacingAndCues();
        if (MedkitUseSequence.at(0).tabletVisible() || MedkitUseSequence.at(1).tabletVisible()) {
            throw new AssertionError("tablet must be hidden before extraction and after swallowing");
        }
        if (MedkitUseSequence.at(.33F).open() != 1 || MedkitUseSequence.at(.33F).extract() != 0) {
            throw new AssertionError("case must be fully open before extraction");
        }
        if (MedkitUseSequence.at(MedkitUseSequence.SWALLOW_START).lift() != 1
                || MedkitUseSequence.at(MedkitUseSequence.SWALLOW_START).swallow() != 0
                || MedkitUseSequence.at(.92F).open() != 0) {
            throw new AssertionError("raise the hand before swallowing, and close the lid before lowering");
        }
        var previous = MedkitUseSequence.at(0);
        for (int i = 1; i <= 1000; i++) {
            var frame = MedkitUseSequence.at(i / 1000.0F);
            if (distance(previous.kit(), frame.kit()) > .015F
                    || distance(previous.workingHand(), frame.workingHand()) > .015F
                    || Math.abs(previous.open() - frame.open()) > .025F
                    || distance(previous.kitRotation(), frame.kitRotation()) > 1.5F
                    || distance(previous.handRotation(), frame.handRotation()) > 2.0F
                    || distance(previous.tablet(), frame.tablet()) > .015F
                    || Math.abs(previous.tabletScale() - frame.tabletScale()) > .05F) {
                throw new AssertionError("motion jumps at frame " + i);
            }
            if (!Float.isFinite(frame.kitRotation().x()) || !Float.isFinite(frame.handRotation().z())
                    || frame.open() < 0 || frame.open() > 1
                    || frame.tabletScale() < 0 || frame.tabletScale() > 1) {
                throw new AssertionError("invalid articulated pose at frame " + i);
            }
            if (frame.tabletVisible() && frame.open() < .9F) {
                throw new AssertionError("tablet must clear the closing lid at frame " + i);
            }
            if (frame.kit().y() > -.20F
                    || (i / 1000.0F <= MedkitUseSequence.LIFT_START && frame.workingHand().y() > -.20F)) {
                throw new AssertionError("case must stay low; the free hand rises only for oral intake");
            }
            if (frame.supportHand().y() > frame.kit().y() - .04F
                    || frame.supportHand().x() < frame.kit().x() + .18F) {
                throw new AssertionError("supporting fist must stay below the side of the tray at frame " + i);
            }
            if (i / 1000.0F >= MedkitUseSequence.EXTRACT_END && i / 1000.0F <= MedkitUseSequence.SWALLOW_START) {
                if (Math.abs(distance(frame.tablet(), frame.workingHand()) - .018F) > .0001F) {
                    throw new AssertionError("tablet must rest on the moving palm before swallowing");
                }
                float nx = frame.tablet().x() - frame.workingHand().x();
                float ny = frame.tablet().y() - frame.workingHand().y();
                float nz = frame.tablet().z() - frame.workingHand().z();
                if (-nx * frame.workingHand().x() - ny * frame.workingHand().y() - nz * frame.workingHand().z() <= 0) {
                    throw new AssertionError("the tablet-bearing palm must face the camera");
                }
            }
            if (frame.swallow() < previous.swallow() || (frame.swallow() > 0 && frame.lift() != 1)
                    || (frame.returnHand() > 0 && frame.tabletVisible())) {
                throw new AssertionError("swallow once after raising the hand, then return with an empty palm");
            }
            if (i / 1000.0F >= MedkitUseSequence.LIFT_START && i / 1000.0F <= MedkitUseSequence.SWALLOW_END
                    && frame.tablet().z() < previous.tablet().z() - .0001F) {
                throw new AssertionError("the tablet must approach the mouth continuously");
            }
            previous = frame;
        }
        var swallowed = MedkitUseSequence.at(MedkitUseSequence.SWALLOW_END);
        if (swallowed.swallow() != 1 || swallowed.tabletVisible()
                || distance(swallowed.tablet(), new MedkitUseSequence.Point(0, -.03F, -.17F)) > .001F
                || !MedkitUseSequence.at(MedkitUseSequence.TAKE_AT).tabletVisible()
                || MedkitUseSequence.at(MedkitUseSequence.SWALLOW_AT).swallow() <= 0) {
            throw new AssertionError("oral intake and its foley must finish at the mouth");
        }
        System.out.println("Medkit sequence passed: case clearance, continuous motion, tablet on a visible palm, hand-to-mouth trajectory, single swallow, empty-hand return and foley timing.");
    }

    private static void checkPacingAndCues() {
        int duration = MedicalBalance.MEDKIT_USE_TICKS;
        if (MedkitUseSequence.LIFT_START != MedkitUseSequence.EXTRACT_END
                || MedkitUseSequence.SWALLOW_START != MedkitUseSequence.LIFT_END) {
            throw new AssertionError("extraction, hand-to-mouth motion and swallowing must have no inspection pause");
        }
        float liftSeconds = (MedkitUseSequence.LIFT_END - MedkitUseSequence.LIFT_START) * duration / 20.0F;
        float swallowSeconds = (MedkitUseSequence.SWALLOW_END - MedkitUseSequence.SWALLOW_START) * duration / 20.0F;
        if (liftSeconds < .3F || liftSeconds > .55F || swallowSeconds < .2F || swallowSeconds > .35F) {
            throw new AssertionError("oral intake must be readable without lingering over the tablet");
        }
        int cues = 0;
        for (int tick = 0; tick <= duration; tick++) {
            var cue = MedkitUseSequence.cueAt(tick, duration);
            if (cue == null) continue;
            if (cue.ordinal() != cues++) {
                throw new AssertionError("open, take, swallow and close must sound exactly once in order");
            }
            var pose = MedkitUseSequence.at(tick / (float) duration);
            boolean inPhase = switch (cue) {
                case OPEN -> pose.open() > 0 && pose.open() < .5F;
                case TAKE -> pose.tabletVisible() && pose.extract() > 0 && pose.extract() < 1;
                case SWALLOW -> pose.lift() == 1 && pose.swallow() > .5F && pose.returnHand() == 0;
                case CLOSE -> pose.close() > .9F && pose.lower() == 0;
            };
            if (!inPhase) throw new AssertionError("sound cue outside its visible action: " + cue);
        }
        if (cues != 4) throw new AssertionError("each medkit application needs four distinct sound cues");
    }

    private static float distance(MedkitUseSequence.Point a, MedkitUseSequence.Point b) {
        float x = a.x() - b.x(), y = a.y() - b.y(), z = a.z() - b.z();
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
