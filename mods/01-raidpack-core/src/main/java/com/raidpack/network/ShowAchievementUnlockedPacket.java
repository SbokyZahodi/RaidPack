package com.raidpack.network;

import com.raidpack.client.TaskNotificationClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** One server-authoritative achievement unlock signal for the compact HUD card. */
public record ShowAchievementUnlockedPacket(String achievementId, int tier) {
    public static void encode(ShowAchievementUnlockedPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.achievementId() == null ? "" : packet.achievementId(), 64);
        buffer.writeVarInt(Math.max(1, packet.tier()));
    }

    public static ShowAchievementUnlockedPacket decode(FriendlyByteBuf buffer) {
        return new ShowAchievementUnlockedPacket(buffer.readUtf(64), Math.max(1, buffer.readVarInt()));
    }

    public static void handle(ShowAchievementUnlockedPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> TaskNotificationClient.showAchievementUnlocked(
                        packet.achievementId(), packet.tier())));
        context.setPacketHandled(true);
    }
}
