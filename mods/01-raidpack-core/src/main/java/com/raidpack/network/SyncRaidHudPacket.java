package com.raidpack.network;

import com.raidpack.client.RaidHudClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Server snapshot for the compact raid panel in the field HUD. */
public record SyncRaidHudPacket(boolean active, Component result, int remainingSeconds,
                                String channelExit, int channelRemainingSeconds,
                                int bio, int thermal, int radiation, int psi, int toxicity,
                                List<String> activeExits, List<String> lockedExits,
                                boolean outsideBoundary) {
    public static void encode(SyncRaidHudPacket packet, FriendlyByteBuf buffer) {
        buffer.writeBoolean(packet.active());
        buffer.writeComponent(packet.result());
        buffer.writeVarInt(Math.max(0, packet.remainingSeconds()));
        buffer.writeUtf(packet.channelExit(), 32);
        buffer.writeVarInt(Math.max(0, packet.channelRemainingSeconds()));
        buffer.writeVarInt(Math.max(0, packet.bio()));
        buffer.writeVarInt(Math.max(0, packet.thermal()));
        buffer.writeVarInt(Math.max(0, packet.radiation()));
        buffer.writeVarInt(Math.max(0, packet.psi()));
        buffer.writeVarInt(Math.max(0, packet.toxicity()));
        writeStrings(buffer, packet.activeExits());
        writeStrings(buffer, packet.lockedExits());
        buffer.writeBoolean(packet.outsideBoundary());
    }

    public static SyncRaidHudPacket decode(FriendlyByteBuf buffer) {
        boolean active = buffer.readBoolean();
        Component result = buffer.readComponent();
        int remainingSeconds = Math.max(0, buffer.readVarInt());
        String channelExit = buffer.readUtf(32);
        int channelRemainingSeconds = Math.max(0, buffer.readVarInt());
        int bio = Math.max(0, buffer.readVarInt());
        int thermal = Math.max(0, buffer.readVarInt());
        int radiation = Math.max(0, buffer.readVarInt());
        int psi = Math.max(0, buffer.readVarInt());
        int toxicity = Math.max(0, buffer.readVarInt());
        List<String> activeExits = readStrings(buffer);
        List<String> lockedExits = readStrings(buffer);
        return new SyncRaidHudPacket(active, result, remainingSeconds, channelExit,
                channelRemainingSeconds, bio, thermal, radiation, psi, toxicity,
                activeExits, lockedExits, buffer.readBoolean());
    }

    private static void writeStrings(FriendlyByteBuf buffer, List<String> values) {
        buffer.writeVarInt(values.size());
        for (String value : values) {
            buffer.writeUtf(value, 64);
        }
    }

    private static List<String> readStrings(FriendlyByteBuf buffer) {
        int count = Math.max(0, buffer.readVarInt());
        List<String> values = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            values.add(buffer.readUtf(64));
        }
        return List.copyOf(values);
    }

    public static void handle(SyncRaidHudPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> RaidHudClient.acceptSync(packet)));
        context.setPacketHandled(true);
    }
}
