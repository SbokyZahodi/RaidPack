package com.raidpack.simulation.persistence;

import com.raidpack.anomalies.AnomalyHazardIndex;
import com.raidpack.anomalies.AnomalyManager;
import com.raidpack.region.ZoneAnnotationStore;
import com.raidpack.region.ZoneRegion;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.simulation.model.PopulationSettings;
import com.raidpack.simulation.model.ReinforcementPlan;
import com.raidpack.simulation.model.SimulationProfile;
import com.raidpack.simulation.model.SimulationProfile.GroupSpec;
import com.raidpack.simulation.api.Faction;
import com.raidpack.simulation.model.PopulationSettings.LoadoutPools;
import com.raidpack.simulation.runtime.BehaviorRegistry;
import com.google.gson.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import com.raidpack.world.RaidSpawnSafety;
import com.raidpack.world.StandingSurface;
import com.raidpack.world.RaidLocations;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static com.raidpack.simulation.api.SimulationTypes.*;

/**
 * World-local authoring profile. Squad spawns are chosen at random inside the
 * raid boundary per raid; patrol tours are staged here (the group's own points
 * plus shared points of interest, optionally tuned by {@code patrol.stops}) and
 * an empty {@code groups} list still means "no background population".
 * Reading never writes a save or imports/reformats map geometry.
 */
