package com.example.examplemod.ai.corpse;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Random;

/**
 * The last fraction of a second of a humanoid death, as muscle tone instead of physics.
 *
 * <p>{@link CorpseRig} knows nothing about dying: the body starts as a stack of boxes
 * standing in the idle pose and the only force is gravity, so it reads as a plank
 * tipping over. This drive borrows the first 0.05-0.7 s of the fall for the part that
 * reads as a person. The heavy trunk carries the hit and leads; the head and the arms
 * are light and lag behind it; one leg tries to keep support while the other gives;
 * one hand reaches for the ground; and the loss of balance carries the slack
 * limbs into the fall ({@link #tone()}, {@link #active()}, {@link #release}).</p>
 *
 * <p>Frames and units: bones are the six boxes of {@link CorpseSkeleton#NPC}
 * (0 trunk root, 1 head, 2/3 right/left arm, 4/5 right/left leg), the solver frame is
 * metres with +Y up, and angular rates are radians per second. Every rest rotation is
 * identity, so at spawn a bone's local frame is exactly {@code rotationY(yaw)} of the
 * world frame: local +X is the character's right, +Y is up, +Z is the facing.
 * {@link #steer} returns rates in that local frame, as the solver expects.</p>
 *
 * <p>Determinism: every random choice is drawn once in the constructor from
 * {@code new Random(seed)} in a fixed order, so the same death always reproduces the
 * same collapse, while two corpses killed in the same place never fold into the same
 * resting pose (the offline rig test compares limbs of a firing line in the trunk
 * frame). No tick method allocates, reads a clock or holds state in a static field.</p>
 */
public final class NpcCollapseDrive implements CorpseDrive {
    /** Bone order is fixed by {@link CorpseSkeleton#NPC}; the trunk is the root. */
    private static final int TORSO = 0, HEAD = 1, ARM_RIGHT = 2, ARM_LEFT = 3, LEG_RIGHT = 4, LEG_LEFT = 5;
    private static final int BONES = 6;

    /** Safety net only: nothing below is meant to pass the documented ceiling. */
    private static final float MAX_STEER_RATE = 10F;
    /** Past this many ticks the drive is long inactive; stop counting to keep it bounded. */
    private static final int MAX_TRACKED_TICKS = 1000;

    // ---- Seeded asymmetry ---------------------------------------------------
    /** Trunk twist about the spine during a collapse, radians per second (seeded sign). */
    private static final float TWIST_MIN_RATE = .3F, TWIST_MAX_RATE = .8F;
    /** Trunk sideways lean during a collapse, radians per second (seeded sign). */
    private static final float LEAN_MIN_RATE = .2F, LEAN_MAX_RATE = .5F;
    /** Whole-death amplitude spread: same cause of death, a different body. */
    private static final float KIND_VARIATION = .15F;
    /** Per-limb spread, kept small so every rate stays inside its documented range. */
    private static final float LIMB_VARIATION = .06F;
    /** Fraction of the leading limb a limb takes when it acts second. */
    private static final float SECONDARY_LIMB = .8F;

    // ---- Spawn stance (arms only; see stance()) ------------------------------
    /** Documented 20..35 degrees forward: a guard hold, not a reach. */
    private static final float STANCE_SWING_LEAD_DEG = 31F, STANCE_SWING_OFF_DEG = 23F;
    /** Documented 5..10 degrees towards the midline: the arms are not hanging flat. */
    private static final float STANCE_ADDUCT_LEAD_DEG = 9F, STANCE_ADDUCT_OFF_DEG = 6F;
    private static final float DEG = (float) (Math.PI / 180);

    // ---- Brace (damping of a limb that touches the ground while tone remains) --
    /** Documented .25..45; the heavily used hand is the lower (stiffer) value. */
    private static final float BRACE_ARM_LEAD = .30F, BRACE_ARM_OFF = .42F;
    /** Documented .5..7; the leg that is still holding gets the lower value. */
    private static final float BRACE_LEG_SUPPORT = .55F, BRACE_LEG_GIVE = .66F;
    private static final float BRACE_HEAD = 1F;

