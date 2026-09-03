package com.example.examplemod.network;

import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import com.example.examplemod.region.ZoneRegionSync;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.network.NetworkEvent;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Client-to-server save request for a painted chunk region. */
public record SaveZonePacket(String id, String type, String dimensionId, Set<Long> chunks) {
    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final int MAX_CHUNKS = 65536;

    public static void encode(SaveZonePacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.id(), 32);
        buffer.writeUtf(packet.type(), 32);
        buffer.writeUtf(packet.dimensionId(), 128);
        buffer.writeVarInt(Math.min(packet.chunks().size(), MAX_CHUNKS));
        int written = 0;
        for (long chunk : packet.chunks()) {
            if (written++ >= MAX_CHUNKS) {
                break;
            }
            buffer.writeLong(chunk);
        }
    }

    public static SaveZonePacket decode(FriendlyByteBuf buffer) {
        String id = buffer.readUtf(32);
        String type = buffer.readUtf(32);
        String dimensionId = buffer.readUtf(128);
        int count = buffer.readVarInt();
        if (count < 0 || count > MAX_CHUNKS) {
            throw new IllegalArgumentException("Too many chunks in zone editor packet");
        }
        Set<Long> chunks = new HashSet<>(count);
        for (int index = 0; index < count; index++) {
            chunks.add(buffer.readLong());
        }
        return new SaveZonePacket(id, type, dimensionId, chunks);
    }

    public static void handle(SaveZonePacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer sender = context.getSender();
        if (sender != null) {
            context.enqueueWork(() -> save(packet, sender));
        }
        context.setPacketHandled(true);
    }

    private static void save(SaveZonePacket packet, ServerPlayer player) {
        if (!player.hasPermissions(2)) {
            return;
        }
        if (!ID_PATTERN.matcher(packet.id()).matches()
                || !ID_PATTERN.matcher(packet.type()).matches()
                || packet.chunks().isEmpty()
                || packet.chunks().size() > MAX_CHUNKS) {
            return;
        }

        String dimensionId = player.serverLevel().dimension().location().toString();
        if (!dimensionId.equals(packet.dimensionId())) {
            return;
        }

        int minChunkX = Integer.MAX_VALUE;
        int minChunkZ = Integer.MAX_VALUE;
        int maxChunkX = Integer.MIN_VALUE;
        int maxChunkZ = Integer.MIN_VALUE;
        for (long chunkKey : packet.chunks()) {
            ChunkPos chunk = new ChunkPos(chunkKey);
            minChunkX = Math.min(minChunkX, chunk.x);
            minChunkZ = Math.min(minChunkZ, chunk.z);
            maxChunkX = Math.max(maxChunkX, chunk.x);
            maxChunkZ = Math.max(maxChunkZ, chunk.z);
        }

        BlockPos min = new BlockPos(
                minChunkX << 4,
                player.serverLevel().getMinBuildHeight(),
                minChunkZ << 4);
        BlockPos max = new BlockPos(
                (maxChunkX << 4) + 15,
                player.serverLevel().getMaxBuildHeight() - 1,
                (maxChunkZ << 4) + 15);
        ZoneRegion region = ZoneRegion.chunks(
                packet.id(), packet.type(), dimensionId, min, max, packet.chunks());
        ZoneRegionStore store = ZoneRegionStore.get(player.serverLevel());
        store.put(region);
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                "[Project Y] Зона сохранена: " + region.id() + " (чанков: " + region.chunkCount() + ")"));
        ZoneRegionSync.broadcast(player.getServer());
    }
}
