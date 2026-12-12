package com.raidpack.ai.corpse;

import org.joml.Vector3f;

/**
 * Physical impact descriptor captured from the killing blow (gunshot, shotgun blast,
 * explosion, melee strike, or anomaly) without Minecraft dependencies so offline tests
 * can exercise localized reactions and momentum directly.
 */
public final class DeathImpact {
    public static final DeathImpact NONE = new DeathImpact(new Vector3f(), 0.62F, 0F, 0F, false, false, false);

    private final Vector3f hitDirection;
    public final float hitHeight;
    public final float hitLateral;
    public final float force;
    public final boolean headshot;
    public final boolean explosion;
    public final boolean anomaly;

    public DeathImpact(Vector3f hitDirection, float hitHeight, float hitLateral, float force,
                       boolean headshot, boolean explosion, boolean anomaly) {
        this.hitDirection = new Vector3f();
        if (hitDirection != null && hitDirection.isFinite()) {
            this.hitDirection.set(hitDirection);
            float len = this.hitDirection.length();
            if (len > 1e-4F) this.hitDirection.div(len);
            else this.hitDirection.zero();
        }
        this.hitHeight = clamp(Float.isFinite(hitHeight) ? hitHeight : 0.62F, 0F, 1F);
        this.hitLateral = clamp(Float.isFinite(hitLateral) ? hitLateral : 0F, -1F, 1F);
        this.force = clamp(Float.isFinite(force) ? force : 0F, 0F, 2.0F);
        this.headshot = headshot;
        this.explosion = explosion;
        this.anomaly = anomaly;
    }

    /** Copies the normalized world impact direction (zero when directionless). */
    public Vector3f direction(Vector3f out) {
        return out.set(hitDirection);
    }

    /** Maps raw hit damage (including multi-pellet shotgun bursts) to a normalized 0..1.5 impact force. */
    public static float forceFromDamage(float damage, boolean explosion, boolean headshot) {
        if (explosion) return clamp(1.15F + damage * 0.015F, 1.15F, 1.75F);
        if (damage <= 0F) return 0F;
        // ~6 dmg (pistol) -> 0.35, ~11 dmg (rifle) -> 0.58, ~24 dmg (sniper) -> 0.95, ~45+ (shotgun point-blank) -> 1.35
        float base = (float) (0.14 + Math.sqrt(Math.max(0F, damage)) * 0.175);
        if (headshot) base *= 0.85F; // headshots snap the head hard, less whole-body knockback than shotgun chest hits
        return clamp(base, 0.22F, 1.45F);
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : value > max ? max : value;
    }
}
