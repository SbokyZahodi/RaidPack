package com.example.examplemod.medical;

/** Pure trajectory and mechanism checks; never loads Minecraft or a renderer. */
public final class MedCocktailUseSequenceTest {
    public static void main(String[] args) {
        var previous = MedCocktailUseSequence.at(0);
        int injectionEntries = 0;
        boolean wasInside = false;
        for (int i = 0; i <= 1000; i++) {
            float progress = i / 1000.0F;
            var frame = MedCocktailUseSequence.at(progress);
            if (distance(frame.syringe(), previous.syringe()) > .015F
                    || distance(frame.needle(), previous.needle()) > .015F
                    || distance(frame.targetHand(), previous.targetHand()) > .015F
                    || distance(frame.workingHand(), previous.workingHand()) > .015F
                    || distance(frame.syringeRotation(), previous.syringeRotation()) > 2.0F) {
                throw new AssertionError("motion jumps at frame " + i);
            }
            if (distance(MedCocktailUseSequence.needleAt(frame.syringe(), frame.syringeRotation()), frame.needle()) > .00001F) {
                throw new AssertionError("visible needle must follow the actual model tip at frame " + i);
            }
            double targetRoll = Math.toRadians(frame.targetRotation().z());
            float cx = frame.contact().x() - frame.targetHand().x();
            float cy = frame.contact().y() - frame.targetHand().y();
            double surfaceX = Math.cos(targetRoll) * cx + Math.sin(targetRoll) * cy;
            if (Math.abs(surfaceX + .10) > .00001) {
                throw new AssertionError("contact must lie on the scaled arm surface, not its centerline");
            }
            double roll = Math.toRadians(frame.syringeRotation().z());
            float dx = frame.needle().x() - frame.contact().x();
            float dy = frame.needle().y() - frame.contact().y();
            double depth = -Math.cos(roll) * dx - Math.sin(roll) * dy;
            boolean inside = depth > 0;
            if (inside && !wasInside) injectionEntries++;
            wasInside = inside;
            if (progress < MedCocktailUseSequence.INSERT_START && inside) {
                throw new AssertionError("align before entering the wrist");
            }
            if (progress >= MedCocktailUseSequence.INSERT_END && progress <= MedCocktailUseSequence.WITHDRAW_START) {
                if (Math.abs(distance(frame.needle(), frame.contact()) - MedCocktailUseSequence.NEEDLE_DEPTH) > .00001F
                        || Math.abs(depth - MedCocktailUseSequence.NEEDLE_DEPTH) > .00001F) {
                    throw new AssertionError("needle must stay anchored at shallow depth while dosing");
                }
            }
            if (frame.dose() < previous.dose() || frame.dose() < 0 || frame.dose() > 1
                    || (frame.dose() > 0 && frame.insert() != 1)
                    || (frame.withdraw() > 0 && frame.dose() != 1)
                    || (frame.lower() > 0 && frame.withdraw() != 1)) {
                throw new AssertionError("insert once, press fully, extract, then lower the hands");
            }
            if (progress >= MedCocktailUseSequence.WITHDRAW_END && inside) {
                throw new AssertionError("needle must clear the wrist before hands lower");
            }
            if (!Float.isFinite(frame.syringe().x()) || !Float.isFinite(frame.targetHand().y())
                    || frame.targetHand().y() > -.40F || frame.workingHand().y() > -.07F) {
                throw new AssertionError("hands must remain below the crosshair at " + progress
                        + ": target=" + frame.targetHand() + ", working=" + frame.workingHand());
            }
            previous = frame;
        }
        if (injectionEntries != 1 || MedCocktailUseSequence.at(1).dose() != 1
                || MedCocktailUseSequence.at(1).lower() != 1) {
            throw new AssertionError("one complete application must contain exactly one injection");
        }
        if (!MedCocktailUseSequence.at(-1).equals(MedCocktailUseSequence.at(0))
                || !MedCocktailUseSequence.at(2).equals(MedCocktailUseSequence.at(1))) {
            throw new AssertionError("partial-tick overshoot must clamp to action endpoints");
        }
        System.out.println("Med cocktail passed: single injection, model-tip alignment, stable contact, monotonic dose, withdrawal before lowering and continuous motion; no game started.");
    }

    private static float distance(MedCocktailUseSequence.Point a, MedCocktailUseSequence.Point b) {
        float x = a.x() - b.x(), y = a.y() - b.y(), z = a.z() - b.z();
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
