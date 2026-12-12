package com.raidpack.hideout.client;

import com.raidpack.ExampleMod;
import com.raidpack.hideout.DeliveryMapPacket;
import com.raidpack.hideout.HideoutSnapshotPacket;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.concurrent.CopyOnWriteArrayList;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class HideoutClient {
    private static DeliveryMapPacket delivery = DeliveryMapPacket.empty();
    private static boolean reservations;
    private static final java.util.LinkedHashSet<java.util.UUID> CLOSED = new java.util.LinkedHashSet<>();
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private HideoutClient() { }
    public static void accept(HideoutSnapshotPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || CLOSED.contains(packet.session())) return;
        boolean weapon = packet.kind().equals("workshop") && packet.details().getBoolean("WeaponMode");
        if (mc.screen instanceof com.raidpack.hideout.client.compat.WorkshopGunScreen screen
                && screen.session().equals(packet.session())) {
            if (weapon) screen.accept(packet);
            else { screen.transition(); mc.setScreen(createScreen(packet)); }
        } else if (mc.screen instanceof WorkshopArmorScreen screen && screen.session().equals(packet.session())) {
            if (!weapon) screen.accept(packet);
            else { screen.transition(); mc.setScreen(createScreen(packet)); }
        } else if (mc.screen instanceof HideoutScreen screen && screen.session().equals(packet.session())) {
            if (!packet.kind().equals("workshop")) screen.accept(packet);
            else { screen.transition(); mc.setScreen(createScreen(packet)); }
        } else if (packet.includeCatalog()) {
            mc.setScreen(createScreen(packet));
        }
    }
    private static net.minecraft.client.gui.screens.Screen createScreen(HideoutSnapshotPacket packet) {
        if (!packet.kind().equals("workshop")) return new HideoutScreen(packet);
        return packet.details().getBoolean("WeaponMode")
                ? new com.raidpack.hideout.client.compat.WorkshopGunScreen(packet) : new WorkshopArmorScreen(packet);
    }
    public static DeliveryMapPacket delivery() { return delivery; }
    /** Late replies from a closed tab/session must not reopen the workshop. */
    public static void closed(java.util.UUID session) {
        CLOSED.add(session);
        while (CLOSED.size() > 32) CLOSED.remove(CLOSED.iterator().next());
    }
    public static boolean reservations() { return reservations; }
    public static void reservations(boolean active) { reservations = active; }
    public static void addMapListener(Runnable listener) { LISTENERS.addIfAbsent(listener); }
    public static void delivery(DeliveryMapPacket packet) {
        delivery = packet;
        LISTENERS.forEach(Runnable::run);
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { reservations = false; delivery(DeliveryMapPacket.empty()); }
    @SubscribeEvent public static void login(ClientPlayerNetworkEvent.LoggingIn event) { reservations = false; delivery(DeliveryMapPacket.empty()); }
    @SubscribeEvent
    public static void onRenderOverlayPre(RenderGuiOverlayEvent.Pre event) {
        if (VanillaGuiOverlay.CHAT_PANEL.id().equals(event.getOverlay().id())) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen instanceof WorkshopArmorScreen
                    || mc.screen instanceof HideoutScreen
                    || mc.screen instanceof com.raidpack.hideout.client.compat.WorkshopGunScreen) {
                event.setCanceled(true);
            }
        }
    }
}
