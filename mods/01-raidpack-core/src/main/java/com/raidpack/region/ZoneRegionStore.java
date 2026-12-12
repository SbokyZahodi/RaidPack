package com.raidpack.region;

import net.minecraft.core.BlockPos;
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

/** Persistent, server-authoritative storage for Project Y regions. */
public final class ZoneRegionStore extends SavedData {
    private static final String DATA_NAME = "project_y_regions";
    private static final String REGIONS_KEY = "regions";
    private static volatile List<ZoneRegion> serverSafeZones = List.of();

    private final Map<String, ZoneRegion> regions = new LinkedHashMap<>();

    public static ZoneRegionStore get(ServerLevel level) {
        // Regions are global to the save, so all dimensions use Overworld data storage.
        ZoneRegionStore store = level.getServer().overworld().getDataStorage()
                .computeIfAbsent(ZoneRegionStore::load, ZoneRegionStore::new, DATA_NAME);
        store.publishSafeZones();
        return store;
    }

    public static boolean isInServerSafeZone(String dimensionId, BlockPos position) {
        if (dimensionId == null || position == null) {
            return false;
        }
        for (ZoneRegion region : serverSafeZones) {
            if (region.contains(dimensionId, position)) {
                return true;
            }
        }
        return false;
    }

    public static void clearServerSafeZones() {
        serverSafeZones = List.of();
    }

    private void publishSafeZones() {
        List<ZoneRegion> safe = new ArrayList<>();
        for (ZoneRegion region : regions.values()) {
            if ("safe".equals(region.type())) {
                safe.add(region);
            }
        }
        serverSafeZones = safe.isEmpty() ? List.of() : List.copyOf(safe);
    }

    public static ZoneRegionStore load(CompoundTag tag) {
        ZoneRegionStore store = new ZoneRegionStore();
        ListTag regionTags = tag.getList(REGIONS_KEY, Tag.TAG_COMPOUND);
        for (Tag regionTag : regionTags) {
            try {
                ZoneRegion region = ZoneRegion.load((CompoundTag) regionTag);
                store.regions.put(normalizeId(region.id()), region);
            } catch (RuntimeException ignored) {
                // Ignore one malformed entry and keep the rest of the save usable.
            }
        }
        store.publishSafeZones();
        return store;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag regionTags = new ListTag();
        for (ZoneRegion region : regions.values()) {
            regionTags.add(region.save());
        }
        tag.put(REGIONS_KEY, regionTags);
        return tag;
    }

    public Optional<ZoneRegion> find(String id) {
        return Optional.ofNullable(regions.get(normalizeId(id)));
    }

    public Collection<ZoneRegion> all() {
        return Collections.unmodifiableCollection(regions.values());
    }

    public List<ZoneRegion> findContaining(ServerLevel level, BlockPos position) {
        String dimensionId = level.dimension().location().toString();
        List<ZoneRegion> result = new ArrayList<>();
        for (ZoneRegion region : regions.values()) {
            if (region.contains(dimensionId, position)) {
                result.add(region);
            }
        }
        return result;
    }

    public void put(ZoneRegion region) {
        regions.put(normalizeId(region.id()), region);
        publishSafeZones();
        setDirty();
    }

    public boolean remove(String id) {
        ZoneRegion removed = regions.remove(normalizeId(id));
        if (removed != null) {
            publishSafeZones();
            setDirty();
            return true;
        }
        return false;
    }

    /** Deletes every region whose id is not in {@code keepIds}, returning removed ids. */
    public List<String> removeExcept(Set<String> keepIds) {
        List<String> removed = new ArrayList<>();
        regions.keySet().removeIf(id -> {
            if (keepIds.contains(id)) {
                return false;
            }
            removed.add(id);
            return true;
        });
        if (!removed.isEmpty()) {
            publishSafeZones();
            setDirty();
        }
        return removed;
    }

    private static String normalizeId(String id) {
        return id.toLowerCase(Locale.ROOT);
    }
}
