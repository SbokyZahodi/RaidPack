package com.example.examplemod.anomalies;

import com.example.examplemod.infection.InfectionTier;
import com.example.examplemod.region.ZoneRegion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A gameplay anomaly with reusable region geometry. Its bounds can come from
 * the F8 editor, the separate point-placement store or a temporary spawner.
 * This record binds a resolved anomaly type — and the contamination tier of
 * its authored zone — to those bounds.
 */
public record AnomalyInstance(ZoneRegion region, AnomalyType type, InfectionTier tier) {

    public AnomalyInstance {
        tier = tier == null ? InfectionTier.DEFAULT : tier;
    }

    /** Convenience for sources that do not carry an explicit tier. */
    public AnomalyInstance(ZoneRegion region, AnomalyType type) {
        this(region, type, InfectionTier.DEFAULT);
    }

    public AABB bounds() {
        return new AABB(
                region.min().getX(), region.min().getY(), region.min().getZ(),
                region.max().getX() + 1.0D, region.max().getY() + 1.0D, region.max().getZ() + 1.0D);
    }

    public Vec3 center() {
        return new Vec3(
                region.min().getX() + region.sizeX() / 2.0D,
                region.min().getY() + region.sizeY() / 2.0D,
                region.min().getZ() + region.sizeZ() / 2.0D);
    }

    /** Largest horizontal extent, used for sound range and visual scale. */
    public float horizontalSize() {
        return Math.max(region.sizeX(), region.sizeZ());
    }

    public String dimensionId() {
        return region.dimensionId();
    }
}
