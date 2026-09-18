package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.blowout.BlowoutPhase;
import com.example.examplemod.network.SyncBlowoutPacket;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Client-side mirror of the server-authoritative blowout snapshot. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlowoutClient {
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile Snapshot snapshot = new Snapshot(BlowoutPhase.IDLE, 0, 0.0F, false);

    private BlowoutClient() {
    }

    public static void addListener(Runnable listener) {
        LISTENERS.addIfAbsent(listener);
    }

    public static void acceptSync(SyncBlowoutPacket packet) {
        snapshot = new Snapshot(BlowoutPhase.fromId(packet.phaseId()),
                packet.secondsLeft(), packet.intensity(), packet.sheltered());
        for (Runnable listener : LISTENERS) {
            listener.run();
        }
    }

    public static Snapshot snapshot() {
        return snapshot;
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        snapshot = new Snapshot(BlowoutPhase.IDLE, 0, 0.0F, false);
    }

    public record Snapshot(BlowoutPhase phase, int secondsLeft, float intensity, boolean sheltered) {
        public boolean active() {
            return phase != null && phase.active();
        }
    }
}
