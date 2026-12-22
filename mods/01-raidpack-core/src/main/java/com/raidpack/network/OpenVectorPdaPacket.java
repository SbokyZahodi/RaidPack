package com.raidpack.network;

import com.raidpack.client.VectorPdaScreen;
import com.raidpack.item.VectorPdaItem;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Opens the recovered mercenary PDA correspondence on the client. */
public record OpenVectorPdaPacket(String locationId) {
    public OpenVectorPdaPacket {
        locationId = VectorPdaItem.sanitizeLocation(locationId);
    }

    public static void encode(OpenVectorPdaPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.locationId(), 48);
    }

    public static OpenVectorPdaPacket decode(FriendlyByteBuf buffer) {
        return new OpenVectorPdaPacket(buffer.readUtf(48));
    }

    public static void handle(OpenVectorPdaPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> VectorPdaScreen.accept(packet)));
        context.setPacketHandled(true);
    }
}
