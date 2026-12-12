package com.raidpack.network;

import com.raidpack.achievement.ProjectYAchievements;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client request for the player's server-authoritative achievement snapshot. */
public record RequestAchievementsPacket() {
    public static void encode(RequestAchievementsPacket packet, FriendlyByteBuf buffer) {}

    public static RequestAchievementsPacket decode(FriendlyByteBuf buffer) {
        return new RequestAchievementsPacket();
    }

    public static void handle(RequestAchievementsPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player != null) {
                ProjectYAchievements.sync(player);
            }
        });
        context.setPacketHandled(true);
    }
}
