package com.example.examplemod.network;

import com.example.examplemod.client.SimulationSquadClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** Server snapshot of simulation squads (including offline/virtual ones) for map debugging. */
public record SyncSimulationSquadsPacket(String dimension, List<Squad> squads) {
    public static void encode(SyncSimulationSquadsPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.dimension(), 128);
        buffer.writeVarInt(packet.squads().size());
        for (Squad squad : packet.squads()) {
            buffer.writeUUID(squad.id());
            buffer.writeUtf(squad.name(), 64);
            buffer.writeUtf(squad.presence(), 24);
            buffer.writeVarInt(squad.generation());
            buffer.writeUtf(squad.behavior(), 64);
            buffer.writeVarInt(Math.max(0, squad.waypoint()));
            buffer.writeDouble(squad.x());
            buffer.writeDouble(squad.y());
            buffer.writeDouble(squad.z());
            buffer.writeVarInt(Math.max(0, squad.living()));
            buffer.writeVarInt(Math.max(0, squad.members()));
            buffer.writeUtf(squad.denial(), 32);
            buffer.writeVarLong(squad.tick());
            buffer.writeUtf(squad.denialDetail(), 192);
        }
    }

    public static SyncSimulationSquadsPacket decode(FriendlyByteBuf buffer) {
        String dimension = buffer.readUtf(128);
        int squadCount = Math.max(0, buffer.readVarInt());
        List<Squad> squads = new ArrayList<>(squadCount);
        for (int index = 0; index < squadCount; index++) {
            squads.add(new Squad(
                    buffer.readUUID(),
                    buffer.readUtf(64),
                    buffer.readUtf(24),
                    Math.max(0, buffer.readVarInt()),
                    buffer.readUtf(64),
                    Math.max(0, buffer.readVarInt()),
                    buffer.readDouble(),
                    buffer.readDouble(),
                    buffer.readDouble(),
                    Math.max(0, buffer.readVarInt()),
                    Math.max(0, buffer.readVarInt()),
                    buffer.readUtf(32),
                    Math.max(0, buffer.readVarLong()),
                    buffer.readUtf(192)));
        }
        return new SyncSimulationSquadsPacket(dimension, List.copyOf(squads));
    }

    public static void handle(SyncSimulationSquadsPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> SimulationSquadClient.acceptSync(packet)));
        context.setPacketHandled(true);
    }

    /** Flat view of a simulation group; presence and denial are enum names for loose coupling. */
    public record Squad(UUID id, String name, String presence, int generation, String behavior,
                        int waypoint, double x, double y, double z, int living, int members,
                        String denial, long tick, String denialDetail) {
        public Squad(UUID id, String name, String presence, int generation, String behavior,
                     int waypoint, double x, double y, double z, int living, int members,
                     String denial, long tick) {
            this(id, name, presence, generation, behavior, waypoint, x, y, z, living, members, denial, tick, "");
        }
    }
}
