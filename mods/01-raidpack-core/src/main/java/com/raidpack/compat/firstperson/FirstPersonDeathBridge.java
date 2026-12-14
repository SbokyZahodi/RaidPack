package com.raidpack.compat.firstperson;

import com.raidpack.client.PlayerDeathClient;
import dev.tr7zw.firstperson.api.ActivationHandler;
import dev.tr7zw.firstperson.api.FirstPersonAPI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * Suppresses First-person Model's local body pass while the player is dying.
 *
 * <p>During the first-person death sequence the camera drops and shifts backward
 * away from the player entity while vanilla's death rotation tips the entity 90
 * degrees onto its side. Leaving FPM active renders the player's headless,
 * armless body flopping sideways onto the ground in front of the camera.</p>
 */
public final class FirstPersonDeathBridge {
    private static boolean installed;

    private FirstPersonDeathBridge() {
    }

    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        FirstPersonAPI.registerPlayerHandler((ActivationHandler) FirstPersonDeathBridge::shouldSuppressBody);
    }

    static boolean shouldSuppressBody() {
        if (PlayerDeathClient.isDying() || FirstPersonItemUseBridge.isBodySuppressed()) {
            return true;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && player.isDeadOrDying();
    }
}