    // ---- HEADSHOT: nothing holds the body up ---------------------------------
    private static final float HEADSHOT_HEAD_RATE = 3.2F;    // documented 2..4, opposite the fall
    private static final float HEADSHOT_TORSO_RATE = 1.2F;   // documented .8..1.6
    private static final float HEADSHOT_LEG_RATE = 1.15F;    // documented .8..1.5
    private static final float HEADSHOT_ARM_OUT_RATE = 1.3F; // no resistance left
    private static final float HEADSHOT_ARM_LAG_RATE = .7F;

    // ---- TORSO: the reference case, a stagger before the knees give ----------
    private static final float TORSO_WHIP_RATE = 2.75F;      // documented 2..3.5
    private static final float TORSO_DRIFT_RATE = 1.3F;      // pitch keeps growing on 2..6
    private static final float TORSO_HEAD_LAG_RATE = 1.7F;   // light head, heavy trunk
    private static final float TORSO_STEP_RATE = .4F;        // documented half step <=.5
    private static final float TORSO_KNEE_RATE = 1.5F;       // documented 1..2
    private static final float TORSO_REACH_RATE = 3.0F;      // documented 2..4 forward/down
    private static final float TORSO_SWING_OUT_RATE = 1.9F;

    // ---- LIMB: the legs stop holding, the body folds down --------------------
    private static final float LIMB_TORSO_RATE = 1.5F;       // documented 1..2
    private static final float LIMB_HEAD_RATE = .9F;
    private static final float LIMB_LEG_RATE = 2.4F;         // documented 1.5..3, leading leg
    private static final float LIMB_BRACE_RATE = 3.2F;       // documented 2..4, leading arm

    // ---- BLAST: one impulse, no tone at all ----------------------------------
    private static final float BLAST_TORSO_RATE = 4.0F;      // documented 3..5
    private static final float BLAST_TORSO_MIN = 3F, BLAST_TORSO_MAX = 5F;
    private static final float BLAST_LIMB_RATE = 5.5F;       // documented 4..7
    private static final float BLAST_LIMB_MIN = 4F, BLAST_LIMB_MAX = 7F;
    /** One softening tick after the hit: a single tick of full rate would be a snap. */
    private static final float BLAST_TAIL = .2F;
    private static final float BLAST_TORSO_TWIST_MIX = .25F, BLAST_TORSO_LEAN_MIX = .3F;
    private static final float BLAST_LIMB_OUT_MIX = .7F, BLAST_LIMB_Y_MIX = .2F, BLAST_LIMB_LEAN_MIX = .25F;
    /** A body already flying when it died keeps a little more of its tumble. */
    private static final float BLAST_MOMENTUM_GAIN = .15F;
    private static final int BLAST_ACTIVE_TICKS = 2;

    // ---- FALL: already collapsing when the drive starts ----------------------
    private static final float FALL_TORSO_RATE = .75F;       // documented .5..1
    private static final float FALL_HEAD_RATE = .5F;
    private static final float FALL_ARM_RATE = .7F, FALL_ARM_IN_RATE = .35F;
    private static final float FALL_LEG_RATE = .8F, FALL_LEG_IN_RATE = .25F;

    // ---- GENERIC: a slow sideways fold --------------------------------------
    private static final float GENERIC_TORSO_RATE = 1.5F;    // documented 1..2 sideways
    private static final float GENERIC_HEAD_RATE = .6F;
    private static final float GENERIC_LEG_OUT_RATE = 1.75F; // documented 1..2.5
    private static final float GENERIC_ARM_BRACE_RATE = 1.1F, GENERIC_ARM_OUT_RATE = 1F;
    private static final float GENERIC_SECONDARY = .85F;

    // ---- Trunk drop: the missing knee expressed as downward speed ------------
    /** Documented peaks, metres per second. BLAST is airborne and gets none. */
    private static final float DROP_HEADSHOT = 2.4F, DROP_TORSO = 1.6F, DROP_LIMB = 2.8F,
            DROP_FALL = .6F, DROP_GENERIC = 1.4F, DROP_BLAST = 0F;

