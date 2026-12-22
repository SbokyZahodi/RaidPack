package com.raidpack.compat.tacz;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import net.minecraft.world.item.ItemStack;

/** Selects automatic fire once, when Project Y creates a new gun. */
public final class GeneratedGunMode {
    private GeneratedGunMode() {
    }

    public static ItemStack preferAutomatic(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null || gun.getGunId(stack) == null) return stack;
        TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).ifPresent(index -> {
            var modes = UniqueWeapons.fireModes(index.getGunData().getFireModeSet(), stack);
            if (modes != null && modes.contains(FireMode.AUTO)) {
                gun.setFireMode(stack, FireMode.AUTO);
            }
        });
        return stack;
    }
}
