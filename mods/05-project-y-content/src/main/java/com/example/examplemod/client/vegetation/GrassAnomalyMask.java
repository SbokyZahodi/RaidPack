package com.example.examplemod.client.vegetation;

import com.example.examplemod.anomalies.AnomalyContact;
import com.example.examplemod.anomalies.AnomalyGround;
import com.example.examplemod.anomalies.AnomalyInstance;
import com.example.examplemod.anomalies.AnomalyType;
import com.example.examplemod.region.ZoneRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Ground footprints shared by animated grass and baked grass block models. */
final class GrassAnomalyMask {
    private GrassAnomalyMask() { }

    static Set<ZoneRegion> footprints(List<AnomalyInstance> fields, String dimension) {
        Set<ZoneRegion> result = new HashSet<>();
        for (AnomalyInstance field : fields) {
            if (field.type() != AnomalyType.KISSEL && field.type() != AnomalyType.LIGHTER) continue;
            ZoneRegion region = field.region();
            if (!region.dimensionId().equals(dimension)) continue;
            // A packet assigns synthetic ids by list position, which can change
            // while the field stays put. Only the footprint affects grass.
            result.add(new ZoneRegion("grass", "anomaly", dimension, region.min(), region.max(),
                    region.shape(), region.chunks(), region.polygon()));
        }
        return Set.copyOf(result);
    }

    static boolean overlaps(ZoneRegion field, int x, int z, int size) {
        return field.min().getX() < x + size && field.max().getX() >= x
                && field.min().getZ() < z + size && field.max().getZ() >= z;
    }

    static boolean containsColumn(ZoneRegion field, BlockPos pos) {
        if (!field.containsHorizontal(field.dimensionId(), pos)) return false;
        double rx = field.sizeX() * 0.5, rz = field.sizeZ() * 0.5;
        return AnomalyContact.horizontal(pos.getX() + 0.5, pos.getZ() + 0.5,
                field.min().getX() + rx, field.min().getZ() + rz, rx, rz, AnomalyGround.CONTACT_RADIUS);
    }

    static boolean sameSurface(double rootY, double groundY) {
        // FramedBlocks blades follow the visual slope, while the anomaly
        // follows the stepped collision surface.
        return Math.abs(rootY - groundY) <= 0.5;
    }

    static boolean hides(Iterable<ZoneRegion> fields, Level level, BlockPos pos, double rootY) {
        for (ZoneRegion field : fields) {
            int baseY = field.min().getY();
            if (rootY < baseY - AnomalyGround.SEARCH - 0.5 || rootY > baseY + AnomalyGround.SEARCH + 1.5
                    || !containsColumn(field, pos)) continue;
            double groundY = AnomalyGround.surface(level, pos.getX() + 0.5, pos.getZ() + 0.5, baseY);
            if (sameSurface(rootY, groundY)) return true;
        }
        return false;
    }
}
