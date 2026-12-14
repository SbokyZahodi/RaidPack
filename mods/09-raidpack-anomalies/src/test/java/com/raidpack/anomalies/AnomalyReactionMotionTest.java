package com.raidpack.anomalies;

import com.raidpack.anomalies.AnomalyReactionMotion.Cue;
import com.raidpack.anomalies.AnomalyReactionMotion.Frame;
import com.raidpack.anomalies.AnomalyReactionMotion.Kind;
import com.raidpack.anomalies.AnomalyReactionMotion.State;

/**
 * Non-game kinematic checks for all 5 anomaly hit reactions: continuity across ticks,
 * finite bounded poses, single-fire cues, live airborne fall hold + landing transition,
 * velocity-preserving re-triggers, and clean reset on death.
 */
public final class AnomalyReactionMotionTest {
    public static void main(String[] args) {
        verifyTimedReaction(Kind.ELECTRA, true, false, false);
        verifyTimedReaction(Kind.ZHARKA, false, true, false);
        verifyTimedReaction(Kind.KISSEL, false, false, true);
        verifyAirborneReaction(Kind.TRAMPOLINE, false);
        verifyAirborneReaction(Kind.CAROUSEL, true);
        verifyRetriggerAndReset();
        System.out.println("Anomaly reaction motion: all 5 reactions, spring continuity, airborne landing, cues, and reset passed.");
    }

    private static void verifyTimedReaction(Kind kind, boolean expectArcs, boolean expectFire, boolean expectAcid) {
        State state = new State();
        state.trigger(kind, AnomalyReactionMotion.PHASE_HIT);
        require(state.isActive(), kind + " must become active immediately after trigger");

        float maxArc = 0, maxFire = 0, maxAcid = 0;
        int slapCues = 0, flingCues = 0;
        Frame prev = state.sample(0.0F);

        for (int tick = 0; tick < kind.baseDurationTicks() + 30; tick++) {
            Cue cue = state.tick(true, 0.0D, true);
            if (cue == Cue.ZHARKA_SLAP_RIGHT_CHEST || cue == Cue.ZHARKA_SLAP_LEFT_ARM || cue == Cue.ZHARKA_SLAP_THIGHS) {
                slapCues++;
            }
            if (cue == Cue.KISSEL_FLING_LEFT || cue == Cue.KISSEL_FLING_RIGHT || cue == Cue.KISSEL_FLING_BOTH) {
                flingCues++;
            }
            Frame mid = state.sample(0.5F);
            Frame end = state.sample(1.0F);
            requireFinite(mid, kind + " mid@" + tick);
            requireFinite(end, kind + " end@" + tick);
            require(Math.abs(end.body().bodyPitch() - prev.body().bodyPitch()) < 0.45F,
                    kind + " abrupt bodyPitch jump at tick " + tick);
            require(Math.abs(end.body().rightArm().pitch() - prev.body().rightArm().pitch()) < 0.85F,
                    kind + " abrupt rightArm jump at tick " + tick);
            maxArc = Math.max(maxArc, end.vfx().arcIntensity());
            maxFire = Math.max(maxFire, Math.max(end.vfx().fireChest(), end.vfx().fireRightShoulder()));
            maxAcid = Math.max(maxAcid, Math.max(end.vfx().acidRightArm(), end.vfx().acidLeftArm()));
            prev = end;
        }

        require(!state.isActive(), kind + " must settle cleanly back to inactive");
        require(expectArcs == (maxArc > 0.5F), kind + " arc VFX expectation mismatch: " + maxArc);
        require(expectFire == (maxFire > 0.5F), kind + " fire VFX expectation mismatch: " + maxFire);
        require(expectAcid == (maxAcid > 0.5F), kind + " acid VFX expectation mismatch: " + maxAcid);
        if (kind == Kind.ZHARKA) {
            require(slapCues == 6, "Zharka must fire 6 single-shot slap cues, got " + slapCues);
        }
        if (kind == Kind.KISSEL) {
            require(flingCues == 5, "Kissel must fire 5 single-shot fling cues, got " + flingCues);
        }
    }