    private final NpcDeathKind kind;
    private final int limpTicks;
    private final int inactiveTick;
    private final float kindGain;
    private final float momentumGain;
    /** Local axes, unit length: positive {@link #pitchAxis} tips the body along the fall,
     *  positive {@link #rollAxis} tips it sideways. Both are fixed at spawn; the solver
     *  rotates the per-bone rate, so "pitch forward" stays a pitch while the body falls. */
    private final Vector3f pitchAxis = new Vector3f();
    private final Vector3f rollAxis = new Vector3f();
    /** Per-limb rate multiplier; the leading limb of each pair gets the upper half. */
    private final float[] limbGain = new float[BONES];
    /** Spawn rotations, one per bone; identity where no stance is held. */
    private final Quaternionf[] stance = new Quaternionf[BONES];
    private final Vector3f[] release = new Vector3f[BONES];
    private final int primaryArm;
    private final int firstLeg;
    private final int fallSideArm;
    private final float twistSign, twistRate;
    private final float leanSign, sideRate;
    /** +1 swings the catching leg back under the body, -1 throws it forward. */
    private final float stepSign;
    private final float dropGain;
    private final int dropStartTick, dropPeakTick;
    /** Scratch for the blast impulse direction; scan order is per bone, never concurrent. */
    private final Vector3f blastDirection = new Vector3f();
    private int tick;

