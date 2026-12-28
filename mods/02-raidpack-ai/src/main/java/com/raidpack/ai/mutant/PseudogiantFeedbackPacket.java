package com.raidpack.ai.mutant;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server-to-client seismic impulse for pseudogiant slam, roar, trample and
 * wall-crash events. Drives camera rumble, concussion tinnitus and low-end thud audio.
 */
public record PseudogiantFeedbackPacket(
        byte kind,
        double x,
        double y,
        double z,
        float radius,
        float strength,
        float concussion) {

    public static final byte KIND_SLAM = 1;
    public static final byte KIND_ROAR = 2;
    public static final byte KIND_WALL_CRASH = 3;
    public static final byte KIND_TRAMPLE = 4;
    public static final byte KIND_PSY_HOWL = 5;

    public static void encode(PseudogiantFeedbackPacket packet, FriendlyByteBuf buf) {
        buf.writeByte(packet.kind);
        buf.writeDouble(packet.x);
        buf.writeDouble(packet.y);
        buf.writeDouble(packet.z);
        buf.writeFloat(packet.radius);
        buf.writeFloat(packet.strength);
        buf.writeFloat(packet.concussion);
    }

    public static PseudogiantFeedbackPacket decode(FriendlyByteBuf buf) {
        return new PseudogiantFeedbackPacket(
                buf.readByte(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat());
    }

    public static void handle(PseudogiantFeedbackPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.raidpack.ai.mutant.client.PseudogiantFeedbackClient.accept(packet)));
        context.setPacketHandled(true);
    }
}
