package com.raidpack.medical;

import static com.raidpack.medical.MedicalMotionTrack.clamp;
import static com.raidpack.medical.MedicalMotionTrack.lerp;
import static com.raidpack.medical.MedicalMotionTrack.smoother;

/**
 * Fixed-tick first-person medical animation state machine.
 *
 * <p>Pure Java (no Minecraft types) so transitions, early cancellation, rapid reuse,
 * pause stability and camera-turn inertia can be verified offline. Rendering only
 * samples this state with {@code partialTick}.</p>
 */
public final class MedicalUseAnimation {
    public enum Kind {
        TABLETS, MEDKIT, MEDCOCKTAIL;

        public static Kind fromKey(String key) {
            if ("tablets".equals(key)) return TABLETS;
            if ("medkit".equals(key)) return MEDKIT;
            if ("medcocktail".equals(key)) return MEDCOCKTAIL;
            return null;
        }
    }

    /** Vanilla steady-hand item pivot in camera space. */
    public static final float PIVOT_X = 0.56F;
    public static final float PIVOT_Y = -0.52F;
    public static final float PIVOT_Z = -0.72F;

    public static final float RETURN_TICKS = 6.0F;
    public static final float FINISH_TICKS = 3.0F;
    private static final float REENTRY_TICKS = 5.0F;

    private enum Phase { IDLE, USING, RETURNING }

    public record Vec(float x, float y, float z) {
        public static final Vec ZERO = new Vec(0.0F, 0.0F, 0.0F);

        public Vec add(Vec o) { return new Vec(x + o.x, y + o.y, z + o.z); }
        public Vec sub(Vec o) { return new Vec(x - o.x, y - o.y, z - o.z); }
        public Vec scale(float k) { return new Vec(x * k, y * k, z * k); }
    }

    /** Camera-space inertia lag offset applied to the whole medical scene together. */
    public record Lag(float x, float y, float z, float pitch, float yaw, float roll) {
        public static final Lag ZERO = new Lag(0, 0, 0, 0, 0, 0);
    }

    /** Complete right-handed camera-space frame for a medical scene; renderer mirrors via side. */
    public record Frame(Vec itemPos, Vec itemRot, float itemScale,
                        Vec leadHandPos, Vec leadHandRot,
                        Vec freeHandPos, Vec freeHandRot,
                        Vec tabletPos, Vec tabletRot, float tabletScale,
                        float aux, float armAlpha) {
        public Frame add(Frame o) {
            return new Frame(
                    itemPos.add(o.itemPos), itemRot.add(o.itemRot), itemScale + o.itemScale,
                    leadHandPos.add(o.leadHandPos), leadHandRot.add(o.leadHandRot),
                    freeHandPos.add(o.freeHandPos), freeHandRot.add(o.freeHandRot),
                    tabletPos.add(o.tabletPos), tabletRot.add(o.tabletRot), tabletScale + o.tabletScale,
                    aux + o.aux, armAlpha + o.armAlpha);
        }

        public Frame scale(float k) {
            return new Frame(
                    itemPos.scale(k), itemRot.scale(k), itemScale * k,
                    leadHandPos.scale(k), leadHandRot.scale(k),
                    freeHandPos.scale(k), freeHandRot.scale(k),
                    tabletPos.scale(k), tabletRot.scale(k), tabletScale * k,
                    aux * k, armAlpha * k);
        }

        public Frame sub(Frame o) {
            return add(o.scale(-1.0F));
        }

        static final Frame ZERO = new Frame(
                Vec.ZERO, Vec.ZERO, 0.0F,
                Vec.ZERO, Vec.ZERO,
                Vec.ZERO, Vec.ZERO,
                Vec.ZERO, Vec.ZERO, 0.0F,
                0.0F, 0.0F);
    }

