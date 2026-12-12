package com.raidpack.network;

import com.raidpack.client.PlayerDeathClient;
import com.raidpack.combat.PlayerDeathScenario;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Starts the client-side first-person death sequence for the dying local player. */
public record StartDeathSequencePacket(int scenarioOrdinal, int impactStyleOrdinal) {
    public static void encode(StartDeathSequencePacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.scenarioOrdinal);
        buffer.writeVarInt(packet.impactStyleOrdinal);
    }

    public static StartDeathSequencePacket decode(FriendlyByteBuf buffer) {
        return new StartDeathSequencePacket(buffer.readVarInt(), buffer.readVarInt());
    }

    public static void handle(StartDeathSequencePacket packet, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                PlayerDeathClient.start(
                        PlayerDeathScenario.Kind.fromOrdinal(packet.scenarioOrdinal),
                        PlayerDeathScenario.ImpactStyle.fromOrdinal(packet.impactStyleOrdinal))));
        ctx.setPacketHandled(true);
    }
}
