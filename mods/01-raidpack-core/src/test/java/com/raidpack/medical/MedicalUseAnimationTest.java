package com.raidpack.medical;

/** Offline checks for tick-based medical animation transitions, inertia, and continuous arcs. */
public final class MedicalUseAnimationTest {
    public static void main(String[] args) {
        checkContinuousPassingVelocity();
        for (MedicalUseAnimation.Kind kind : MedicalUseAnimation.Kind.values()) {
            checkFullCycleAndCompletion(kind);
            checkEarlyCancellationAndReentry(kind);
            checkTurnInertia(kind);
        }
        System.out.println("MedicalUseAnimation passed: smooth arcs without step stops, seamless entry/cancel/re-entry, bounded critically damped spring lag.");
    }

    /** Ensure lifting-to-swallow transitions keep momentum instead of stopping to zero velocity. */
    private static void checkContinuousPassingVelocity() {
        var beforeLiftEnd = CaffeineUseSequence.at(CaffeineUseSequence.LIFT_END - .005F);
        var atLiftEnd = CaffeineUseSequence.at(CaffeineUseSequence.LIFT_END);
        var afterLiftEnd = CaffeineUseSequence.at(CaffeineUseSequence.LIFT_END + .005F);
        float dzBefore = atLiftEnd.palm().z() - beforeLiftEnd.palm().z();
        float dzAfter = afterLiftEnd.palm().z() - atLiftEnd.palm().z();
        if (dzBefore <= .002F || dzAfter <= .002F) {
            throw new AssertionError("tablets palm must pass smoothly through LIFT_END without stopping: dzBefore="
                    + dzBefore + ", dzAfter=" + dzAfter);
        }

        var medBefore = MedkitUseSequence.at(MedkitUseSequence.LIFT_END - .005F);
        var medAt = MedkitUseSequence.at(MedkitUseSequence.LIFT_END);
        var medAfter = MedkitUseSequence.at(MedkitUseSequence.LIFT_END + .005F);
        float mBefore = medAt.workingHand().z() - medBefore.workingHand().z();
        float mAfter = medAfter.workingHand().z() - medAt.workingHand().z();
        if (mBefore <= .002F || mAfter <= .002F) {
            throw new AssertionError("medkit hand must pass smoothly through LIFT_END without stopping: mBefore="
                    + mBefore + ", mAfter=" + mAfter);
        }
    }

    private static void checkFullCycleAndCompletion(MedicalUseAnimation.Kind kind) {
        int duration = switch (kind) {
            case TABLETS -> MedicalBalance.CAFFEINE_USE_TICKS;
            case MEDKIT -> MedicalBalance.MEDKIT_USE_TICKS;
            case MEDCOCKTAIL -> MedicalBalance.MED_COCKTAIL_USE_TICKS;
        };
        MedicalUseAnimation anim = new MedicalUseAnimation(kind);
        if (anim.ownsHands()) {
            throw new AssertionError(kind + " must start idle");
        }
        MedicalUseAnimation.Frame prev = anim.sample(0.0F);
        for (int tick = 1; tick <= duration; tick++) {
            anim.tick(true, tick, duration, 0.0F, 0.0F);
            if (!anim.ownsHands()) {
                throw new AssertionError(kind + " must own hands while using");
            }
            for (int sub = 1; sub <= 4; sub++) {
                MedicalUseAnimation.Frame cur = anim.sample(sub / 4.0F);
                checkFrameBounds(kind, cur);
                if (dist(prev.itemPos(), cur.itemPos()) > .16F) {
                    throw new AssertionError(kind + " item jumped at tick " + tick + "." + sub);
                }
                prev = cur;
            }
        }
        // Normal completion: stop using after full cycle; should smoothly exit within FINISH_TICKS + 2.
        for (int tick = 0; tick < 8; tick++) {
            anim.tick(false, 0, duration, 0.0F, 0.0F);
            MedicalUseAnimation.Frame cur = anim.sample(0.5F);
            checkFrameBounds(kind, cur);
            if (!anim.ownsHands()) {
                break;
            }
        }
        if (anim.ownsHands()) {
            throw new AssertionError(kind + " must release hands cleanly after completion");
        }
    }

