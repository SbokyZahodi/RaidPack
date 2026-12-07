package com.example.examplemod.simulation.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.*;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/** Profile authoring rules without access to Minecraft. Each pool instance belongs to one raid. */
public final class PopulationSettings {
    private PopulationSettings() {}

    /** Local destinations keep their map anchor; offsets let groups use the surrounding ground. */
    public record PoiRef(String id, double offsetX, double offsetZ) {
        public PoiRef {
            if (id == null || !id.matches("[a-z0-9_-]{1,64}")
                    || !Double.isFinite(offsetX) || !Double.isFinite(offsetZ)
                    || Math.hypot(offsetX, offsetZ) > 256) {
                throw new IllegalArgumentException("Invalid local POI reference");
            }
        }
        public Position at(Position anchor) {
            return new Position(anchor.x() + offsetX, anchor.y(), anchor.z() + offsetZ);
        }
    }
    public static List<PoiRef> poiReferences(JsonArray values) {
        if (values == null || values.isEmpty() || values.size() > 64) {
            throw new IllegalArgumentException("Profile needs 1..64 points of interest");
        }
        List<PoiRef> result = new ArrayList<>();
        for (JsonElement value : values) {
            PoiRef ref;
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                ref = new PoiRef(value.getAsString(), 0, 0);
            } else {
                JsonObject object = value.getAsJsonObject();
                ref = new PoiRef(object.get("id").getAsString(),
                        object.has("offsetX") ? object.get("offsetX").getAsDouble() : 0,
                        object.has("offsetZ") ? object.get("offsetZ").getAsDouble() : 0);
            }
            if (result.contains(ref)) throw new IllegalArgumentException("Duplicate point of interest: " + ref.id());
            result.add(ref);
        }
        return List.copyOf(result);
    }

    public static double spawnRadius(JsonObject group) {
        if (!group.has("spawnRadius")) return 0;
        double radius = group.get("spawnRadius").getAsDouble();
        if (!Double.isFinite(radius) || radius < 8 || radius > 256 || !group.has("pois")) {
            throw new IllegalArgumentException("spawnRadius needs local pois and a radius within 8..256");
        }
        return radius;
    }
    /** Uniform sample within one of the authored local circles; no fallback to the whole map. */
    public static Position localCandidate(List<Position> pois, double radius, Random random) {
        Position anchor = pois.get(random.nextInt(pois.size()));
        double angle = random.nextDouble() * Math.PI * 2;
        double distance = Math.sqrt(random.nextDouble()) * radius;
        return new Position(anchor.x() + Math.cos(angle) * distance, anchor.y(),
                anchor.z() + Math.sin(angle) * distance);
    }
    /** Wedge formation offsets relative to the group anchor; the leader is the anchor itself. */
    public static List<Position> formation(int size) {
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
            case 9 -> List.of(new Position(0, 0, 0), new Position(2, 0, 2), new Position(-2, 0, 2),
                    new Position(0, 0, 4), new Position(2, 0, 4), new Position(-2, 0, 4),
                    new Position(0, 0, 6), new Position(2, 0, 6), new Position(-2, 0, 6));
            case 10 -> List.of(new Position(0, 0, 0), new Position(2, 0, 2), new Position(-2, 0, 2),
                    new Position(0, 0, 4), new Position(2, 0, 4), new Position(-2, 0, 4),
                    new Position(0, 0, 6), new Position(2, 0, 6), new Position(-2, 0, 6),
                    new Position(0, 0, 8));
            default -> throw new IllegalArgumentException("Invalid group size: " + size);
        };
    }

    private record Loadout(String template, int weight, String quota, int limit) {}
    public static final class LoadoutPools {
        private final Map<String, List<Loadout>> pools = new LinkedHashMap<>();
        private final Map<String, Integer> limits = new HashMap<>();
        private final Map<String, Integer> used = new HashMap<>();

        public LoadoutPools(JsonObject definitions) {
            if (definitions == null) return;
            if (definitions.size() > 16) throw new IllegalArgumentException("Too many loadout pools");
            for (var pool : definitions.entrySet()) {
                if (!pool.getKey().matches("[a-z0-9_-]{1,64}")) throw new IllegalArgumentException("Invalid loadout pool id");
                JsonArray entries = pool.getValue().getAsJsonArray();
                if (entries.isEmpty() || entries.size() > 32) throw new IllegalArgumentException("Loadout pool needs 1..32 entries");
                List<Loadout> loadouts = new ArrayList<>();
                Set<String> templates = new HashSet<>();
                boolean fallback = false;
                for (JsonElement value : entries) {
                    JsonObject entry = value.getAsJsonObject();
                    String template = entry.get("template").getAsString();
                    double rawWeight = entry.get("weight").getAsDouble();
                    if (template.isBlank() || template.startsWith("mutant_") || !templates.add(template)
                            || !Double.isFinite(rawWeight) || rawWeight < 1 || rawWeight > 10000
                            || rawWeight != Math.rint(rawWeight)) throw new IllegalArgumentException("Invalid loadout weight/template");
                    String quota = entry.has("quota") ? entry.get("quota").getAsString() : "";
                    int limit = 0;
                    if (!quota.isEmpty()) {
                        double rawLimit = entry.get("maxPerRaid").getAsDouble();
                        if (!quota.matches("[a-z0-9_-]{1,64}") || !Double.isFinite(rawLimit)
                                || rawLimit < 1 || rawLimit > 64 || rawLimit != Math.rint(rawLimit)) {
                            throw new IllegalArgumentException("Invalid per-raid loadout quota");
                        }
                        limit = (int) rawLimit;
                        Integer previous = limits.putIfAbsent(quota, limit);
                        if (previous != null && previous != limit) throw new IllegalArgumentException("Conflicting quota: " + quota);
                    } else {
                        if (entry.has("maxPerRaid")) throw new IllegalArgumentException("maxPerRaid needs a quota id");
                        fallback = true;
                    }
                    loadouts.add(new Loadout(template, (int) rawWeight, quota, limit));
                }
                if (!fallback) throw new IllegalArgumentException("Loadout pool needs an unlimited fallback: " + pool.getKey());
                pools.put(pool.getKey(), List.copyOf(loadouts));
            }
        }
        public void require(String id) {
            if (!pools.containsKey(id)) throw new IllegalArgumentException("Unknown loadout pool: " + id);
        }
        public String draw(String id, Random random) {
            require(id);
            List<Loadout> eligible = pools.get(id).stream()
                    .filter(entry -> entry.quota().isEmpty() || used.getOrDefault(entry.quota(), 0) < entry.limit()).toList();
            int roll = random.nextInt(eligible.stream().mapToInt(Loadout::weight).sum());
            for (Loadout entry : eligible) {
                roll -= entry.weight();
                if (roll < 0) {
                    if (!entry.quota().isEmpty()) used.merge(entry.quota(), 1, Integer::sum);
                    return entry.template();
                }
            }
            throw new IllegalStateException("Loadout roll out of range");
        }
        public List<String> draw(String id, int size, Random random) {
            List<String> roster = new ArrayList<>();
            for (int i = 0; i < size; i++) roster.add(draw(id, random));
            return List.copyOf(roster);
        }
    }
}
