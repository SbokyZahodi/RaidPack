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
        String workshopMode = workshopMode(packet);
        if (mc.screen instanceof com.raidpack.hideout.client.compat.WorkshopGunScreen screen
                && screen.session().equals(packet.session())) {
            if (packet.kind().equals("workshop") && workshopMode.equals("WEAPON")) screen.accept(packet);
            else { screen.transition(); mc.setScreen(createScreen(packet)); }
        } else if (mc.screen instanceof WorkshopArmorScreen screen && screen.session().equals(packet.session())) {
            if (packet.kind().equals("workshop") && workshopMode.equals("ARMOR")) screen.accept(packet);
            else { screen.transition(); mc.setScreen(createScreen(packet)); }
        } else if (mc.screen instanceof WorkshopStorageScreen screen && screen.session().equals(packet.session())) {
            if (packet.kind().equals("workshop") && workshopMode.equals("STORAGE")) screen.accept(packet);
            else { screen.transition(); mc.setScreen(createScreen(packet)); }
        } else if (mc.screen instanceof HideoutLaptopScreen screen && screen.session().equals(packet.session())) {
            if (packet.kind().equals("laptop")) screen.accept(packet);
            else { screen.transition(); mc.setScreen(createScreen(packet)); }
        } else if (mc.screen instanceof HideoutMedbayScreen screen && screen.session().equals(packet.session())) {
            if (packet.kind().equals("medbay")) screen.accept(packet);
            else { screen.transition(); mc.setScreen(createScreen(packet)); }
        } else if (mc.screen instanceof HideoutRadioScreen screen && screen.session().equals(packet.session())) {
            if (packet.kind().equals("radio")) screen.accept(packet);
            else { screen.transition(); mc.setScreen(createScreen(packet)); }
        } else if (mc.screen instanceof HideoutScreen screen && screen.session().equals(packet.session())) {
            if (packet.kind().equals("board")) screen.accept(packet);
            else { screen.transition(); mc.setScreen(createScreen(packet)); }
        } else if (packet.includeCatalog()) {
            mc.setScreen(createScreen(packet));
        }
    }

    private static String workshopMode(HideoutSnapshotPacket packet) {
        String mode = packet.details().getString("WorkshopMode");
        if (!mode.isBlank()) return mode;
        return packet.details().getBoolean("WeaponMode") ? "WEAPON" : "ARMOR";
    }

    private static net.minecraft.client.gui.screens.Screen createScreen(HideoutSnapshotPacket packet) {
        return switch (packet.kind()) {
            case "workshop" -> switch (workshopMode(packet)) {
                case "WEAPON" -> new com.raidpack.hideout.client.compat.WorkshopGunScreen(packet);
                case "STORAGE" -> new WorkshopStorageScreen(packet);
                default -> new WorkshopArmorScreen(packet);
            };
            case "laptop" -> new HideoutLaptopScreen(packet);
            case "medbay" -> new HideoutMedbayScreen(packet);
            case "radio" -> new HideoutRadioScreen(packet);
            default -> new HideoutScreen(packet);
        };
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
                    || mc.screen instanceof WorkshopStorageScreen
                    || mc.screen instanceof HideoutScreen
                    || mc.screen instanceof HideoutLaptopScreen
                    || mc.screen instanceof HideoutMedbayScreen
                    || mc.screen instanceof HideoutRadioScreen
                    || mc.screen instanceof com.raidpack.hideout.client.compat.WorkshopGunScreen) {
                event.setCanceled(true);
            }
        }
    }
}