    /**
     * @param kind          cause of death, selects the choreography and its limp window
     * @param seed          death seed; the only source of variance
     * @param yaw           rig facing in radians, the frame the owner reports directions in
     * @param fallDirection world horizontal direction the body tips towards; the body is
     *                      never moved, so this only picks the axis. Zero-length falls
     *                      back to a seeded direction relative to {@code yaw}.
     * @param movement      velocity the body already had; only its horizontal speed is
     *                      read, and only to bias the blast tumble. Never modified.
     */
    public NpcCollapseDrive(NpcDeathKind kind, int seed, float yaw, Vector3f fallDirection,
                            Vector3f movement) {
        if (kind == null) throw new IllegalArgumentException("Death kind required");
        this.kind = kind;
        limpTicks = kind.limpTicks();
        inactiveTick = kind == NpcDeathKind.BLAST ? BLAST_ACTIVE_TICKS : limpTicks;
        float facingYaw = Float.isFinite(yaw) ? yaw : 0F;

        // Draw order is part of the contract: a given seed always yields this death.
        Random random = new Random(seed);
        boolean rightArmFirst = random.nextBoolean();
        boolean rightLegFirst = random.nextBoolean();
        boolean twistRight = random.nextBoolean();
        boolean leanRight = random.nextBoolean();
        boolean stepBackward = random.nextBoolean();
        float twist = TWIST_MIN_RATE + random.nextFloat() * (TWIST_MAX_RATE - TWIST_MIN_RATE);
        float lean = LEAN_MIN_RATE + random.nextFloat() * (LEAN_MAX_RATE - LEAN_MIN_RATE);
        kindGain = 1F - KIND_VARIATION + random.nextFloat() * (2F * KIND_VARIATION);

        primaryArm = rightArmFirst ? ARM_RIGHT : ARM_LEFT;
        firstLeg = rightLegFirst ? LEG_RIGHT : LEG_LEFT;
        for (int bone = 0; bone < BONES; bone++) limbGain[bone] = 1F;
        limbGain[primaryArm] = 1F + random.nextFloat() * LIMB_VARIATION;
        limbGain[primaryArm == ARM_RIGHT ? ARM_LEFT : ARM_RIGHT] = 1F - random.nextFloat() * LIMB_VARIATION;
        limbGain[firstLeg] = 1F + random.nextFloat() * LIMB_VARIATION;
        limbGain[firstLeg == LEG_RIGHT ? LEG_LEFT : LEG_RIGHT] = 1F - random.nextFloat() * LIMB_VARIATION;

        twistSign = twistRight ? 1F : -1F;
        leanSign = leanRight ? 1F : -1F;
        twistRate = twistSign * twist;
        sideRate = leanSign * lean;
        stepSign = stepBackward ? 1F : -1F;

        // Fall direction: horizontal only, unit length. The seeded fallback is drawn
        // after every other random value so an unknown direction cannot shift them.
        float dirX = fallDirection == null ? 0F : fallDirection.x;
        float dirZ = fallDirection == null ? 0F : fallDirection.z;
        if (!Float.isFinite(dirX)) dirX = 0F;
        if (!Float.isFinite(dirZ)) dirZ = 0F;
        float length = (float) Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (!(length > 1e-4F)) {
            // Environmental death or a scripted body: any side will do, but the same
            // seed must always pick the same one.
            float angle = facingYaw + random.nextFloat() * (float) Math.PI * 2F;
            dirX = (float) Math.sin(angle);
            dirZ = (float) Math.cos(angle);
            length = 1F;
        }
        dirX /= length;
        dirZ /= length;

        // World axis that tips the body towards `dir` is (dir.z, 0, -dir.x): the same
        // form the solver uses for its passive topple. Convert both axes into the bone
        // spawn frame, which the rig has already rotated by rotationY(yaw).
        Quaternionf toLocal = new Quaternionf().rotationY(facingYaw).conjugate();
        pitchAxis.set(dirZ, 0F, -dirX).rotate(toLocal);
        rollAxis.set(dirX, 0F, dirZ).rotate(toLocal);
        // The reaching hand is the one on the side the body falls towards; a straight
        // forward fall leaves the tie to the seed.
        fallSideArm = rollAxis.x > .05F ? ARM_RIGHT : rollAxis.x < -.05F ? ARM_LEFT
                : (rightArmFirst ? ARM_RIGHT : ARM_LEFT);

        // A living body is neither a T-pose nor a zombie reach: both arms stay a little
        // forward and turned in towards the chest, the weight arm further. This only
        // removes the pop of the first frame, when the loose rest pose would snap in.
        Quaternionf rotation = new Quaternionf();
        for (int bone = 0; bone < BONES; bone++) stance[bone] = new Quaternionf();
        if (kind != NpcDeathKind.BLAST && kind != NpcDeathKind.FALL) {
            for (int bone = ARM_RIGHT; bone <= ARM_LEFT; bone++) {
                boolean lead = bone == primaryArm;
                float swing = (lead ? STANCE_SWING_LEAD_DEG : STANCE_SWING_OFF_DEG) * DEG * limbGain[bone];
                float adduct = (lead ? STANCE_ADDUCT_LEAD_DEG : STANCE_ADDUCT_OFF_DEG) * DEG * limbGain[bone];
                // Negative local X swings a hanging arm forward; the Y turn afterwards
                // is about the body axis, so it pulls the arm towards the midline.
                float inward = bone == ARM_RIGHT ? -1F : 1F;
                stance[bone].rotationY(inward * adduct).mul(rotation.rotationX(-swing));
            }
        }

        // A body already moving keeps part of that motion. The drive never translates
        // or launches the corpse, so this only strengthens the blast tumble.
        float moveX = movement == null ? 0F : movement.x;
        float moveZ = movement == null ? 0F : movement.z;
        if (!Float.isFinite(moveX)) moveX = 0F;
        if (!Float.isFinite(moveZ)) moveZ = 0F;
        float travel = (float) Math.sqrt(moveX * moveX + moveZ * moveZ);
        momentumGain = 1F + BLAST_MOMENTUM_GAIN * Math.min(1F, travel);

        // Trunk drop: fast rise, one peak, decay to zero inside the limp window.
        float peakSpeed;
        int start;
        int peak;
        switch (kind) {
            case HEADSHOT -> { peakSpeed = DROP_HEADSHOT; start = 0; peak = 1; }
            case TORSO -> { peakSpeed = DROP_TORSO; start = 2; peak = 5; }
            case LIMB -> { peakSpeed = DROP_LIMB; start = 0; peak = 2; }
            case FALL -> { peakSpeed = DROP_FALL; start = 0; peak = 1; }
            case GENERIC -> { peakSpeed = DROP_GENERIC; start = 2; peak = 4; }
            default -> { peakSpeed = DROP_BLAST; start = 0; peak = 0; }
        }
        dropStartTick = start;
        dropPeakTick = Math.min(peak, limpTicks);
        // The curve is already multiplied by tone(), and tone() falls fastest at the
        // hit. Normalise that product so the documented peak speed is reached exactly
        // once and the shape never exceeds it.
        float highest = 0F;
        for (int t = 0; t < limpTicks; t++) {
            highest = Math.max(highest, dropEnvelope(t) * toneAt(t, limpTicks));
        }
        dropGain = peakSpeed > 0F && highest > 1e-4F ? peakSpeed / highest : 0F;

        // Pick the wider shoulder and hip independently. The smaller swing on
        // the opposite side keeps both arms or legs from opening in unison.
        int looseArm = random.nextBoolean() ? ARM_RIGHT : ARM_LEFT;
        int looseLeg = random.nextBoolean() ? LEG_RIGHT : LEG_LEFT;
        release[HEAD] = new Vector3f(signed(random), 5 * signed(random), 2 * signed(random));
        for (int bone = ARM_RIGHT; bone <= ARM_LEFT; bone++) {
            float side = bone == ARM_RIGHT ? 1F : -1F;
            float spread = bone == looseArm ? 5 + 3 * random.nextFloat() : 2 * random.nextFloat();
            release[bone] = new Vector3f(3 * signed(random), signed(random), side * spread);
        }
        for (int bone = LEG_RIGHT; bone <= LEG_LEFT; bone++) {
            float side = bone == LEG_RIGHT ? 1F : -1F;
            float spread = bone == looseLeg ? 4 + 2 * random.nextFloat() : random.nextFloat();
            float swing = (bone == looseLeg ? 7 : 2) * signed(random);
            release[bone] = new Vector3f(swing, signed(random), side * spread);
        }
    }

