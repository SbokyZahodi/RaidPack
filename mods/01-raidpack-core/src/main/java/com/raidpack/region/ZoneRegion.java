package com.raidpack.region;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A named region used by gameplay systems such as extraction, spawning and
 * anomaly placement.
 *
 * <p>BOX and CHUNKS preserve the original formats. POLYGON stores a freeform
 * X/Z contour while min/max remain as a cheap bounding box and vertical range.
 * The type is intentionally a string so other modules can define semantics
 * without changing the geometry contract.</p>
 */
public record ZoneRegion(String id, String type, String dimensionId, BlockPos min, BlockPos max,
                         Shape shape, Set<Long> chunks, List<BlockPos> polygon) {
    public static final int MAX_TYPE_LENGTH = 128;
    private static final java.util.regex.Pattern TYPE_PATTERN =
            java.util.regex.Pattern.compile("[a-z0-9_-]{1," + MAX_TYPE_LENGTH + "}");
    private static final int MAX_POLYGON_POINTS = 256;

    public static boolean isValidType(String type) {
        return type != null && TYPE_PATTERN.matcher(type).matches();
    }

    public enum Shape {
        BOX("box"),
        CHUNKS("chunks"),
        POLYGON("polygon");

        private final String id;

        Shape(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static Shape fromId(String id) {
            for (Shape shape : values()) {
                if (shape.id.equals(id)) {
                    return shape;
                }
            }
            return BOX;
        }
    }

    /** Compatibility constructor for the original two-point cuboid format. */
    public ZoneRegion(String id, String type, String dimensionId, BlockPos min, BlockPos max) {
        this(id, type, dimensionId, min, max, Shape.BOX, Set.of(), List.of());
    }

    /** Compatibility constructor for the original chunk-shaped format. */
    public ZoneRegion(String id, String type, String dimensionId, BlockPos min, BlockPos max,
                      Shape shape, Set<Long> chunks) {
        this(id, type, dimensionId, min, max, shape, chunks, List.of());
    }

    public ZoneRegion {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Region id must not be blank");
        }
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("Region type must not be blank");
        }
        if (dimensionId == null || dimensionId.isBlank()) {
            throw new IllegalArgumentException("Region dimension must not be blank");
        }
        if (min == null || max == null) {
            throw new IllegalArgumentException("Region bounds must not be null");
        }
        if (shape == null) {
            shape = Shape.BOX;
        }
        if (chunks == null) {
            chunks = Set.of();
        }
        if (polygon == null) {
            polygon = List.of();
        }

        BlockPos normalizedMin = new BlockPos(
                Math.min(min.getX(), max.getX()),
                Math.min(min.getY(), max.getY()),
                Math.min(min.getZ(), max.getZ()));
        BlockPos normalizedMax = new BlockPos(
                Math.max(min.getX(), max.getX()),
                Math.max(min.getY(), max.getY()),
                Math.max(min.getZ(), max.getZ()));
        polygon = List.copyOf(polygon);
        if (shape == Shape.POLYGON) {
            if (polygon.size() < 3 || polygon.size() > MAX_POLYGON_POINTS) {
                throw new IllegalArgumentException("Polygon region must contain 3-256 points");
            }
            Set<String> unique = new HashSet<>();
            double area = 0.0D;
            for (int index = 0; index < polygon.size(); index++) {
                BlockPos current = polygon.get(index);
                BlockPos next = polygon.get((index + 1) % polygon.size());
                if (!unique.add(current.getX() + ":" + current.getZ())) {
                    throw new IllegalArgumentException("Polygon points must be unique");
                }
                area += (double) current.getX() * next.getZ() - (double) next.getX() * current.getZ();
            }
            if (Math.abs(area) <= 0.5D) {
                throw new IllegalArgumentException("Polygon area must not be empty");
            }
            int minX = polygon.stream().mapToInt(BlockPos::getX).min().orElseThrow();
            int minZ = polygon.stream().mapToInt(BlockPos::getZ).min().orElseThrow();
            int maxX = polygon.stream().mapToInt(BlockPos::getX).max().orElseThrow();
            int maxZ = polygon.stream().mapToInt(BlockPos::getZ).max().orElseThrow();
            normalizedMin = new BlockPos(minX, normalizedMin.getY(), minZ);
            normalizedMax = new BlockPos(maxX, normalizedMax.getY(), maxZ);
        }
        min = normalizedMin;
        max = normalizedMax;
        chunks = Collections.unmodifiableSet(new HashSet<>(chunks));

        if (shape == Shape.CHUNKS && chunks.isEmpty()) {
            throw new IllegalArgumentException("Chunk region must contain at least one chunk");
        }
        if (shape != Shape.POLYGON && !polygon.isEmpty()) {
            polygon = List.of();
        }
    }

    public boolean contains(String currentDimensionId, BlockPos position) {
        if (shape == Shape.CHUNKS) {
            return dimensionId.equals(currentDimensionId)
                    && chunks.contains(ChunkPos.asLong(position.getX() >> 4, position.getZ() >> 4));
        }
        if (shape == Shape.POLYGON) {
            if (!dimensionId.equals(currentDimensionId)
                    || position.getY() < min.getY() || position.getY() > max.getY()
                    || position.getX() < min.getX() || position.getX() > max.getX()
                    || position.getZ() < min.getZ() || position.getZ() > max.getZ()) {
                return false;
            }
            return containsPolygon(position);
        }
        return dimensionId.equals(currentDimensionId)
                && position.getX() >= min.getX() && position.getX() <= max.getX()
                && position.getY() >= min.getY() && position.getY() <= max.getY()
                && position.getZ() >= min.getZ() && position.getZ() <= max.getZ();
    }

    /** Horizontal containment used by map-shaped gameplay boundaries. */
    public boolean containsHorizontal(String currentDimensionId, BlockPos position) {
        if (shape == Shape.CHUNKS) {
            return dimensionId.equals(currentDimensionId)
                    && chunks.contains(ChunkPos.asLong(position.getX() >> 4, position.getZ() >> 4));
        }
        if (!dimensionId.equals(currentDimensionId)
                || position.getX() < min.getX() || position.getX() > max.getX()
                || position.getZ() < min.getZ() || position.getZ() > max.getZ()) {
            return false;
        }
        return shape != Shape.POLYGON || containsPolygon(position);
    }

    /**
     * Whether this region defines a bounded 3D volume for hazards and anomaly
     * zones. Box regions carry explicit vertical bounds (used for underground
     * facilities, tunnels and sunken pits), whereas polygons and chunk zones
     * remain horizontal map footprints.
     */
    public boolean isVerticallyBounded() {
        return shape == Shape.BOX;
    }

    /**
     * Hazard containment: 3D {@link #contains(String, BlockPos)} for box
     * regions so underground zones never leak onto the surface, and horizontal
     * footprint containment for polygons and chunk regions.
     */
    public boolean containsHazard(String currentDimensionId, BlockPos position) {
        return isVerticallyBounded()
                ? contains(currentDimensionId, position)
                : containsHorizontal(currentDimensionId, position);
    }

    /**
     * Hazard proximity distance for detector early warnings. For vertically
     * bounded box regions, points outside {@code [min.y, max.y]} return
     * {@link Double#POSITIVE_INFINITY} so subterranean radiation never triggers
     * surface dosimeters through solid rock or floors.
     */
    public double hazardDistanceWithin(String currentDimensionId, double x, double y, double z, double maxDistance) {
        if (isVerticallyBounded()) {
            int blockY = (int) Math.floor(y);
            if (blockY < min.getY() || blockY > max.getY()) {
                return Double.POSITIVE_INFINITY;
            }
        }
        return horizontalDistanceWithin(currentDimensionId, x, z, maxDistance);
    }

    /**
     * Horizontal Euclidean distance from {@code (x, z)} to this region's
     * footprint, or {@code 0.0} when inside it. Returns
     * {@link Double#POSITIVE_INFINITY} if the dimension differs or the region
     * is farther than {@code maxDistance}.
     */
    public double horizontalDistanceWithin(String currentDimensionId, double x, double z, double maxDistance) {
        if (!dimensionId.equals(currentDimensionId) || maxDistance < 0.0D || Double.isNaN(maxDistance)) {
            return Double.POSITIVE_INFINITY;
        }
        if (shape == Shape.CHUNKS) {
            int chunkX = (int) Math.floor(x) >> 4;
            int chunkZ = (int) Math.floor(z) >> 4;
            if (chunks.contains(ChunkPos.asLong(chunkX, chunkZ))) {
                return 0.0D;
            }
            if (maxDistance == 0.0D) {
                return Double.POSITIVE_INFINITY;
            }
            double minDistSqr = maxDistance * maxDistance;
            boolean found = false;
            for (long chunkKey : chunks) {
                double cx0 = ChunkPos.getX(chunkKey) << 4;
                double cz0 = ChunkPos.getZ(chunkKey) << 4;
                double dx = x < cx0 ? cx0 - x : (x > cx0 + 16.0D ? x - (cx0 + 16.0D) : 0.0D);
                double dz = z < cz0 ? cz0 - z : (z > cz0 + 16.0D ? z - (cz0 + 16.0D) : 0.0D);
                double distSqr = dx * dx + dz * dz;
                if (distSqr <= minDistSqr) {
                    minDistSqr = distSqr;
                    found = true;
                }
            }
            return found ? Math.sqrt(minDistSqr) : Double.POSITIVE_INFINITY;
        }
        if (x < min.getX() - maxDistance || x > max.getX() + 1.0D + maxDistance
                || z < min.getZ() - maxDistance || z > max.getZ() + 1.0D + maxDistance) {
            return Double.POSITIVE_INFINITY;
        }
        if (shape == Shape.BOX) {
            double dx = x < min.getX() ? min.getX() - x
                    : (x > max.getX() + 1.0D ? x - (max.getX() + 1.0D) : 0.0D);
            double dz = z < min.getZ() ? min.getZ() - z
                    : (z > max.getZ() + 1.0D ? z - (max.getZ() + 1.0D) : 0.0D);
            double dist = Math.hypot(dx, dz);
            return dist <= maxDistance ? dist : Double.POSITIVE_INFINITY;
        }
        if (containsPolygonPoint(x, z)
                || containsPolygon(new BlockPos((int) Math.floor(x), min.getY(), (int) Math.floor(z)))) {
            return 0.0D;
        }
        if (maxDistance == 0.0D) {
            return Double.POSITIVE_INFINITY;
        }
        double minDistSqr = maxDistance * maxDistance;
        boolean found = false;
        int count = polygon.size();
        for (int index = 0, previous = count - 1; index < count; previous = index++) {
            BlockPos prior = polygon.get(previous);
            BlockPos current = polygon.get(index);
            double distSqr = pointToSegmentSqr(x, z,
                    prior.getX() + 0.5D, prior.getZ() + 0.5D,
                    current.getX() + 0.5D, current.getZ() + 0.5D);
            if (distSqr <= minDistSqr) {
                minDistSqr = distSqr;
                found = true;
            }
        }
        return found ? Math.sqrt(minDistSqr) : Double.POSITIVE_INFINITY;
    }

    private boolean containsPolygon(BlockPos position) {
        return containsPolygonPoint(position.getX() + 0.5D, position.getZ() + 0.5D);
    }

    private boolean containsPolygonPoint(double x, double z) {
        boolean inside = false;
        for (int index = 0, previous = polygon.size() - 1; index < polygon.size(); previous = index++) {
            BlockPos current = polygon.get(index);
            BlockPos prior = polygon.get(previous);
            double currentX = current.getX() + 0.5D;
            double currentZ = current.getZ() + 0.5D;
            double priorX = prior.getX() + 0.5D;
            double priorZ = prior.getZ() + 0.5D;
            double cross = (x - priorX) * (currentZ - priorZ) - (z - priorZ) * (currentX - priorX);
            if (Math.abs(cross) < 0.000001D
                    && x >= Math.min(priorX, currentX) && x <= Math.max(priorX, currentX)
                    && z >= Math.min(priorZ, currentZ) && z <= Math.max(priorZ, currentZ)) {
                return true;
            }
            boolean crosses = (currentZ > z) != (priorZ > z)
                    && x < (priorX - currentX) * (z - currentZ) / (priorZ - currentZ) + currentX;
            if (crosses) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static double pointToSegmentSqr(double px, double pz, double ax, double az, double bx, double bz) {
        double abx = bx - ax;
        double abz = bz - az;
        double lenSqr = abx * abx + abz * abz;
        if (lenSqr <= 1.0E-9D) {
            double dx = px - ax;
            double dz = pz - az;
            return dx * dx + dz * dz;
        }
        double t = ((px - ax) * abx + (pz - az) * abz) / lenSqr;
        if (t < 0.0D) t = 0.0D;
        else if (t > 1.0D) t = 1.0D;
        double cx = ax + abx * t;
        double cz = az + abz * t;
        double dx = px - cx;
        double dz = pz - cz;
        return dx * dx + dz * dz;
    }

    public int sizeX() {
        return max.getX() - min.getX() + 1;
    }

    public int sizeY() {
        return max.getY() - min.getY() + 1;
    }

    public int sizeZ() {
        return max.getZ() - min.getZ() + 1;
    }

    public int chunkCount() {
        return chunks.size();
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        tag.putString("type", type);
        tag.putString("dimension", dimensionId);
        tag.putString("shape", shape.id());
        putPosition(tag, "min", min);
        putPosition(tag, "max", max);
        long[] chunkArray = new long[chunks.size()];
        int index = 0;
        for (long chunk : chunks) {
            chunkArray[index++] = chunk;
        }
        tag.putLongArray("chunks", chunkArray);
        if (shape == Shape.POLYGON) {
            ListTag polygonTag = new ListTag();
            for (BlockPos position : polygon) {
                putPosition(polygonTag, position);
            }
            tag.put("polygon", polygonTag);
        }
        return tag;
    }

    public static ZoneRegion load(CompoundTag tag) {
        return new ZoneRegion(
                tag.getString("id"),
                tag.getString("type"),
                tag.getString("dimension"),
                readPosition(tag, "min"),
                readPosition(tag, "max"),
                Shape.fromId(tag.getString("shape")),
                toSet(tag.getLongArray("chunks")),
                readPolygon(tag.getList("polygon", Tag.TAG_COMPOUND)));
    }

    public static ZoneRegion chunks(String id, String type, String dimensionId,
                                    BlockPos min, BlockPos max, Set<Long> chunks) {
        return new ZoneRegion(id, type, dimensionId, min, max, Shape.CHUNKS, chunks, List.of());
    }

    public static ZoneRegion polygon(String id, String type, String dimensionId,
                                     List<BlockPos> polygon) {
        if (polygon == null || polygon.isEmpty()) {
            throw new IllegalArgumentException("Polygon points must not be empty");
        }
        int minY = polygon.stream().mapToInt(BlockPos::getY).min().orElseThrow();
        int maxY = polygon.stream().mapToInt(BlockPos::getY).max().orElseThrow();
        int minX = polygon.stream().mapToInt(BlockPos::getX).min().orElseThrow();
        int maxX = polygon.stream().mapToInt(BlockPos::getX).max().orElseThrow();
        int minZ = polygon.stream().mapToInt(BlockPos::getZ).min().orElseThrow();
        int maxZ = polygon.stream().mapToInt(BlockPos::getZ).max().orElseThrow();
        return new ZoneRegion(id, type, dimensionId,
                new BlockPos(minX, minY, minZ), new BlockPos(maxX, maxY, maxZ),
                Shape.POLYGON, Set.of(), polygon);
    }

    /**
     * Creates a polygon while preserving an explicit vertical range from a
     * sidecar file. Polygon points describe the X/Z contour; min/max carry the
     * independent Y range used by three-dimensional containment.
     */
    public static ZoneRegion polygon(String id, String type, String dimensionId,
                                     BlockPos min, BlockPos max, List<BlockPos> polygon) {
        return new ZoneRegion(id, type, dimensionId, min, max,
                Shape.POLYGON, Set.of(), polygon);
    }

    private static Set<Long> toSet(long[] values) {
        Set<Long> result = new HashSet<>();
        for (long value : values) {
            result.add(value);
        }
        return result;
    }

    private static void putPosition(CompoundTag parent, String key, BlockPos position) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("x", position.getX());
        tag.putInt("y", position.getY());
        tag.putInt("z", position.getZ());
        parent.put(key, tag);
    }

    private static void putPosition(ListTag parent, BlockPos position) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("x", position.getX());
        tag.putInt("y", position.getY());
        tag.putInt("z", position.getZ());
        parent.add(tag);
    }

    private static BlockPos readPosition(CompoundTag parent, String key) {
        CompoundTag tag = parent.getCompound(key);
        return new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z"));
    }

    private static List<BlockPos> readPolygon(ListTag tags) {
        List<BlockPos> result = new ArrayList<>();
        for (Tag value : tags) {
            if (value instanceof CompoundTag tag) {
                result.add(new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z")));
            }
        }
        return result;
    }
}
