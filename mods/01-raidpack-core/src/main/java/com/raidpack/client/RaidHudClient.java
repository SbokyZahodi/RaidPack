package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.network.SyncRaidHudPacket;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Client-side mirror of the server-authoritative raid HUD snapshot. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class RaidHudClient {
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile Snapshot snapshot = new Snapshot(false,
            Component.translatable("raid.raidpack.status.at_base"), 0, "", 0,
            0, 0, 0, 0, 0, List.of(), List.of(), false);

    private RaidHudClient() {
    }

    public static void addListener(Runnable listener) {
        LISTENERS.addIfAbsent(listener);
    }

    public static void acceptSync(SyncRaidHudPacket packet) {
        snapshot = new Snapshot(packet.active(), packet.result(), packet.remainingSeconds(),
                packet.channelExit(), packet.channelRemainingSeconds(), packet.bio(), packet.thermal(),
                packet.radiation(), packet.psi(), packet.toxicity(),
                packet.activeExits(), packet.lockedExits(), packet.outsideBoundary());
        for (Runnable listener : LISTENERS) {
            listener.run();
        }
    }

    public static Snapshot snapshot() {
        return snapshot;
    }

    public static void acceptInfection(int bio, int thermal, int radiation, int psi, int toxicity) {
        Snapshot current = snapshot;
        snapshot = new Snapshot(current.active(), current.result(), current.remainingSeconds(),
                current.channelExit(), current.channelRemainingSeconds(), bio, thermal,
                radiation, psi, toxicity, current.activeExits(), current.lockedExits(),
                current.outsideBoundary());
        for (Runnable listener : LISTENERS) {
            listener.run();
        }
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        snapshot = new Snapshot(false, Component.translatable("raid.raidpack.status.at_base"),
                0, "", 0, 0, 0, 0, 0, 0, List.of(), List.of(), false);
    }

    public record Snapshot(boolean active, Component result, int remainingSeconds,
                           String channelExit, int channelRemainingSeconds,
                           int bio, int thermal, int radiation, int psi, int toxicity,
                           List<String> activeExits, List<String> lockedExits,
                           boolean outsideBoundary) {
    }
}
