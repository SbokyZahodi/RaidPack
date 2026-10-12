package com.example.examplemod.anomalies;

import com.example.examplemod.region.ZoneRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Persistent point placements, independent of the F8 region editor and zone imports. */
public final class AnomalyPlacementStore extends SavedData {
    private static final String DATA_NAME = "project_y_anomaly_placements";
    private static final String ANOMALIES_KEY = "anomalies";

    private final Map<String, AnomalyInstance> anomalies = new LinkedHashMap<>();

    public static AnomalyPlacementStore get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(AnomalyPlacementStore::load, AnomalyPlacementStore::new, DATA_NAME);
    }

    public static AnomalyPlacementStore load(CompoundTag tag) {
        AnomalyPlacementStore store = new AnomalyPlacementStore();
        for (Tag value : tag.getList(ANOMALIES_KEY, Tag.TAG_COMPOUND)) {
            try {
                ZoneRegion bounds = ZoneRegion.load((CompoundTag) value);
                AnomalyType type = AnomalyType.resolve(bounds.type(), bounds.id());
                if (type != null) {
                    store.anomalies.put(bounds.id(), new AnomalyInstance(bounds, type));
                }
            } catch (RuntimeException ignored) {
                // Preserve valid placements if one entry in the save is malformed.
            }
        }
        return store;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag entries = new ListTag();
        for (AnomalyInstance instance : anomalies.values()) {
            entries.add(instance.region().save());
        }
        tag.put(ANOMALIES_KEY, entries);
        return tag;
    }

    public Collection<AnomalyInstance> all() {
        return Collections.unmodifiableCollection(anomalies.values());
    }

    public List<AnomalyInstance> inDimension(String dimensionId) {
        return anomalies.values().stream()
                .filter(instance -> instance.dimensionId().equals(dimensionId))
                .toList();
    }

    public AnomalyInstance place(String dimensionId, BlockPos ground, AnomalyType type) {
        ZoneRegion bounds = new ZoneRegion(AnomalySingles.makeId(type), "anomaly_" + type.id(),
                dimensionId, AnomalySingles.minFor(ground), AnomalySingles.maxFor(ground));
        AnomalyInstance instance = new AnomalyInstance(bounds, type);
        anomalies.put(bounds.id(), instance);
        setDirty();
        return instance;
    }

    public boolean remove(String id) {
        if (anomalies.remove(id) == null) {
            return false;
        }
        setDirty();
        return true;
    }
}
