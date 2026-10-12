package com.example.examplemod.compat.tacz;

import com.tacz.guns.api.item.IGun;
import net.minecraft.world.entity.player.Player;

/** Leave TaCZ's spread, ADS and scope reticles under its own control. */
public final class TaczFieldHudCompat {
    private TaczFieldHudCompat() {
    }

    public static boolean ownsCrosshair(Player player) {
        return IGun.getIGunOrNull(player.getMainHandItem()) != null;
    }
}
