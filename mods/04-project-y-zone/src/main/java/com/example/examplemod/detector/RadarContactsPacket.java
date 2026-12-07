package com.example.examplemod.detector;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Server-to-owner snapshot of nearby loose artefacts for the Radar OLED screen. */
public record RadarContactsPacket(List<Target> targets) {
    public record Target(float x, float y, float z, byte tier) { }

    public static void encode(RadarContactsPacket packet, FriendlyByteBuf buffer) {
        int count = Math.min(RadarSignal.MAX_TARGETS, packet.targets.size());
        buffer.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            Target t = packet.targets.get(i);
            buffer.writeFloat(t.x());
            buffer.writeFloat(t.y());
            buffer.writeFloat(t.z());
            buffer.writeByte(t.tier());
        }
    }

    public static RadarContactsPacket decode(FriendlyByteBuf buffer) {
        int count = Math.min(RadarSignal.MAX_TARGETS, Math.max(0, buffer.readVarInt()));
        List<Target> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new Target(buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readByte()));
        }
        return new RadarContactsPacket(list);
    }

    public static void handle(RadarContactsPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context ctx = supplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> RadarClientState.accept(packet)));
        ctx.setPacketHandled(true);
    }
}
