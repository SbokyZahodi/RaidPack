package com.example.examplemod.client.hudshader;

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
        System.out.println("Contamination HUD state passed: server scale, field contact without dose, easing, independent treatment, bounds and reset.");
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
                && state.intensity(ContaminationHudState.RADIATION, 1.0F) == 0.0F;
    }

    private static void near(float actual, float expected, String message) {
        require(Math.abs(actual - expected) < 0.00001F, message + ": " + actual);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