    private final Kind kind;
    private Phase phase = Phase.IDLE;
    private float duration = 40.0F;
    private float elapsed, previousElapsed;
    private float returnAge, previousReturnAge, returnDuration = RETURN_TICKS;
    private boolean finishedExit;
    private float reentryAge, previousReentryAge;
    private Frame correction, velocity, released, releaseVelocity, releaseTarget;
    private final Spring yawSpring, pitchSpring;
    private float precision, previousPrecision;

    public MedicalUseAnimation(Kind kind) {
        this.kind = kind;
        float freq = inertiaFrequency(kind);
        this.yawSpring = new Spring(freq);
        this.pitchSpring = new Spring(freq);
    }

    public Kind kind() {
        return kind;
    }

    public boolean ownsHands() {
        return phase != Phase.IDLE;
    }

    public boolean isReturning() {
        return phase == Phase.RETURNING;
    }

    /** Advance exactly one fixed game tick (20 Hz). Do not call while paused. */
    public void tick(boolean using, float elapsedTicks, float useDuration, float yawDelta, float pitchDelta) {
        Frame before = phase == Phase.IDLE ? vanillaFrame(kind) : sample(1.0F);
        Frame speed = phase == Phase.IDLE ? Frame.ZERO : before.sub(sample(.999F)).scale(1000.0F);

        yawSpring.tick(Math.max(-12.0F, Math.min(12.0F, yawDelta)));
        pitchSpring.tick(Math.max(-10.0F, Math.min(10.0F, pitchDelta)));
        previousPrecision = precision;

        if (using) {
            float safeDuration = Math.max(1.0F, useDuration);
            boolean restart = phase != Phase.USING || elapsedTicks < elapsed - 1.5F;
            this.duration = safeDuration;
            previousElapsed = restart ? Math.max(0.0F, elapsedTicks - 1.0F) : elapsed;
            elapsed = Math.max(0.0F, elapsedTicks);
            if (restart) {
                if (phase == Phase.RETURNING) {
                    // Seamless re-entry from current returning pose & velocity.
                    Frame base = authored(previousElapsed, safeDuration);
                    Frame baseSpeed = authored(previousElapsed + .001F, safeDuration).sub(base).scale(1000.0F);
                    correction = before.sub(base);
                    velocity = speed.sub(baseSpeed);
                    previousReentryAge = 0.0F;
                    reentryAge = 1.0F;
                } else {
                    correction = null;
                    velocity = null;
                    previousReentryAge = REENTRY_TICKS;
                    reentryAge = REENTRY_TICKS;
                }
            } else {
                previousReentryAge = reentryAge;
                reentryAge = Math.min(REENTRY_TICKS, reentryAge + 1.0F);
            }
            phase = Phase.USING;
        } else if (phase == Phase.USING) {
            released = before;
            releaseVelocity = speed;
            float finalProgress = clamp(elapsed / Math.max(1.0F, duration));
            finishedExit = finalProgress >= 0.90F;
            returnDuration = finishedExit ? FINISH_TICKS : RETURN_TICKS;
            releaseTarget = finishedExit ? stowedFrame(kind, before) : returnTargetFrame(kind, before);
            previousReturnAge = 0.0F;
            returnAge = 1.0F;
            phase = Phase.RETURNING;
        } else if (phase == Phase.RETURNING) {
            previousReturnAge = returnAge;
            returnAge += 1.0F;
            if (previousReturnAge >= returnDuration) {
                phase = Phase.IDLE;
                correction = null;
                velocity = null;
                released = null;
                releaseVelocity = null;
                releaseTarget = null;
            }
        }

        float targetPrecision = phase == Phase.USING
                ? precisionAt(kind, clamp(elapsed / Math.max(1.0F, duration)))
                : (phase == Phase.RETURNING ? 0.25F : 0.0F);
        precision += (targetPrecision - precision) * 0.35F;
    }

