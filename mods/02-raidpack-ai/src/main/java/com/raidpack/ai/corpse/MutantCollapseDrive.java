package com.raidpack.ai.corpse;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Random;

/**
 * Physical death impact and short muscle-fade drive for all Project Y mutants.
 *
 * <p>Replaces the old passive drop with species-aware mass, localized hit impact,
 * preserved sprint/leap momentum, and varied side/back/forward collapse rolls so
 * bloodsuckers, snorks, boars, chimeras and dogs fall like heavy creatures of bone
 * and muscle rather than folding into identical rags.</p>
 */
public final class MutantCollapseDrive implements CorpseDrive {
    private static final float MAX_STEER = 8.5F;
    private static final int MAX_TRACKED_TICKS = 1000;

    private enum Profile {
        BIPED,   // krovosos, snork
        HEAVY,   // boar, pseudogigant, flesh
        AGILE    // dog, pseudodog, cat, chimera, tushkan
    }

    private final CorpseSkeleton skeleton;
    private final String kind;
    private final Profile profile;
    private final DeathImpact impact;
    private final int limpTicks;
    private final float massScale;
    private final float rollSign;
    private final float twistSign;
    private final int archetype;
    private final Vector3f hitHoriz = new Vector3f();
    private final Vector3f worldRollAxis = new Vector3f();
    private final Vector3f worldTipAxis = new Vector3f();
    private final Vector3f rootLocalRoll = new Vector3f();
    private final Vector3f rootLocalTip = new Vector3f();
    private final float[] boneBias;
    private final float[] boneSign;
    private int tick;

    public MutantCollapseDrive(String kind, CorpseSkeleton skeleton, int seed, float yaw,
                               Vector3f movement, DeathImpact impact) {
        this.kind = kind == null ? "boar" : kind;
        this.skeleton = skeleton;
        this.impact = impact == null ? DeathImpact.NONE : impact;
        this.profile = profileOf(this.kind);
        this.massScale = massScaleOf(this.kind);
        this.limpTicks = this.impact.explosion ? 2 : (profile == Profile.HEAVY ? 7 : 5);

        Random random = new Random(seed);
        this.archetype = random.nextInt(4);
        this.rollSign = (this.impact.force > 0.15F && Math.abs(this.impact.hitLateral) > 0.25F)
                ? (this.impact.hitLateral > 0F ? 1F : -1F)
                : (random.nextBoolean() ? 1F : -1F);
        this.twistSign = random.nextBoolean() ? 1F : -1F;

        int n = skeleton.bones.length;
        this.boneBias = new float[n];
        this.boneSign = new float[n];
        for (int i = 0; i < n; i++) {
            boneBias[i] = 0.65F + random.nextFloat() * 0.7F;
            boneSign[i] = random.nextBoolean() ? 1F : -1F;
        }

        float facingYaw = Float.isFinite(yaw) ? yaw : 0F;
        Vector3f dir = this.impact.direction(new Vector3f());
        hitHoriz.set(dir.x, 0F, dir.z);
        if (hitHoriz.lengthSquared() < 1e-4F && movement != null) {
            hitHoriz.set(movement.x, 0F, movement.z);
        }
        if (hitHoriz.lengthSquared() < 1e-4F) {
            float angle = facingYaw + random.nextFloat() * (float) Math.PI * 2F;
            hitHoriz.set((float) Math.sin(angle), 0F, (float) Math.cos(angle));
        } else {
            hitHoriz.normalize();
        }

        // World forward vector of the mutant (yaw is already JOML counter-clockwise radians).
        float fwdX = (float) Math.sin(facingYaw);
        float fwdZ = (float) Math.cos(facingYaw);
        worldRollAxis.set(fwdX * rollSign, 0F, fwdZ * rollSign);
        worldTipAxis.set(hitHoriz.z, 0F, -hitHoriz.x);

        // Convert world tip/roll axes into the root body's local frame for consistent steering.
        int root = 0;
        while (root < n && !skeleton.bones[root].active()) root++;
        Quaternionf rootWorld = new Quaternionf().rotationY(facingYaw).mul(skeleton.restRotation[root]);
        Quaternionf invRoot = new Quaternionf(rootWorld).conjugate();
        rootLocalRoll.set(worldRollAxis).rotate(invRoot);
        rootLocalTip.set(worldTipAxis).rotate(invRoot);
    }

    private static Profile profileOf(String kind) {
        return switch (kind) {
            case "krovosos" -> Profile.BIPED;
            case "boar", "pseudogigant", "flesh" -> Profile.HEAVY;
            default -> Profile.AGILE;
        };
    }

