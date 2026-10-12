package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.blowout.BlowoutPhase;
import com.example.examplemod.network.SyncBlowoutPacket;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraftforge.event.TickEvent;
import java.util.concurrent.CopyOnWriteArrayList;

/** Client-side mirror of the server-authoritative blowout snapshot. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlowoutClient {
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile Snapshot snapshot = new Snapshot(BlowoutPhase.IDLE, 0, 0.0F, 0.0F, false);
    private static float previousIntensity;
    private static float visualIntensity;

    private BlowoutClient() {
    }

    public static void addListener(Runnable listener) {
        LISTENERS.addIfAbsent(listener);
    }

    public static void acceptSync(SyncBlowoutPacket packet) {
        snapshot = new Snapshot(BlowoutPhase.fromId(packet.phaseId()),
                packet.secondsLeft(), packet.intensity(), packet.progress(), packet.sheltered());
        for (Runnable listener : LISTENERS) {
            listener.run();
        }
    }

    public static Snapshot snapshot() {
        return snapshot;
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        reset();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    private static void reset() {
        snapshot = new Snapshot(BlowoutPhase.IDLE, 0, 0.0F, 0.0F, false);
        previousIntensity = visualIntensity = 0.0F;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || Minecraft.getInstance().isPaused()) return;
        previousIntensity = visualIntensity;
        visualIntensity = snapshot.active() ? Mth.lerp(0.15F, visualIntensity, snapshot.intensity()) : 0.0F;
    }

    public static float visualIntensity(double partialTick) {
        return (float) Mth.lerp(partialTick, previousIntensity, visualIntensity);
    }

    public record Snapshot(BlowoutPhase phase, int secondsLeft, float intensity, float progress, boolean sheltered) {
        public boolean active() {
            return phase != null && phase.active();
        }
    }
}
