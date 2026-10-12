package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyGround;
import com.example.examplemod.anomalies.AnomalyInstance;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;

/** Cached terrain grid: query collisions once per second, not per rendered vertex. */
final class AnomalyTerrainSurface {
    private static final int CELLS = 16;
    private final double[] heights = new double[(CELLS + 1) * (CELLS + 1)];
    private long updated = Long.MIN_VALUE;

    void update(ClientLevel level, AnomalyInstance field) {
        long now = level.getGameTime();
        if (updated != Long.MIN_VALUE && now >= updated && now - updated < 20) return;
        updated = now;
        double cx = field.center().x, cz = field.center().z;
        double rx = field.region().sizeX() * 0.5, rz = field.region().sizeZ() * 0.5;
        for (int z = 0; z <= CELLS; z++) {
            for (int x = 0; x <= CELLS; x++) {
                heights[z * (CELLS + 1) + x] = AnomalyGround.surface(level,
                        cx + (x * 2.0 / CELLS - 1) * rx,
                        cz + (z * 2.0 / CELLS - 1) * rz, field.region().min().getY());
            }
        }
    }

    double height(double x, double z) {
        double gx = Mth.clamp((x + 1) * CELLS * 0.5, 0, CELLS);
        double gz = Mth.clamp((z + 1) * CELLS * 0.5, 0, CELLS);
        int ix = Math.min(CELLS - 1, (int) gx), iz = Math.min(CELLS - 1, (int) gz);
        int i = iz * (CELLS + 1) + ix;
        return Mth.lerp(gz - iz, Mth.lerp(gx - ix, heights[i], heights[i + 1]),
                Mth.lerp(gx - ix, heights[i + CELLS + 1], heights[i + CELLS + 2]));
    }
}
