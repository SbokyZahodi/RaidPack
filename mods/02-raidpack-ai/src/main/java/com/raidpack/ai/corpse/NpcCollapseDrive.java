package com.raidpack.ai.corpse;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Random;

/**
 * Humanoid death impact, muscle-tone collapse and multi-archetype pose variety.
 *
 * <p>Combines localized hit physics (headshot whip, shoulder spin, shotgun knockback,
 * belly fold, anomaly spasm) with seeded collapse archetypes so two NPCs shot from
 * the same angle never fold into matching poses, and no body freezes upright.</p>
 */
public final class NpcCollapseDrive implements CorpseDrive {
    private static final int TORSO = 0, HEAD = 1, ARM_RIGHT = 2, ARM_LEFT = 3, LEG_RIGHT = 4, LEG_LEFT = 5;
    private static final int BONES = 6;

    private static final float MAX_STEER_RATE = 10F;
    private static final int MAX_TRACKED_TICKS = 1000;

    private static final float TWIST_MIN_RATE = .45F, TWIST_MAX_RATE = 1.55F;
    private static final float LEAN_MIN_RATE = .35F, LEAN_MAX_RATE = 1.10F;
    private static final float KIND_VARIATION = .18F;
    private static final float LIMB_VARIATION = .14F;
    private static final float SECONDARY_LIMB = .75F;

    // Spawn stance (arms only) to avoid a first-frame snap from weapon-hold to hanging arms.
    private static final float STANCE_SWING_LEAD_DEG = 31F, STANCE_SWING_OFF_DEG = 23F;
    private static final float STANCE_ADDUCT_LEAD_DEG = 9F, STANCE_ADDUCT_OFF_DEG = 6F;
    private static final float DEG = (float) (Math.PI / 180);

    // Substep-balanced brace multipliers (applied per tick via pow(1/SUBSTEPS) in CorpseRig).
    private static final float BRACE_ARM_LEAD = .55F, BRACE_ARM_OFF = .68F;
    private static final float BRACE_LEG_SUPPORT = .78F, BRACE_LEG_GIVE = .90F;
    private static final float BRACE_HEAD = 1F;

    private static final float HEADSHOT_HEAD_RATE = 4.2F;
    private static final float HEADSHOT_TORSO_RATE = 1.85F;
    private static final float HEADSHOT_LEG_RATE = 1.65F;
    private static final float HEADSHOT_ARM_OUT_RATE = 2.1F;
    private static final float HEADSHOT_ARM_LAG_RATE = 1.1F;

    private static final float TORSO_WHIP_RATE = 3.1F;
    private static final float TORSO_DRIFT_RATE = 1.55F;
    private static final float TORSO_HEAD_LAG_RATE = 2.1F;
    private static final float TORSO_STEP_RATE = .55F;
    private static final float TORSO_KNEE_RATE = 1.9F;
    private static final float TORSO_REACH_RATE = 3.3F;
    private static final float TORSO_SWING_OUT_RATE = 2.4F;

    private static final float LIMB_TORSO_RATE = 2.1F;
    private static final float LIMB_HEAD_RATE = 1.2F;
    private static final float LIMB_LEG_RATE = 2.9F;
    private static final float LIMB_BRACE_RATE = 3.4F;

    private static final float BLAST_TORSO_RATE = 4.6F;
    private static final float BLAST_TORSO_MIN = 3.4F, BLAST_TORSO_MAX = 5.8F;
    private static final float BLAST_LIMB_RATE = 6.0F;
    private static final float BLAST_LIMB_MIN = 4.2F, BLAST_LIMB_MAX = 7.6F;
    private static final float BLAST_TAIL = .25F;
    private static final float BLAST_TORSO_TWIST_MIX = .35F, BLAST_TORSO_LEAN_MIX = .35F;
    private static final float BLAST_LIMB_OUT_MIX = .8F, BLAST_LIMB_Y_MIX = .25F, BLAST_LIMB_LEAN_MIX = .3F;
    private static final float BLAST_MOMENTUM_GAIN = .18F;
    private static final int BLAST_ACTIVE_TICKS = 2;