    private static float massScaleOf(String kind) {
        return switch (kind) {
            case "pseudogigant" -> 0.40F;
            case "boar" -> 0.65F;
            case "flesh" -> 0.62F;
            case "chimera" -> 0.85F;
            case "krovosos" -> 0.90F;
            case "snork" -> 0.85F;
            case "dog", "pseudodog" -> 1.05F;
            case "cat" -> 1.20F;
            case "tushkan" -> 1.30F;
            default -> 0.90F;
        };
    }

    @Override
    public void stance(int bone, Quaternionf out) {
        // Keep exact idle pose on frame 0 so the transition from living mutant to ragdoll never pops.
        out.identity();
    }

    @Override
    public void initialImpulse(int bone, Vector3f linearOut, Vector3f angularOut) {
        linearOut.zero();
        angularOut.zero();
        if (bone < 0 || bone >= skeleton.bones.length || !skeleton.bones[bone].active()) return;

        String role = skeleton.bones[bone].role();
        float f = impact.force;

        if (impact.explosion) {
            float push = massScale * (2.6F + f * 2.2F);
            float lift = massScale * (1.1F + f * 0.9F);
            linearOut.set(hitHoriz.x * push, lift, hitHoriz.z * push);
            angularOut.set(worldTipAxis).mul(3.4F * boneBias[bone]);
            angularOut.fma(2.2F * rollSign, worldRollAxis);
            angularOut.y += twistSign * 2.4F;
            return;
        }

        // Scaled hit knockback: small calibers stagger, shotguns/rifles visibly shove the creature.
        boolean snork = "snork".equals(kind);
        float push = massScale * (f > 0.05F ? (0.35F + f * 2.05F) : 0.45F);
        float upKick = (f > 0.85F && profile != Profile.HEAVY && !snork) ? (f - 0.80F) * 0.65F * massScale : 0F;

        switch (role) {
            case "pelvis" -> {
                linearOut.set(hitHoriz.x * push, upKick, hitHoriz.z * push);
                if (profile == Profile.HEAVY) {
                    angularOut.set(worldRollAxis).mul(3.6F + f * 1.8F);
                    angularOut.fma(1.1F + f * 0.9F, worldTipAxis);
                } else if (profile == Profile.BIPED) {
                    float tipMult = archetype == 3 ? -0.7F : 1.0F;
                    float rollMult = 1.8F;
                    angularOut.set(worldTipAxis).mul(tipMult * (2.1F + f * 2.2F));
                    angularOut.fma(rollMult + f * 1.4F, worldRollAxis);
                    angularOut.y += impact.hitLateral * f * 3.0F + twistSign * 1.3F;
                } else if (snork) {
                    // Crouched snork: roll sideways off its wide arms/legs without popping upward
                    // or pitching back onto its seat with head sticking upright.
                    angularOut.set(worldRollAxis).mul(3.6F + f * 1.4F);
                    angularOut.fma(0.25F, worldTipAxis);
                    angularOut.y += twistSign * (1.0F + f * 0.9F);
                } else {
                    // Agile quadrupeds and tushkans: decisive side roll off their limbs.
                    float rollBase = "tushkan".equals(kind) ? 5.2F : 4.2F;
                    angularOut.set(worldRollAxis).mul(rollBase + f * 2.2F);
                    angularOut.fma(1.6F + f * 1.4F, worldTipAxis);
                    angularOut.y += twistSign * (1.8F + f * 1.8F);
                }
            }
            case "spine" -> {
                linearOut.set(hitHoriz.x * push * (snork ? 1.05F : 1.15F), upKick * 1.15F, hitHoriz.z * push * (snork ? 1.05F : 1.15F));
                angularOut.set(worldTipAxis).mul((snork ? 0.18F : (1.3F + f * 1.6F)) * boneBias[bone]);
                angularOut.fma(snork ? (3.2F + f * 1.2F) : (profile == Profile.HEAVY ? 3.2F : 3.8F), worldRollAxis);
                angularOut.y += impact.hitLateral * f * (snork ? 1.2F : 2.2F);
            }
            case "head" -> {
                if (impact.headshot) {
                    linearOut.set(hitHoriz.x * push * 1.35F, upKick + (snork ? 0.12F : 0.35F) * f, hitHoriz.z * push * 1.35F);
                    angularOut.set(worldTipAxis).mul(snork ? (1.8F + f * 1.2F) : (4.0F + f * 2.5F));
                    if (snork) angularOut.fma(2.6F, worldRollAxis);
                    angularOut.y += twistSign * (snork ? 1.4F : 2.2F);
                } else {
                    linearOut.set(hitHoriz.x * push * 0.9F, upKick * 0.5F, hitHoriz.z * push * 0.9F);
                    angularOut.set(worldTipAxis).mul((snork ? -0.35F : -0.9F) * f);
                    if (snork) angularOut.fma(2.4F, worldRollAxis);
                }
            }
            case "thigh", "calf", "lower_limb" -> {
                // Planted legs carry less horizontal shove and slip opposite the roll side so the body topples cleanly.
                float legRatio = profile == Profile.BIPED ? 0.38F : 0.45F;
                float slip = snork ? 0.90F : (profile == Profile.HEAVY ? 0.55F : 0.85F);
                linearOut.set(hitHoriz.x * push * legRatio + worldRollAxis.z * slip,
                        0F,
                        hitHoriz.z * push * legRatio - worldRollAxis.x * slip);
                angularOut.set(worldRollAxis).mul((snork ? 2.6F : 2.2F) * boneBias[bone]);
            }
            case "upperarm", "forearm" -> {
                float slip = snork ? 0.85F : (profile == Profile.HEAVY ? 0.45F : 0.70F);
                linearOut.set(hitHoriz.x * push * 0.80F + worldRollAxis.z * slip,
                        upKick * 0.6F,
                        hitHoriz.z * push * 0.80F - worldRollAxis.x * slip);
                angularOut.set(worldTipAxis).mul((snork ? 0.25F : 1.5F) * boneBias[bone]);
                angularOut.fma(snork ? 2.6F : 2.2F, worldRollAxis);
                angularOut.y += boneSign[bone] * (snork ? 0.7F : 1.2F);
            }
            default -> {
                linearOut.set(hitHoriz.x * push * 0.7F, 0F, hitHoriz.z * push * 0.7F);
            }
        }
    }

