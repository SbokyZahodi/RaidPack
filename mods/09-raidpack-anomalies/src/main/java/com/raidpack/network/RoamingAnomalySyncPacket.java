package com.raidpack.network;

import com.raidpack.client.roaming.RoamingAnomalyClientStore;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Compact 10 Hz server-to-client snapshot of roaming predator anomalies in range.
 */
public final class RoamingAnomalySyncPacket {
    private static final int MAX_ENTRIES = 128;

    public record Entry(
            int id,
            int typeOrdinal,
            double x,
            double y,
            double z,
            float vx,
            float vy,
            float vz,
            float radius,
            int phaseOrdinal,
            int phaseTicks,
            int phaseDurationTicks,
            float intensity,
            float secondaryMetric,
            int auxCounter,
            int targetEntityId,
            long seed
    ) {
    }

    private final String dimensionId;
    private final long serverGameTime;
    private final List<Entry> entries;

    public RoamingAnomalySyncPacket(String dimensionId, long serverGameTime, List<Entry> entries) {
        this.dimensionId = dimensionId == null ? "" : dimensionId;
        this.serverGameTime = serverGameTime;
        this.entries = entries == null ? List.of() : List.copyOf(entries);
    }

    public String dimensionId() { return dimensionId; }
    public long serverGameTime() { return serverGameTime; }
    public List<Entry> entries() { return entries; }

    public static void encode(RoamingAnomalySyncPacket packet, FriendlyByteBuf buf) {
        buf.writeUtf(packet.dimensionId, 128);
        buf.writeVarLong(packet.serverGameTime);
        int count = Math.min(packet.entries.size(), MAX_ENTRIES);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            Entry e = packet.entries.get(i);
            buf.writeVarInt(e.id());
            buf.writeByte(e.typeOrdinal());
            buf.writeDouble(e.x());
            buf.writeDouble(e.y());
            buf.writeDouble(e.z());
            buf.writeFloat(e.vx());
            buf.writeFloat(e.vy());
            buf.writeFloat(e.vz());
            buf.writeFloat(e.radius());
            buf.writeByte(e.phaseOrdinal());
            buf.writeVarInt(e.phaseTicks());
            buf.writeVarInt(e.phaseDurationTicks());
            buf.writeFloat(e.intensity());
            buf.writeFloat(e.secondaryMetric());
            buf.writeVarInt(e.auxCounter());
            buf.writeVarInt(e.targetEntityId());
            buf.writeLong(e.seed());
        }
    }

    public static RoamingAnomalySyncPacket decode(FriendlyByteBuf buf) {
        String dim = buf.readUtf(128);
        long gameTime = buf.readVarLong();
        int count = Math.min(Math.max(0, buf.readVarInt()), MAX_ENTRIES);
        List<Entry> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new Entry(
                    buf.readVarInt(),
                    buf.readUnsignedByte(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readUnsignedByte(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readLong()));
        }
        return new RoamingAnomalySyncPacket(dim, gameTime, list);
    }

    public static void handle(RoamingAnomalySyncPacket packet, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> RoamingAnomalyClientStore.applySync(packet)));
        ctx.setPacketHandled(true);
    }
}