    private static void verifyAirborneReaction(Kind kind, boolean hasCapturePhase) {
        State state = new State();
        state.trigger(kind, hasCapturePhase ? AnomalyReactionMotion.PHASE_CAPTURE : AnomalyReactionMotion.PHASE_HIT);

        if (hasCapturePhase) {
            float maxSpin = 0.0F;
            for (int tick = 0; tick < 32; tick++) {
                state.tick(false, 0.12D, true);
                maxSpin = Math.max(maxSpin, state.sample(1.0F).camera().spinYawDeg());
            }
            require(maxSpin > 360.0F, "Carousel capture must spin the player through at least a full 360° revolution, got " + maxSpin);
            state.trigger(kind, AnomalyReactionMotion.PHASE_DISCHARGE);
        }

        // Ascend for 8 ticks
        for (int tick = 0; tick < 8; tick++) {
            state.tick(false, 0.65D - tick * 0.08D, true);
        }
        // Fall downward for 20 ticks: verify arms stay outstretched forward-down while falling!
        float fallingArmPitch = 0.0F;
        float fallingArmBend = 0.0F;
        for (int tick = 0; tick < 20; tick++) {
            state.tick(false, -0.45D, true);
            Frame f = state.sample(1.0F);
            requireFinite(f, kind + " falling@" + tick);
            fallingArmPitch = f.body().rightArm().pitch();
            fallingArmBend = f.body().rightArm().bend();
        }
        require(!state.hasLanded(), kind + " must stay in fall pose while still airborne");
        require(fallingArmPitch < -0.80F, kind + " falling arms must reach forward, got " + fallingArmPitch);
        require(fallingArmBend > -0.55F && fallingArmBend < -0.10F,
                kind + " falling elbows should be outstretched with slight flex, got " + fallingArmBend);

        // Touchdown on ground -> must emit LANDING_DUST once and transition to landing recovery
        Cue landingCue = state.tick(true, 0.0D, true);
        require(landingCue == Cue.LANDING_DUST, kind + " touchdown must emit LANDING_DUST cue");
        require(state.hasLanded(), kind + " must mark landed on touchdown");

        // Complete landing recovery (and verify Carousel spin never unwinds backward during fade-out!)
        float prevSpin = state.sample(1.0F).camera().spinYawDeg();
        for (int tick = 0; tick < 40; tick++) {
            Cue c = state.tick(true, 0.0D, true);
            require(c == Cue.NONE, kind + " must not duplicate landing cue");
            if (hasCapturePhase) {
                float curSpin = state.sample(1.0F).camera().spinYawDeg();
                require(curSpin >= prevSpin - 1.5F,
                        "Carousel spin unwound backward during fade-out: " + prevSpin + " -> " + curSpin);
                prevSpin = curSpin;
            }
        }
        require(!state.isActive(), kind + " must finish cleanly after landing");
    }

    private static void verifyRetriggerAndReset() {
        State state = new State();
        state.trigger(Kind.ELECTRA, AnomalyReactionMotion.PHASE_HIT);
        for (int i = 0; i < 12; i++) {
            state.tick(true, 0.0D, true);
        }
        Frame before = state.sample(1.0F);
        // Re-trigger mid-motion: must preserve position without snapping
        state.trigger(Kind.ZHARKA, AnomalyReactionMotion.PHASE_HIT);
        Frame after = state.sample(0.0F);
        require(Math.abs(after.body().bodyPitch() - before.body().bodyPitch()) < 0.15F,
                "Re-trigger must preserve continuous bodyPitch");

        // Death immediately clears state
        state.tick(true, 0.0D, false);
        require(!state.isActive(), "Death must immediately clear active reaction state");
    }

    private static void requireFinite(Frame f, String label) {
        require(Float.isFinite(f.body().weight()) && f.body().weight() >= 0.0F && f.body().weight() <= 1.0F,
                label + " invalid weight");
        require(Float.isFinite(f.body().bodyPitch()) && Float.isFinite(f.body().rightArm().pitch())
                        && Float.isFinite(f.body().leftArm().bend()) && Float.isFinite(f.rightHand().y())
                        && Float.isFinite(f.camera().pitchDeg()),
                label + " non-finite pose value");
        if (f.rightHand().y() > -0.92F) {
            require(f.rightHand().rxDeg() < -25.0F && f.rightHand().z() <= -0.45F,
                    label + " right first-person arm must point forward from shoulder (rx="
                            + f.rightHand().rxDeg() + ", z=" + f.rightHand().z() + ")");
        }
        if (f.leftHand().y() > -0.92F) {
            require(f.leftHand().rxDeg() < -25.0F && f.leftHand().z() <= -0.45F,
                    label + " left first-person arm must point forward from shoulder (rx="
                            + f.leftHand().rxDeg() + ", z=" + f.leftHand().z() + ")");
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
