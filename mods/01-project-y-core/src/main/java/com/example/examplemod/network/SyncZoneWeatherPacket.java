package com.example.examplemod.network;

import com.example.examplemod.client.ZoneWeatherClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server snapshot of the Zone atmosphere director. The state travels as a
 * string id so Core never imports the zone director, mirroring
 * {@code SyncBlowoutPacket}.
 */
public record SyncZoneWeatherPacket(String stateId) {
    public static void encode(SyncZoneWeatherPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.stateId(), 16);
    }

    public static SyncZoneWeatherPacket decode(FriendlyByteBuf buffer) {
        return new SyncZoneWeatherPacket(buffer.readUtf(16));
    }

    public static void handle(SyncZoneWeatherPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> ZoneWeatherClient.acceptSync(packet)));
        context.setPacketHandled(true);
    }
}