    @Override
    public void steer(int bone, Vector3f out) {
        out.zero();
        if (!active() || bone < 0 || bone >= skeleton.bones.length || !skeleton.bones[bone].active()) return;
        float fade = decay(tick, 0, limpTicks);
        String role = skeleton.bones[bone].role();
        if ("pelvis".equals(role)) {
            if (profile == Profile.HEAVY) {
                out.fma(3.2F * fade, rootLocalRoll);
                out.fma(0.95F * fade, rootLocalTip);
            } else if (profile == Profile.BIPED) {
                float pitch = (archetype == 3 ? -1.4F : 2.1F) * fade;
                float roll = (archetype == 1 || archetype == 2 ? 2.4F : 1.3F) * fade;
                out.fma(pitch, rootLocalTip);
                out.fma(roll, rootLocalRoll);
            } else {
                boolean snork = "snork".equals(kind);
                out.fma((snork ? 3.2F : ("tushkan".equals(kind) ? 4.4F : 3.5F)) * fade, rootLocalRoll);
                if (!snork) out.fma(1.3F * fade, rootLocalTip);
            }
        } else if ("spine".equals(role) && "snork".equals(kind)) {
            out.fma(2.4F * fade, rootLocalRoll);
        } else if ("thigh".equals(role) || "upperarm".equals(role)) {
            // Subtle per-limb variation so limbs don't settle symmetrically.
            out.set(boneSign[bone] * 0.75F * boneBias[bone] * fade,
                    0F,
                    rollSign * 0.65F * boneBias[bone] * fade);
        }
        if (out.lengthSquared() > MAX_STEER * MAX_STEER) out.normalize(MAX_STEER);
    }

    @Override
    public float brace(int bone, boolean contact) {
        if (!contact || !active() || impact.explosion) return 1F;
        String role = skeleton.bones[bone].role();
        if ("calf".equals(role) || "forearm".equals(role) || "lower_limb".equals(role)) {
            return 1F - 0.15F * tone();
        }
        return 1F;
    }

    @Override
    public void drop(Vector3f out) {
        out.zero();
        if (!active() || impact.explosion) return;
        if ("krovosos".equals(kind)) {
            // Upright bloodsucker sinks as its legs give out instead of tipping like a rigid board.
            out.y = -1.65F * tone();
        }
    }

    @Override
    public float tone() {
        if (tick >= limpTicks) return 0F;
        float r = 1F - tick / (float) limpTicks;
        return r * r;
    }

    @Override
    public boolean active() {
        return tick < limpTicks;
    }

    @Override
    public void advance() {
        if (tick < MAX_TRACKED_TICKS) tick++;
    }

    private static float decay(int tick, int from, int to) {
        if (tick <= from) return 1F;
        if (tick >= to) return 0F;
        float r = 1F - (tick - from) / (float) (to - from);
        return r * r;
    }
}
