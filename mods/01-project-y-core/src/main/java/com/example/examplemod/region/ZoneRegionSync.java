package com.example.examplemod.region;

import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.ZoneEditorDataPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Sends the authoritative zone-object snapshot to editor clients. */
public final class ZoneRegionSync {
    private ZoneRegionSync() {
    }

    public static void sendTo(ServerPlayer player) {
        ModNetworking.sendToPlayer(player,
                ZoneEditorDataPacket.from(
                        ZoneRegionStore.get(player.serverLevel()),
                        ZoneAnnotationStore.get(player.serverLevel())));
    }

    public static void broadcast(MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sendTo(player);
        }
    }
}
