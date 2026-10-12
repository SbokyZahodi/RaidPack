package com.example.examplemod.simulation.persistence;

import com.example.examplemod.region.ZoneAnnotationStore;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import com.example.examplemod.simulation.model.SimulationProfile;
import com.example.examplemod.simulation.model.SimulationProfile.GroupSpec;
import com.example.examplemod.simulation.model.PopulationSettings;
import com.example.examplemod.simulation.api.Faction;
import com.example.examplemod.simulation.model.PopulationSettings.LoadoutPools;
import com.example.examplemod.simulation.runtime.BehaviorRegistry;
import com.google.gson.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/**
 * World-local authoring profile. Squad spawns are chosen at random inside the
 * raid boundary per raid; routes are not authored. Reading never writes a save
 * or imports/reformats map geometry.
 */
public final class SimulationProfileLoader {
    public record Loaded(SimulationProfile profile, String hash, String message,
                         LoadoutPools loadouts, String questLoadoutPool) {
        public Loaded(SimulationProfile profile, String hash, String message) {
            this(profile, hash, message, new LoadoutPools(null), "");
        }
    }
    private static final double SPAWN_SPACING = 48;
    private static final int SPAWN_CELL = 128;
    private static final int CELL_ATTEMPTS = 12;
    private SimulationProfileLoader() {}
    public static Path path(ServerLevel level) {
        return level.getServer().getWorldPath(LevelResource.ROOT).resolve("project_y_raid_life.json");
    }
    public static Loaded load(ServerLevel level) throws Exception {
        return load(level, null);
    }
    public static Loaded load(ServerLevel level, net.minecraft.core.BlockPos entry) throws Exception {
        Path file = path(level);
        if (!Files.exists(file)) return new Loaded(new SimulationProfile(2, 16, 2, 192, 288, 128, List.of()), "none",
                "Фоновое население не настроено: отсутствует project_y_raid_life.json в папке мира.");
        if (Files.size(file) > 262144) throw new IllegalArgumentException("Simulation profile exceeds 256 KiB");
        var selected = SimulationProfileSource.select(Files.readString(file, StandardCharsets.UTF_8));
        String source = selected.json();
        JsonObject root = JsonParser.parseString(source).getAsJsonObject();
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8)));
        String dimension = level.dimension().location().toString();
        if (!root.get("dimension").getAsString().equals(dimension)) throw new IllegalArgumentException("Profile dimension mismatch");
        var boundary = ZoneRegionStore.get(level).find("raid_boundary")
                .orElseThrow(() -> new IllegalArgumentException("Missing raid_boundary"));
        ResolvedPois resolved = resolvePois(level, root.getAsJsonArray("pois"), boundary, dimension);
        List<Position> pois = resolved.pois();
        double spawnMinDistance = root.has("spawnMinDistance") ? root.get("spawnMinDistance").getAsDouble() : 128;
        LoadoutPools loadouts = new LoadoutPools(root.getAsJsonObject("loadoutPools"));
        String questLoadoutPool = root.has("questLoadoutPool") ? root.get("questLoadoutPool").getAsString() : "";
        if (!questLoadoutPool.isEmpty()) loadouts.require(questLoadoutPool);
        long defaultHold = holdTicks(root.has("poiHoldSeconds") ? root.get("poiHoldSeconds").getAsDouble() : 120);
        List<ZoneRegion> noGo = spawnExclusions(level, dimension);
        BehaviorRegistry behaviors = new BehaviorRegistry();
        Random random = new Random();
        List<Position> spawns = new ArrayList<>();
        List<GroupSpec> groups = new ArrayList<>();
        List<String> skippedRaid = new ArrayList<>();
        for (JsonElement element : root.getAsJsonArray("groups")) {
            JsonObject group = element.getAsJsonObject();
            ResolvedPois local = group.has("pois")
                    ? resolvePois(level, group.getAsJsonArray("pois"), boundary, dimension) : resolved;
            if (group.has("pois") && !local.skipped().isEmpty()) {
                throw new IllegalArgumentException("Local POIs on protected ground: "
                        + group.get("id").getAsString() + " / " + String.join(", ", local.skipped()));
            }
            List<Position> groupPois = local.pois();
            double localRadius = PopulationSettings.spawnRadius(group);
            String template = group.get("template").getAsString();
            Faction faction = group.has("faction") ? Faction.parse(group.get("faction").getAsString()) : Faction.legacy(template);
            String pool = group.has("loadoutPool") ? group.get("loadoutPool").getAsString() : "";
            if (!pool.isEmpty()) {
                loadouts.require(pool);
                if (template.startsWith("mutant_")) throw new IllegalArgumentException("Mutants cannot use loadout pools");
            }
            if (failedChanceRoll(group, random)) { skippedRaid.add(group.get("id").getAsString()); continue; }
            String behavior = group.get("behavior").getAsString(); behaviors.require(behavior);
            long holdTicks = group.has("holdSeconds") ? holdTicks(group.get("holdSeconds").getAsDouble()) : defaultHold;
            Position spawn = localRadius > 0
                    ? localSpawn(level, boundary, noGo, entry, spawnMinDistance, spawns, random, groupPois, localRadius,
                            group.get("id").getAsString())
                    : randomSpawn(level, boundary, noGo, entry, spawnMinDistance, spawns, random);
            spawns.add(spawn);
            int size = groupSize(group, random);
            List<String> memberTemplates = pool.isEmpty() ? Collections.nCopies(size, template) : loadouts.draw(pool, size, random);
            groups.add(new GroupSpec(group.get("id").getAsString(), template, behavior,
                    group.get("blocksPerTick").getAsDouble(), holdTicks, spawn,
                    formation(size), groupPois, memberTemplates, faction));
        }
        SimulationProfile profile = new SimulationProfile(root.get("schemaVersion").getAsInt(),
                root.get("maxActive").getAsInt(), root.get("maxGroupsPerTick").getAsInt(),
                root.get("activationRadius").getAsDouble(), root.get("releaseRadius").getAsDouble(),
                spawnMinDistance, groups);
        String spawnList = groups.stream()
                .map(spec -> spec.name() + " (" + (int) spec.spawn().x() + ", " + (int) spec.spawn().z() + ")")
                .collect(java.util.stream.Collectors.joining(", "));
        String skippedNote = resolved.skipped().isEmpty() ? ""
                : " Точки в защищённых зонах пропущены: " + String.join(", ", resolved.skipped());
        String raidNote = skippedRaid.isEmpty() ? ""
                : " Группы не выброшены шансом этого рейда: " + String.join(", ", skippedRaid);
        String sourceNote = selected.bundledDefault()
                ? " Использован актуальный стандартный профиль из мода вместо прежнего стандартного профиля мира."
                : " Источник: профиль мира.";
        return new Loaded(profile, hash, "Профиль: " + groups.size() + " групп, "
                + resolved.pois().size() + " общих точек интереса, "
                + groups.stream().mapToInt(spec -> spec.slots().size()).sum()
                + " особей. Спавны отрядов: " + spawnList + "." + skippedNote + raidNote + sourceNote,
                loadouts, questLoadoutPool);
    }
    private record ResolvedPois(List<Position> pois, List<String> skipped) {}
    /**
     * Optional per-raid rarity: {@code spawnChance} (percent, 0..100). Groups that
     * fail the roll are left out of this raid entirely — they consume no spawn
     * slot and no population budget. Absent field means always spawn.
     */
    private static boolean failedChanceRoll(JsonObject group, Random random) {
        if (!group.has("spawnChance")) return false;
        JsonElement element = group.get("spawnChance");
        double chance = element.getAsDouble();
        if (!Double.isFinite(chance) || chance < 0 || chance > 100) {
            throw new IllegalArgumentException("spawnChance must be within 0..100: " + group.get("id").getAsString());
        }
        return random.nextDouble() * 100 >= chance;
    }
    private static ResolvedPois resolvePois(ServerLevel level, JsonArray ids, ZoneRegion boundary, String dimension) {
        List<Position> pois = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (var reference : PopulationSettings.poiReferences(ids)) {
            String id = reference.id();
            var point = ZoneAnnotationStore.get(level).findPoint(id)
                    .orElseThrow(() -> new IllegalArgumentException("Missing point of interest: " + id));
            if (!point.dimensionId().equals(dimension)) throw new IllegalArgumentException("Point in another dimension: " + id);
            Position local = reference.at(new Position(point.position().getX() + 0.5,
                    point.position().getY(), point.position().getZ() + 0.5));
            BlockPos localBlock = BlockPos.containing(local.x(), local.y(), local.z());
            if (!boundary.containsHorizontal(dimension, localBlock)) {
                throw new IllegalArgumentException("Point of interest outside raid_boundary: " + id);
            }
            if (spawnExclusions(level, dimension).stream()
                    .anyMatch(region -> region.containsHorizontal(dimension, localBlock))) {
                // Protected ground (safe/extraction): skip the point instead of failing the whole profile.
                skipped.add(id);
                continue;
            }
            int y = surfaceY(level, localBlock.getX(), localBlock.getZ());
            pois.add(new Position(local.x(), y, local.z()));
        }
        if (pois.isEmpty()) throw new IllegalArgumentException(
                "Все точки интереса лежат в сейв/экстракционных зонах");
        return new ResolvedPois(List.copyOf(pois), List.copyOf(skipped));
    }
    private static Position localSpawn(ServerLevel level, ZoneRegion boundary, List<ZoneRegion> noGo,
                                       BlockPos entry, double minDistance, List<Position> chosen, Random random,
                                       List<Position> pois, double radius, String groupId) {
        SpawnDiagnostics stats = new SpawnDiagnostics();
        for (int attempt = 0; attempt < 600; attempt++) {
            Position candidate = PopulationSettings.localCandidate(pois, radius, random);
            int x = (int) Math.floor(candidate.x()), z = (int) Math.floor(candidate.z());
            Position found = trySpawn(level, level.dimension().location().toString(), boundary, noGo,
                    entry, minDistance, chosen, random, x, x, z, z, stats);
            // Stay on the local ground level instead of accepting a roof above the authored approach.
            if (found != null) {
                if (Math.abs(found.y() - candidate.y()) <= 4) return found;
                stats.heightMismatch++;
            }
        }
        throw new IllegalArgumentException("Не удалось разместить местную группу " + groupId + " в радиусе "
                + radius + " от её точек интереса (" + stats.summary() + ")");
    }
    private static Position randomSpawn(ServerLevel level, ZoneRegion boundary, List<ZoneRegion> noGo,
                                        net.minecraft.core.BlockPos entry, double minDistance,
                                        List<Position> chosen, Random random) {
        String dimension = level.dimension().location().toString();
        int minX = boundary.min().getX() + 8, maxX = boundary.max().getX() - 8;
        int minZ = boundary.min().getZ() + 8, maxZ = boundary.max().getZ() - 8;
        if (maxX <= minX || maxZ <= minZ) throw new IllegalArgumentException("Raid boundary too small for random spawn");
        SpawnDiagnostics stats = new SpawnDiagnostics();
        // Stratified pass: shuffled 128-block cells guarantee even coverage of the
        // whole boundary; uniform randomness alone clumps groups into one region.
        List<int[]> cells = new ArrayList<>();
        for (int x = minX; x <= maxX; x += SPAWN_CELL) for (int z = minZ; z <= maxZ; z += SPAWN_CELL) {
            cells.add(new int[]{x, z, Math.min(SPAWN_CELL, maxX - x + 1), Math.min(SPAWN_CELL, maxZ - z + 1)});
        }
        Collections.shuffle(cells, random);
        for (int[] cell : cells) {
            for (int attempt = 0; attempt < CELL_ATTEMPTS; attempt++) {
                Position found = trySpawn(level, dimension, boundary, noGo, entry, minDistance, chosen, random,
                        cell[0], cell[0] + cell[2] - 1, cell[1], cell[1] + cell[3] - 1, stats);
                if (found != null) return found;
            }
        }
        // Global fallback preserves the old guarantee when every cell fails.
        for (int attempt = 0; attempt < 200; attempt++) {
            Position found = trySpawn(level, dimension, boundary, noGo, entry, minDistance, chosen, random,
                    minX, maxX, minZ, maxZ, stats);
            if (found != null) return found;
        }
        throw new IllegalArgumentException("Не удалось найти безопасную точку спавна отряда в границе рейда ("
                + stats.summary() + ")");
    }

    private static Position trySpawn(ServerLevel level, String dimension, ZoneRegion boundary, List<ZoneRegion> noGo,
                                     net.minecraft.core.BlockPos entry, double minDistance, List<Position> chosen,
                                     Random random, int minX, int maxX, int minZ, int maxZ, SpawnDiagnostics stats) {
        stats.total++;
        int x = minX + random.nextInt(maxX - minX + 1);
        int z = minZ + random.nextInt(maxZ - minZ + 1);
        BlockPos block = new BlockPos(x, 70, z);
        if (!boundary.containsHorizontal(dimension, block)) { stats.outside++; return null; }
        if (entry != null && Math.hypot(x - entry.getX(), z - entry.getZ()) < minDistance) { stats.nearEntry++; return null; }
        boolean crowded = false;
        for (Position other : chosen) if (Math.hypot(other.x() - x, other.z() - z) < SPAWN_SPACING) { crowded = true; break; }
        if (crowded) { stats.crowded++; return null; }
        if (noGo.stream().anyMatch(region -> region.containsHorizontal(dimension, block))) { stats.protectedZone++; return null; }
        int y = surfaceY(level, x, z);
        BlockPos feet = new BlockPos(x, y, z);
        if (!level.getWorldBorder().isWithinBounds(feet)) { stats.badGround++; return null; }
        if (!level.getFluidState(feet).isEmpty()) { stats.badGround++; return null; }
        AABB volume = new AABB(x - 0.4, y, z - 0.4, x + 0.4, y + 2, z + 0.4);
        if (!level.noCollision(volume)) { stats.badGround++; return null; }
        BlockPos below = feet.below();
        BlockState ground = level.getBlockState(below);
        if (!ground.isFaceSturdy(level, below, Direction.UP)) { stats.badGround++; return null; }
        if (ground.is(BlockTags.LEAVES) || ground.is(BlockTags.LOGS)) { stats.badGround++; return null; }
        return new Position(x + 0.5, y, z + 0.5);
    }

    /** Preparation runs before raid chunks are loaded; Level.getHeight otherwise returns min build height. */
    private static int surfaceY(ServerLevel level, int x, int z) {
        return level.getChunk(x >> 4, z >> 4)
                .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
    }

    /** Rejection counters explaining where spawn candidates were refused; surfaced on total failure. */
    private static final class SpawnDiagnostics {
        long total, outside, nearEntry, crowded, protectedZone, badGround, heightMismatch;
        String summary() {
            return "проверено " + total + " кандидатов: вне границы=" + outside
                    + ", близко к заброске=" + nearEntry + ", рядом с другим отрядом=" + crowded
                    + ", в защищённой зоне=" + protectedZone + ", неподходящая поверхность=" + badGround
                    + ", другой уровень высоты=" + heightMismatch;
        }
    }
    private static List<ZoneRegion> spawnExclusions(ServerLevel level, String dimension) {
        List<ZoneRegion> result = new ArrayList<>();
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if ((region.type().equalsIgnoreCase("safe") || region.type().equalsIgnoreCase("extraction"))
                    && region.dimensionId().equals(dimension)) {
                result.add(region);
            }
        }
        return result;
    }
    /** Wedge formation offsets relative to the group anchor; the leader is the anchor itself. */
    private static List<Position> formation(int size) {
        return switch (size) {
            case 1 -> List.of(new Position(0, 0, 0));
            case 2 -> List.of(new Position(0, 0, 0), new Position(1.5, 0, 1.5));
            case 3 -> List.of(new Position(0, 0, 0), new Position(2, 0, 2), new Position(-2, 0, 2));
            case 4 -> List.of(new Position(0, 0, 0), new Position(2, 0, 2), new Position(-2, 0, 2), new Position(0, 0, 4));
            case 5 -> List.of(new Position(0, 0, 0), new Position(2, 0, 2), new Position(-2, 0, 2),
                    new Position(0, 0, 4), new Position(2, 0, 4));
            case 6 -> List.of(new Position(0, 0, 0), new Position(2, 0, 2), new Position(-2, 0, 2),
                    new Position(0, 0, 4), new Position(2, 0, 4), new Position(-2, 0, 4));
            case 7 -> List.of(new Position(0, 0, 0), new Position(2, 0, 2), new Position(-2, 0, 2),
                    new Position(0, 0, 4), new Position(2, 0, 4), new Position(-2, 0, 4),
                    new Position(0, 0, 6));
            case 8 -> List.of(new Position(0, 0, 0), new Position(2, 0, 2), new Position(-2, 0, 2),
                    new Position(0, 0, 4), new Position(2, 0, 4), new Position(-2, 0, 4),
                    new Position(0, 0, 6), new Position(2, 0, 6));
            default -> throw new IllegalArgumentException("Invalid group size: " + size);
        };
    }
    /** Smallest/largest pack a single group may roll; singles (1) cover the apex mutants. */
    private static final int MIN_GROUP_SIZE = 1;
    private static final int MAX_GROUP_SIZE = 8;
    /**
     * Resolves a group's member count. Fixed profiles keep the exact {@code size};
     * packs may instead declare {@code sizeMin}/{@code sizeMax} (inclusive) and roll
     * a fresh count on every raid so packs of three to eight appear over time.
     */
    private static int groupSize(JsonObject group, Random random) {
        if (group.has("sizeMin") || group.has("sizeMax")) {
            int min = group.has("sizeMin") ? group.get("sizeMin").getAsInt() : MIN_GROUP_SIZE;
            int max = group.has("sizeMax") ? group.get("sizeMax").getAsInt() : min;
            if (min < MIN_GROUP_SIZE || max > MAX_GROUP_SIZE || min > max) {
                throw new IllegalArgumentException("Интервал размера группы должен быть в "
                        + MIN_GROUP_SIZE + ".." + MAX_GROUP_SIZE + " и sizeMin <= sizeMax: " + group.get("id").getAsString());
            }
            return min + random.nextInt(max - min + 1);
        }
        if (!group.has("size")) {
            throw new IllegalArgumentException("У группы нет ни size, ни sizeMin/sizeMax: "
                    + group.get("id").getAsString());
        }
        int size = group.get("size").getAsInt();
        if (size < MIN_GROUP_SIZE || size > MAX_GROUP_SIZE) {
            throw new IllegalArgumentException("Недопустимый размер группы: " + size);
        }
        return size;
    }
    private static long holdTicks(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 5 || seconds > 1200) {
            throw new IllegalArgumentException("poiHoldSeconds must be within 5..1200");
        }
        return Math.round(seconds * 20);
    }
}
