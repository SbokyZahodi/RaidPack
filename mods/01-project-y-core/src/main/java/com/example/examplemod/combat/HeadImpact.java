package com.example.examplemod.combat;

/** Bounded concussion envelope. Repeated AP parts refresh, never accumulate duration. */
public final class HeadImpact {
    private float remaining;
    private float previous;
    private float duration;
    private float strength;

    public void hit(float trauma) {
        if (!Float.isFinite(trauma) || trauma <= 0) return;
        duration = 24 + 12 * CombatImpact.clamp(trauma);
        remaining = previous = duration;
        strength = Math.max(strength, 0.55F + 0.45F * CombatImpact.clamp(trauma));
    }
    public void tick() {
        previous = remaining;
        remaining = Math.max(0, remaining - 1);
        if (previous == 0) strength = 0;
    }
    public float amount(float partialTick) {
        if (duration <= 0) return 0;
        float t = (previous + (remaining - previous) * partialTick) / duration;
        t = CombatImpact.clamp(t);
        return strength * t * t * (3 - 2 * t);
    }
    public float age(float partialTick) {
        return duration - (previous + (remaining - previous) * partialTick);
    }
    public void reset() { remaining = previous = duration = strength = 0; }
}
