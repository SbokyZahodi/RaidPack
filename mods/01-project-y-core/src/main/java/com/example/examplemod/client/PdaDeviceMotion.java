package com.example.examplemod.client;

/** Tick-driven presentation. Rendering samples this state without advancing it. */
public final class PdaDeviceMotion {
    public enum Phase { HIDDEN, LOWER, DRAW, HOLD, STOW, RETURN }
    public record Pose(float x, float y, float z, float pitch, float yaw, float roll) {
        public Pose add(Pose other) {
            return new Pose(x + other.x, y + other.y, z + other.z,
                    pitch + other.pitch, yaw + other.yaw, roll + other.roll);
        }
        public Pose multiply(float factor) {
            return new Pose(x * factor, y * factor, z * factor,
                    pitch * factor, yaw * factor, roll * factor);
        }
    }

    public static final int LOWER_TICKS = 6, DRAW_TICKS = 14, STOW_TICKS = 11, RETURN_TICKS = 6;
    private static final Pose ZERO = new Pose(0, 0, 0, 0, 0, 0);
    // Offsets are fractions of the visible camera-space height. The support
    // hand carries the bottom edge; the wrist turns the glass toward the eye.
    private static final float[] DRAW_TIMES = {0, 3, 7, 10, 12, DRAW_TICKS};
    private static final Pose[] DRAW_POSES = {
            new Pose(.19F, -.98F, .10F, -32, 16, -17),
            new Pose(.15F, -.79F, .08F, -26, 13, -14),
            new Pose(.035F, -.17F, -.018F, 5.2F, -4.2F, 2.7F),
            new Pose(-.006F, .009F, -.007F, -3.2F, 1.6F, -.65F),
            new Pose(.002F, -.004F, .002F, -2.15F, 1.15F, -.28F),
            new Pose(0, 0, 0, -2.5F, 1.25F, -.4F)
    };
    private static final Pose AWAY = new Pose(.12F, -1.13F, .12F, -38, 13, -13);
    private Phase phase = Phase.HIDDEN;
    private float age;
    private int holdAge;
    private float walkPhase, previousWalkPhase, walkAmount, previousWalkAmount;
    private Pose exitPose = ZERO, exitVelocity = ZERO;
    private float returnFrom = 1;

    public Phase phase() { return phase; }
    public boolean deviceVisible() { return phase == Phase.DRAW || phase == Phase.HOLD || phase == Phase.STOW; }
    public boolean active() { return phase != Phase.HIDDEN; }
    public boolean ready() { return phase == Phase.HOLD; }

    public void reset() { phase = Phase.HIDDEN; age = 0; holdAge = 0; resetWalk(); }

    public void open(boolean heldItem) {
        if (phase == Phase.LOWER) {
            returnFrom = lower(0);
            phase = Phase.RETURN;
            age = 0;
        } else if (phase == Phase.HIDDEN || phase == Phase.RETURN) {
            // Reverse an interrupted return from its current equip position.
            float alreadyLowered = phase == Phase.RETURN ? lower(0) : 0;
            phase = heldItem ? Phase.LOWER : Phase.DRAW;
            age = heldItem ? inverseSmooth(alreadyLowered) * LOWER_TICKS : 0;
            holdAge = 0;
            resetWalk();
        }
    }

    public void show() { phase = Phase.DRAW; age = 0; holdAge = 0; resetWalk(); }

    /** Preserve position AND tangent when Esc interrupts the draw. */
    public void close(float partial) {
        if (!deviceVisible() || phase == Phase.STOW) return;
        exitPose = sample(partial);
        exitVelocity = sample(partial + .01F).add(sample(partial - .01F).multiply(-1)).multiply(50);
        phase = Phase.STOW;
        // Input may arrive between ticks. The next render at the same
        // partial tick must still show the captured pose, not skip forward.
        age = -partial;
    }

    public void tick() {
        tick(0, false, false);
    }

    /** Actual ground travel drives steps; keyboard input alone never shakes the device. */
    public void tick(float groundDistance, boolean grounded, boolean crouching) {
        previousWalkPhase = walkPhase;
        previousWalkAmount = walkAmount;
        float distance = grounded && Float.isFinite(groundDistance)
                && groundDistance >= 0 && groundDistance < .8F ? groundDistance : 0;
        boolean stepping = phase == Phase.DRAW || phase == Phase.HOLD;
        float target = stepping ? Math.min(distance / .215F, 1) * (crouching ? .5F : 1) : 0;
        walkAmount += (target - walkAmount) * .3F;
        if (stepping) walkPhase += distance * 2.5F;
        if (walkPhase > Math.PI * 1024) {
            // Keep sub-tick precision during very long PDA sessions.
            float wrap = (float) (Math.PI * 1024);
            walkPhase -= wrap;
            previousWalkPhase -= wrap;
        }
        age++;
        if (phase == Phase.LOWER && age >= LOWER_TICKS) show();
        else if (phase == Phase.DRAW && age >= DRAW_TICKS) { phase = Phase.HOLD; age = 0; }
        else if (phase == Phase.STOW && age >= STOW_TICKS) { phase = Phase.RETURN; age = 0; returnFrom = 1; }
        else if (phase == Phase.RETURN && age >= RETURN_TICKS) reset();
        if (phase == Phase.HOLD) holdAge++;
    }