    private static final float FALL_TORSO_RATE = 1.1F;
    private static final float FALL_HEAD_RATE = .6F;
    private static final float FALL_ARM_RATE = .9F, FALL_ARM_IN_RATE = .45F;
    private static final float FALL_LEG_RATE = 1.0F, FALL_LEG_IN_RATE = .35F;

    // Anomaly / generic collapse: decisive sideways/twisted topple so the body never freezes upright.
    private static final float GENERIC_TORSO_RATE = 2.55F;
    private static final float GENERIC_HEAD_RATE = 1.4F;
    private static final float GENERIC_LEG_OUT_RATE = 2.1F;
    private static final float GENERIC_ARM_BRACE_RATE = 1.7F, GENERIC_ARM_OUT_RATE = 1.9F;
    private static final float GENERIC_SECONDARY = .82F;

    private static final float DROP_HEADSHOT = 2.4F, DROP_TORSO = 1.65F, DROP_LIMB = 2.85F,
            DROP_FALL = .65F, DROP_GENERIC = 1.95F, DROP_BLAST = 0F;

    /** Distinct collapse archetypes so identical hits produce varied resting silhouettes. */
    private enum Archetype {
        BACK_SPRAWL,      // thrown onto back, arms splayed wide
        SIDE_ROLL,        // twisted through a shoulder onto one side
        FOLD_FORWARD,     // doubles forward around the waist, face-down / three-quarter
        CRUMPLE_DROP,     // knees buckle fast, slumps sideways into a compact curl
        TWIST_OVERHEAD    // spins ~60-90° with one arm flung overhead
    }

    private final NpcDeathKind kind;
    private final DeathImpact impact;
    private final Archetype archetype;
    private final int limpTicks;
    private final int inactiveTick;
    private final float kindGain;
    private final float momentumGain;
    private final float facingYaw;
    private final Vector3f worldFallDir = new Vector3f();
    private final Vector3f pitchAxis = new Vector3f();
    private final Vector3f rollAxis = new Vector3f();
    private final float[] limbGain = new float[BONES];
    private final Quaternionf[] stance = new Quaternionf[BONES];
    private final Vector3f[] release = new Vector3f[BONES];
    private final int primaryArm;
    private final int firstLeg;
    private final int fallSideArm;
    private final float twistSign, twistRate;
    private final float leanSign, sideRate;
    private final float stepSign;
    private final float dropGain;
    private final int dropStartTick, dropPeakTick;
    private final float armAsymmetryRight, armAsymmetryLeft;
    private final float legSpreadRight, legSpreadLeft;
    private final Vector3f blastDirection = new Vector3f();
    private int tick;

    public NpcCollapseDrive(NpcDeathKind kind, int seed, float yaw, Vector3f fallDirection,
                            Vector3f movement) {
        this(kind, seed, yaw, fallDirection, movement, DeathImpact.NONE);
    }

