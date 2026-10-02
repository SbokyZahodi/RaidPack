package com.example.examplemod.combat;

import com.example.examplemod.armor.ArmorStats;

/**
 * Pure combat-feedback math: how hard a hit should punch the camera, how
 * loud it should read, and from which side it came. Client presentation and
 * the server packet both consume these numbers; nothing here touches
 * Minecraft types so the unit test can run without Forge.
 */
public final class CombatImpact {
    public enum Kind {
        BULLET,
        MUTANT
    }

    public static final float ARMOR_READ_THRESHOLD = 0.15F;
    public static final float MIN_AMOUNT = 0.05F;
    public static final float BULLET_TRAUMA_SCALE = 12.0F;
    public static final float MUTANT_TRAUMA_SCALE = 10.0F;
    public static final float YAW_KICK = 8.0F;
    public static final float PITCH_KICK = 6.0F;
    public static final float ROLL_KICK = 5.5F;
    public static final float FOV_KICK = 4.5F;
    public static final float MAX_PUNCH = 1.0F;

    private CombatImpact() {
    }

    public static Kind kindOf(ArmorStats.DamageCategory category) {
        if (category == ArmorStats.DamageCategory.BULLET) {
            return Kind.BULLET;
        }
        if (category == ArmorStats.DamageCategory.MUTANT) {
            return Kind.MUTANT;
        }
        return null;
    }

    public static boolean armored(ArmorStats stats, Kind kind) {
        if (stats == null || kind == null) {
            return false;
        }
        float protection = kind == Kind.BULLET ? stats.bullet() : stats.mutant();
        return protection >= ARMOR_READ_THRESHOLD;
    }

    /**
     * 0..1 trauma after armor. A typical rifle pellet lands around 0.5–0.8;
     * claws sit a little higher per point of damage so a mutant swipe still
     * reads as a body blow.
     */
    public static float trauma(float amount, Kind kind) {
        if (kind == null || amount < MIN_AMOUNT) {
            return 0.0F;
        }
        float scale = kind == Kind.BULLET ? BULLET_TRAUMA_SCALE : MUTANT_TRAUMA_SCALE;
        return clamp(amount / scale);
    }

    public static float yawTo(float dirX, float dirZ) {
        if (dirX == 0.0F && dirZ == 0.0F) {
            return 0.0F;
        }
        return (float) Math.toDegrees(Math.atan2(-dirX, dirZ));
    }

    /** 0 in front, +90 to the right, ±180 behind, −90 to the left. */
    public static float relativeYaw(float dirX, float dirZ, float lookYaw) {
        if (dirX == 0.0F && dirZ == 0.0F) {
            return 0.0F;
        }
        return wrapDegrees(yawTo(dirX, dirZ) - lookYaw);
    }

    /**
     * Camera is kicked away from the impact: a shot from the right yaws the
     * view left, a shot from the front ducks the pitch down.
     */
    public static Punch punch(float dirX, float dirZ, float lookYaw, float trauma) {
        float strength = clamp(trauma);
        if (strength <= 0.0F) {
            return Punch.NONE;
        }
        if (dirX == 0.0F && dirZ == 0.0F) {
            return new Punch(0.0F, strength, 0.0F, strength);
        }
        double relativeRad = Math.toRadians(relativeYaw(dirX, dirZ, lookYaw));
        float sin = (float) Math.sin(relativeRad);
        float cos = (float) Math.cos(relativeRad);
        return new Punch(
                clampSigned(-sin * strength),
                clampSigned(cos * strength),
                clampSigned(sin * strength),
                strength);
    }

    public static float clamp(float value) {
        if (value < 0.0F) {
            return 0.0F;
        }
        if (value > MAX_PUNCH) {
            return MAX_PUNCH;
        }
        return value;
    }

    public static float wrapDegrees(float value) {
        float wrapped = value % 360.0F;
        if (wrapped >= 180.0F) {
            wrapped -= 360.0F;
        }
        if (wrapped < -180.0F) {
            wrapped += 360.0F;
        }
        return wrapped;
    }

    public static float addPunch(float current, float delta) {
        float next = current + delta;
        if (next > MAX_PUNCH) {
            return MAX_PUNCH;
        }
        if (next < -MAX_PUNCH) {
            return -MAX_PUNCH;
        }
        return next;
    }

    private static float clampSigned(float value) {
        if (value > MAX_PUNCH) {
            return MAX_PUNCH;
        }
        if (value < -MAX_PUNCH) {
            return -MAX_PUNCH;
        }
        return value;
    }

    public record Punch(float yaw, float pitch, float roll, float trauma) {
        public static final Punch NONE = new Punch(0.0F, 0.0F, 0.0F, 0.0F);
    }
}
