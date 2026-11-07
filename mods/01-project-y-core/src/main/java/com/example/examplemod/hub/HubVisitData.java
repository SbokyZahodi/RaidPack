package com.example.examplemod.hub;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Persistent return anchor: switching hubs must never overwrite the original base. */
public final class HubVisitData {
    public static final String KEY = "project_y_hub_visit";
    private HubVisitData() { }
    public static boolean active(CompoundTag data) {
        return data.contains(KEY, Tag.TAG_COMPOUND)
                && !data.getCompound(KEY).getString("Hub").isEmpty();
    }
    public static void begin(CompoundTag data, String hub, String dimension,
                             double x, double y, double z, float yaw, float pitch) {
        CompoundTag visit = active(data) ? data.getCompound(KEY) : new CompoundTag();
        if (!active(data)) {
            visit.putString("Dimension", dimension);
            visit.putDouble("X", x); visit.putDouble("Y", y); visit.putDouble("Z", z);
            visit.putFloat("Yaw", yaw); visit.putFloat("Pitch", pitch);
        }
        visit.putString("Hub", hub);
        data.put(KEY, visit);
    }
    public static void clear(CompoundTag data) { data.remove(KEY); }
}
