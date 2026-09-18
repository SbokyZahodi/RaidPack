package com.example.examplemod.region;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Persistent store for point and marker objects used by the native editor. */
public final class ZoneAnnotationStore extends SavedData {
    private static final String DATA_NAME = "project_y_zone_annotations";
    private static final String POINTS_KEY = "points";
    private static final String MARKERS_KEY = "markers";

    private final Map<String, ZonePoint> points = new LinkedHashMap<>();
    private final Map<String, ZoneMarker> markers = new LinkedHashMap<>();

    public static ZoneAnnotationStore get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(ZoneAnnotationStore::load, ZoneAnnotationStore::new, DATA_NAME);
    }

    public static ZoneAnnotationStore load(CompoundTag tag) {
        ZoneAnnotationStore store = new ZoneAnnotationStore();
        ListTag pointTags = tag.getList(POINTS_KEY, Tag.TAG_COMPOUND);
        for (Tag pointTag : pointTags) {
            try {
                ZonePoint point = ZonePoint.load((CompoundTag) pointTag);
                store.points.put(normalizeId(point.id()), point);
            } catch (RuntimeException ignored) {
                // Keep the rest of the save usable when one annotation is malformed.
            }
        }
        ListTag markerTags = tag.getList(MARKERS_KEY, Tag.TAG_COMPOUND);
        for (Tag markerTag : markerTags) {
            try {
                ZoneMarker marker = ZoneMarker.load((CompoundTag) markerTag);
                store.markers.put(normalizeId(marker.id()), marker);
            } catch (RuntimeException ignored) {
                // Keep the rest of the save usable when one annotation is malformed.
            }
        }
        return store;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag pointTags = new ListTag();
        for (ZonePoint point : points.values()) {
            pointTags.add(point.save());
        }
        tag.put(POINTS_KEY, pointTags);

        ListTag markerTags = new ListTag();
        for (ZoneMarker marker : markers.values()) {
            markerTags.add(marker.save());
        }
        tag.put(MARKERS_KEY, markerTags);
        return tag;
    }

    public Optional<ZonePoint> findPoint(String id) {
        return Optional.ofNullable(points.get(normalizeId(id)));
    }

    public Optional<ZoneMarker> findMarker(String id) {
        return Optional.ofNullable(markers.get(normalizeId(id)));
    }

    public Collection<ZonePoint> allPoints() {
        return Collections.unmodifiableCollection(points.values());
    }

    public Collection<ZoneMarker> allMarkers() {
        return Collections.unmodifiableCollection(markers.values());
    }

    public void put(ZonePoint point) {
        points.put(normalizeId(point.id()), point);
        setDirty();
    }

    public void put(ZoneMarker marker) {
        markers.put(normalizeId(marker.id()), marker);
        setDirty();
    }

    public boolean removePoint(String id) {
        ZonePoint removed = points.remove(normalizeId(id));
        if (removed != null) {
            setDirty();
            return true;
        }
        return false;
    }

    public boolean removeMarker(String id) {
        ZoneMarker removed = markers.remove(normalizeId(id));
        if (removed != null) {
            setDirty();
            return true;
        }
        return false;
    }

    /** Deletes every point whose id is not in {@code keepIds}, returning removed ids. */
    public List<String> removePointsExcept(Set<String> keepIds) {
        List<String> removed = new ArrayList<>();
        points.keySet().removeIf(id -> {
            if (keepIds.contains(id)) {
                return false;
            }
            removed.add(id);
            return true;
        });
        if (!removed.isEmpty()) {
            setDirty();
        }
        return removed;
    }

    /** Deletes every marker whose id is not in {@code keepIds}, returning removed ids. */
    public List<String> removeMarkersExcept(Set<String> keepIds) {
        List<String> removed = new ArrayList<>();
        markers.keySet().removeIf(id -> {
            if (keepIds.contains(id)) {
                return false;
            }
            removed.add(id);
            return true;
        });
        if (!removed.isEmpty()) {
            setDirty();
        }
        return removed;
    }

    private static String normalizeId(String id) {
        return id.toLowerCase(Locale.ROOT);
    }
}
