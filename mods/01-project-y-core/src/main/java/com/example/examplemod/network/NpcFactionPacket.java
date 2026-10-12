package com.example.examplemod.network;

import com.example.examplemod.client.NpcFactionClient;
import com.example.examplemod.simulation.api.Faction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.UUID;
import java.util.function.Supplier;

public record NpcFactionPacket(UUID entity, String faction) {
    public static void encode(NpcFactionPacket packet, FriendlyByteBuf buffer) { buffer.writeUUID(packet.entity); buffer.writeUtf(packet.faction, 16); }
    public static NpcFactionPacket decode(FriendlyByteBuf buffer) {
        UUID entity = buffer.readUUID(); String faction = buffer.readUtf(16); Faction.parse(faction);
        return new NpcFactionPacket(entity, faction);
    }
    public static void handle(NpcFactionPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> NpcFactionClient.accept(packet)));
        context.setPacketHandled(true);
    }
}
