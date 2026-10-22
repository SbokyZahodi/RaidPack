package com.example.examplemod.content;

/** Tick state shared by first/third person. No render callbacks advance the animation clock. */
public final class SledgehammerAnimation {
    public record Frame(float progress, float lowered, float gait, float yawLag, float pitchLag) { }
    private final Spring lowered = new Spring(.40F), gait = new Spring(.48F);
    private final Spring yaw = new Spring(.45F), pitch = new Spring(.45F);
    private float age = SledgehammerMotion.STRIKE_TICKS, previousAge = age;
    private boolean wasSwinging;
    private int previousSwingTick;

    public void tick(boolean held, boolean lower, float walkingSpeed, float yawDelta, float pitchDelta,
                     boolean swinging, int swingTick) {
        previousAge = age;
        age = Math.min(SledgehammerMotion.STRIKE_TICKS, age + 1);
        boolean requested = swinging && (!wasSwinging || swingTick < previousSwingTick);
        // Repeated vanilla mining swings cannot rewind the hammer halfway through its downstroke.
        if (held && requested && previousAge >= SledgehammerMotion.STRIKE_TICKS) age = previousAge = 0;
        wasSwinging = swinging;
        previousSwingTick = swingTick;
        lowered.tick(lower ? 1 : 0);
        gait.tick(clamp(walkingSpeed * 3, 0, 1));
        yaw.tick(clamp(yawDelta, -12, 12));
        pitch.tick(clamp(pitchDelta, -10, 10));
    }

    public Frame sample(float partial) {
        float t = clamp(partial, 0, 1);
        return new Frame((previousAge + (age - previousAge) * t) / SledgehammerMotion.STRIKE_TICKS,
                lowered.sample(t), gait.sample(t), yaw.sample(t), pitch.sample(t));
    }

    /** Exact critically damped response per tick; reversals retain velocity instead of snapping. */
    private static final class Spring {
        private final float frequency;
        private float value, velocity, previous, previousVelocity, target;
        private Spring(float frequency) { this.frequency = frequency; }
        private void tick(float target) {
            previous = value;
            previousVelocity = velocity;
            this.target = target;
            float displacement = value - target, impulse = velocity + frequency * displacement;
            float decay = (float) Math.exp(-frequency);
            value = target + (displacement + impulse) * decay;
            velocity = (velocity - frequency * impulse) * decay;
        }
        private float sample(float t) {
            float displacement = previous - target, impulse = previousVelocity + frequency * displacement;
            return target + (displacement + impulse * t) * (float) Math.exp(-frequency * t);
        }
    }

    private static float clamp(float value, float min, float max) { return Math.max(min, Math.min(max, value)); }
}
