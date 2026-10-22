package com.example.examplemod.hideout;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** Pure geometry: reserve only unit cells touched by an element, with stable boundary rounding. */
public final class HideoutFootprint {
    private static final double EPSILON = .0001;
    private HideoutFootprint() { }
    public static Set<BlockPos> cells(Collection<AABB> parts) {
        Set<BlockPos> result = new LinkedHashSet<>();
        for (AABB part : parts) {
            if (part.getXsize() <= EPSILON || part.getYsize() <= EPSILON || part.getZsize() <= EPSILON) continue;
            int x1 = (int)Math.floor(part.minX + EPSILON), x2 = (int)Math.ceil(part.maxX - EPSILON) - 1;
            int y1 = (int)Math.floor(part.minY + EPSILON), y2 = (int)Math.ceil(part.maxY - EPSILON) - 1;
            int z1 = (int)Math.floor(part.minZ + EPSILON), z2 = (int)Math.ceil(part.maxZ - EPSILON) - 1;
            if ((long)(x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1) > 4096)
                throw new IllegalArgumentException("Oversized shelter model element");
            if (x2 < x1 || y2 < y1 || z2 < z1) continue;
            for (BlockPos cell : BlockPos.betweenClosed(x1, y1, z1, x2, y2, z2)) result.add(cell.immutable());
        }
        return Collections.unmodifiableSet(result);
    }
}