    public NpcCollapseDrive(NpcDeathKind kind, int seed, float yaw, Vector3f fallDirection,
                            Vector3f movement, DeathImpact impact) {
        if (kind == null) throw new IllegalArgumentException("Death kind required");
        this.kind = kind;
        this.impact = impact == null ? DeathImpact.NONE : impact;
        limpTicks = kind.limpTicks();
        inactiveTick = kind == NpcDeathKind.BLAST ? BLAST_ACTIVE_TICKS : limpTicks;
        facingYaw = Float.isFinite(yaw) ? yaw : 0F;

        Random random = new Random(seed);
        boolean rightArmFirst = random.nextBoolean();
        boolean rightLegFirst = random.nextBoolean();
        boolean twistRight = this.impact.force > 0.1F && Math.abs(this.impact.hitLateral) > 0.22F
                ? this.impact.hitLateral > 0F
                : random.nextBoolean();
        boolean leanRight = random.nextBoolean();
        boolean stepBackward = random.nextBoolean();
        float twist = TWIST_MIN_RATE + random.nextFloat() * (TWIST_MAX_RATE - TWIST_MIN_RATE);
        float lean = LEAN_MIN_RATE + random.nextFloat() * (LEAN_MAX_RATE - LEAN_MIN_RATE);
        kindGain = 1F - KIND_VARIATION + random.nextFloat() * (2F * KIND_VARIATION);

        // Select collapse archetype biased by hit location while still varying across seeds.
        int roll = random.nextInt(100);
        if (kind == NpcDeathKind.LIMB || (this.impact.force > 0.1F && this.impact.hitHeight < 0.50F && roll < 65)) {
            archetype = roll < 50 ? Archetype.FOLD_FORWARD : Archetype.CRUMPLE_DROP;
        } else if (this.impact.force > 0.1F && Math.abs(this.impact.hitLateral) > 0.35F && roll < 70) {
            archetype = roll < 45 ? Archetype.SIDE_ROLL : Archetype.TWIST_OVERHEAD;
        } else if (this.impact.force > 0.95F && roll < 55) {
            archetype = roll < 35 ? Archetype.BACK_SPRAWL : Archetype.TWIST_OVERHEAD;
        } else {
            Archetype[] all = Archetype.values();
            archetype = all[random.nextInt(all.length)];
        }

        primaryArm = rightArmFirst ? ARM_RIGHT : ARM_LEFT;
        firstLeg = rightLegFirst ? LEG_RIGHT : LEG_LEFT;
        for (int bone = 0; bone < BONES; bone++) limbGain[bone] = 1F;
        limbGain[primaryArm] = 1F + random.nextFloat() * LIMB_VARIATION;
        limbGain[primaryArm == ARM_RIGHT ? ARM_LEFT : ARM_RIGHT] = 1F - random.nextFloat() * LIMB_VARIATION;
        limbGain[firstLeg] = 1F + random.nextFloat() * LIMB_VARIATION;
        limbGain[firstLeg == LEG_RIGHT ? LEG_LEFT : LEG_RIGHT] = 1F - random.nextFloat() * LIMB_VARIATION;

        armAsymmetryRight = signed(random);
        armAsymmetryLeft = signed(random);
        legSpreadRight = random.nextFloat();
        legSpreadLeft = random.nextFloat();

        twistSign = twistRight ? 1F : -1F;
        leanSign = leanRight ? 1F : -1F;
        twistRate = twistSign * twist;
        sideRate = leanSign * lean;
        stepSign = stepBackward ? 1F : -1F;

        float dirX = fallDirection == null ? 0F : fallDirection.x;
        float dirZ = fallDirection == null ? 0F : fallDirection.z;
        if (!Float.isFinite(dirX)) dirX = 0F;
        if (!Float.isFinite(dirZ)) dirZ = 0F;
        float length = (float) Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (!(length > 1e-4F)) {
            float angle = facingYaw + random.nextFloat() * (float) Math.PI * 2F;
            dirX = (float) Math.sin(angle);
            dirZ = (float) Math.cos(angle);
            length = 1F;
        }
        dirX /= length;
        dirZ /= length;

        // Vary the fall vector slightly per seed (wider on side rolls / crumples) so bodies don't line up.
        float yawJitter = (random.nextFloat() - 0.5F) * (archetype == Archetype.SIDE_ROLL ? 0.95F : 0.55F);
        float cosJ = (float) Math.cos(yawJitter), sinJ = (float) Math.sin(yawJitter);
        float jx = dirX * cosJ - dirZ * sinJ;
        float jz = dirX * sinJ + dirZ * cosJ;
        worldFallDir.set(jx, 0F, jz).normalize();

        Quaternionf toLocal = new Quaternionf().rotationY(facingYaw).conjugate();
        pitchAxis.set(worldFallDir.z, 0F, -worldFallDir.x).rotate(toLocal);
        rollAxis.set(worldFallDir.x, 0F, worldFallDir.z).rotate(toLocal);
        fallSideArm = rollAxis.x > .05F ? ARM_RIGHT : rollAxis.x < -.05F ? ARM_LEFT
                : (rightArmFirst ? ARM_RIGHT : ARM_LEFT);

        Quaternionf rotation = new Quaternionf();
        for (int bone = 0; bone < BONES; bone++) stance[bone] = new Quaternionf();
        if (kind != NpcDeathKind.BLAST && kind != NpcDeathKind.FALL) {
            for (int bone = ARM_RIGHT; bone <= ARM_LEFT; bone++) {
                boolean lead = bone == primaryArm;
                float swing = (lead ? STANCE_SWING_LEAD_DEG : STANCE_SWING_OFF_DEG) * DEG * limbGain[bone];
                float adduct = (lead ? STANCE_ADDUCT_LEAD_DEG : STANCE_ADDUCT_OFF_DEG) * DEG * limbGain[bone];
                float inward = bone == ARM_RIGHT ? -1F : 1F;
                stance[bone].rotationY(inward * adduct).mul(rotation.rotationX(-swing));
            }
        }

        float moveX = movement == null ? 0F : movement.x;
        float moveZ = movement == null ? 0F : movement.z;
        if (!Float.isFinite(moveX)) moveX = 0F;
        if (!Float.isFinite(moveZ)) moveZ = 0F;
        float travel = (float) Math.sqrt(moveX * moveX + moveZ * moveZ);
        momentumGain = 1F + BLAST_MOMENTUM_GAIN * Math.min(1F, travel);

        float peakSpeed;
        int start;
        int peak;
        switch (kind) {
            case HEADSHOT -> { peakSpeed = DROP_HEADSHOT; start = 0; peak = 1; }
            case TORSO -> { peakSpeed = DROP_TORSO; start = 1; peak = 4; }
            case LIMB -> { peakSpeed = DROP_LIMB; start = 0; peak = 2; }
            case FALL -> { peakSpeed = DROP_FALL; start = 0; peak = 1; }
            case GENERIC -> { peakSpeed = DROP_GENERIC; start = 0; peak = 3; }
            default -> { peakSpeed = DROP_BLAST; start = 0; peak = 0; }
        }
        dropStartTick = start;
        dropPeakTick = Math.min(peak, limpTicks);
        float highest = 0F;
        for (int t = 0; t < limpTicks; t++) {
            highest = Math.max(highest, dropEnvelope(t) * toneAt(t, limpTicks));
        }
        dropGain = peakSpeed > 0F && highest > 1e-4F ? peakSpeed / highest : 0F;

        // Expressive, archetype-aware limb release once the torso commits to the fall.
        int looseArm = random.nextBoolean() ? ARM_RIGHT : ARM_LEFT;
        int looseLeg = random.nextBoolean() ? LEG_RIGHT : LEG_LEFT;
        release[HEAD] = new Vector3f(2.2F * signed(random), 5.5F * signed(random), 2.5F * signed(random));
        for (int bone = ARM_RIGHT; bone <= ARM_LEFT; bone++) {
            float s = side(bone);
            boolean wide = bone == looseArm;
            float spread = wide ? (5.5F + 3.5F * random.nextFloat()) : (1.5F + 2.5F * random.nextFloat());
            float swing;
            if (archetype == Archetype.TWIST_OVERHEAD && wide) {
                swing = -(6.5F + 2.5F * random.nextFloat()); // flung overhead
            } else if (archetype == Archetype.BACK_SPRAWL) {
                swing = -3.0F * random.nextFloat() + 2.0F * signed(random);
                spread += 2.0F;
            } else if (archetype == Archetype.FOLD_FORWARD) {
                swing = -(4.0F + 2.5F * random.nextFloat());
                spread *= 0.65F;
            } else {
                swing = 4.2F * signed(random);
            }
            release[bone] = new Vector3f(swing, 1.5F * signed(random), s * spread);
        }
        for (int bone = LEG_RIGHT; bone <= LEG_LEFT; bone++) {
            float s = side(bone);
            boolean loose = bone == looseLeg;
            float spread = loose ? (3.8F + 2.6F * random.nextFloat()) : (0.8F + 1.5F * random.nextFloat());
            float swing = loose
                    ? (-5.5F * random.nextFloat() + 2.0F)
                    : (3.2F * signed(random));
            release[bone] = new Vector3f(swing, 1.4F * signed(random), s * spread);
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
    public void initialImpulse(int bone, Vector3f linearOut, Vector3f angularOut) {
        linearOut.zero();
        angularOut.zero();
        if (bone < 0 || bone >= BONES) return;

        float f = impact.force;
        if (f <= 1e-4F) return;

        Vector3f hitDir = impact.direction(new Vector3f());
        if (hitDir.lengthSquared() < 1e-4F) hitDir.set(worldFallDir);
        Vector3f horiz = new Vector3f(hitDir.x, 0F, hitDir.z);
        if (horiz.lengthSquared() > 1e-4F) horiz.normalize();
        else horiz.set(worldFallDir);

        // World pitch axis tipping away from the shot.
        Vector3f tipAxis = new Vector3f(horiz.z, 0F, -horiz.x);
        float cappedForce = Math.min(1.6F, f);

        if (kind == NpcDeathKind.BLAST || impact.explosion) {
            float push = 2.8F + cappedForce * 2.4F;
            float lift = 1.1F + cappedForce * 0.9F;
            linearOut.set(horiz.x * push, lift, horiz.z * push);
            if (bone == TORSO) {
                angularOut.set(tipAxis).mul(4.5F + cappedForce * 2.0F);
                angularOut.y += twistSign * (2.5F + cappedForce);
            } else {
                angularOut.set(tipAxis).mul(5.0F * limbGain[bone]);
                angularOut.y += twistSign * 2.0F;
            }
            return;
        }

        // Gunfire / melee / anomaly impact: upper body carries more knockback than planted feet,
        // which naturally whips the torso backward and breaks vertical balance.
        float torsoPush = cappedForce * 2.05F;
        float upKick = cappedForce > 0.95F ? (cappedForce - 0.85F) * 0.85F : 0F;

        switch (bone) {
            case TORSO -> {
                linearOut.set(horiz.x * torsoPush, upKick, horiz.z * torsoPush);
                // High hits whip the torso back; belly hits fold it forward; side hits spin the shoulder.
                float pitchSign = impact.hitHeight < 0.48F ? -0.75F : 1.0F;
                angularOut.set(tipAxis).mul(pitchSign * (1.8F + cappedForce * 2.8F));
                angularOut.y += impact.hitLateral * cappedForce * 4.2F + twistSign * 0.8F;
            }
            case HEAD -> {
                if (kind == NpcDeathKind.HEADSHOT || impact.headshot) {
                    float headPush = torsoPush * 1.45F;
                    linearOut.set(horiz.x * headPush, upKick + 0.35F * cappedForce, horiz.z * headPush);
                    angularOut.set(tipAxis).mul(5.5F + cappedForce * 3.2F);
                    angularOut.y += impact.hitLateral * 4.0F + twistSign * 1.8F;
                } else {
                    linearOut.set(horiz.x * torsoPush * 0.55F, 0F, horiz.z * torsoPush * 0.55F);
                    angularOut.set(tipAxis).mul(-1.4F * cappedForce);
                }
            }
            case ARM_RIGHT, ARM_LEFT -> {
                boolean struckSide = (bone == ARM_RIGHT && impact.hitLateral > 0.22F)
                        || (bone == ARM_LEFT && impact.hitLateral < -0.22F);
                float armPush = torsoPush * (struckSide ? 1.35F : 0.72F);
                linearOut.set(horiz.x * armPush, struckSide ? 0.35F * cappedForce : 0F, horiz.z * armPush);
                if (struckSide) {
                    angularOut.set(tipAxis).mul(3.5F * cappedForce);
                    angularOut.y += side(bone) * 2.6F * cappedForce;
                }
            }
            default -> {
                // Legs absorb less horizontal push unless shot directly -> feet lag behind the torso!
                boolean legShot = kind == NpcDeathKind.LIMB;
                float legPush = torsoPush * (legShot ? 1.25F : 0.32F);
                linearOut.set(horiz.x * legPush, 0F, horiz.z * legPush);
                if (legShot) {
                    float legMult = bone == firstLeg ? 1.35F : 0.75F;
                    angularOut.set(tipAxis).mul(-4.2F * cappedForce * legMult);
                }
            }
        }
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
        out.y = -(dropGain * dropEnvelope(tick) * tone());
    }

    @Override
    public float brace(int bone, boolean contact) {
        if (!contact || kind == NpcDeathKind.BLAST || kind == NpcDeathKind.GENERIC) return 1F;
        float remain = tone();
        if (remain <= 0F) return 1F;
        float resistance;
        switch (bone) {
            case HEAD -> resistance = BRACE_HEAD;
            case ARM_RIGHT, ARM_LEFT -> resistance = bone == primaryArm ? BRACE_ARM_LEAD : BRACE_ARM_OFF;
            case LEG_RIGHT, LEG_LEFT -> resistance = bone == firstLeg ? BRACE_LEG_GIVE : BRACE_LEG_SUPPORT;
            default -> resistance = 1F;
        }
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

    // ---- Choreography per cause of death + archetype ------------------------

    private void headshot(int bone, int tick, Vector3f out) {
        float fade = decay(tick, 0, limpTicks);
        switch (bone) {
            case TORSO -> {
                float pitchDir = archetype == Archetype.FOLD_FORWARD ? -0.85F : 1.0F;
                out.fma(pitchDir * HEADSHOT_TORSO_RATE * kindGain * fade, pitchAxis);
                addCollapseBias(out, fade * 1.25F);
            }
            case HEAD -> {
                out.fma(-HEADSHOT_HEAD_RATE * kindGain * limbGain[HEAD] * decay(tick, 0, 2), pitchAxis);
                out.add(0F, twistSign * 2.2F * decay(tick, 0, 3), 0F);
            }
            case ARM_RIGHT, ARM_LEFT -> {
                float asym = bone == ARM_RIGHT ? armAsymmetryRight : armAsymmetryLeft;
                out.add(asym * 1.4F * fade, 0F, HEADSHOT_ARM_OUT_RATE * limbGain[bone] * fade * side(bone));
                out.fma(HEADSHOT_ARM_LAG_RATE * limbGain[bone] * fade, pitchAxis);
            }
            default -> {
                float spread = (bone == LEG_RIGHT ? legSpreadRight : legSpreadLeft) * 1.2F;
                out.fma(-HEADSHOT_LEG_RATE * kindGain * limbGain[bone] * fade, pitchAxis);
                out.add(0F, 0F, spread * fade * side(bone));
            }
        }
    }

    private void torso(int bone, int tick, Vector3f out) {
        float forceScale = 1F + Math.min(0.65F, impact.force * 0.45F);
        switch (bone) {
            case TORSO -> {
                switch (archetype) {
                    case FOLD_FORWARD -> {
                        // Doubles forward around the impact point, then rolls onto a shoulder.
                        out.fma(-TORSO_WHIP_RATE * 0.85F * kindGain * decay(tick, 0, 4), pitchAxis);
                        out.fma(leanSign * 1.65F * kindGain * window(tick, 2, 9), rollAxis);
                        addCollapseBias(out, decay(tick, 0, limpTicks) * 1.1F);
                    }
                    case SIDE_ROLL -> {
                        // Spins through the shoulder and drops hard onto one side.
                        out.fma(TORSO_WHIP_RATE * 0.72F * kindGain * forceScale * decay(tick, 0, 3), pitchAxis);
                        out.fma(leanSign * 2.35F * kindGain * decay(tick, 0, 7), rollAxis);
                        out.add(0F, twistSign * 2.4F * kindGain * decay(tick, 0, 6), 0F);
                    }
                    case CRUMPLE_DROP -> {
                        // Buckles fast and tips off-axis into a tight side-front heap.
                        out.fma(TORSO_WHIP_RATE * 0.65F * kindGain * decay(tick, 0, 3), pitchAxis);
                        out.fma(leanSign * 1.9F * kindGain * window(tick, 1, 8), rollAxis);
                        addCollapseBias(out, decay(tick, 0, limpTicks) * 1.3F);
                    }
                    case TWIST_OVERHEAD -> {
                        // Sharp spin + backward sprawl with one arm thrown up.
                        out.fma(TORSO_WHIP_RATE * 1.05F * kindGain * forceScale * decay(tick, 0, 4), pitchAxis);
                        out.add(0F, twistSign * 2.8F * kindGain * decay(tick, 0, 7), 0F);
                        out.fma(sideRate * 1.1F * decay(tick, 0, 8), rollAxis);
                    }
                    default -> { // BACK_SPRAWL
                        out.fma(TORSO_WHIP_RATE * kindGain * forceScale * decay(tick, 0, 3), pitchAxis);
                        out.fma(TORSO_DRIFT_RATE * kindGain * window(tick, 2, 8), pitchAxis);
                        addCollapseBias(out, decay(tick, 0, limpTicks));
                    }
                }
            }
            case HEAD -> {
                out.fma(-TORSO_HEAD_LAG_RATE * limbGain[HEAD] * decay(tick, 0, 4), pitchAxis);
                out.add(0F, twistSign * 1.1F * window(tick, 1, 6), leanSign * 0.9F * window(tick, 2, 7));
            }
            case ARM_RIGHT, ARM_LEFT -> {
                float asym = bone == ARM_RIGHT ? armAsymmetryRight : armAsymmetryLeft;
                if (archetype == Archetype.TWIST_OVERHEAD && bone == primaryArm) {
                    out.add(-3.8F * limbGain[bone] * window(tick, 1, 8), 0F,
                            2.5F * limbGain[bone] * window(tick, 1, 9) * side(bone));
                } else if (archetype == Archetype.BACK_SPRAWL) {
                    out.add(asym * 2.2F * window(tick, 1, 9), 0F,
                            (2.6F + 1.0F * Math.abs(asym)) * limbGain[bone] * window(tick, 2, 10) * side(bone));
                } else if (bone == fallSideArm) {
                    out.fma(-TORSO_REACH_RATE * limbGain[bone] * window(tick, 3, 11), pitchAxis);
                    out.add(0F, 0F, 1.2F * window(tick, 3, 10) * side(bone));
                } else {
                    out.add(asym * 1.8F * window(tick, 2, 10), 0F,
                            TORSO_SWING_OUT_RATE * limbGain[bone] * window(tick, 3, 12) * side(bone));
                }
            }
            default -> {
                float spread = (bone == LEG_RIGHT ? legSpreadRight : legSpreadLeft) * 1.45F;
                if (bone == firstLeg) {
                    out.fma(TORSO_KNEE_RATE * limbGain[bone] * window(tick, 1, 7), pitchAxis);
                    out.add(0F, 0F, spread * window(tick, 2, 9) * side(bone));
                } else {
                    out.fma(stepSign * TORSO_STEP_RATE * limbGain[bone] * window(tick, 1, 7), pitchAxis);
                    out.add(-1.1F * window(tick, 2, 8), 0F, spread * 0.6F * window(tick, 2, 9) * side(bone));
                }
            }
        }
    }

    private void limb(int bone, int tick, Vector3f out) {
        switch (bone) {
            case TORSO -> {
                out.fma(LIMB_TORSO_RATE * kindGain * decay(tick, 0, 5), pitchAxis);
                addCollapseBias(out, decay(tick, 0, 6) * 1.35F);
            }
            case HEAD -> out.fma(-LIMB_HEAD_RATE * limbGain[HEAD] * window(tick, 1, 6), pitchAxis);
            case ARM_RIGHT, ARM_LEFT -> {
                float lead = bone == primaryArm ? 1F : SECONDARY_LIMB;
                out.fma(-LIMB_BRACE_RATE * lead * limbGain[bone] * window(tick, 2, 8), pitchAxis);
                out.add(0F, 0F, 1.4F * limbGain[bone] * window(tick, 3, 8) * side(bone));
            }
            default -> {
                float lead = bone == firstLeg ? 1F : SECONDARY_LIMB;
                out.fma(-LIMB_LEG_RATE * lead * limbGain[bone] * decay(tick, 0, 5), pitchAxis);
                out.add(0F, 0F, 1.3F * lead * decay(tick, 0, 5) * side(bone));
            }
        }
    }

    private void blast(int bone, Vector3f out) {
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

    private void fall(int bone, int tick, Vector3f out) {
        float fade = decay(tick, 0, limpTicks);
        switch (bone) {
            case TORSO -> {
                out.fma(FALL_TORSO_RATE * kindGain * fade, pitchAxis);
                out.fma(leanSign * 0.9F * fade, rollAxis);
            }
            case HEAD -> out.fma(-FALL_HEAD_RATE * limbGain[HEAD] * fade, pitchAxis);
            case ARM_RIGHT, ARM_LEFT -> {
                out.fma(-FALL_ARM_RATE * limbGain[bone] * fade, pitchAxis);
                out.add(0F, 0F, -FALL_ARM_IN_RATE * limbGain[bone] * fade * side(bone));
            }
            default -> {
                out.fma(-FALL_LEG_RATE * limbGain[bone] * fade, pitchAxis);
                out.add(0F, 0F, -FALL_LEG_IN_RATE * limbGain[bone] * fade * side(bone));
            }
        }
    }

    /** Environment / anomaly: crisp jolt + decisive sideways-forward topple so it never freezes upright. */
    private void generic(int bone, int tick, Vector3f out) {
        float early = decay(tick, 0, 5);
        float mid = window(tick, 0, 8);
        switch (bone) {
            case TORSO -> {
                out.fma(leanSign * GENERIC_TORSO_RATE * kindGain * early, rollAxis);
                out.fma(1.65F * kindGain * mid, pitchAxis);
                addCollapseBias(out, early * 1.4F);
            }
            case HEAD -> {
                out.fma(leanSign * GENERIC_HEAD_RATE * mid, rollAxis);
                out.fma(-1.4F * early, pitchAxis);
            }
            case ARM_RIGHT, ARM_LEFT -> {
                if (bone == primaryArm) {
                    out.fma(-GENERIC_ARM_BRACE_RATE * limbGain[bone] * mid, pitchAxis);
                    out.add(0F, 0F, 1.5F * early * side(bone));
                } else {
                    out.add(0F, 0F, GENERIC_ARM_OUT_RATE * limbGain[bone] * mid * side(bone));
                }
            }
            default -> {
                float lead = bone == firstLeg ? 1F : GENERIC_SECONDARY;
                out.fma(-1.8F * lead * early, pitchAxis);
                out.add(0F, 0F, lead * limbGain[bone] * GENERIC_LEG_OUT_RATE * mid * side(bone));
            }
        }
    }

    private void addCollapseBias(Vector3f out, float envelope) {
        out.add(0F, twistRate * envelope, 0F);
        out.fma(sideRate * envelope, rollAxis);
    }

    private void addImpulse(Vector3f out, float rate) {
        float lengthSquared = blastDirection.lengthSquared();
        if (!(lengthSquared > 1e-8F)) return;
        out.fma(rate / (float) Math.sqrt(lengthSquared), blastDirection);
    }

    private float dropEnvelope(int tick) {
        if (tick <= dropStartTick || tick >= limpTicks) return 0F;
        if (tick <= dropPeakTick) {
            return smoothstep((tick - dropStartTick) / (float) (dropPeakTick - dropStartTick));
        }
        return 1F - smoothstep((tick - dropPeakTick) / (float) (limpTicks - dropPeakTick));
    }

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

    private static float smoothstep(float value) {
        float x = clamp01(value);
        return x * x * (3F - 2F * x);
    }

    private static float decay(int tick, int from, int to) {
        if (tick <= from) return 1F;
        if (tick >= to) return 0F;
        float remaining = 1F - (tick - from) / (float) (to - from);
        return remaining * remaining;
    }

    private static float window(int tick, int from, int to) {
        if (tick <= from || tick >= to) return 0F;
        float s = smoothstep((tick - from) / (float) (to - from));
        return 4F * s * (1F - s);
    }

    private static float side(int bone) {
        return bone == ARM_RIGHT || bone == LEG_RIGHT ? 1F : -1F;
    }
}
