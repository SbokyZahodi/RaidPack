package com.example.examplemod.ai.events;

import com.example.examplemod.ai.client.EventSceneAudio;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.UUID;
import java.util.function.Supplier;

/** A moving, audible source independent of the crate's shorter entity-tracking radius. */
public record EventFlyoverPacket(UUID id,String dimension,double x,double y,double z,long releasedAt,boolean stop) {
    public static void encode(EventFlyoverPacket p,FriendlyByteBuf b) {
        b.writeUUID(p.id); b.writeUtf(p.dimension,128); b.writeDouble(p.x); b.writeDouble(p.y); b.writeDouble(p.z);
        b.writeLong(p.releasedAt); b.writeBoolean(p.stop);
    }
    public static EventFlyoverPacket decode(FriendlyByteBuf b) {
        return new EventFlyoverPacket(b.readUUID(),b.readUtf(128),b.readDouble(),b.readDouble(),b.readDouble(),b.readLong(),b.readBoolean());
    }
    public static void handle(EventFlyoverPacket packet,Supplier<NetworkEvent.Context> supplier) {
        var context=supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> EventSceneAudio.flyover(packet)));
        context.setPacketHandled(true);
    }
}
