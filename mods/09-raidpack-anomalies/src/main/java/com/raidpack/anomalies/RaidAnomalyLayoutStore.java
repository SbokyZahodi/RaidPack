package com.raidpack.anomalies;

import com.raidpack.infection.InfectionTier;
import com.raidpack.region.ZoneRegion;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Persistent per-raid-boundary anomaly layouts. A layout stays unchanged for
 * the whole blowout epoch and is replaced only when the next blowout starts.
 * Both the regular set and the extra Anomaly Surge set are pre-rolled together,
 * so enabling surge at raid start never depends on the player's entry point.
 */
public final class RaidAnomalyLayoutStore extends SavedData {
    private static final String DATA_NAME = "project_y_raid_anomaly_layouts";
    /** Bump when placement rules or saved zone schema change so stale layouts re-roll cleanly. */
    static final int SCHEMA_VERSION = 2;
    private static final String KEY_SCHEMA_VERSION = "schemaVersion";
    private static final String KEY_EPOCH = "epoch";
    private static final String KEY_NEXT_SERIAL = "nextSerial";
    private static final String KEY_LAYOUTS = "layouts";

    private long epoch;
    private long nextSerial;
    private final Map<String, RaidLayout> layouts = new LinkedHashMap<>();

    public static RaidAnomalyLayoutStore get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(RaidAnomalyLayoutStore::load, RaidAnomalyLayoutStore::new, DATA_NAME);
    }

    public static RaidAnomalyLayoutStore load(CompoundTag tag) {
        RaidAnomalyLayoutStore store = new RaidAnomalyLayoutStore();
        store.epoch = Math.max(0L, tag.getLong(KEY_EPOCH));
        store.nextSerial = Math.max(0L, tag.getLong(KEY_NEXT_SERIAL));
        if (tag.getInt(KEY_SCHEMA_VERSION) < SCHEMA_VERSION) {
            // Re-roll layouts created before building-exclusion and vertical-bound rules.
            store.setDirty();
            return store;
        }
        for (Tag value : tag.getList(KEY_LAYOUTS, Tag.TAG_COMPOUND)) {
            try {
                RaidLayout layout = readLayout((CompoundTag) value);
                if (layout.epoch() != store.epoch) {
                    continue;
                }
                store.layouts.put(key(layout.dimensionId(), layout.boundaryId()), layout);
                store.nextSerial = Math.max(store.nextSerial, layout.serial());
            } catch (RuntimeException ignored) {
                // Preserve valid layouts if one entry in the save is malformed.
            }
        }
        return store;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt(KEY_SCHEMA_VERSION, SCHEMA_VERSION);
        tag.putLong(KEY_EPOCH, epoch);
        tag.putLong(KEY_NEXT_SERIAL, nextSerial);
        ListTag list = new ListTag();
        for (RaidLayout layout : layouts.values()) {
            list.add(writeLayout(layout));
        }
        tag.put(KEY_LAYOUTS, list);
        return tag;
    }

    public RaidLayout get(String dimensionId, String boundaryId) {
        return layouts.get(key(dimensionId, boundaryId));
    }

    public RaidLayout getOrCreate(String dimensionId, String boundaryId, LayoutFactory factory) {
        String key = key(dimensionId, boundaryId);
        RaidLayout existing = layouts.get(key);
        if (existing != null) {
            return existing;
        }
        long serial = ++nextSerial;
        RaidLayout created = factory.create(epoch, serial);
        layouts.put(key, created);
        setDirty();
        return created;
    }

    public void invalidateAll() {
        epoch++;
        layouts.clear();
        setDirty();
    }

    public long epoch() {
        return epoch;
    }

    public int size() {
        return layouts.size();
    }

    @FunctionalInterface
    public interface LayoutFactory {
        RaidLayout create(long epoch, long serial);
    }

    private static String key(String dimensionId, String boundaryId) {
        return dimensionId + "\n" + boundaryId;
    }

    public record FieldPlan(AnomalyType type, InfectionTier tier, ZoneRegion region, boolean clustered) {
        public FieldPlan {
            if (type == null || tier == null || region == null) {
                throw new IllegalArgumentException("Field plan requires type, tier and region");
            }
        }
    }

    public record ClusterPlan(DynamicRaidHazards.ExposureZone zone, List<FieldPlan> fields) {
        public ClusterPlan {
            if (zone == null || !zone.cluster()) {
                throw new IllegalArgumentException("Cluster plan requires a cluster zone");
            }
            fields = List.copyOf(fields);
        }
    }

    public record RaidLayout(
            String dimensionId,
            String boundaryId,
            long epoch,
            long serial,
            List<ClusterPlan> baseClusters,
            List<ClusterPlan> surgeClusters,
            List<DynamicRaidHazards.ExposureZone> basePockets,
            List<DynamicRaidHazards.ExposureZone> surgePockets,
            List<FieldPlan> baseSingles,
            List<FieldPlan> surgeSingles
    ) {
        public RaidLayout {
            if (dimensionId == null || boundaryId == null) {
                throw new IllegalArgumentException("Layout requires dimension and boundary ids");
            }
            baseClusters = List.copyOf(baseClusters);
            surgeClusters = List.copyOf(surgeClusters);
            basePockets = List.copyOf(basePockets);
            surgePockets = List.copyOf(surgePockets);
            baseSingles = List.copyOf(baseSingles);
            surgeSingles = List.copyOf(surgeSingles);
        }

        public List<ClusterPlan> clusters(boolean surge) {
            if (!surge) {
                return baseClusters;
            }
            List<ClusterPlan> all = new ArrayList<>(baseClusters);
            all.addAll(surgeClusters);
            return all;
        }

        public List<DynamicRaidHazards.ExposureZone> pockets(boolean surge) {
            if (!surge) {
                return basePockets;
            }
            List<DynamicRaidHazards.ExposureZone> all = new ArrayList<>(basePockets);
            all.addAll(surgePockets);
            return all;
        }

        public List<FieldPlan> singles(boolean surge) {
            if (!surge) {
                return baseSingles;
            }
            List<FieldPlan> all = new ArrayList<>(baseSingles);
            all.addAll(surgeSingles);
            return all;
        }
    }

    private static CompoundTag writeLayout(RaidLayout layout) {
        CompoundTag tag = new CompoundTag();
        tag.putString("dimension", layout.dimensionId());
        tag.putString("boundary", layout.boundaryId());
        tag.putLong("epoch", layout.epoch());
        tag.putLong("serial", layout.serial());
        tag.put("base_clusters", writeClusters(layout.baseClusters()));
        tag.put("surge_clusters", writeClusters(layout.surgeClusters()));
        tag.put("base_pockets", writePockets(layout.basePockets()));
        tag.put("surge_pockets", writePockets(layout.surgePockets()));
        tag.put("base_singles", writeFields(layout.baseSingles()));
        tag.put("surge_singles", writeFields(layout.surgeSingles()));
        return tag;
    }

    private static RaidLayout readLayout(CompoundTag tag) {
        return new RaidLayout(
                tag.getString("dimension"),
                tag.getString("boundary"),
                tag.getLong("epoch"),
                tag.getLong("serial"),
                readClusters(tag.getList("base_clusters", Tag.TAG_COMPOUND)),
                readClusters(tag.getList("surge_clusters", Tag.TAG_COMPOUND)),
                readPockets(tag.getList("base_pockets", Tag.TAG_COMPOUND)),
                readPockets(tag.getList("surge_pockets", Tag.TAG_COMPOUND)),
                readFields(tag.getList("base_singles", Tag.TAG_COMPOUND)),
                readFields(tag.getList("surge_singles", Tag.TAG_COMPOUND)));
    }

    private static ListTag writeClusters(List<ClusterPlan> plans) {
        ListTag list = new ListTag();
        for (ClusterPlan plan : plans) {
            CompoundTag tag = new CompoundTag();
            tag.put("zone", writeZone(plan.zone()));
            tag.put("fields", writeFields(plan.fields()));
            list.add(tag);
        }
        return list;
    }

    private static List<ClusterPlan> readClusters(ListTag list) {
        List<ClusterPlan> result = new ArrayList<>();
        for (Tag value : list) {
            CompoundTag tag = (CompoundTag) value;
            result.add(new ClusterPlan(
                    readZone(tag.getCompound("zone")),
                    readFields(tag.getList("fields", Tag.TAG_COMPOUND))));
        }
        return result;
    }

    private static ListTag writePockets(List<DynamicRaidHazards.ExposureZone> zones) {
        ListTag list = new ListTag();
        for (DynamicRaidHazards.ExposureZone zone : zones) {
            list.add(writeZone(zone));
        }
        return list;
    }

    private static List<DynamicRaidHazards.ExposureZone> readPockets(ListTag list) {
        List<DynamicRaidHazards.ExposureZone> result = new ArrayList<>();
        for (Tag value : list) {
            result.add(readZone((CompoundTag) value));
        }
        return result;
    }

    private static ListTag writeFields(List<FieldPlan> plans) {
        ListTag list = new ListTag();
        for (FieldPlan plan : plans) {
            CompoundTag tag = new CompoundTag();
            tag.putString("type", plan.type().id());
            tag.putString("tier", plan.tier().name());
            tag.put("region", plan.region().save());
            tag.putBoolean("clustered", plan.clustered());
            list.add(tag);
        }
        return list;
    }

    private static List<FieldPlan> readFields(ListTag list) {
        List<FieldPlan> result = new ArrayList<>();
        for (Tag value : list) {
            CompoundTag tag = (CompoundTag) value;
            AnomalyType type = AnomalyType.fromId(tag.getString("type"));
            if (type == null) {
                throw new IllegalArgumentException("Unknown anomaly type " + tag.getString("type"));
            }
            InfectionTier tier = InfectionTier.valueOf(tag.getString("tier"));
            ZoneRegion region = ZoneRegion.load(tag.getCompound("region"));
            result.add(new FieldPlan(type, tier, region, tag.getBoolean("clustered")));
        }
        return result;
    }

    private static CompoundTag writeZone(DynamicRaidHazards.ExposureZone zone) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", zone.id());
        tag.putString("dimension", zone.dimensionId());
        tag.putString("boundary", zone.boundaryId());
        tag.putInt("cx", zone.centerX());
        tag.putInt("cz", zone.centerZ());
        tag.putInt("radius", zone.radius());
        if (zone.hasVerticalBounds()) {
            tag.putInt("minY", zone.minY());
            tag.putInt("maxY", zone.maxY());
        }
        tag.putString("tier", zone.tier().name());
        tag.putBoolean("cluster", zone.cluster());
        if (zone.anomalyType() != null) {
            tag.putString("anomaly", zone.anomalyType().id());
        }
        return tag;
    }

    private static DynamicRaidHazards.ExposureZone readZone(CompoundTag tag) {
        boolean cluster = tag.getBoolean("cluster");
        InfectionTier tier = InfectionTier.valueOf(tag.getString("tier"));
        int minY = tag.contains("minY", Tag.TAG_INT) ? tag.getInt("minY") : DynamicRaidHazards.UNBOUNDED_MIN_Y;
        int maxY = tag.contains("maxY", Tag.TAG_INT) ? tag.getInt("maxY") : DynamicRaidHazards.UNBOUNDED_MAX_Y;
        if (cluster) {
            AnomalyType anomaly = AnomalyType.fromId(tag.getString("anomaly"));
            if (anomaly == null) {
                throw new IllegalArgumentException("Unknown cluster anomaly " + tag.getString("anomaly"));
            }
            return DynamicRaidHazards.ExposureZone.cluster(
                    tag.getString("id"), tag.getString("dimension"), tag.getString("boundary"),
                    tag.getInt("cx"), tag.getInt("cz"), tag.getInt("radius"), minY, maxY, anomaly, tier);
        }
        return DynamicRaidHazards.ExposureZone.radiationPocket(
                tag.getString("id"), tag.getString("dimension"), tag.getString("boundary"),
                tag.getInt("cx"), tag.getInt("cz"), tag.getInt("radius"), minY, maxY, tier);
    }
}
