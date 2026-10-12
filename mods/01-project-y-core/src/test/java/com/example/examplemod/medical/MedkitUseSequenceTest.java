package com.example.examplemod.medical;

/** Offline choreography invariants; never starts Minecraft or a renderer. */
public final class MedkitUseSequenceTest {
    public static void main(String[] args) {
        if (MedkitUseSequence.at(0).dressingVisible() || MedkitUseSequence.at(1).dressingVisible()) {
            throw new AssertionError("dressing must be hidden before extraction and after closing");
        }
        if (MedkitUseSequence.at(.33F).open() != 1 || MedkitUseSequence.at(.33F).extract() != 0) {
            throw new AssertionError("case must be fully open before extraction");
        }
        if (MedkitUseSequence.at(.80F).press() != 0 || MedkitUseSequence.at(.91F).open() != 0) {
            throw new AssertionError("compressions must finish before closing, and lid close before lowering");
        }
        for (float progress : new float[]{.55F, .60F, .65F, .67F, .72F, .78F}) {
            var frame = MedkitUseSequence.at(progress);
            var wrist = frame.kit().offset(-.14F, .16F, .10F);
            if (distance(wrist, frame.workingHand()) > .031F) {
                throw new AssertionError("dressing lost wrist contact at " + progress);
            }
        }
        var previous = MedkitUseSequence.at(0);
        for (int i = 1; i <= 1000; i++) {
            var frame = MedkitUseSequence.at(i / 1000.0F);
            if (distance(previous.kit(), frame.kit()) > .015F
                    || distance(previous.workingHand(), frame.workingHand()) > .015F
                    || Math.abs(previous.open() - frame.open()) > .025F) {
                throw new AssertionError("motion jumps at frame " + i);
            }
            if (frame.kit().y() > -.20F || frame.workingHand().y() > -.20F) {
                throw new AssertionError("treatment must stay below the crosshair");
            }
            previous = frame;
        }
        if (MedkitUseSequence.at(.60F).press() < .99F
                || MedkitUseSequence.at(.72F).press() < .99F
                || MedkitUseSequence.at(.66F).press() != 0) {
            throw new AssertionError("two compressions must have a clear pause between them");
        }
        System.out.println("Medkit sequence passed: open/extract/close order, wrist contact, continuous motion, two compressions.");
    }

    private static float distance(MedkitUseSequence.Point a, MedkitUseSequence.Point b) {
        float x = a.x() - b.x(), y = a.y() - b.y(), z = a.z() - b.z();
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
