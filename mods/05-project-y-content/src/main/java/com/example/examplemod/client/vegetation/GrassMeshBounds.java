package com.example.examplemod.client.vegetation;

import net.minecraft.world.phys.AABB;

/** Tight height window for frustum culling, measured from emitted roots, not scan sections. */
final class GrassMeshBounds {
    private float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;

    void clear() {
        minY = Float.POSITIVE_INFINITY;
        maxY = Float.NEGATIVE_INFINITY;
    }

    void root(float y) {
        minY = Math.min(minY, y);
        maxY = Math.max(maxY, y);
    }

    AABB box(int x, int y, int z) {
        // Blades are at most 1.8 blocks tall. Three blocks cover static lean,
        // rain/wind, player contact, and the late pass's antialiasing fringe.
        // Empty meshes are never drawn, but still need a finite box.
        float low = Float.isFinite(minY) ? minY : 0;
        float high = Float.isFinite(maxY) ? maxY : 0;
        return new AABB(x - 3, y + low - 1, z - 3,
                x + NaturalGrassRenderer.TILE_SIZE + 3, y + high + 3,
                z + NaturalGrassRenderer.TILE_SIZE + 3);
    }
}