    /** Sample the scene at sub-tick {@code partial} in [0, 1]. Read-only. */
    public Frame sample(float partial) {
        float p = clamp(partial);
        if (phase == Phase.USING) {
            float time = lerp(previousElapsed, elapsed, p);
            Frame base = authored(time, duration);
            if (correction != null) {
                float rTime = lerp(previousReentryAge, reentryAge, p);
                if (rTime < REENTRY_TICKS) {
                    Frame result = base.add(residual(correction, velocity, rTime, REENTRY_TICKS));
                    return sanitize(result, base.tabletScale());
                }
            }
            return base;
        }
        if (phase == Phase.RETURNING && released != null && releaseTarget != null) {
            float time = lerp(previousReturnAge, returnAge, p);
            Frame result = releaseTarget.add(residual(released.sub(releaseTarget), releaseVelocity, time, returnDuration));
            float t = clamp(time / returnDuration);
            // Hide any loose pill cleanly in the first third of cancellation; never let lid/aux exceed [0, 1].
            float pillFade = released.tabletScale() * (1.0F - smoother(t * 2.4F));
            float auxClamped = kind == Kind.MEDKIT
                    ? clamp(result.aux())
                    : clamp(released.aux());
            return new Frame(
                    result.itemPos(), result.itemRot(), Math.max(0.05F, result.itemScale()),
                    result.leadHandPos(), result.leadHandRot(),
                    result.freeHandPos(), result.freeHandRot(),
                    result.tabletPos(), result.tabletRot(), clamp(pillFade),
                    auxClamped, clamp(result.armAlpha()));
        }
        return vanillaFrame(kind);
    }

    /** Bounded turn-inertia lag applied to the shared scene PoseStack (keeps grips locked). */
    public Lag lag(float partial) {
        float p = clamp(partial);
        float prec = lerp(previousPrecision, precision, p);
        // Dampen turn sway during precise contact (pop, injection, swallow) while keeping subtle life.
        float strength = 1.0F - clamp(prec) * 0.68F;
        float massGain = kind == Kind.MEDKIT ? 1.15F : (kind == Kind.MEDCOCKTAIL ? 0.85F : 1.0F);
        float y = yawSpring.sample(p);
        float x = pitchSpring.sample(p);
        return new Lag(
                -y * 0.0014F * strength * massGain,
                -x * 0.0010F * strength * massGain,
                0.0F,
                x * 0.14F * strength,
                -y * 0.18F * strength,
                -y * 0.07F * strength);
    }

    /** 0..1 precision factor: higher during active contact to dampen ambient breathing & walk bob. */
    public float precisionWeight(float partial) {
        return clamp(lerp(previousPrecision, precision, clamp(partial)));
    }

    private Frame authored(float elapsedTicks, float useDuration) {
        float progress = clamp(elapsedTicks / Math.max(1.0F, useDuration));
        float blendTicks = blendInTicks(kind);
        float blend = smoother(elapsedTicks / blendTicks);
        // Lead hand reaches grip slightly faster than the full item presentation so grip locks cleanly.
        float armReach = smoother(elapsedTicks / (blendTicks * 0.72F));
        float leadOffset = 1.0F - armReach;
        float freeOffset = 1.0F - armReach;

        return switch (kind) {
            case TABLETS -> sampleTablets(progress, blend, leadOffset, freeOffset, armReach);
            case MEDKIT -> sampleMedkit(progress, blend, leadOffset, freeOffset, armReach);
            case MEDCOCKTAIL -> sampleCocktail(progress, blend, leadOffset, freeOffset, armReach);
        };
    }

