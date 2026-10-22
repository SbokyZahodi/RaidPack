package com.example.examplemod.client;

import com.example.examplemod.network.SyncInfectionHealthPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/** Applies only the server-labelled infection portion without synthesising a hit. */
public final class InfectionHealthClient {
    private InfectionHealthClient() { }

    public static void accept(SyncInfectionHealthPacket packet) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || player.getId() != packet.entityId() || !player.isAlive()
                || !Float.isFinite(packet.before()) || !Float.isFinite(packet.after())
                || packet.after() <= 0.0F || packet.before() <= packet.after()) {
            return;
        }
        apply(player, packet.before(), packet.after());
    }

    /** Kept separate so the actual vanilla hurtTo bytecode can be regression-tested. */
    public static void apply(LocalPlayer player, float before, float after) {
        // Resolve any real damage/healing that preceded this loss normally. An absolute
        // after-only snapshot could swallow a bullet received during the same tick.
        player.hurtTo(before);
        // Vanilla's next health packet sees the same HP and cannot restart hurtTime.
        // Do not zero hurtTime or mute sounds: existing combat feedback must survive.
        player.setHealth(after);
    }
}
