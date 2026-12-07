package com.example.examplemod.world;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Keeps pre-populated encounters available until raid cleanup, without persistent forced chunks. */
public final class RaidEncounterChunks implements AutoCloseable {
    private static final TicketType<UUID> TYPE = TicketType.create("project_y_encounter", UUID::compareTo);
    private final UUID id = UUID.randomUUID();
    private final ServerLevel level;
    private final Set<ChunkPos> chunks = new HashSet<>();

    public RaidEncounterChunks(ServerLevel level) { this.level = level; }

    public void load(int x, int z, int radius) {
        for (int cx = (x - radius) >> 4; cx <= (x + radius) >> 4; cx++) {
            for (int cz = (z - radius) >> 4; cz <= (z + radius) >> 4; cz++) {
                ChunkPos pos = new ChunkPos(cx, cz);
                retain(pos);
                level.getChunk(cx, cz);
            }
        }
    }

    /** Keeps an already selected encounter site and its neighboring chunks ticking. */
    public void retain(BlockPos position) {
        retain(new ChunkPos(position));
    }

    private void retain(ChunkPos pos) {
        if (chunks.add(pos)) level.getChunkSource().addRegionTicket(TYPE, pos, 2, id);
    }

    @Override public void close() {
        for (ChunkPos pos : chunks) level.getChunkSource().removeRegionTicket(TYPE, pos, 2, id);
        chunks.clear();
    }
}