    private static Frame sampleTablets(float progress, float blend, float leadOffset, float freeOffset, float armReach) {
        CaffeineUseSequence.Pose seq = CaffeineUseSequence.at(progress);
        Vec vPos = new Vec(PIVOT_X, PIVOT_Y, PIVOT_Z);
        Vec vRot = new Vec(0.0F, -20.0F, 15.0F);

        Vec seqPack = toVec(seq.pack());
        Vec seqPackRot = toVec(seq.packRotation());
        Vec packPos = mix(vPos, seqPack, blend);
        Vec packRot = mix(vRot, seqPackRot, blend);
        float packScale = lerp(0.50F, CaffeineUseSequence.PACK_SCALE, blend);

        // Lead hand stays rigidly anchored to the blister, sliding in cleanly from outside the bottom-right edge.
        Vec delta = packPos.sub(seqPack);
        Vec leadPos = toVec(seq.packHand()).add(delta)
                .add(new Vec(leadOffset * 0.10F, -leadOffset * 0.26F, leadOffset * 0.14F));
        Vec leadRot = toVec(seq.packHandRotation());

        // Free palm already starts low off-screen in CaffeineUseSequence; add a gentle entry ease for wide FOVs.
        Vec freePos = toVec(seq.palm()).add(new Vec(-freeOffset * 0.04F, -freeOffset * 0.22F, freeOffset * 0.08F));
        Vec freeRot = toVec(seq.palmRotation());

        Vec tabPos = toVec(seq.tablet()).add(new Vec(-freeOffset * 0.04F, -freeOffset * 0.22F, freeOffset * 0.08F));
        return new Frame(
                packPos, packRot, packScale,
                leadPos, leadRot,
                freePos, freeRot,
                tabPos, freeRot, seq.tabletScale() * blend,
                seq.cellCollapse(), armReach);
    }

    private static Frame sampleMedkit(float progress, float blend, float leadOffset, float freeOffset, float armReach) {
        MedkitUseSequence.Pose seq = MedkitUseSequence.at(progress);
        Vec vPos = new Vec(PIVOT_X, PIVOT_Y + 1.0F / 16.0F, PIVOT_Z);
        Vec vRot = new Vec(MedkitUseSequence.HELD_PITCH, 162.0F, -6.0F);

        Vec seqKit = toVec(seq.kit());
        Vec seqKitRot = toVec(seq.kitRotation());
        Vec kitPos = mix(vPos, seqKit, blend);
        Vec kitRot = mix(vRot, seqKitRot, blend);

        // Supporting hand tracks the plastic case tightly with a clean arrival from outside the view edge.
        Vec delta = kitPos.sub(seqKit);
        Vec supportPos = toVec(seq.supportHand()).add(delta)
                .add(new Vec(leadOffset * 0.10F, -leadOffset * 0.26F, leadOffset * 0.14F));
        Vec supportRot = toVec(seq.supportRotation());

        Vec freePos = toVec(seq.workingHand()).add(new Vec(-freeOffset * 0.04F, -freeOffset * 0.28F, freeOffset * 0.08F));
        Vec freeRot = toVec(seq.handRotation());

        Vec tabPos = toVec(seq.tablet()).add(new Vec(-freeOffset * 0.04F, -freeOffset * 0.28F, freeOffset * 0.08F));
        return new Frame(
                kitPos, kitRot, 0.64F,
                supportPos, supportRot,
                freePos, freeRot,
                tabPos, freeRot, seq.tabletScale() * blend,
                seq.open() * blend, armReach);
    }

    private static Frame sampleCocktail(float progress, float blend, float leadOffset, float freeOffset, float armReach) {
        MedCocktailUseSequence.Pose seq = MedCocktailUseSequence.at(progress);
        Vec vPos = new Vec(PIVOT_X, PIVOT_Y + 1.0F / 16.0F, PIVOT_Z);
        Vec vRot = new Vec(0.0F, 0.0F, 8.0F);

        Vec seqSyr = toVec(seq.syringe());
        Vec seqSyrRot = toVec(seq.syringeRotation());
        Vec syrPos = mix(vPos, seqSyr, blend);
        Vec syrRot = mix(vRot, seqSyrRot, blend);
        float syrScale = lerp(0.55F, MedCocktailUseSequence.SCALE, blend);

        Vec delta = syrPos.sub(seqSyr);
        Vec leadPos = toVec(seq.workingHand()).add(delta)
                .add(new Vec(leadOffset * 0.10F, -leadOffset * 0.24F, leadOffset * 0.12F));
        Vec leadRot = toVec(seq.handRotation());

        Vec freePos = toVec(seq.targetHand()).add(new Vec(-freeOffset * 0.04F, -freeOffset * 0.22F, freeOffset * 0.08F));
        Vec freeRot = toVec(seq.targetRotation());

        return new Frame(
                syrPos, syrRot, syrScale,
                leadPos, leadRot,
                freePos, freeRot,
                Vec.ZERO, Vec.ZERO, 0.0F,
                seq.dose(), armReach);
    }