    private static void checkEarlyCancellationAndReentry(MedicalUseAnimation.Kind kind) {
        int duration = 40;
        MedicalUseAnimation anim = new MedicalUseAnimation(kind);
        for (int tick = 1; tick <= 18; tick++) {
            anim.tick(true, tick, duration, 1.5F, -0.5F);
        }
        MedicalUseAnimation.Frame atCancel = anim.sample(1.0F);
        // Cancel mid-action: first sub-frame of return must match the pose at cancellation.
        anim.tick(false, 0, duration, 0.0F, 0.0F);
        if (!anim.isReturning()) {
            throw new AssertionError(kind + " must enter RETURNING on early cancel");
        }
        MedicalUseAnimation.Frame returnStart = anim.sample(0.0F);
        if (dist(atCancel.itemPos(), returnStart.itemPos()) > .001F
                || dist(atCancel.leadHandPos(), returnStart.leadHandPos()) > .001F
                || dist(atCancel.freeHandPos(), returnStart.freeHandPos()) > .001F) {
            throw new AssertionError(kind + " pose jumped on early cancel: "
                    + dist(atCancel.itemPos(), returnStart.itemPos()));
        }

        // Advance two ticks into return, then rapidly re-enter use: must remain continuous.
        anim.tick(false, 0, duration, 0.0F, 0.0F);
        MedicalUseAnimation.Frame beforeReentry = anim.sample(1.0F);
        anim.tick(true, 1, duration, 0.0F, 0.0F);
        MedicalUseAnimation.Frame atReentry = anim.sample(0.0F);
        if (dist(beforeReentry.itemPos(), atReentry.itemPos()) > .002F
                || dist(beforeReentry.freeHandPos(), atReentry.freeHandPos()) > .002F) {
            throw new AssertionError(kind + " jumped on rapid re-entry from return");
        }

        // Cancel again and let it settle all the way back to IDLE.
        for (int i = 0; i < 12; i++) {
            anim.tick(false, 0, duration, 0.0F, 0.0F);
            checkFrameBounds(kind, anim.sample(0.5F));
        }
        if (anim.ownsHands()) {
            throw new AssertionError(kind + " failed to settle back to IDLE after cancel");
        }
    }

    private static void checkTurnInertia(MedicalUseAnimation.Kind kind) {
        MedicalUseAnimation anim = new MedicalUseAnimation(kind);
        // Sharp turn followed by immediate stop: bounded lag, smooth decay without wobble.
        for (int i = 1; i <= 5; i++) {
            anim.tick(true, i, 40, 25.0F, -15.0F);
        }
        MedicalUseAnimation.Lag peak = anim.lag(1.0F);
        if (Math.abs(peak.yaw()) < .2F || Math.abs(peak.yaw()) > 5.0F
                || Math.abs(peak.x()) > .05F || !Float.isFinite(peak.pitch())) {
            throw new AssertionError(kind + " turn lag out of bounds: " + peak);
        }
        for (int i = 6; i <= 25; i++) {
            anim.tick(true, i, 40, 0.0F, 0.0F);
        }
        MedicalUseAnimation.Lag settled = anim.lag(1.0F);
        if (Math.abs(settled.yaw()) > .05F || Math.abs(settled.pitch()) > .05F) {
            throw new AssertionError(kind + " turn lag failed to settle after stop: " + settled);
        }
    }

    private static void checkFrameBounds(MedicalUseAnimation.Kind kind, MedicalUseAnimation.Frame f) {
        if (!Float.isFinite(f.itemPos().x()) || !Float.isFinite(f.itemRot().y())
                || !Float.isFinite(f.freeHandPos().y()) || !Float.isFinite(f.leadHandPos().z())
                || f.itemScale() <= 0.0F || f.aux() < -0.0001F || f.aux() > 1.0001F
                || f.tabletScale() < -0.0001F || f.tabletScale() > 1.0001F) {
            throw new AssertionError(kind + " produced invalid frame: " + f);
        }
    }

    private static float dist(MedicalUseAnimation.Vec a, MedicalUseAnimation.Vec b) {
        float dx = a.x() - b.x(), dy = a.y() - b.y(), dz = a.z() - b.z();
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
