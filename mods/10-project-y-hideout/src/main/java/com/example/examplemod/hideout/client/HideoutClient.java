package com.example.examplemod.hideout.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.hideout.DeliveryMapPacket;
import com.example.examplemod.hideout.HideoutSnapshotPacket;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.concurrent.CopyOnWriteArrayList;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class HideoutClient {
    private static DeliveryMapPacket delivery = DeliveryMapPacket.empty();
    private static DeliveryMapPacket radio = DeliveryMapPacket.empty(true);
    private static boolean reservations;
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private HideoutClient() { }
    public static void accept(HideoutSnapshotPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (mc.screen instanceof HideoutScreen screen && screen.session().equals(packet.session())) screen.accept(packet);
        else if (packet.includeCatalog()) mc.setScreen(new HideoutScreen(packet));
    }
    public static DeliveryMapPacket delivery() { return delivery; }
    public static DeliveryMapPacket radio() { return radio; }
    public static boolean reservations() { return reservations; }
    public static void reservations(boolean active) { reservations = active; }
    public static void addMapListener(Runnable listener) { LISTENERS.addIfAbsent(listener); }
    public static void delivery(DeliveryMapPacket packet) {
        if (packet.radio()) radio = packet; else delivery = packet;
        LISTENERS.forEach(Runnable::run);
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { reservations = false; delivery(DeliveryMapPacket.empty()); delivery(DeliveryMapPacket.empty(true)); }
    @SubscribeEvent public static void login(ClientPlayerNetworkEvent.LoggingIn event) { reservations = false; delivery(DeliveryMapPacket.empty()); delivery(DeliveryMapPacket.empty(true)); }
}
