package com.raidpack.client.hudshader;

/** Offline lifecycle checks for network-fed presentation, without a game or graphics context. */
public final class ContaminationHudStateTest {
    public static void main(String[] args) {
        ContaminationHudState state = new ContaminationHudState();
        for (int i = 0; i < 40; i++) state.tick(0, 0, 0);
        require(allZero(state), "Clean players must have no contamination visuals");
        state.tick(1000, 500, 250);
        require(state.intensity(ContaminationHudState.BIO, 0.0F) == 0.0F,
                "Incoming snapshots must interpolate from the previous frame");
        require(state.intensity(ContaminationHudState.BIO, 0.5F) > 0.0F
                        && state.intensity(ContaminationHudState.BIO, 1.0F) < 0.1F,
                "A sudden full dose must ease in without an instant full-screen change");
        for (int i = 0; i < 22; i++) state.tick(1000, 500, 250);
        near(state.intensity(ContaminationHudState.BIO, 1.0F), 1.0F, "Maximum server bio level");
        near(state.intensity(ContaminationHudState.THERMAL, 1.0F), 0.5F, "Half server thermal level");
        near(state.intensity(ContaminationHudState.RADIATION, 1.0F), 0.25F, "Quarter server radiation level");
        state.tick(0, 500, 250);
        require(state.intensity(ContaminationHudState.BIO, 1.0F) > 0.8F,
                "Treatment must fade the visual rather than cut it off");
        for (int i = 0; i < 13; i++) state.tick(0, 500, 250);
        near(state.intensity(ContaminationHudState.BIO, 1.0F), 0.0F, "Bio clears within 0.6 seconds");
        near(state.intensity(ContaminationHudState.THERMAL, 1.0F), 0.5F, "Clearing bio must preserve thermal");
        near(state.intensity(ContaminationHudState.RADIATION, 1.0F), 0.25F, "Clearing bio must preserve radiation");
        for (int i = 0; i < 22; i++) state.tick(-50, 2000, Integer.MAX_VALUE);
        near(state.intensity(ContaminationHudState.BIO, 1.0F), 0.0F, "Invalid negative dose");
        near(state.intensity(ContaminationHudState.THERMAL, 1.0F), 1.0F, "Dose above server maximum");
        near(state.intensity(ContaminationHudState.RADIATION, 1.0F), 1.0F, "Overflowing dose");
        for (int i = 0; i < 14; i++) state.tick(0, 0, 0);
        require(allZero(state), "Zero snapshot must finish fading and allow the render pass to stop");
        state.tick(1000, 1000, 1000);
        state.reset();
        require(allZero(state) && state.intensity(ContaminationHudState.BIO, 0.0F) == 0.0F
                        && state.time(0.0F) == 0.0F,
                "Logout/world changes must clear both interpolation history and animation clock");
        state.tick(0, 0, 0);
        near(state.time(0.0F), 0.05F, "Animation uses ticks rather than world day time");
        contactWithoutDose();
        psiSicknessAndSpasms();
        System.out.println("Contamination HUD state passed: server scale, field contact vs internal dose, psi, toxicity, heartbeat, spasms, easing, bounds and reset.");
    }

