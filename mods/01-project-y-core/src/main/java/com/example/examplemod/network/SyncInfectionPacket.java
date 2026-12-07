package com.example.examplemod.network;

import com.example.examplemod.client.RaidHudClient;
import com.example.examplemod.infection.InfectionLevels;
import com.example.examplemod.infection.ToxicityRules;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server-authoritative contamination and toxicity snapshot used by the field HUD. */
public record SyncInfectionPacket(int bio, int thermal, int radiation, int psi, int toxicity) {
    public SyncInfectionPacket {
        bio = clamp(bio, InfectionLevels.MAX_VALUE);
        thermal = clamp(thermal, InfectionLevels.MAX_VALUE);
        radiation = clamp(radiation, InfectionLevels.MAX_VALUE);
        psi = clamp(psi, InfectionLevels.MAX_VALUE);
        toxicity = clamp(toxicity, ToxicityRules.MAX_VALUE);
    }

    public static void encode(SyncInfectionPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.bio());
        buffer.writeVarInt(packet.thermal());
        buffer.writeVarInt(packet.radiation());
        buffer.writeVarInt(packet.psi());
        buffer.writeVarInt(packet.toxicity());
    }

    public static SyncInfectionPacket decode(FriendlyByteBuf buffer) {
        return new SyncInfectionPacket(
                buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(),
                buffer.readVarInt(), buffer.readVarInt());
    }

    public static void handle(SyncInfectionPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> RaidHudClient.acceptInfection(
                        packet.bio(), packet.thermal(), packet.radiation(),
                        packet.psi(), packet.toxicity())));
        context.setPacketHandled(true);
    }

    private static int clamp(int value, int max) {
        return Math.max(0, Math.min(max, value));
    }
}
