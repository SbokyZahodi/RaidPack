package com.raidpack.ai.tactics;

/**
 * Per-weapon balance overrides applied strictly to NPC shooters.
 *
 * <p>Player-facing TaCZ data packs (such as {@code zz_project_y_weapon_balance.zip}
 * raising FN FAL base damage from 13 to 20 and softening its distance falloff)
 * affect the shared gun definition. Without an NPC-side counter-scale, veteran
 * operators firing recoil-free full-auto FAL bursts far out-DPS peer rifles and
 * master-tier weapons. Kept pure Java so standalone checks run without Minecraft.</p>
 */
public final class NpcWeaponBalance {
    /** Baseline bullet damage multiplier for ranked Project Y NPCs. */
    public static final float BASE_BULLET_DAMAGE_MULTIPLIER = 0.65F;
    /** TaCZ gun id of the FN FAL battle rifle. */
    public static final String FN_FAL_ID = "tacz:fn_fal";
    /**
     * Extra damage scale for NPC-fired FN FAL bullets on top of {@link #BASE_BULLET_DAMAGE_MULTIPLIER}.
     * Offsets the player balance pack (18 auto / 20 semi -> 5.85 auto / 6.50 semi NPC damage),
     * bringing the rifle back in line with veteran peers (AK-47, HK G3, M16A1).
     */
    public static final float FN_FAL_DAMAGE_SCALE = 0.50F;
    /**
     * Extra aim deviation multiplier for NPC-fired FN FAL bullets, compensating for
     * heavy .308 full-auto recoil and the flatter 60 m damage plateau of the player balance pack.
     */
    public static final double FN_FAL_AIM_DEVIATION_SCALE = 1.25D;

    private NpcWeaponBalance() {}

    /** Weapon-specific damage multiplier for an NPC shooter (1.0 for unaffected guns). */
    public static float weaponDamageScale(String gunId) {
        return FN_FAL_ID.equals(gunId) ? FN_FAL_DAMAGE_SCALE : 1.0F;
    }

    /** Total bullet damage multiplier applied in {@code EntityHurtByGunEvent.Pre} for NPC hits. */
    public static float bulletDamageMultiplier(String gunId) {
        return BASE_BULLET_DAMAGE_MULTIPLIER * weaponDamageScale(gunId);
    }

    /** Weapon-specific aim deviation multiplier for NPC shots (1.0 for unaffected guns). */
    public static double aimDeviationScale(String gunId) {
        return FN_FAL_ID.equals(gunId) ? FN_FAL_AIM_DEVIATION_SCALE : 1.0D;
    }
}
