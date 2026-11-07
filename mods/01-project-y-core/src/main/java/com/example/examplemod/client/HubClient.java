package com.example.examplemod.client;

import com.example.examplemod.network.HubStatePacket;
import com.example.examplemod.network.HubTravelPacket;
import com.example.examplemod.network.ModNetworking;
import net.minecraft.client.Minecraft;

public final class HubClient {
    public static String current = "", unavailable = "hub.examplemod.loading", message = "";
    private static long pendingUntil;
    private HubClient() { }
    public static boolean pending() { return System.currentTimeMillis() < pendingUntil; }
    public static void refresh() {
        current = ""; unavailable = "hub.examplemod.loading"; message = "";
        ModNetworking.sendToServer(new HubTravelPacket(-2));
    }
    public static void travel(int faction) {
        if (pending()) return;
        pendingUntil = System.currentTimeMillis() + 5000;
        message = "";
        ModNetworking.sendToServer(new HubTravelPacket(faction));
    }
    public static void accept(HubStatePacket state) {
        current = state.current(); unavailable = state.unavailable(); message = state.message(); pendingUntil = 0;
        if (state.travelled() && Minecraft.getInstance().screen instanceof ProjectYPdaScreen pda) pda.onClose();
    }
}