    @Override
    public void stance(int bone, Quaternionf out) {
        if (bone < 0 || bone >= BONES) {
            out.identity();
            return;
        }
        out.set(stance[bone]);
    }

    @Override
    public void release(int bone, Vector3f out) {
        if (bone <= TORSO || bone >= BONES) out.zero();
        else out.set(release[bone]);
    }

    private static float signed(Random random) {
        return 2 * random.nextFloat() - 1;
    }

    @Override
    public void steer(int bone, Vector3f out) {
        out.zero();
        if (bone < 0 || bone >= BONES || !active()) return;
        switch (kind) {
            case HEADSHOT -> headshot(bone, tick, out);
            case TORSO -> torso(bone, tick, out);
            case LIMB -> limb(bone, tick, out);
            case BLAST -> blast(bone, out);
            case FALL -> fall(bone, tick, out);
            case GENERIC -> generic(bone, tick, out);
        }
        // The solver clamps angular velocity itself; this is a guard against a bad
        // sum, not a tuning knob.
        if (!out.isFinite()) {
            out.zero();
        } else if (out.lengthSquared() > MAX_STEER_RATE * MAX_STEER_RATE) {
            out.normalize(MAX_STEER_RATE);
        }
    }

    @Override
    public void drop(Vector3f out) {
        out.zero();
        if (!active()) return;
        // Downward only: a collapsing body sinks when its legs give, it is never
        // pushed up.
        out.y = -(dropGain * dropEnvelope(tick) * tone());
    }

    @Override
    public float brace(int bone, boolean contact) {
        // Nothing was ever holding a blasted body up, and an untouched limb has no
        // support to give.
        if (!contact || kind == NpcDeathKind.BLAST) return 1F;
        float remain = tone();
        if (remain <= 0F) return 1F;
        float resistance;
        switch (bone) {
            case HEAD -> resistance = BRACE_HEAD;
            case ARM_RIGHT, ARM_LEFT -> resistance = bone == primaryArm ? BRACE_ARM_LEAD : BRACE_ARM_OFF;
            case LEG_RIGHT, LEG_LEFT -> resistance = bone == firstLeg ? BRACE_LEG_GIVE : BRACE_LEG_SUPPORT;
            default -> resistance = 1F; // the trunk has no joint above it to resist with
        }
        // Fade with tone: a stiff arm at the hit, ordinary damping once the body is
        // slack, so the handover to the solver is continuous.
        return 1F + (resistance - 1F) * remain;
    }