    public float lower(float partial) {
        return switch (phase) {
            case LOWER -> smooth((age + partial) / LOWER_TICKS);
            case RETURN -> returnFrom * (1 - smooth((age + partial) / RETURN_TICKS));
            case DRAW, HOLD, STOW -> 1;
            default -> 0;
        };
    }

    public Pose sample(float partial) {
        float time = age + partial;
        return switch (phase) {
            case DRAW -> draw(time).add(walk(partial).multiply(smooth(time / DRAW_TICKS)));
            case HOLD -> DRAW_POSES[DRAW_POSES.length - 1].add(idle(holdAge + partial)).add(walk(partial));
            case STOW -> hermite(exitPose, AWAY, exitVelocity, ZERO, clamp(time / STOW_TICKS), STOW_TICKS);
            default -> AWAY;
        };
    }

    private void resetWalk() {
        walkPhase = previousWalkPhase = walkAmount = previousWalkAmount = 0;
    }

    private Pose walk(float partial) {
        // close() samples just outside a tick to capture the incoming tangent.
        float t = partial;
        float stride = previousWalkPhase + (walkPhase - previousWalkPhase) * t;
        float amount = previousWalkAmount + (walkAmount - previousWalkAmount) * t;
        float sway = (float) Math.sin(stride), step = (float) Math.cos(stride * 2);
        // Shared rig transform: glass, shell, cursor and both grip anchors stay together.
        return new Pose(sway * .0034F, step * .0022F,
                (float) Math.sin(stride * 2) * .00065F,
                step * .24F, sway * .09F, sway * .42F).multiply(amount);
    }

    private static Pose draw(float time) {
        if (time <= 0) return DRAW_POSES[0];
        for (int i = 0; i < DRAW_TIMES.length - 1; i++) {
            if (time <= DRAW_TIMES[i + 1]) {
                float span = DRAW_TIMES[i + 1] - DRAW_TIMES[i];
                return hermite(DRAW_POSES[i], DRAW_POSES[i + 1], tangent(i), tangent(i + 1),
                        (time - DRAW_TIMES[i]) / span, span);
            }
        }
        return DRAW_POSES[DRAW_POSES.length - 1];
    }

    private static Pose tangent(int i) {
        if (i == 0 || i == DRAW_POSES.length - 1) return ZERO;
        return DRAW_POSES[i + 1].add(DRAW_POSES[i - 1].multiply(-1))
                .multiply(1 / (DRAW_TIMES[i + 1] - DRAW_TIMES[i - 1]));
    }

    // Breathing plus two very small, nonmatching wrist rhythms. Fade in at
    // rest, never shake the camera or animate either hand off its anchor.
    private static Pose idle(float time) {
        float envelope = smooth(time / 14);
        return new Pose((float) Math.sin(time * .067) * .00065F,
                (float) Math.sin(time * .097) * .00125F, 0,
                (float) Math.sin(time * .097) * .12F,
                (float) Math.sin(time * .137) * .065F,
                (float) Math.sin(time * .173) * .045F).multiply(envelope);
    }

    private static Pose hermite(Pose a, Pose b, Pose va, Pose vb, float t, float span) {
        float t2 = t * t, t3 = t2 * t;
        return a.multiply(2 * t3 - 3 * t2 + 1).add(b.multiply(-2 * t3 + 3 * t2))
                .add(va.multiply((t3 - 2 * t2 + t) * span)).add(vb.multiply((t3 - t2) * span));
    }

    private static float inverseSmooth(float value) {
        float lo = 0, hi = 1;
        for (int i = 0; i < 16; i++) {
            float mid = (lo + hi) * .5F;
            if (smooth(mid) < value) lo = mid; else hi = mid;
        }
        return (lo + hi) * .5F;
    }
    private static float clamp(float value) { return Math.max(0, Math.min(1, value)); }
    private static float smooth(float value) { float t = clamp(value); return t * t * (3 - 2 * t); }
}
