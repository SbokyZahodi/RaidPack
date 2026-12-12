package com.raidpack.compat.tacz;

import net.minecraft.resources.ResourceLocation;

/** Pure checks for caliber armor penetration and shotgun balance; no Minecraft client or server is started. */
public final class TaczWeaponBalanceTest {
    public static void main(String[] args) {
        // Light calibers: 5%
        for (String id : new String[]{"9mm", "45acp", "22wmr", "12g"}) {
            checkFloat(0.05F, TaczWeaponBalance.armorPenetration(ammo(id)));
        }
        // Medium calibers: 10%
        for (String id : new String[]{"556x45", "58x42", "357mag", "57x28"}) {
            checkFloat(0.10F, TaczWeaponBalance.armorPenetration(ammo(id)));
        }
        // Medium-heavy calibers: 20%
        checkFloat(0.20F, TaczWeaponBalance.armorPenetration(ammo("762x39")));
        // Heavy & sniper calibers: 30%
        for (String id : new String[]{"308", "50ae", "500mag", "45_70", "792x57", "30_06", "338", "50bmg"}) {
            checkFloat(0.30F, TaczWeaponBalance.armorPenetration(ammo(id)));
        }
        // Explosives & unknown: 0%
        checkFloat(0.0F, TaczWeaponBalance.armorPenetration(ammo("40mm")));
        checkFloat(0.0F, TaczWeaponBalance.armorPenetration(ammo("rpg_rocket")));
        checkFloat(0.0F, TaczWeaponBalance.armorPenetration(null));

        // Linear scaling over TaCZ AP/non-AP split must equal dmg * (pen + (1 - pen) * (1 - prot))
        float legionProt = 0.65F;
        float scarDmg = 14.0F;
        float scarPen = TaczWeaponBalance.armorPenetration(ammo("308"));
        float splitSum = TaczWeaponBalance.scaleNpcBulletDamage(scarDmg * 0.5F, legionProt, scarPen)
                + TaczWeaponBalance.scaleNpcBulletDamage(scarDmg * 0.5F, legionProt, scarPen);
        float expectedScar = scarDmg * (scarPen + (1.0F - scarPen) * (1.0F - legionProt)); // 14 * 0.545 = 7.63
        checkFloat(expectedScar, splitSum);
        checkFloat(7.63F, splitSum);

        // Zero penetration reduces damage identically to raw suit protection
        checkFloat(3.5F, TaczWeaponBalance.scaleNpcBulletDamage(10.0F, 0.65F, 0.0F));
        // Higher caliber tier always deals more through armor at equal base damage
        float throughLight = TaczWeaponBalance.scaleNpcBulletDamage(10.0F, legionProt, 0.05F);
        float throughMed = TaczWeaponBalance.scaleNpcBulletDamage(10.0F, legionProt, 0.10F);
        float throughMedHeavy = TaczWeaponBalance.scaleNpcBulletDamage(10.0F, legionProt, 0.20F);
        float throughHeavy = TaczWeaponBalance.scaleNpcBulletDamage(10.0F, legionProt, 0.30F);
        check(throughLight < throughMed && throughMed < throughMedHeavy && throughMedHeavy < throughHeavy,
                "Caliber penetration tiers must strictly increase damage through armor");

        // Shotgun detection
        ResourceLocation ammo12g = ammo("12g");
        ResourceLocation ammo556 = ammo("556x45");
        check(TaczWeaponBalance.isShotgunWeapon("shotgun", ammo12g), "shotgun type + 12g");
        check(TaczWeaponBalance.isShotgunWeapon("shotgun", ammo556), "shotgun type alone");
        check(TaczWeaponBalance.isShotgunWeapon("", ammo12g), "12g ammo alone");
        check(!TaczWeaponBalance.isShotgunWeapon("rifle", ammo556), "rifle must not match shotgun");
        check(!TaczWeaponBalance.isShotgunWeapon(null, null), "null must not match shotgun");

        // Shotgun mutant damage multiplier (1.75x vs mutants only; non-shotguns unchanged)
        checkFloat(63.0F, TaczWeaponBalance.scaleDamage(36.0F, ammo12g, "shotgun", true));   // M870 vs mutant
        checkFloat(112.0F, TaczWeaponBalance.scaleDamage(64.0F, ammo12g, "shotgun", true));  // SPAS-12 vs mutant
        checkFloat(52.5F, TaczWeaponBalance.scaleDamage(30.0F, ammo12g, "shotgun", true));   // DB Long vs mutant
        checkFloat(36.0F, TaczWeaponBalance.scaleDamage(36.0F, ammo12g, "shotgun", false));  // M870 vs NPC unchanged
        checkFloat(14.0F, TaczWeaponBalance.scaleDamage(14.0F, ammo("308"), "rifle", true)); // .308 unchanged

        // Edge cases
        checkFloat(0.0F, TaczWeaponBalance.scaleDamage(0.0F, ammo12g, "shotgun", true));
        checkFloat(-1.0F, TaczWeaponBalance.scaleDamage(-1.0F, ammo12g, "shotgun", true));
        checkFloat(0.0F, TaczWeaponBalance.scaleNpcBulletDamage(0.0F, 0.65F, 0.30F));
        check(Float.isNaN(TaczWeaponBalance.scaleDamage(Float.NaN, ammo12g, "shotgun", true)), "NaN passes through");

        System.out.println("TaCZ weapon balance checks passed (no Minecraft started).");
    }

    private static ResourceLocation ammo(String path) {
        return ResourceLocation.tryBuild("tacz", path);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void checkFloat(float expected, float actual) {
        if (Math.abs(expected - actual) > 0.001F) {
            throw new AssertionError("expected " + expected + ", got " + actual);
        }
    }
}