    /** Exact vanilla held pose for seamless entry and early-cancel return. */
    static Frame vanillaFrame(Kind kind) {
        return switch (kind) {
            case TABLETS -> new Frame(
                    new Vec(PIVOT_X, PIVOT_Y, PIVOT_Z), new Vec(0.0F, -20.0F, 15.0F), 0.50F,
                    new Vec(PIVOT_X + 0.26F, PIVOT_Y - 0.34F, PIVOT_Z + 0.16F), new Vec(-14.0F, -14.0F, 18.0F),
                    new Vec(-0.38F, -0.96F, -0.54F), new Vec(-18.0F, 16.0F, -50.0F),
                    Vec.ZERO, Vec.ZERO, 0.0F, 0.0F, 0.0F);
            case MEDKIT -> new Frame(
                    new Vec(PIVOT_X, PIVOT_Y + 1.0F / 16.0F, PIVOT_Z),
                    new Vec(MedkitUseSequence.HELD_PITCH, 162.0F, -6.0F), 0.64F,
                    new Vec(PIVOT_X + 0.28F, PIVOT_Y - 0.34F, PIVOT_Z + 0.20F), new Vec(-14.0F, -10.0F, 20.0F),
                    new Vec(-0.30F, -0.96F, -0.66F), new Vec(-18.0F, 14.0F, -48.0F),
                    Vec.ZERO, Vec.ZERO, 0.0F, 0.0F, 0.0F);
            case MEDCOCKTAIL -> new Frame(
                    new Vec(PIVOT_X, PIVOT_Y + 1.0F / 16.0F, PIVOT_Z), new Vec(0.0F, 0.0F, 8.0F), 0.55F,
                    new Vec(PIVOT_X + 0.22F, PIVOT_Y - 0.32F, PIVOT_Z + 0.16F), new Vec(-12.0F, -12.0F, 32.0F),
                    new Vec(-0.38F, -0.96F, -0.58F), new Vec(-14.0F, 0.0F, -67.0F),
                    Vec.ZERO, Vec.ZERO, 0.0F, 0.0F, 0.0F);
        };
    }

    /** Cancellation target: item returns cleanly to vanilla pose while helper arm drops out of view. */
    private static Frame returnTargetFrame(Kind kind, Frame from) {
        Frame base = vanillaFrame(kind);
        // Keep collapsed blister cell or spent plunger frozen while returning; close medkit lid gently.
        float targetAux = kind == Kind.MEDKIT ? 0.0F : from.aux();
        return new Frame(
                base.itemPos(), base.itemRot(), base.itemScale(),
                base.leadHandPos(), base.leadHandRot(),
                base.freeHandPos(), base.freeHandRot(),
                from.tabletPos(), from.tabletRot(), 0.0F,
                targetAux, 0.0F);
    }

    /** Completion target: already lowered at end of use, so continue calmly below the view. */
    private static Frame stowedFrame(Kind kind, Frame from) {
        return new Frame(
                from.itemPos().add(new Vec(0.05F, -0.26F, 0.04F)), from.itemRot(), from.itemScale(),
                from.leadHandPos().add(new Vec(0.05F, -0.26F, 0.04F)), from.leadHandRot(),
                from.freeHandPos().add(new Vec(-0.05F, -0.24F, 0.04F)), from.freeHandRot(),
                from.tabletPos(), from.tabletRot(), 0.0F,
                kind == Kind.MEDKIT ? 0.0F : from.aux(), 0.0F);
    }

