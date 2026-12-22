package com.raidpack.client.anim;

import com.raidpack.movement.ladder.LadderClimbClient;
import dev.tr7zw.firstperson.api.FirstPersonAPI;
import dev.tr7zw.firstperson.api.PlayerOffsetHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Optional First-Person Model (FPM) offset bridge for ladder climbing.
 *
 * <p>Loaded reflectively from {@code LadderClientSetup} only when {@code firstperson} is
 * present. Zeroes FPM's generic backward camera offset while the local player is actively
 * climbing so {@link CharacterAnimClient} can align the 22-bone climbing skeleton to the
 * exact studio-calibrated eye-to-rung framing across the entire {@code +-78 deg} neck cone
 * without any body drift or armor clipping.</p>
 */
public final class FirstPersonLadderBridge {
    private static boolean installed;

    private FirstPersonLadderBridge() {
    }

    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        FirstPersonAPI.registerPlayerHandler((PlayerOffsetHandler) FirstPersonLadderBridge::applyOffset);
    }

    private static Vec3 applyOffset(AbstractClientPlayer entity, float delta, Vec3 original, Vec3 current) {
        Minecraft mc = Minecraft.getInstance();
        if (entity == mc.player && LadderClimbClient.isLocalClimbing()) {
            return Vec3.ZERO;
        }
        return current;
    }
}
