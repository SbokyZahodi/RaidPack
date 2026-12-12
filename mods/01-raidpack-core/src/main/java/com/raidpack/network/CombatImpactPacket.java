package com.raidpack.network;

import com.raidpack.client.CombatImpactClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** One-shot S2C combat hit: category, felt damage, world-space direction and camera punch scale. */
public record CombatImpactPacket(int kind, float amount, float dirX, float dirZ,
                                 boolean armored, int zone, float punchScale) {
    public CombatImpactPacket(int kind, float amount, float dirX, float dirZ, boolean armored, int zone) {
        this(kind, amount, dirX, dirZ, armored, zone, 1.0F);
    }

    public static void encode(CombatImpactPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.kind());
        buffer.writeFloat(packet.amount());
        buffer.writeFloat(packet.dirX());
        buffer.writeFloat(packet.dirZ());
        buffer.writeBoolean(packet.armored());
        buffer.writeVarInt(packet.zone());
        buffer.writeFloat(packet.punchScale());
    }

    public static CombatImpactPacket decode(FriendlyByteBuf buffer) {
        return new CombatImpactPacket(
                buffer.readVarInt(),
                buffer.readFloat(),
                buffer.readFloat(),
                buffer.readFloat(),
                buffer.readBoolean(),
                buffer.readVarInt(),
                buffer.isReadable() ? buffer.readFloat() : 1.0F);
    }

    public static void handle(CombatImpactPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> CombatImpactClient.onHit(
                        packet.kind(), packet.amount(), packet.dirX(), packet.dirZ(),
                        packet.armored(), packet.zone(), packet.punchScale())));
        context.setPacketHandled(true);
    }
}
