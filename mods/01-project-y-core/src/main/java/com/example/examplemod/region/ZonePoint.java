package com.example.examplemod.region;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/** A named point used by spawns, extraction anchors, loot and other systems. */
public record ZonePoint(String id, String type, String dimensionId, BlockPos position, int radius) {
    public ZonePoint {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Point id must not be blank");
        }
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("Point type must not be blank");
        }
        if (dimensionId == null || dimensionId.isBlank()) {
            throw new IllegalArgumentException("Point dimension must not be blank");
        }
        if (position == null) {
            throw new IllegalArgumentException("Point position must not be null");
        }
        radius = Math.max(0, radius);
    }

    public ZonePoint(String id, String type, String dimensionId, BlockPos position) {
        this(id, type, dimensionId, position, 2);
    }

    public boolean contains(String currentDimensionId, BlockPos candidate) {
        if (!dimensionId.equals(currentDimensionId) || candidate == null) {
            return false;
        }
        long dx = (long) candidate.getX() - position.getX();
        long dz = (long) candidate.getZ() - position.getZ();
        return dx * dx + dz * dz <= (long) radius * radius
                && Math.abs((long) candidate.getY() - position.getY()) <= Math.max(2, radius);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        tag.putString("type", type);
        tag.putString("dimension", dimensionId);
        tag.putInt("x", position.getX());
        tag.putInt("y", position.getY());
        tag.putInt("z", position.getZ());
        tag.putInt("radius", radius);
        return tag;
    }

    public static ZonePoint load(CompoundTag tag) {
        return new ZonePoint(
                tag.getString("id"),
                tag.getString("type"),
                tag.getString("dimension"),
                new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z")),
                tag.getInt("radius"));
    }
}
