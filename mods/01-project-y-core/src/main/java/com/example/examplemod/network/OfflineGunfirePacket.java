package com.example.examplemod.network;

import com.example.examplemod.compat.tacz.OfflineGunfireClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** A distant report, with no disclosure of squad identities or map markers. */
public record OfflineGunfirePacket(String dimension, String gun, double x, double y, double z, long seed) {
    public static void encode(OfflineGunfirePacket p, FriendlyByteBuf buffer) {
        buffer.writeUtf(p.dimension, 128); buffer.writeUtf(p.gun, 128);
        buffer.writeDouble(p.x); buffer.writeDouble(p.y); buffer.writeDouble(p.z); buffer.writeLong(p.seed);
    }
    public static OfflineGunfirePacket decode(FriendlyByteBuf buffer) {
        return new OfflineGunfirePacket(buffer.readUtf(128), buffer.readUtf(128), buffer.readDouble(),
                buffer.readDouble(), buffer.readDouble(), buffer.readLong());
    }
    public static void handle(OfflineGunfirePacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> OfflineGunfireClient.play(packet)));
        context.setPacketHandled(true);
    }
}
