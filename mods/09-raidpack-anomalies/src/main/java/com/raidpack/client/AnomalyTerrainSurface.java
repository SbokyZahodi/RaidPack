package com.raidpack.client;

import com.raidpack.anomalies.AnomalyGround;
import com.raidpack.anomalies.AnomalyInstance;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;

/** Cached adaptive terrain grid: refreshes rarely, staggered per field, reusing loaded chunks. */
final class AnomalyTerrainSurface {
    private static final int REFRESH_TICKS = 120;
    private final int cells;
    private final int stride;
    private final double[] heights;
    private long updated = Long.MIN_VALUE;
    private boolean populated;

    AnomalyTerrainSurface(int sizeX, int sizeZ) {
        this.cells = Mth.clamp(Math.max(sizeX, sizeZ) + 2, 4, 12);
        this.stride = cells + 1;
        this.heights = new double[stride * stride];
    }

    boolean isPopulated() {
        return populated;
    }

    boolean needsUpdate(long now, int staggerTicks) {
        if (!populated || updated == Long.MIN_VALUE || now < updated) {
            return true;
        }
        return now - updated >= REFRESH_TICKS + staggerTicks;
    }

    void update(ClientLevel level, AnomalyInstance field) {
        updated = level.getGameTime();
        populated = true;
        double cx = field.center().x, cz = field.center().z;
        double rx = field.region().sizeX() * 0.5, rz = field.region().sizeZ() * 0.5;
        double baseY = field.region().min().getY();
        int lastChunkX = Integer.MIN_VALUE;
        int lastChunkZ = Integer.MIN_VALUE;
        ChunkAccess lastChunk = null;
        for (int z = 0; z <= cells; z++) {
            double wz = cz + (z * 2.0 / cells - 1.0) * rz;
            int chunkZ = ((int) Math.floor(wz)) >> 4;
            int row = z * stride;
            for (int x = 0; x <= cells; x++) {
                double wx = cx + (x * 2.0 / cells - 1.0) * rx;
                int chunkX = ((int) Math.floor(wx)) >> 4;
                if (chunkX != lastChunkX || chunkZ != lastChunkZ) {
                    lastChunkX = chunkX;
                    lastChunkZ = chunkZ;
                    lastChunk = level.getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
                }
                heights[row + x] = lastChunk == null
                        ? baseY
                        : AnomalyGround.surface(level, lastChunk, wx, wz, baseY);
            }
        }
    }

    double height(double x, double z) {
        double gx = Mth.clamp((x + 1.0) * cells * 0.5, 0.0, cells);
        double gz = Mth.clamp((z + 1.0) * cells * 0.5, 0.0, cells);
        int ix = Math.min(cells - 1, (int) gx), iz = Math.min(cells - 1, (int) gz);
        int i = iz * stride + ix;
        return Mth.lerp(gz - iz, Mth.lerp(gx - ix, heights[i], heights[i + 1]),
                Mth.lerp(gx - ix, heights[i + stride], heights[i + stride + 1]));
    }
}
