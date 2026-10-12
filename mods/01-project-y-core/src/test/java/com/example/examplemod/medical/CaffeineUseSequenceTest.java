package com.example.examplemod.medical;

/** Offline trajectory checks; does not load or run Minecraft. */
public final class CaffeineUseSequenceTest {
    public static void main(String[] args) {
        if (CaffeineUseSequence.at(0.0F).tabletVisible()
                || CaffeineUseSequence.at(CaffeineUseSequence.TOSS_END).tabletVisible()) {
            throw new AssertionError("tablet must be hidden before release and after entering the mouth");
        }
        var caught = CaffeineUseSequence.at(CaffeineUseSequence.DROP_END);
        if (distance(caught.tablet(), caught.palm().offset(0.0F, 0.08F, 0.0F)) > 0.00001F) {
            throw new AssertionError("dropped tablet must land on the receiving palm");
        }
        var carried = CaffeineUseSequence.at(0.60F);
        if (distance(carried.tablet(), carried.palm().offset(0.0F, 0.08F, 0.0F)) > 0.00001F) {
            throw new AssertionError("tablet must stay on the palm as the hand rises");
        }
        if (carried.palm().y() <= caught.palm().y() || carried.pack().x() <= caught.pack().x()) {
            throw new AssertionError("palm must rise while the blister hand withdraws");
        }
        var mouth = CaffeineUseSequence.at(CaffeineUseSequence.TOSS_END);
        if (distance(mouth.tablet(), new CaffeineUseSequence.Point(0.0F, 0.04F, -0.13F)) > 0.00001F) {
            throw new AssertionError("toss must end at the mouth");
        }
        var before = CaffeineUseSequence.at(0.0F);
        for (int i = 1; i <= 1000; i++) {
            var frame = CaffeineUseSequence.at(i / 1000.0F);
            if (distance(before.pack(), frame.pack()) > 0.025F
                    || distance(before.palm(), frame.palm()) > 0.025F
                    || distance(before.tablet(), frame.tablet()) > 0.025F) {
                throw new AssertionError("trajectory jumps at frame " + i);
            }
            before = frame;
        }
        if (CaffeineUseSequence.POP_TICK >= CaffeineUseSequence.SWALLOW_TICK
                || CaffeineUseSequence.SWALLOW_TICK >= MedicalBalance.CAFFEINE_USE_TICKS) {
            throw new AssertionError("foley must follow the pop / swallow / finish order");
        }
        System.out.println("Caffeine sequence passed: palm contact, mouth arc, continuous motion, foley order.");
    }

    private static float distance(CaffeineUseSequence.Point a, CaffeineUseSequence.Point b) {
        float x = a.x() - b.x(), y = a.y() - b.y(), z = a.z() - b.z();
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