    @Override
    public float tone() {
        return toneAt(tick, limpTicks);
    }

    @Override
    public boolean active() {
        return tick < inactiveTick;
    }

    @Override
    public void advance() {
        if (tick < MAX_TRACKED_TICKS) tick++;
    }

    // ---- Choreography, one branch per cause of death ------------------------

    /** Instant loss of consciousness: no stagger and no bracing, only dead weight. */
    private void headshot(int bone, int tick, Vector3f out) {
        float fade = decay(tick, 0, limpTicks);
        switch (bone) {
            case TORSO -> {
                // The trunk is heavy and still has to fall; it starts tipping at once.
                out.fma(HEADSHOT_TORSO_RATE * kindGain * fade, pitchAxis);
                addCollapseBias(out, fade);
            }
            case HEAD -> {
                // The neck is the lightest link: it snaps away from the fall and is
                // slack within two ticks, so the head is already hanging on landing.
                out.fma(-HEADSHOT_HEAD_RATE * kindGain * limbGain[HEAD] * decay(tick, 0, 2), pitchAxis);
            }
            case ARM_RIGHT, ARM_LEFT -> {
                // No resistance left at all: the arms fall open and trail the trunk.
                out.add(0F, 0F, HEADSHOT_ARM_OUT_RATE * limbGain[bone] * fade * side(bone));
                out.fma(HEADSHOT_ARM_LAG_RATE * limbGain[bone] * fade, pitchAxis);
            }
            default -> {
                // The knees buckle forward, so the feet slide out from under the dead
                // weight instead of the body toppling as one plank.
                out.fma(-HEADSHOT_LEG_RATE * kindGain * limbGain[bone] * fade, pitchAxis);
            }
        }
    }

    /** The reference case: a hit the body tries to survive before the knees give. */
    private void torso(int bone, int tick, Vector3f out) {
        switch (bone) {
            case TORSO -> {
                // 0-2: the hit whips the heavy trunk away from the legs...
                out.fma(TORSO_WHIP_RATE * kindGain * decay(tick, 0, 3), pitchAxis);
                // 2-6: ...and the pitch keeps growing while the legs fight for support.
                out.fma(TORSO_DRIFT_RATE * kindGain * window(tick, 2, 7), pitchAxis);
                addCollapseBias(out, decay(tick, 0, limpTicks));
            }
            case HEAD -> {
                // Heavy and far from the hit: it lags the trunk, then follows it.
                out.fma(-TORSO_HEAD_LAG_RATE * limbGain[HEAD] * decay(tick, 0, 4), pitchAxis);
            }
            case ARM_RIGHT, ARM_LEFT -> {
                if (bone == fallSideArm) {
                    // 4-10: the hand on the falling side goes down to meet the ground.
                    out.fma(-TORSO_REACH_RATE * limbGain[bone] * window(tick, 4, 11), pitchAxis);
                } else {
                    // The other arm flings out sideways for balance and never gets there.
                    out.add(0F, 0F, TORSO_SWING_OUT_RATE * limbGain[bone] * window(tick, 4, 12) * side(bone));
                }
            }
            default -> {
                if (bone == firstLeg) {
                    // This knee takes the weight and gives; the legs are left behind as
                    // the trunk pitches forward over them.
                    out.fma(TORSO_KNEE_RATE * limbGain[bone] * window(tick, 2, 7), pitchAxis);
                } else {
                    // The other leg throws a half step out to catch the balance.
                    out.fma(stepSign * TORSO_STEP_RATE * limbGain[bone] * window(tick, 2, 7), pitchAxis);
                }
            }
        }
    }