public final class SimulationProfileLoader {
    public record Loaded(SimulationProfile profile, String hash, String message,
                         LoadoutPools loadouts, String questLoadoutPool, ReinforcementPlan reinforcements) {
        public Loaded(SimulationProfile profile, String hash, String message) {
            this(profile, hash, message, new LoadoutPools(null), "", ReinforcementPlan.NONE);
        }
        public Loaded(SimulationProfile profile, String hash, String message,
                      LoadoutPools loadouts, String questLoadoutPool) {
            this(profile, hash, message, loadouts, questLoadoutPool, ReinforcementPlan.NONE);
        }
    }
    private static final double SPAWN_SPACING = 48;
    private static final int SPAWN_CELL = 128;
    private static final int CELL_ATTEMPTS = 12;
    /** Stops a squad's patrol tour is stretched to when the profile does not say otherwise. */
    private static final int DEFAULT_PATROL_STOPS = 6;
    private static final int MAX_PATROL_STOPS = 12;
    private SimulationProfileLoader() {}
    public static Path path(ServerLevel level) {
        return level.getServer().getWorldPath(LevelResource.ROOT).resolve("project_y_raid_life.json");
    }
    public static Loaded load(ServerLevel level) throws Exception {
        return load(level, null);
    }
    public static Loaded load(ServerLevel level, net.minecraft.core.BlockPos entry) throws Exception {
        return load(level, entry, RaidLocations.AGROPROM);
    }
    public static Loaded load(ServerLevel level, BlockPos entry, RaidLocations.Location location) throws Exception {
        Path file = location.equals(RaidLocations.AGROPROM) ? path(level)
                : path(level).resolveSibling("project_y_raid_life_" + location.id() + ".json");
        if (!Files.exists(file) && location.equals(RaidLocations.AGROPROM)) return new Loaded(new SimulationProfile(2, 16, 2, 192, 288, 128, List.of()), "none",
                Component.translatable("g6.sim.profile_missing").getString());
        if (Files.exists(file) && Files.size(file) > 262144) throw new IllegalArgumentException("Simulation profile exceeds 256 KiB");
        String source = Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8)
                : SimulationProfileSource.resource("/project_y_raid_life_" + location.id() + ".json");
        boolean bundledDefault = !Files.exists(file);
        if (location.equals(RaidLocations.AGROPROM) || location.equals(RaidLocations.SVALKA)) {
            var selected = location.equals(RaidLocations.AGROPROM) ? SimulationProfileSource.select(source)
                    : SimulationProfileSource.select(source, "/project_y_raid_life_svalka.json", "/project_y_raid_life_svalka_legacy.json");
            source = selected.json();
            bundledDefault = selected.bundledDefault();
        }
        JsonObject root = JsonParser.parseString(source).getAsJsonObject();
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8)));
        String dimension = level.dimension().location().toString();
        if (!root.get("dimension").getAsString().equals(dimension)) throw new IllegalArgumentException("Profile dimension mismatch");
        var boundary = ZoneRegionStore.get(level).find(location.boundaryId())
                .orElseThrow(() -> new IllegalArgumentException("Missing " + location.boundaryId()));
        List<ZoneRegion> noGo = spawnExclusions(level, dimension);
        AnomalyHazardIndex anomalyHazards = AnomalyManager.hazardIndex(level);
        ResolvedPois resolved = resolvePois(level, root.getAsJsonArray("pois"), boundary, dimension, noGo, anomalyHazards);
        List<Position> pois = resolved.pois();
        double spawnMinDistance = root.has("spawnMinDistance") ? root.get("spawnMinDistance").getAsDouble() : 128;
        LoadoutPools loadouts = new LoadoutPools(root.getAsJsonObject("loadoutPools"));
        String questLoadoutPool = root.has("questLoadoutPool") ? root.get("questLoadoutPool").getAsString() : "";
        if (!questLoadoutPool.isEmpty()) loadouts.require(questLoadoutPool);
        long defaultHold = holdTicks(root.has("poiHoldSeconds") ? root.get("poiHoldSeconds").getAsDouble() : 120);
        BehaviorRegistry behaviors = new BehaviorRegistry();
        Random random = new Random();
        List<Position> spawns = new ArrayList<>();
        List<GroupSpec> groups = new ArrayList<>();
        List<String> skippedRaid = new ArrayList<>();
        List<String> skippedModifier = new ArrayList<>();
        int defaultStops = patrolStops(root.getAsJsonObject("patrol"));
        List<PendingGroup> pending = new ArrayList<>();
        for (JsonElement element : root.getAsJsonArray("groups")) {
            JsonObject group = element.getAsJsonObject();
            if (!matchesRaidModifier(group, "g6.sim.kind_group")) {
                skippedModifier.add(group.get("id").getAsString());
                continue;
            }
            ResolvedPois local = group.has("pois")
                    ? resolvePois(level, group.getAsJsonArray("pois"), boundary, dimension, noGo, anomalyHazards) : resolved;
            if (group.has("pois") && !local.skipped().isEmpty()) {
                throw new IllegalArgumentException("Local POIs on protected ground: "
                        + group.get("id").getAsString() + " / " + String.join(", ", local.skipped()));
            }
            if (failedChanceRoll(group, random)) { skippedRaid.add(group.get("id").getAsString()); continue; }
            behaviors.require(group.get("behavior").getAsString());
            pending.add(new PendingGroup(group, local.pois()));
        }
        List<Position> patrolPool = patrolPool(pois, pending);
        for (PendingGroup entryGroup : pending) {
            JsonObject group = entryGroup.json();
            List<Position> groupPois = entryGroup.homes();
            int stops = group.has("patrol") ? patrolStops(group.getAsJsonObject("patrol")) : defaultStops;
            // The tour starts at the group's own points and is stretched over the location's
            // shared points, so a squad patrols a whole area instead of orbiting two anchors.
            List<Position> route = patrolRoute(groupPois, patrolPool, stops, random);
            double localRadius = PopulationSettings.spawnRadius(group);
            String template = group.get("template").getAsString();
            Faction faction = group.has("faction") ? Faction.parse(group.get("faction").getAsString()) : Faction.legacy(template);
            String pool = group.has("loadoutPool") ? group.get("loadoutPool").getAsString() : "";
            if (!pool.isEmpty()) {
                loadouts.require(pool);
                if (template.startsWith("mutant_")) throw new IllegalArgumentException("Mutants cannot use loadout pools");
            }
            String behavior = group.get("behavior").getAsString();
            long holdTicks = group.has("holdSeconds") ? holdTicks(group.get("holdSeconds").getAsDouble()) : defaultHold;
            int size = groupSize(group, random);
            if (template.startsWith("mutant_") && size > 1) {
                int bonus = com.raidpack.world.ActiveRaidState.current().mutantPackBonus();
                if (bonus > 0) {
                    size = Math.min(MAX_GROUP_SIZE, size + bonus);
                }
            }
            List<Position> slots = PopulationSettings.formation(size);
            double formationRadius = slots.stream().mapToDouble(slot -> Math.hypot(slot.x(), slot.z())).max().orElse(0);
            double anchorMinDistance = spawnMinDistance + formationRadius;
            Position spawn = localRadius > 0
                    ? localSpawn(level, boundary, noGo, anomalyHazards, entry, anchorMinDistance, spawns, random, route, localRadius,
                            group.get("id").getAsString())
                    : randomSpawn(level, boundary, noGo, anomalyHazards, entry, anchorMinDistance, spawns, random);
            spawns.add(spawn);
            List<String> memberTemplates = pool.isEmpty() ? Collections.nCopies(size, template) : loadouts.draw(pool, size, random);
            groups.add(new GroupSpec(group.get("id").getAsString(), template, behavior,
                    group.get("blocksPerTick").getAsDouble(), holdTicks, spawn,
                    slots, route, memberTemplates, faction));
        }
        ReinforcementPlan reinforcements = ReinforcementPlan.NONE;
        String reserveNote = "";
        JsonObject reinforcementJson = root.has("reinforcements") ? root.getAsJsonObject("reinforcements") : null;
        if (reinforcementJson != null) {
            JsonArray reserveArray = reinforcementJson.getAsJsonArray("reserves");
            if (reserveArray == null || reserveArray.isEmpty() || reserveArray.size() > 16) {
                throw new IllegalArgumentException("reinforcements needs 1..16 reserves");
            }
            int candidates = reinforcementJson.has("candidates") ? reinforcementJson.get("candidates").getAsInt() : 3;
            if (candidates < 1 || candidates > 8) throw new IllegalArgumentException("reinforcement candidates must be 1..8");
            List<ReinforcementPlan.Reserve> reserves = new ArrayList<>();
            List<String> skippedReserves = new ArrayList<>();
            List<String> skippedModifierReserves = new ArrayList<>();
            List<Position> anchorSpawns = new ArrayList<>(spawns);
            List<Position> reservePool = !pois.isEmpty() ? pois : patrolPool;
            for (JsonElement element : reserveArray) {
                JsonObject group = element.getAsJsonObject();
                String id = group.get("id").getAsString();
                if (!id.matches("[a-z0-9_-]{1,48}")) throw new IllegalArgumentException("Invalid reserve id: " + id);
                if (!matchesRaidModifier(group, "g6.sim.kind_reserve")) {
                    skippedModifierReserves.add(id);
                    continue;
                }
                ResolvedPois local = group.has("pois")
                        ? resolvePois(level, group.getAsJsonArray("pois"), boundary, dimension, noGo, anomalyHazards)
                        : new ResolvedPois(reservePool, List.of());
                if (group.has("pois") && !local.skipped().isEmpty()) {
                    throw new IllegalArgumentException("Reserve POIs on protected ground: "
                            + id + " / " + String.join(", ", local.skipped()));
                }
                int stops = group.has("patrol") ? patrolStops(group.getAsJsonObject("patrol")) : defaultStops;
                List<Position> route = patrolRoute(local.pois(), reservePool, stops, random);
                String template = group.get("template").getAsString();
                Faction faction = group.has("faction") ? Faction.parse(group.get("faction").getAsString()) : Faction.legacy(template);
                String pool = group.has("loadoutPool") ? group.get("loadoutPool").getAsString() : "";
                if (!pool.isEmpty()) {
                    loadouts.require(pool);
                    if (template.startsWith("mutant_")) throw new IllegalArgumentException("Mutants cannot use loadout pools: " + id);
                }
                String behavior = group.get("behavior").getAsString();
                behaviors.require(behavior);
                double blocksPerTick = group.get("blocksPerTick").getAsDouble();
                long groupHold = group.has("holdSeconds") ? holdTicks(group.get("holdSeconds").getAsDouble()) : defaultHold;
                int sizeMin, sizeMax;
                if (group.has("sizeMin") || group.has("sizeMax")) {
                    sizeMin = group.has("sizeMin") ? group.get("sizeMin").getAsInt() : 1;
                    sizeMax = group.has("sizeMax") ? group.get("sizeMax").getAsInt() : sizeMin;
                } else if (group.has("size")) {
                    sizeMin = sizeMax = group.get("size").getAsInt();
                } else {
                    throw new IllegalArgumentException("Reserve has no size: " + id);
                }
                if (sizeMin < 1 || sizeMax > 10 || sizeMin > sizeMax) {
                    throw new IllegalArgumentException("Invalid reserve size: " + id);
                }
                int weight = group.has("weight") ? group.get("weight").getAsInt() : 1;
                double localRadius = PopulationSettings.spawnRadius(group);
                double formationRadius = PopulationSettings.formation(sizeMax).stream()
                        .mapToDouble(slot -> Math.hypot(slot.x(), slot.z())).max().orElse(0);
                double anchorMinDistance = spawnMinDistance + formationRadius;
                List<Position> anchors = new ArrayList<>();
                for (int candidate = 0; candidate < candidates; candidate++) {
                    try {
                        Position anchor = localRadius > 0
                                ? localSpawn(level, boundary, noGo, anomalyHazards, entry, anchorMinDistance, anchorSpawns,
                                        random, route, localRadius, "reserve:" + id)
                                : randomSpawn(level, boundary, noGo, anomalyHazards, entry, anchorMinDistance, anchorSpawns, random);
                        anchors.add(anchor);
                        anchorSpawns.add(anchor);
                    } catch (IllegalArgumentException error) {
                        break;
                    }
                }
                if (anchors.isEmpty()) { skippedReserves.add(id); continue; }
                reserves.add(new ReinforcementPlan.Reserve(id, template, faction, behavior, blocksPerTick, groupHold,
                        route, anchors, sizeMin, sizeMax, pool, weight));
            }
            if (!reserves.isEmpty()) {
                var modifier = com.raidpack.world.ActiveRaidState.current();
                int maxPerRaid = Math.min(16, (reinforcementJson.has("maxPerRaid")
                        ? reinforcementJson.get("maxPerRaid").getAsInt() : Math.min(3, reserves.size()))
                        + modifier.extraReinforcements());
                int maxBodies = Math.min(128, (reinforcementJson.has("maxBodies")
                        ? reinforcementJson.get("maxBodies").getAsInt()
                        : Math.min(32, reserves.stream().mapToInt(ReinforcementPlan.Reserve::sizeMax).sum()))
                        + modifier.extraReinforcements() * 4);
                long cooldownTicks = Math.max(200L, Math.round(20L * (reinforcementJson.has("cooldownSeconds")
                        ? reinforcementJson.get("cooldownSeconds").getAsLong() : 180)
                        * modifier.reinforcementCooldownScale()));
                long retryTicks = 20L * (reinforcementJson.has("retrySeconds")
                        ? reinforcementJson.get("retrySeconds").getAsLong() : 30);
                long minTicks = 20L * (reinforcementJson.has("minSeconds")
                        ? reinforcementJson.get("minSeconds").getAsLong() : 180);
                double triggerShare = reinforcementJson.has("triggerLivingShare")
                        ? reinforcementJson.get("triggerLivingShare").getAsDouble() : .40;
                int minLiving = reinforcementJson.has("minLiving")
                        ? reinforcementJson.get("minLiving").getAsInt() : 6;
                double densityRadius = reinforcementJson.has("densityRadius")
                        ? reinforcementJson.get("densityRadius").getAsDouble() : 128;
                double spawnBandMin = reinforcementJson.has("spawnBandMin")
                        ? reinforcementJson.get("spawnBandMin").getAsDouble() : 120;
                double spawnBandMax = reinforcementJson.has("spawnBandMax")
                        ? reinforcementJson.get("spawnBandMax").getAsDouble() : Math.max(360, spawnBandMin + 1);
                double minGroupDistance = reinforcementJson.has("minGroupDistance")
                        ? reinforcementJson.get("minGroupDistance").getAsDouble() : 96;
                reinforcements = new ReinforcementPlan(maxPerRaid, maxBodies, cooldownTicks, retryTicks, minTicks,
                        triggerShare, minLiving, densityRadius, spawnBandMin, spawnBandMax, minGroupDistance, reserves);
                int poolBodies = reserves.stream().mapToInt(ReinforcementPlan.Reserve::sizeMax).sum();
                String reserveKey = reserves.size() == 1 ? "g6.sim.reserve_note_one"
                        : reserves.size() < 5 ? "g6.sim.reserve_note_few" : "g6.sim.reserve_note_many";
                reserveNote = " " + Component.translatable(reserveKey, reserves.size(), poolBodies, maxBodies).getString();
            }
            if (!skippedReserves.isEmpty()) {
                reserveNote += Component.translatable("g6.sim.reserve_skipped", String.join(", ", skippedReserves)).getString();
            }
            if (!skippedModifierReserves.isEmpty()) {
                reserveNote += Component.translatable("g6.sim.reserve_skipped_modifier",
                        String.join(", ", skippedModifierReserves)).getString();
            }
        }
        SimulationProfile profile = new SimulationProfile(root.get("schemaVersion").getAsInt(),
                root.get("maxActive").getAsInt(), root.get("maxGroupsPerTick").getAsInt(),
                root.get("activationRadius").getAsDouble(), root.get("releaseRadius").getAsDouble(),
                spawnMinDistance, groups);
        String spawnList = groups.stream()
                .map(spec -> spec.name() + " (" + (int) spec.spawn().x() + ", " + (int) spec.spawn().z() + ")")
                .collect(java.util.stream.Collectors.joining(", "));
        String skippedNote = resolved.skipped().isEmpty() ? ""
                : Component.translatable("g6.sim.pois_skipped", String.join(", ", resolved.skipped())).getString();
        String raidNote = skippedRaid.isEmpty() ? ""
                : Component.translatable("g6.sim.groups_skipped_chance", String.join(", ", skippedRaid)).getString();
        String modifierNote = skippedModifier.isEmpty() ? ""
                : Component.translatable("g6.sim.groups_skipped_modifier", String.join(", ", skippedModifier)).getString();
        String patrolNote = defaultStops == 0 ? ""
                : Component.translatable("g6.sim.patrol_note", patrolPool.size()).getString();
        String sourceNote = bundledDefault
                ? Component.translatable("g6.sim.source_bundled").getString()
                : Component.translatable("g6.sim.source_world").getString();
        return new Loaded(profile, hash, Component.translatable("g6.sim.profile_summary", groups.size(),
                resolved.pois().size(), groups.stream().mapToInt(spec -> spec.slots().size()).sum(), spawnList).getString()
                + skippedNote + raidNote + modifierNote + patrolNote + reserveNote + sourceNote,
                loadouts, questLoadoutPool, reinforcements);
    }
    private record ResolvedPois(List<Position> pois, List<String> skipped) {}
    private record PendingGroup(JsonObject json, List<Position> homes) {}
    /**
     * How many extra stops a patrol is stretched over; {@code 0} keeps the squad on its
     * own points (the pre-patrol behaviour). Absent {@code patrol} block means the default.
     */
    private static int patrolStops(JsonObject patrol) {
        if (patrol == null || !patrol.has("stops")) return DEFAULT_PATROL_STOPS;
        int stops = patrol.get("stops").getAsInt();
        if (stops < 0 || stops > MAX_PATROL_STOPS) {
            throw new IllegalArgumentException("patrol.stops must be within 0.." + MAX_PATROL_STOPS);
        }
        return stops;
    }
    /**
     * Stops every patrol may draw from: the profile's shared points of interest, or, when
     * a profile only declares per-group points, the union of those points. The union keeps
     * location-specific profiles (their own shared list) and older profiles working alike.
     */
    private static List<Position> patrolPool(List<Position> shared, List<PendingGroup> groups) {
        LinkedHashSet<Position> pool = new LinkedHashSet<>(shared);
        if (pool.isEmpty()) for (PendingGroup group : groups) pool.addAll(group.homes());
        return List.copyOf(pool);
    }
    /**
     * Builds one tour: the group's own points first, then stops picked greedily as far as
     * possible from everything already on the route. Farthest-point selection is what turns
     * two local anchors into a circuit across the location instead of a loop in one corner.
     */
    private static List<Position> patrolRoute(List<Position> homes, List<Position> pool, int stops, Random random) {
        List<Position> route = new ArrayList<>(homes);
        List<Position> candidates = new ArrayList<>(pool);
        candidates.removeAll(route);
        Collections.shuffle(candidates, random);
        for (int picked = 0; picked < stops && !candidates.isEmpty(); picked++) {
            Position best = null;
            double bestDistance = -1;
            for (Position candidate : candidates) {
                double nearest = Double.MAX_VALUE;
                for (Position anchor : route) nearest = Math.min(nearest, anchor.distance(candidate));
                if (nearest > bestDistance) { bestDistance = nearest; best = candidate; }
            }
            route.add(best);
            candidates.remove(best);
        }
        return List.copyOf(new LinkedHashSet<>(route));
    }
    /**
     * Optional per-raid gates. A entry with {@code modifier} joins only when that
     * modifier is the one active for this raid. A entry listing the active modifier
     * in {@code excludeModifiers} joins in every raid except that one. Unknown ids
     * are authoring errors; the gates are independent (both must pass).
     */
    private static boolean matchesRaidModifier(JsonObject entry, String kind) {
        String current = com.raidpack.world.ActiveRaidState.current().id();
        if (entry.has("excludeModifiers")) {
            for (JsonElement excluded : entry.getAsJsonArray("excludeModifiers")) {
                String rawExcluded;
                try {
                    rawExcluded = excluded.getAsString();
                } catch (RuntimeException wrongType) {
                    throw new IllegalArgumentException("excludeModifiers entries must be modifier id strings: "
                            + entry.get("id").getAsString());
                }
                if (!com.raidpack.world.RaidModifier.isKnown(rawExcluded)) {
                    throw new IllegalArgumentException(Component.translatable("g6.sim.unknown_modifier", rawExcluded,
                            Component.translatable(kind).getString(), entry.get("id").getAsString()).getString());
                }
                if (current.equals(rawExcluded.trim().toLowerCase(java.util.Locale.ROOT))) {
                    return false;
                }
            }
        }
        if (!entry.has("modifier")) {
            return true;
        }
        String raw = entry.get("modifier").getAsString();
        if (!com.raidpack.world.RaidModifier.isKnown(raw)) {
            throw new IllegalArgumentException(Component.translatable("g6.sim.unknown_modifier", raw,
                    Component.translatable(kind).getString(), entry.get("id").getAsString()).getString());
        }
        return current.equals(raw.trim().toLowerCase(java.util.Locale.ROOT));
    }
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
    private static ResolvedPois resolvePois(ServerLevel level, JsonArray ids, ZoneRegion boundary, String dimension,
                                            List<ZoneRegion> protectedZones, AnomalyHazardIndex anomalyHazards) {
        List<Position> pois = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (var reference : PopulationSettings.poiReferences(ids)) {
            String id = reference.id();
            var point = ZoneAnnotationStore.get(level).findPoint(id)
                    .orElseThrow(() -> new IllegalArgumentException("Missing point of interest: " + id));
            if (!point.dimensionId().equals(dimension)) throw new IllegalArgumentException("Point in another dimension: " + id);
            Position local = reference.at(new Position(point.position().getX() + 0.5,
                    point.position().getY(), point.position().getZ() + 0.5));
            BlockPos initialBlock = BlockPos.containing(local.x(), local.y(), local.z());
            if (!boundary.containsHorizontal(dimension, initialBlock)) {
                throw new IllegalArgumentException("Point of interest outside raid_boundary: " + id);
            }
            if (protectedZones.stream().anyMatch(region -> region.containsHorizontal(dimension, initialBlock))) {
                // Protected ground (safe/extraction): skip the point instead of failing the whole profile.
                skipped.add(id);
                continue;
            }
            BlockPos localBlock = initialBlock;
            int y = surfaceY(level, localBlock.getX(), localBlock.getZ());
            if (anomalyHazards.containsZone(localBlock.getX(), y, localBlock.getZ(), 1)) {
                // An authored anomaly zone covers this map point: nudge the patrol stop
                // just outside the anomaly perimeter so squads and mutant packs do not
                // spawn or march into dense anomaly fields.
                int[] shifted = anomalyHazards.nearestSafePoint(
                        localBlock.getX(), y, localBlock.getZ(), 3, 96, 4, true,
                        (x, z) -> {
                            BlockPos candidate = new BlockPos(x, 70, z);
                            return boundary.containsHorizontal(dimension, candidate)
                                    && protectedZones.stream().noneMatch(region -> region.containsHorizontal(dimension, candidate));
                        });
                if (shifted != null) {
                    local = new Position(shifted[0] + 0.5, local.y(), shifted[1] + 0.5);
                    localBlock = new BlockPos(shifted[0], localBlock.getY(), shifted[1]);
                    y = surfaceY(level, localBlock.getX(), localBlock.getZ());
                }
            }
            Position grounded = StandingSurface.find(level, local.x(), y, local.z(), .6, 2).position();
            pois.add(grounded != null ? grounded : new Position(local.x(), y, local.z()));
        }
        if (pois.isEmpty()) throw new IllegalArgumentException(
                Component.translatable("g6.sim.all_pois_protected").getString());
        return new ResolvedPois(List.copyOf(pois), List.copyOf(skipped));
    }
    private static Position localSpawn(ServerLevel level, ZoneRegion boundary, List<ZoneRegion> noGo,
                                       AnomalyHazardIndex anomalyHazards,
                                       BlockPos entry, double minDistance, List<Position> chosen, Random random,
                                       List<Position> pois, double radius, String groupId) {
        SpawnDiagnostics stats = new SpawnDiagnostics();
        for (int attempt = 0; attempt < 600; attempt++) {
            Position candidate = PopulationSettings.localCandidate(pois, radius, random);
            int x = (int) Math.floor(candidate.x()), z = (int) Math.floor(candidate.z());
            Position found = trySpawn(level, level.dimension().location().toString(), boundary, noGo, anomalyHazards,
                    entry, minDistance, chosen, random, x, x, z, z, stats);
            // Stay on the local ground level instead of accepting a roof above the authored approach.
            if (found != null) {
                if (Math.abs(found.y() - candidate.y()) <= 4) return found;
                stats.heightMismatch++;
            }
        }
        throw new IllegalArgumentException(Component.translatable("g6.sim.local_spawn_failed", groupId,
                String.valueOf(radius), stats.summary()).getString());
    }
    private static Position randomSpawn(ServerLevel level, ZoneRegion boundary, List<ZoneRegion> noGo,
                                        AnomalyHazardIndex anomalyHazards,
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
                Position found = trySpawn(level, dimension, boundary, noGo, anomalyHazards, entry, minDistance, chosen, random,
                        cell[0], cell[0] + cell[2] - 1, cell[1], cell[1] + cell[3] - 1, stats);
                if (found != null) return found;
            }
        }
        // Global fallback preserves the old guarantee when every cell fails.
        for (int attempt = 0; attempt < 200; attempt++) {
            Position found = trySpawn(level, dimension, boundary, noGo, anomalyHazards, entry, minDistance, chosen, random,
                    minX, maxX, minZ, maxZ, stats);
            if (found != null) return found;
        }
        throw new IllegalArgumentException(Component.translatable("g6.sim.random_spawn_failed", stats.summary()).getString());
    }

    private static Position trySpawn(ServerLevel level, String dimension, ZoneRegion boundary, List<ZoneRegion> noGo,
                                     AnomalyHazardIndex anomalyHazards,
                                     net.minecraft.core.BlockPos entry, double minDistance, List<Position> chosen,
                                     Random random, int minX, int maxX, int minZ, int maxZ, SpawnDiagnostics stats) {
        stats.total++;
        int x = minX + random.nextInt(maxX - minX + 1);
        int z = minZ + random.nextInt(maxZ - minZ + 1);
        BlockPos block = new BlockPos(x, 70, z);
        if (!boundary.containsHorizontal(dimension, block)) { stats.outside++; return null; }
        if (entry != null && Math.hypot(x - entry.getX(), z - entry.getZ()) < minDistance) { stats.nearEntry++; return null; }
        if (RaidSpawnSafety.protectedCharacterSpawn(level, block)) { stats.characterSpawn++; return null; }
        boolean crowded = false;
        for (Position other : chosen) if (Math.hypot(other.x() - x, other.z() - z) < SPAWN_SPACING) { crowded = true; break; }
        if (crowded) { stats.crowded++; return null; }
        if (noGo.stream().anyMatch(region -> region.containsHorizontal(dimension, block))) {
            stats.protectedZone++;
            return null;
        }
        int y = surfaceY(level, x, z);
        if (anomalyHazards.containsZone(x, y, z, 1)
                || anomalyHazards.containsField(x, y, z, 0)) {
            stats.protectedZone++;
            return null;
        }
        Position surface = StandingSurface.find(level, x + .5, y, z + .5, .6, 2).position();
        if (surface == null) { stats.badGround++; return null; }
        return surface;
    }

    /** Preparation runs before raid chunks are loaded; Level.getHeight otherwise returns min build height. */
    private static int surfaceY(ServerLevel level, int x, int z) {
        return level.getChunk(x >> 4, z >> 4)
                .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
    }

    /** Rejection counters explaining where spawn candidates were refused; surfaced on total failure. */
    private static final class SpawnDiagnostics {
        long total, outside, nearEntry, crowded, protectedZone, characterSpawn, badGround, heightMismatch;
        String summary() {
            return Component.translatable("g6.sim.spawn_stats", total, outside, nearEntry, crowded,
                    protectedZone, characterSpawn, badGround, heightMismatch).getString();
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
    /** Smallest/largest pack a single group may roll; singles (1) cover the apex mutants. */
    private static final int MIN_GROUP_SIZE = 1;
    private static final int MAX_GROUP_SIZE = 10;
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
                throw new IllegalArgumentException(Component.translatable("g6.sim.group_size_range",
                        MIN_GROUP_SIZE, MAX_GROUP_SIZE, group.get("id").getAsString()).getString());
            }
            return min + random.nextInt(max - min + 1);
        }
        if (!group.has("size")) {
            throw new IllegalArgumentException(Component.translatable("g6.sim.group_size_missing",
                    group.get("id").getAsString()).getString());
        }
        int size = group.get("size").getAsInt();
        if (size < MIN_GROUP_SIZE || size > MAX_GROUP_SIZE) {
            throw new IllegalArgumentException(Component.translatable("g6.sim.group_size_invalid", size).getString());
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
