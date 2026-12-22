package com.raidpack.network;

import com.raidpack.client.roaming.RoamingAnomalyClientStore;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Immediate server-to-client one-shot event for roaming predators (bounce, strike,
 * earth wave eruption, vortex throw, telegraph pulse, discharge).
 */
public final class RoamingAnomalyEventPacket {
    private final int anomalyId;
    private final int typeOrdinal;
    private final int eventOrdinal;
    private final double x;
    private final double y;
    private final double z;
    private final float dx;
    private final float dy;
    private final float dz;
    private final float strength;

    public RoamingAnomalyEventPacket(int anomalyId, int typeOrdinal, int eventOrdinal,
                                     double x, double y, double z,
                                     float dx, float dy, float dz, float strength) {
        this.anomalyId = anomalyId;
        this.typeOrdinal = typeOrdinal;
        this.eventOrdinal = eventOrdinal;
        this.x = x;
        this.y = y;
        this.z = z;
        this.dx = dx;
        this.dy = dy;
        this.dz = dz;
        this.strength = strength;
    }

    public int anomalyId() { return anomalyId; }
    public int typeOrdinal() { return typeOrdinal; }
    public int eventOrdinal() { return eventOrdinal; }
    public double x() { return x; }
    public double y() { return y; }
    public double z() { return z; }
    public float dx() { return dx; }
    public float dy() { return dy; }
    public float dz() { return dz; }
    public float strength() { return strength; }

    public static void encode(RoamingAnomalyEventPacket packet, FriendlyByteBuf buf) {
        buf.writeVarInt(packet.anomalyId);
        buf.writeByte(packet.typeOrdinal);
        buf.writeByte(packet.eventOrdinal);
        buf.writeDouble(packet.x);
        buf.writeDouble(packet.y);
        buf.writeDouble(packet.z);
        buf.writeFloat(packet.dx);
        buf.writeFloat(packet.dy);
        buf.writeFloat(packet.dz);
        buf.writeFloat(packet.strength);
    }

    public static RoamingAnomalyEventPacket decode(FriendlyByteBuf buf) {
        return new RoamingAnomalyEventPacket(
                buf.readVarInt(),
                buf.readUnsignedByte(),
                buf.readUnsignedByte(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat());
    }

    public static void handle(RoamingAnomalyEventPacket packet, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> RoamingAnomalyClientStore.applyEvent(packet)));
        ctx.setPacketHandled(true);
    }
}
