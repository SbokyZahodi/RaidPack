package com.example.examplemod.hideout;

import net.minecraft.world.phys.AABB;
import java.util.List;

/** Contact of actual model boxes, independent of whether a supporting table is installed yet. */
public final class HideoutSupports {
    private HideoutSupports() { }
    public static boolean onSurface(List<AABB> object, List<AABB> support) {
        if (object.isEmpty()) return false;
        double bottom = object.stream().mapToDouble(b -> b.minY).min().orElseThrow();
        for (AABB foot : object) {
            if (Math.abs(foot.minY - bottom) > 1.0e-5) continue;
            if (support.stream().noneMatch(s -> Math.abs(s.maxY - bottom) < 1.0e-5
                    && s.minX <= foot.minX + 1.0e-5 && s.maxX >= foot.maxX - 1.0e-5
                    && s.minZ <= foot.minZ + 1.0e-5 && s.maxZ >= foot.maxZ - 1.0e-5)) return false;
        }
        return true;
    }
}