    /** The legs stop holding: the body folds downwards and the hands reach the ground. */
    private void limb(int bone, int tick, Vector3f out) {
        switch (bone) {
            case TORSO -> {
                // The pelvis folds forward first; the trunk follows and drops faster than
                // gravity alone would, which is what drop() carries.
                out.fma(LIMB_TORSO_RATE * kindGain * decay(tick, 0, 5), pitchAxis);
                addCollapseBias(out, decay(tick, 0, 4));
            }
            case HEAD -> {
                // A drooping head, no whip: the body was already collapsing.
                out.fma(-LIMB_HEAD_RATE * limbGain[HEAD] * window(tick, 1, 6), pitchAxis);
            }
            case ARM_RIGHT, ARM_LEFT -> {
                // 3-8: both hands reach forward and down, the seeded leading arm harder.
                float lead = bone == primaryArm ? 1F : SECONDARY_LIMB;
                out.fma(-LIMB_BRACE_RATE * lead * limbGain[bone] * window(tick, 3, 8), pitchAxis);
            }
            default -> {
                // Both legs fold, one faster: that leg is why the body went down at all.
                float lead = bone == firstLeg ? 1F : SECONDARY_LIMB;
                out.fma(-LIMB_LEG_RATE * lead * limbGain[bone] * decay(tick, 0, 4), pitchAxis);
            }
        }
    }

    /** Explosion or strong launch: one impulse, throw away the body, never recover. */
    private void blast(int bone, Vector3f out) {
        // One hit and one softening tick. The documented band is clamped on the hit
        // itself, then scaled down: clamping the tail would turn it into a second hit.
        float tail = tick == 0 ? 1F : BLAST_TAIL;
        switch (bone) {
            case TORSO -> {
                blastDirection.set(pitchAxis)
                        .fma(BLAST_TORSO_LEAN_MIX * leanSign, rollAxis)
                        .add(0F, BLAST_TORSO_TWIST_MIX * twistSign, 0F);
                float hit = clamp(BLAST_TORSO_RATE * kindGain * momentumGain, BLAST_TORSO_MIN, BLAST_TORSO_MAX);
                addImpulse(out, hit * tail);
            }
            default -> {
                // Limbs are thrown along the fall plus an outward component on their own
                // side, so the body opens up instead of rotating as one block.
                float lead = bone == primaryArm || bone == firstLeg ? 1F : SECONDARY_LIMB;
                blastDirection.set(pitchAxis)
                        .fma(BLAST_LIMB_LEAN_MIX * leanSign, rollAxis)
                        .add(0F, BLAST_LIMB_Y_MIX * twistSign, BLAST_LIMB_OUT_MIX * lead * side(bone));
                float hit = clamp(BLAST_LIMB_RATE * lead * limbGain[bone] * kindGain * momentumGain,
                        BLAST_LIMB_MIN, BLAST_LIMB_MAX);
                addImpulse(out, hit * tail);
            }
        }
    }

    /** Fall damage or a body already on its way down: almost no tone left. */
    private void fall(int bone, int tick, Vector3f out) {
        float fade = decay(tick, 0, limpTicks);
        switch (bone) {
            case TORSO -> out.fma(FALL_TORSO_RATE * kindGain * fade, pitchAxis);
            case HEAD -> out.fma(-FALL_HEAD_RATE * limbGain[HEAD] * fade, pitchAxis);
            case ARM_RIGHT, ARM_LEFT -> {
                // Curled towards the chest: a body that dies on the way down does not
                // reach for anything.
                out.fma(-FALL_ARM_RATE * limbGain[bone] * fade, pitchAxis);
                out.add(0F, 0F, -FALL_ARM_IN_RATE * limbGain[bone] * fade * side(bone));
            }
            default -> {
                out.fma(-FALL_LEG_RATE * limbGain[bone] * fade, pitchAxis);
                out.add(0F, 0F, -FALL_LEG_IN_RATE * limbGain[bone] * fade * side(bone));
            }
        }
        // No seeded twist or lean here: inside two ticks it would read as a spin.
    }

