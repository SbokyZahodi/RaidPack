package com.example.examplemod.region;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/** A user-facing map label/POI that does not imply an area of gameplay. */
public record ZoneMarker(String id, String type, String label, String dimensionId, BlockPos position) {
    public ZoneMarker {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Marker id must not be blank");
        }
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("Marker type must not be blank");
        }
        if (label == null || label.isBlank()) {
            label = id;
        }
        if (dimensionId == null || dimensionId.isBlank()) {
            throw new IllegalArgumentException("Marker dimension must not be blank");
        }
        if (position == null) {
            throw new IllegalArgumentException("Marker position must not be null");
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        tag.putString("type", type);
        tag.putString("label", label);
        tag.putString("dimension", dimensionId);
        tag.putInt("x", position.getX());
        tag.putInt("y", position.getY());
        tag.putInt("z", position.getZ());
        return tag;
    }

    public static ZoneMarker load(CompoundTag tag) {
        return new ZoneMarker(
                tag.getString("id"),
                tag.getString("type"),
                tag.getString("label"),
                tag.getString("dimension"),
                new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z")));
    }
}
