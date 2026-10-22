package com.example.examplemod.content.watch;

/** Fixed-tick, critically damped wrist inspection. Sampling never advances the scene. */
public final class WatchInspectMotion {
    private float previous, position, velocity;

    public void tick(boolean looking) {
        previous = position;
        float target = looking ? 1 : 0;
        // Analytical critically damped spring, retaining velocity on release/re-press.
        float omega = .62F;
        float displacement = position - target;
        float impulse = velocity + omega * displacement;
        float decay = (float) Math.exp(-omega);
        position = target + (displacement + impulse) * decay;
        velocity = (velocity - omega * impulse) * decay;
        position = clamp(position);
        if (Math.abs(position - target) < .001F && Math.abs(velocity) < .001F) {
            position = target;
            velocity = 0;
        }
    }

    public Frame sample(float partial) {
        float amount = previous + (position - previous) * clamp(partial);
        return new Frame(amount, ease(amount / .48F), ease((amount - .48F) / .52F));
    }

    public boolean isActive() { return position > 0 || previous > 0; }

    public void reset() { previous = position = velocity = 0; }

    private static float clamp(float value) { return Math.max(0, Math.min(1, value)); }
    private static float ease(float value) {
        float t = clamp(value);
        return t * t * (3 - 2 * t);
    }

    /** Lower the native item/arms completely before bringing a second left arm into view. */
    public record Frame(float amount, float lowered, float wrist) { }
}