    /** Environment, anomaly or no attacker at all: a slow sideways fold. */
    private void generic(int bone, int tick, Vector3f out) {
        switch (bone) {
            case TORSO -> {
                // Hardly any steering for the first three ticks: the body stands a moment
                // longer before the sideways fold wins.
                out.fma(leanSign * GENERIC_TORSO_RATE * kindGain * window(tick, 1, 8), rollAxis);
                addCollapseBias(out, window(tick, 2, 8));
            }
            case HEAD -> out.fma(leanSign * GENERIC_HEAD_RATE * window(tick, 2, 8), rollAxis);
            case ARM_RIGHT, ARM_LEFT -> {
                if (bone == primaryArm) {
                    // One hand comes halfway down to brace...
                    out.fma(-GENERIC_ARM_BRACE_RATE * limbGain[bone] * window(tick, 3, 8), pitchAxis);
                } else {
                    // ...the other swings out to the side, too late to matter.
                    out.add(0F, 0F, GENERIC_ARM_OUT_RATE * limbGain[bone] * window(tick, 4, 8) * side(bone));
                }
            }
            default -> {
                // Both legs give outward and the body sinks between them.
                float lead = bone == firstLeg ? 1F : GENERIC_SECONDARY;
                out.add(0F, 0F, lead * limbGain[bone] * GENERIC_LEG_OUT_RATE * window(tick, 2, 8) * side(bone));
            }
        }
    }

    // ---- Shared pieces ------------------------------------------------------

    /**
     * Seeded twist and sideways lean of the trunk. The killing hit is never perfectly
     * centred, and without this both the fall and the resting pose happen in one plane.
     */
    private void addCollapseBias(Vector3f out, float envelope) {
        out.add(0F, twistRate * envelope, 0F);
        out.fma(sideRate * envelope, rollAxis);
    }

    /** Scales the prebuilt blast direction to {@code rate} and adds it to the bone. */
    private void addImpulse(Vector3f out, float rate) {
        float lengthSquared = blastDirection.lengthSquared();
        if (!(lengthSquared > 1e-8F)) return;
        out.fma(rate / (float) Math.sqrt(lengthSquared), blastDirection);
    }

    /** Shape of the trunk drop: rise from {@code dropStartTick}, decay inside the limp window. */
    private float dropEnvelope(int tick) {
        if (tick <= dropStartTick || tick >= limpTicks) return 0F;
        if (tick <= dropPeakTick) {
            return smoothstep((tick - dropStartTick) / (float) (dropPeakTick - dropStartTick));
        }
        return 1F - smoothstep((tick - dropPeakTick) / (float) (limpTicks - dropPeakTick));
    }

    /**
     * Quadratic ease-out, not a linear ramp: a killing hit removes most of the tone
     * immediately (the slope is steepest on tick 0) and the last fraction fades with
     * zero slope, so the handover to the solver is invisible.
     */
    private static float toneAt(int tick, int limpTicks) {
        if (tick >= limpTicks) return 0F;
        float remaining = 1F - tick / (float) limpTicks;
        return remaining * remaining;
    }

    private static float clamp01(float value) {
        return value < 0F ? 0F : value > 1F ? 1F : value;
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : value > max ? max : value;
    }

    /** Smooth 0..1 with zero slope at both ends; the only curve used for phase weights. */
    private static float smoothstep(float value) {
        float x = clamp01(value);
        return x * x * (3F - 2F * x);
    }

    /**
     * Impulse decay: 1 at {@code from}, zero at {@code to}, fastest right after the
     * start. A hit spends its energy immediately, so the first tick carries most of it.
     */
    private static float decay(int tick, int from, int to) {
        if (tick <= from) return 1F;
        if (tick >= to) return 0F;
        float remaining = 1F - (tick - from) / (float) (to - from);
        return remaining * remaining;
    }

    /**
     * A phase that starts and stops: zero at both ends, one in the middle. Used for a
     * limb that travels somewhere and comes to rest instead of being hit.
     */
    private static float window(int tick, int from, int to) {
        if (tick <= from || tick >= to) return 0F;
        float s = smoothstep((tick - from) / (float) (to - from));
        return 4F * s * (1F - s);
    }

    /** +1 on the character's right side (+X), -1 on the left; outward for a limb. */
    private static float side(int bone) {
        return bone == ARM_RIGHT || bone == LEG_RIGHT ? 1F : -1F;
    }
}
