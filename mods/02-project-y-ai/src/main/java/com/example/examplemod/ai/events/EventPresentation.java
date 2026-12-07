package com.example.examplemod.ai.events;

/** Pure, game-tick based presentation math shared by rendering, audio and offline tests. */
public final class EventPresentation {
    public static final int CANOPY_COLLAPSE_TICKS = 72;
    private EventPresentation() { }
    public static float smooth(float value) {
        float t = Math.max(0, Math.min(1, value));
        return t * t * (3 - 2 * t);
    }
    public static float canopy(float landedAge) { return 1 - smooth(landedAge / CANOPY_COLLAPSE_TICKS); }
    public static float settle(float landedAge) {
        return landedAge < 0 ? 0 : (float) (-.045 * Math.exp(-landedAge / 5) * Math.sin(landedAge * .5));
    }
    public static float rotorEnvelope(float age) { return smooth(age / 28) * (1 - smooth((age - 125) / 155)); }
    public static float rotorOffset(float age) { return (age - 65) * 1.65F; }
}