    private static Frame sanitize(Frame result, float baseTabletScale) {
        return new Frame(
                result.itemPos(), result.itemRot(), Math.max(0.05F, result.itemScale()),
                result.leadHandPos(), result.leadHandRot(),
                result.freeHandPos(), result.freeHandRot(),
                result.tabletPos(), result.tabletRot(), clamp(baseTabletScale),
                clamp(result.aux()), clamp(result.armAlpha()));
    }

    private static float blendInTicks(Kind kind) {
        return switch (kind) {
            case TABLETS -> 5.0F;
            case MEDKIT -> 5.5F;
            case MEDCOCKTAIL -> 4.0F;
        };
    }

    private static float inertiaFrequency(Kind kind) {
        return switch (kind) {
            case TABLETS -> 0.56F;
            case MEDKIT -> 0.44F;
            case MEDCOCKTAIL -> 0.60F;
        };
    }

    private static float precisionAt(Kind kind, float progress) {
        return switch (kind) {
            case TABLETS -> {
                float pressWin = MedicalMotionTrack.pulse(progress, 0.18F, 0.35F, 0.50F);
                float mouthWin = MedicalMotionTrack.pulse(progress, 0.58F, 0.74F, 0.88F);
                yield Math.min(1.0F, 0.25F + Math.max(pressWin, mouthWin) * 0.75F);
            }
            case MEDKIT -> {
                float trayWin = MedicalMotionTrack.pulse(progress, 0.12F, 0.32F, 0.46F);
                float mouthWin = MedicalMotionTrack.pulse(progress, 0.48F, 0.64F, 0.76F);
                yield Math.min(1.0F, 0.25F + Math.max(trayWin, mouthWin) * 0.70F);
            }
            case MEDCOCKTAIL -> {
                float jabWin = MedicalMotionTrack.phase(progress, 0.20F, 0.34F)
                        * (1.0F - MedicalMotionTrack.phase(progress, 0.78F, 0.92F));
                yield Math.min(1.0F, 0.30F + jabWin * 0.70F);
            }
        };
    }

    /** Cubic Hermite residual: matches initial displacement & velocity, ends at zero displacement & velocity. */
    private static Frame residual(Frame displacement, Frame velocity, float elapsed, float duration) {
        if (displacement == null) return Frame.ZERO;
        float u = clamp(elapsed / Math.max(0.001F, duration));
        float u2 = u * u;
        float u3 = u2 * u;
        float h00 = 2.0F * u3 - 3.0F * u2 + 1.0F;
        float h10 = (u3 - 2.0F * u2 + u) * duration;
        return displacement.scale(h00).add(velocity.scale(h10));
    }

    private static Vec mix(Vec a, Vec b, float t) {
        return new Vec(lerp(a.x, b.x, t), lerp(a.y, b.y, t), lerp(a.z, b.z, t));
    }

    private static Vec toVec(CaffeineUseSequence.Point p) {
        return new Vec(p.x(), p.y(), p.z());
    }

    private static Vec toVec(MedkitUseSequence.Point p) {
        return new Vec(p.x(), p.y(), p.z());
    }

    private static Vec toVec(MedCocktailUseSequence.Point p) {
        return new Vec(p.x(), p.y(), p.z());
    }

    /** Analytically integrated critically damped spring (zero overshoot, zero wobble). */
    private static final class Spring {
        private final float frequency;
        private float value, speed, previous, previousSpeed, target;

        Spring(float frequency) {
            this.frequency = frequency;
        }

        void tick(float target) {
            previous = value;
            previousSpeed = speed;
            this.target = target;
            float d = value - target;
            float impulse = speed + frequency * d;
            float decay = (float) Math.exp(-frequency);
            value = target + (d + impulse) * decay;
            speed = (speed - frequency * impulse) * decay;
        }

        float sample(float partial) {
            float t = clamp(partial);
            float d = previous - target;
            float impulse = previousSpeed + frequency * d;
            return target + (d + impulse * t) * (float) Math.exp(-frequency * t);
        }
    }
}
