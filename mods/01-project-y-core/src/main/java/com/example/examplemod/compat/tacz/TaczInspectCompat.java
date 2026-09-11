package com.example.examplemod.compat.tacz;

import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Client-side TaCZ gun inspection bridge.
 *
 * <p>Reuses the public TaCZ player operator, i.e. exactly the code path the
 * H key runs ({@code InspectKey} delegates to
 * {@code IClientPlayerGunOperator#inspect()}), so the animation, sounds and
 * server sync behave identically to a manual inspect.</p>
 */
public final class TaczInspectCompat {
    private TaczInspectCompat() {
    }

    /**
     * Plays the TaCZ inspect animation when the local player holds a gun in
     * the main hand. Safe no-op otherwise; a cosmetic must never break raid
     * deploy, so TaCZ API drift is swallowed defensively.
     */
    @OnlyIn(Dist.CLIENT)
    public static void playInspectIfGunInHand() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }
        if (!(player.getMainHandItem().getItem() instanceof IGun)) {
            return;
        }
        try {
            IClientPlayerGunOperator.fromLocalPlayer(player).inspect();
        } catch (LinkageError | RuntimeException e) {
            // TaCZ absent or API changed: deploy proceeds without the flourish.
        }
    }
}