    private static void psiSicknessAndSpasms() {
        ContaminationHudState state = new ContaminationHudState();
        // Field contact with zero accumulated dose must NOT trigger internal sickness or heartbeat.
        for (int i = 0; i < 16; i++) {
            state.tick(0, 0, 0, 0, 0, true, false, false, true);
        }
        require(state.intensity(ContaminationHudState.BIO, 1.0F) >= 0.6F
                        && state.intensity(ContaminationHudState.PSI, 1.0F) >= 0.6F,
                "Contact in bio and psi fields must show environmental visuals without dose");
        near(state.dose(ContaminationHudState.BIO, 1.0F), 0.0F, "Contact alone must not inflate internal bio dose");
        near(state.dose(ContaminationHudState.PSI, 1.0F), 0.0F, "Contact alone must not inflate internal psi dose");
        near(state.sickness(1.0F), 0.0F, "Protected contact without dose must not cause bodily sickness");
        near(state.heartbeatPulse(1.0F, state.sickness(1.0F)), 0.0F, "No heartbeat pulse at zero sickness");

        // Severe accumulated PSI must drive internal sickness and periodic lub-dub heartbeat.
        state.reset();
        float maxPulse = 0.0F;
        for (int i = 0; i < 30; i++) {
            state.tick(0, 0, 0, 800, 0, false, false, false, false);
            float sick = state.sickness(1.0F);
            maxPulse = Math.max(maxPulse, state.heartbeatPulse(1.0F, sick));
        }
        near(state.intensity(ContaminationHudState.PSI, 1.0F), 0.8F, "High PSI server level");
        near(state.dose(ContaminationHudState.PSI, 1.0F), 0.8F, "High PSI internal dose");
        require(state.sickness(1.0F) > 0.75F, "Severe internal dose must drive high physiological sickness");
        require(maxPulse > 0.5F, "Severe sickness must produce a strong heartbeat pulse");
        near(state.sickness(1.0F, 1.0F, 1.0F, 1.0F, 0.0F), 0.0F,
                "Disabling the active channel in config must mute its sickness contribution");

        // High toxicity alone should produce visible distress; low toxicity stays silent.
        state.reset();
        for (int i = 0; i < 20; i++) state.tick(0, 0, 0, 0, 120, false, false, false, false);
        near(state.toxicity(1.0F), 0.0F, "Toxicity below penalty threshold must stay zero");
        for (int i = 0; i < 24; i++) state.tick(0, 0, 0, 0, 850, false, false, false, false);
        require(state.toxicity(1.0F) > 0.65F && state.sickness(1.0F) > 0.45F,
                "Dangerous toxicity must produce visible nausea and distress");

        // Cough and groan spasms rise, peak, decay cleanly, and reset completely.
        state.reset();
        state.triggerSpasm(true, 0.9F);
        float maxSpasm = 0.0F;
        for (int i = 0; i < 20; i++) {
            state.tick(0, 0, 0);
            maxSpasm = Math.max(maxSpasm, state.spasm(1.0F));
        }
        require(maxSpasm > 0.65F, "Cough spasm must produce a clear visual pulse");
        near(state.spasm(1.0F), 0.0F, "Cough spasm must decay cleanly to zero");
        state.triggerSpasm(false, 0.8F);
        state.tick(0, 0, 0);
        state.reset();
        near(state.spasm(1.0F), 0.0F, "Reset must clear active symptom spasms");
    }

    private static void contactWithoutDose() {
        ContaminationHudState state = new ContaminationHudState();
        for (int i = 0; i < 16; i++) state.tick(0, 0, 0, true, false, false);
        require(state.intensity(ContaminationHudState.BIO, 1.0F) >= 0.6F,
                "Standing in a bio field must be visibly green even with zero accumulated dose");
        near(state.intensity(ContaminationHudState.THERMAL, 1.0F), 0.0F, "Bio contact must not create heat");
        near(state.intensity(ContaminationHudState.RADIATION, 1.0F), 0.0F, "Bio contact must not create radiation");
        for (int i = 0; i < 22; i++) state.tick(1000, 0, 250, true, true, true);
        near(state.intensity(ContaminationHudState.BIO, 1.0F), 1.0F, "High dose must override the contact baseline");
        require(state.intensity(ContaminationHudState.THERMAL, 1.0F) >= 0.6F
                        && state.intensity(ContaminationHudState.RADIATION, 1.0F) >= 0.6F,
                "Thermal and radiation field contact must also show without waiting for a high dose");
        for (int i = 0; i < 14; i++) state.tick(1000, 0, 250, false, false, false);
        near(state.intensity(ContaminationHudState.THERMAL, 1.0F), 0.0F, "Leaving a field with no dose must clear its visual");
        near(state.intensity(ContaminationHudState.BIO, 1.0F), 1.0F, "Leaving a field must preserve accumulated bio");
        near(state.intensity(ContaminationHudState.RADIATION, 1.0F), 0.25F, "Leaving a field must retain only its actual radiation dose");
        for (int i = 0; i < 14; i++) state.tick(0, 0, 0);
        require(allZero(state), "No contact and no dose must stop all visuals");
    }

    private static boolean allZero(ContaminationHudState state) {
        return state.intensity(ContaminationHudState.BIO, 1.0F) == 0.0F
                && state.intensity(ContaminationHudState.THERMAL, 1.0F) == 0.0F
                && state.intensity(ContaminationHudState.RADIATION, 1.0F) == 0.0F
                && state.intensity(ContaminationHudState.PSI, 1.0F) == 0.0F
                && state.sickness(1.0F) == 0.0F;
    }

    private static void near(float actual, float expected, String message) {
        require(Math.abs(actual - expected) < 0.00001F, message + ": " + actual);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
