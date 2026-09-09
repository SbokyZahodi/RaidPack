package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.SyncSimulationSquadsPacket;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Client-side mirror of the server simulation squads for map overlays. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class SimulationSquadClient {
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile Snapshot snapshot = new Snapshot("", List.of());

    private SimulationSquadClient() {
    }

    public static void addListener(Runnable listener) {
        LISTENERS.addIfAbsent(listener);
    }

    public static void acceptSync(SyncSimulationSquadsPacket packet) {
        snapshot = new Snapshot(packet.dimension(), packet.squads());
        for (Runnable listener : LISTENERS) {
            listener.run();
        }
    }

    public static Snapshot snapshot() {
        return snapshot;
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        snapshot = new Snapshot("", List.of());
    }

    public record Snapshot(String dimension, List<SyncSimulationSquadsPacket.Squad> squads) {
    }
}
