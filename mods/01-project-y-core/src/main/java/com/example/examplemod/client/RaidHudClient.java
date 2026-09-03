package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.SyncRaidHudPacket;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Client-side mirror of the server-authoritative raid HUD snapshot. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class RaidHudClient {
    private static volatile Snapshot snapshot = new Snapshot(false, "На базе", 0, "", 0);

    private RaidHudClient() {
    }

    public static void acceptSync(SyncRaidHudPacket packet) {
        snapshot = new Snapshot(packet.active(), packet.result(), packet.remainingSeconds(),
                packet.channelExit(), packet.channelRemainingSeconds());
    }

    public static Snapshot snapshot() {
        return snapshot;
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        snapshot = new Snapshot(false, "На базе", 0, "", 0);
    }

    public record Snapshot(boolean active, String result, int remainingSeconds,
                           String channelExit, int channelRemainingSeconds) {
    }
}
