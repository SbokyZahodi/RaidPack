package com.raidpack.compat.tacz;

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
     * Plays the TaCZ draw animation when the local player already holds a gun in
     * the main hand (used when revealing a gun after a first-person cutscene).
     */
    @OnlyIn(Dist.CLIENT)
    public static void playDrawIfGunInHand() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }
        var held = player.getMainHandItem();
        if (!(held.getItem() instanceof IGun)) {
            return;
        }
        try {
            // Parameter is the previous (put-away) stack; EMPTY skips put-away and plays draw directly.
            IClientPlayerGunOperator.fromLocalPlayer(player).draw(net.minecraft.world.item.ItemStack.EMPTY);
        } catch (LinkageError | RuntimeException e) {
            // TaCZ absent or API changed: proceed silently.
        }
    }

    /**
     * Plays the TaCZ inspect animation once the gun operator is no longer locked
     * by an in-progress draw animation. Returns {@code true} when inspect was
     * triggered (or when the player no longer holds a gun to wait for).
     */
    @OnlyIn(Dist.CLIENT)
    public static boolean tryPlayInspectWhenReady() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return true;
        }
        if (!(player.getMainHandItem().getItem() instanceof IGun)) {
            return false;
        }
        try {
            IClientPlayerGunOperator operator = IClientPlayerGunOperator.fromLocalPlayer(player);
            var data = operator.getDataHolder();
            if (data != null && data.clientStateLock) {
                return false;
            }
            operator.inspect();
            return true;
        } catch (LinkageError | RuntimeException e) {
            return true;
        }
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
