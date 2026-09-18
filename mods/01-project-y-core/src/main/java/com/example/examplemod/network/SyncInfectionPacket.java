package com.example.examplemod.network;

import com.example.examplemod.client.RaidHudClient;
import com.example.examplemod.infection.InfectionLevels;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server-authoritative contamination snapshot used by the field HUD. */
public record SyncInfectionPacket(int bio, int thermal, int radiation, int psi) {
    public SyncInfectionPacket {
        bio = clamp(bio);
        thermal = clamp(thermal);
        radiation = clamp(radiation);
        psi = clamp(psi);
    }

    public static void encode(SyncInfectionPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.bio());
        buffer.writeVarInt(packet.thermal());
        buffer.writeVarInt(packet.radiation());
        buffer.writeVarInt(packet.psi());
    }

    public static SyncInfectionPacket decode(FriendlyByteBuf buffer) {
        return new SyncInfectionPacket(
                buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
    }

    public static void handle(SyncInfectionPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> RaidHudClient.acceptInfection(
                        packet.bio(), packet.thermal(), packet.radiation(), packet.psi())));
        context.setPacketHandled(true);
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(InfectionLevels.MAX_VALUE, value));
    }
}
