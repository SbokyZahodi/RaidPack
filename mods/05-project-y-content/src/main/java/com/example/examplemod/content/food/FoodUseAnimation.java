package com.example.examplemod.content.food;

import com.example.examplemod.content.food.FoodUseMotion.Kind;
import com.example.examplemod.content.food.FoodUseMotion.Pose;
import com.example.examplemod.content.food.FoodUseMotion.Scene;

/** Fixed-tick scene lifecycle. All sampling is read-only, including cancellation and rapid reuse. */
public final class FoodUseAnimation {
    private enum Phase { IDLE, USING, RETURNING, EQUIPPING }
    private Phase phase = Phase.IDLE;
    private final Kind kind;
    private final float duration;
    private final boolean right;
    private boolean support;
    private float age, previousAge, transitionAge, previousTransitionAge;
    private float retainedOpening;
    private int retainedBites;
    private Scene correction, velocity, released, releaseVelocity;
    private final Spring yaw = new Spring(.5F), pitch = new Spring(.5F);

    public FoodUseAnimation(Kind kind, float duration, boolean right) {
        this.kind = kind;
        this.duration = duration;
        this.right = right;
    }

    public void tick(boolean using, float elapsed, boolean support, float yawDelta, float pitchDelta) {
        Scene before = sample(1);
        Scene speed = before.subtract(sample(.999F)).scale(1000);
        yaw.tick(Math.max(-12, Math.min(12, yawDelta)));
        pitch.tick(Math.max(-10, Math.min(10, pitchDelta)));
        if (using) {
            boolean restart = phase != Phase.USING || elapsed < age || this.support != support;
            this.support = support;
            previousAge = restart ? Math.max(0, elapsed-1) : age;
            age = elapsed;
            if (restart) {
                // A cancelled use has not conjured a new loaf or sealed the can. Reset only below view.
                boolean hidden = before.item().y() < -1.05F;
                retainedOpening = hidden ? 0 : before.open();
                retainedBites = hidden ? 0 : before.bites();
                Scene base = authored(previousAge);
                Scene baseSpeed = authored(previousAge+.001F).subtract(base).scale(1000);
                correction = before.subtract(base);
                velocity = speed.subtract(baseSpeed);
                previousTransitionAge = 0;
                transitionAge = 1;
            } else {
                previousTransitionAge = transitionAge;
                transitionAge++;
            }
            phase = Phase.USING;
        } else if (phase == Phase.USING) {
            released = before;
            releaseVelocity = speed;
            previousAge = 0;
            age = 1;
            phase = Phase.RETURNING;
        } else if (phase == Phase.RETURNING && age >= FoodUseMotion.RETURN_TICKS) {
            previousAge = 0;
            age = 1;
            phase = Phase.EQUIPPING;
        } else if (phase == Phase.EQUIPPING && age >= FoodUseMotion.EQUIP_TICKS) {
            phase = Phase.IDLE;
        } else {
            previousAge = age;
            age++;
        }
    }

    public boolean ownsHands() { return phase != Phase.IDLE; }

    public Scene sample(float partial) {
        float fraction = FoodUseMotion.clamp(partial);
        float time = previousAge + (age-previousAge)*fraction;
        if (phase == Phase.USING) {
            Scene base = authored(time);
            float elapsed = previousTransitionAge + (transitionAge-previousTransitionAge)*fraction;
            Scene offset = residual(correction, velocity, elapsed, FoodUseMotion.EQUIP_TICKS);
            Scene result = base.add(offset);
            // Reopening may blend its lid, but never let the hinge overshoot its mechanical stops.
            return new Scene(result.item(), result.helper(), result.spoon(), FoodUseMotion.clamp(result.open()),
                    FoodUseMotion.clamp(result.help()), FoodUseMotion.clamp(result.utensil()),
                    Math.max(retainedBites, base.bites()), base.full());
        }
        if (phase == Phase.RETURNING) {
            Scene target = FoodUseMotion.stowed(right);
            // The frozen lid/bite geometry leaves the view before the next whole item is drawn.
            target = new Scene(target.item(), target.helper(), target.spoon(), released.open(), 0, 0,
                    released.bites(), released.full());
            Scene result = target.add(residual(released.subtract(target), releaseVelocity, time, FoodUseMotion.RETURN_TICKS));
            return new Scene(result.item(), result.helper(), result.spoon(), released.open(),
                    FoodUseMotion.clamp(result.help()), FoodUseMotion.clamp(result.utensil()), released.bites(), released.full());
        }
        if (phase == Phase.EQUIPPING) {
            Scene below = FoodUseMotion.stowed(right), idle = FoodUseMotion.idle(right);
            return below.add(idle.subtract(below).scale(FoodUseMotion.smooth(time / FoodUseMotion.EQUIP_TICKS)));
        }
        return FoodUseMotion.idle(right);
    }

    public Pose lag(float partial, float actionWeight) {
        float strength = 1 - FoodUseMotion.clamp(actionWeight)*.75F;
        return new Pose(-yaw.sample(partial)*.0012F*strength, -pitch.sample(partial)*.0008F*strength,
                0, pitch.sample(partial)*.12F*strength, -yaw.sample(partial)*.16F*strength, 0);
    }

    private Scene authored(float elapsed) {
        return FoodUseMotion.scene(kind, elapsed, duration, right, support, retainedOpening, retainedBites);
    }

    /** Cubic residual has the incoming velocity at zero and zero displacement/velocity at its end. */
    private static Scene residual(Scene displacement, Scene velocity, float elapsed, float duration) {
        if (displacement == null) return FoodUseMotion.idle(true).scale(0);
        float u = FoodUseMotion.clamp(elapsed/duration), u2 = u*u, u3 = u2*u;
        return displacement.scale(2*u3-3*u2+1).add(velocity.scale((u3-2*u2+u)*duration));
    }

    private static final class Spring {
        private final float frequency;
        private float value, speed, previous, previousSpeed, target;
        Spring(float frequency) { this.frequency = frequency; }
        void tick(float target) {
            previous = value;
            previousSpeed = speed;
            this.target = target;
            float d = value-target, impulse = speed+frequency*d;
            float decay = (float)Math.exp(-frequency);
            value = target+(d+impulse)*decay;
            speed = (speed-frequency*impulse)*decay;
        }
        float sample(float partial) {
            float t = FoodUseMotion.clamp(partial), d = previous-target, impulse = previousSpeed+frequency*d;
            return target+(d+impulse*t)*(float)Math.exp(-frequency*t);
        }
    }
}
