package com.raidpack.simulation;

import com.raidpack.simulation.model.PopulationSettings;
import com.raidpack.simulation.model.PopulationSettings.LoadoutPools;
import com.raidpack.simulation.persistence.SimulationProfileSource;
import com.raidpack.world.RaidModifier;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import static com.raidpack.simulation.api.SimulationTypes.*;

/** Authoring, finite equipment and local spawn checks; no Minecraft classes or game are loaded. */
public final class PopulationProfileTest {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    private static void rejects(Runnable action, String message) {
        boolean rejected = false;
        try { action.run(); } catch (RuntimeException expected) { rejected = true; }
        check(rejected, message);
    }
    private static JsonObject object(String json) { return JsonParser.parseString(json).getAsJsonObject(); }
    private static JsonArray array(String json) { return JsonParser.parseString(json).getAsJsonArray(); }

    public static void main(String[] args) throws Exception {
        JsonObject svalka = object(SimulationProfileSource.resource("/project_y_raid_life_svalka.json"));
        var migratedSvalka = SimulationProfileSource.select(
                array(SimulationProfileSource.resource("/project_y_raid_life_svalka_legacy.json")).get(0).toString(),
                "/project_y_raid_life_svalka.json", "/project_y_raid_life_svalka_legacy.json");
        check(migratedSvalka.bundledDefault(), "old Svalka default is recognized");
        var migratedSvalkaT2 = SimulationProfileSource.select(
                array(SimulationProfileSource.resource("/project_y_raid_life_svalka_legacy.json")).get(1).toString(),
                "/project_y_raid_life_svalka.json", "/project_y_raid_life_svalka_legacy.json");
        check(migratedSvalkaT2.bundledDefault(), "tier-one Svalka default migrates to tier two");
        var migratedSvalkaT2Global = SimulationProfileSource.select(
                array(SimulationProfileSource.resource("/project_y_raid_life_svalka_legacy.json")).get(2).toString(),
                "/project_y_raid_life_svalka.json", "/project_y_raid_life_svalka_legacy.json");
        check(migratedSvalkaT2Global.bundledDefault(), "whole-map tier-two Svalka default migrates to anchored landmarks");
        Map<String, Map<String, Integer>> svalkaPools = Map.of(
                "svalka_field", Map.of("project_y_skilled", 55, "project_y_veteran", 35, "project_y_master", 10),
                "svalka_mercs", Map.of("project_y_skilled", 10, "project_y_veteran", 55, "project_y_master", 35));
        for (var pool : svalkaPools.entrySet()) {
            JsonArray entries = svalka.getAsJsonObject("loadoutPools").getAsJsonArray(pool.getKey());
            Map<String, Integer> weights = new HashMap<>();
            for (var value : entries) {
                var entry = value.getAsJsonObject();
                weights.put(entry.get("template").getAsString(), entry.get("weight").getAsInt());
            }
            check(weights.equals(pool.getValue()), "Svalka tier-two pool has only experienced ranks: " + pool.getKey());
            check(weights.keySet().stream().noneMatch(template -> template.contains("novice")),
                    "Svalka enemies never roll a novice: " + pool.getKey());
            check(weights.values().stream().mapToInt(Integer::intValue).sum() == 100,
                    "Svalka rank weights use one hundred outcomes");
        }
        for (var rank : com.raidpack.ai.SquadRank.values()) {
            for (boolean weapon : new boolean[]{true, false}) {
                var choices = com.raidpack.ai.RankedNpcEquipment.candidates(rank, weapon);
                check(choices.size() > 1, "each rank has varied weapons and armor");
                for (var offer : choices) check(offer.minRank() == com.raidpack.ai.RankedNpcEquipment.catalogRank(rank),
                        "equipment belongs to exact rank");
            }
        }
        var refs = PopulationSettings.poiReferences(array("[\"poi_01\",{\"id\":\"poi_01\",\"offsetX\":26,\"offsetZ\":2}]"));
        check(refs.get(1).at(new Position(-5473, 70, 2178)).equals(new Position(-5447, 70, 2180)),
                "local offset remains attached to its original map anchor");
        rejects(() -> PopulationSettings.poiReferences(array("[]")), "empty destinations rejected");
        rejects(() -> PopulationSettings.poiReferences(array("[\"poi_01\",\"poi_01\"]")), "duplicate destinations rejected");
        rejects(() -> PopulationSettings.poiReferences(array("[{\"id\":\"poi_01\",\"offsetX\":257}]")), "excessive offset rejected");
        rejects(() -> PopulationSettings.spawnRadius(object("{\"spawnRadius\":32}")), "local radius needs local destinations");
        rejects(() -> PopulationSettings.spawnRadius(object("{\"spawnRadius\":0,\"pois\":[\"p\"]}")), "zero radius rejected");
        check(PopulationSettings.spawnRadius(object("{}")) == 0, "legacy profile keeps whole-map spawns");
        List<Position> anchors = List.of(new Position(-5000,70,2300), new Position(-5100,70,2400));
        Random random = new Random(20261006);
        for (int i = 0; i < 1000; i++) {
            Position candidate = PopulationSettings.localCandidate(anchors, 32, random);
            check(anchors.stream().anyMatch(p -> p.distance(candidate) <= 32), "local spawns stay in authored circles");
        }

        JsonObject shared = object("""
                {"a":[{"template":"pistol","weight":1},
                       {"template":"rifle_a","weight":10000,"quota":"veterans","maxPerRaid":2}],
                 "b":[{"template":"smg","weight":1},
                       {"template":"rifle_b","weight":10000,"quota":"veterans","maxPerRaid":2}]}
                """);
        LoadoutPools capped = new LoadoutPools(shared);
        Random forceRare = new Random() { @Override public int nextInt(int bound) { return bound - 1; } };
        check(capped.draw("a", forceRare).equals("rifle_a"), "first rare slot accepted");
        check(capped.draw("b", forceRare).equals("rifle_b"), "second pool shares rare quota");
        check(capped.draw("a", forceRare).equals("pistol"), "exhausted quota falls back in first pool");
        check(capped.draw("b", forceRare).equals("smg"), "exhausted quota falls back in second pool");
        check(new LoadoutPools(shared).draw("b", forceRare).equals("rifle_b"), "new raid resets quota");
        rejects(() -> capped.draw("missing", random), "unknown pool rejected");
        rejects(() -> new LoadoutPools(object("{\"a\":[{\"template\":\"x\",\"weight\":0}]}")), "zero weight rejected");
        rejects(() -> new LoadoutPools(object("{\"a\":[{\"template\":\"x\",\"weight\":1.5}]}")), "fractional weight rejected");
        rejects(() -> new LoadoutPools(object("{\"a\":[{\"template\":\"x\",\"weight\":1,\"maxPerRaid\":2}]}")), "anonymous quota rejected");
        rejects(() -> new LoadoutPools(object("{\"a\":[{\"template\":\"x\",\"weight\":1,\"quota\":\"q\",\"maxPerRaid\":2}]}")), "pool must have fallback");
        JsonObject conflicting = shared.deepCopy();
        conflicting.getAsJsonArray("b").get(1).getAsJsonObject().addProperty("maxPerRaid",3);
        rejects(() -> new LoadoutPools(conflicting), "conflicting shared limits rejected");

        JsonObject profile = JsonParser.parseString(Files.readString(Path.of(args[0]))).getAsJsonObject();
        JsonObject zones = JsonParser.parseString(Files.readString(Path.of(args[1]))).getAsJsonObject();
        JsonObject loadouts = JsonParser.parseString(Files.readString(Path.of(args[3]))).getAsJsonObject();
        check(Files.readString(Path.of(args[0])).equals(Files.readString(Path.of(args[2]))), "bundled default matches canonical profile");
        JsonArray legacy = array(SimulationProfileSource.resource("/project_y_raid_life_legacy.json"));
        check(legacy.size() == 7, "previous shipped population profiles are recognized, including the fixed-gear profile");
        for (JsonElement stock : legacy) {
            String original = new GsonBuilder().setPrettyPrinting().create().toJson(stock);
            var selected = SimulationProfileSource.select(original);
            check(selected.bundledDefault(), "unchanged old save selects current default");
            check(object(selected.json()).equals(profile), "old save receives the expanded canonical population");
            check(object(original).equals(stock), "selection never rewrites old save contents");
            JsonObject edited = stock.deepCopy().getAsJsonObject();
            edited.addProperty("activationRadius", 160);
            String authored = edited.toString();
            check(!SimulationProfileSource.select(authored).bundledDefault(), "customized old balance is preserved");
            check(SimulationProfileSource.select(authored).json().equals(authored), "authored text is returned unchanged");
            edited = stock.deepCopy().getAsJsonObject();
            edited.getAsJsonArray("groups").remove(0);
            check(!SimulationProfileSource.select(edited.toString()).bundledDefault(), "custom group count is preserved");
            edited = stock.deepCopy().getAsJsonObject();
            edited.getAsJsonArray("groups").get(0).getAsJsonObject().addProperty("size", 8);
            check(!SimulationProfileSource.select(edited.toString()).bundledDefault(), "custom squad size is preserved");
        }
        check(!SimulationProfileSource.select(profile.toString()).bundledDefault(), "current authoring profile remains world-local");
        Map<String, Position> points = new HashMap<>();
        List<JsonObject> protectedRegions = new ArrayList<>();
        JsonObject boundary = null;
        for (JsonElement value : zones.getAsJsonArray("objects")) {
            JsonObject zone = value.getAsJsonObject();
            if (zone.get("id").getAsString().equals("raid_boundary")) boundary = zone;
            if (zone.get("kind").getAsString().equals("point")) {
                JsonObject pos = zone.getAsJsonObject("position");
                points.put(zone.get("id").getAsString(),new Position(pos.get("x").getAsDouble(),pos.get("y").getAsDouble(),pos.get("z").getAsDouble()));
            }
            if (zone.get("kind").getAsString().equals("region")
                    && Set.of("safe","extraction").contains(zone.get("type").getAsString())) protectedRegions.add(zone);
        }
        check(boundary != null, "raid has a boundary");
        JsonObject pools = profile.getAsJsonObject("loadoutPools");
        for (JsonObject definitions : List.of(pools)) {
            LoadoutPools tierOne = new LoadoutPools(definitions);
            for (String pool : definitions.keySet()) {
                Map<String, Integer> outcomes = new HashMap<>();
                for (int outcome = 0; outcome < 100; outcome++) {
                    final int value = outcome;
                    String template = tierOne.draw(pool, new Random() {
                        @Override public int nextInt(int bound) {
                            check(bound == 100, "rank weights use a hundred outcomes");
                            return value;
                        }
                    });
                    outcomes.merge(template, 1, Integer::sum);
                }
                check(outcomes.equals(Map.of("project_y_novice",85,"project_y_skilled",10,"project_y_veteran",5)),
                        "every Agroprom tier-one pool has exact 85/10/5 weights and no masters");
            }
        }
        for (var pool : pools.entrySet()) for (JsonElement value : pool.getValue().getAsJsonArray()) {
            String template = value.getAsJsonObject().get("template").getAsString();
            check(loadouts.has(template), "equipment template exists: " + template);
            check(!template.contains("master"), "T1 pool excludes masters");
        }
        int peopleMin = 0, peopleMax = 0, mutants = 0, baselineGroups = 0;
        Map<String, Integer> factions = new HashMap<>();
        Set<String> groupIds = new HashSet<>();
        for (JsonElement value : profile.getAsJsonArray("groups")) {
            JsonObject group = value.getAsJsonObject();
            boolean gated = group.has("modifier");
            check(groupIds.add(group.get("id").getAsString()), "unique group id");
            if (!gated) baselineGroups++;
            int sizeMin = group.has("sizeMin") ? group.get("sizeMin").getAsInt() : group.get("size").getAsInt();
            int sizeMax = group.has("sizeMax") ? group.get("sizeMax").getAsInt() : sizeMin;
            check(sizeMin >= 1 && sizeMin <= sizeMax && sizeMax <= 8,
                    "squad interval within 1..8: " + group.get("id"));
            if (gated) {
                check(RaidModifier.isKnown(group.get("modifier").getAsString()),
                        "group names a known raid modifier: " + group.get("id"));
            }
            String template = group.get("template").getAsString();
            if (template.startsWith("mutant_")) {
                if (!gated) mutants += sizeMax;
                check(sizeMin == sizeMax, "this profile keeps mutant packs at a fixed size: " + group.get("id"));
                if (!gated) {
                    check(Set.of("mutant_dog","mutant_tushkan","mutant_flesh","mutant_cat").contains(template), "T1 has only weak mutant species");
                }
            } else if (group.has("excludeModifiers")) {
                check(group.get("excludeModifiers").getAsJsonArray().size() >= 1, "excluded group names its modifiers: " + group.get("id"));
                for (JsonElement excluded : group.get("excludeModifiers").getAsJsonArray()) {
                    check(RaidModifier.isKnown(excluded.getAsString()), "excluded group names a known raid modifier: " + group.get("id"));
                }
            } else {
                if (!gated) {
                    peopleMin += sizeMin;
                    peopleMax += sizeMax;
                    String faction = group.get("faction").getAsString();
                    com.raidpack.simulation.api.Faction.parse(faction);
                    factions.merge(faction, sizeMax, Integer::sum);
                    for (String base : loadouts.keySet()) if (!base.contains("__")) {
                        String variant = base + "__" + faction;
                        check(loadouts.has(variant), "faction retains every equipment variant: " + variant);
                        JsonObject definition = loadouts.getAsJsonObject(variant);
                        check(definition.getAsJsonArray("aligned").contains(new JsonPrimitive("project_y_" + faction)), "NPC joins its own faction");
                        for (String other : List.of("stalker", "bandit", "military")) {
                            check(definition.getAsJsonArray("opposed").contains(new JsonPrimitive("project_y_" + other)) == !other.equals(faction), "TACZ hostility matches simulation");
                        }
                        check(definition.getAsJsonArray("opposed").contains(new JsonPrimitive("players")) == !faction.equals("stalker"), "TACZ player allegiance matches simulation");
                    }
                }
            }
            check(PopulationSettings.spawnRadius(group) > 0, "every Agroprom group has a local spawn area");
            List<Position> destinations = new ArrayList<>();
            for (var ref : PopulationSettings.poiReferences(group.getAsJsonArray("pois"))) {
                check(points.containsKey(ref.id()), "local anchor exists: " + ref.id());
                Position target = ref.at(points.get(ref.id()));
                destinations.add(target);
                check(inside(boundary,target), "local destination stays inside raid: " + group.get("id"));
                check(protectedRegions.stream().noneMatch(region -> inside(region,target)), "destination avoids safe/extraction ground: " + group.get("id"));
            }
            if (group.get("id").getAsString().startsWith("patrol_")) {
                check(destinations.stream().anyMatch(a -> destinations.stream().anyMatch(b -> a.distance(b) >= 80)),
                        "patrol crosses a meaningful stretch of the map: " + group.get("id"));
                check(group.get("holdSeconds").getAsInt() <= 30, "mobile patrol does not spend minutes at a stop");
            }
        }
        // Check space for the whole population, including exclusions and 48-block group spacing.
        // This is authoring geometry only: ground, visibility and pathfinding still need game verification.
        Position entry = points.get("raid_spawn_north");
        double spawnMinDistance = profile.get("spawnMinDistance").getAsDouble();
        checkPlacement(profile.getAsJsonArray("groups"), spawnMinDistance, points, entry, boundary, protectedRegions, false);
        // Worst case: a matching raid modifier pulls every gated group into the same raid.
        checkPlacement(profile.getAsJsonArray("groups"), spawnMinDistance, points, entry, boundary, protectedRegions, true);
        check(peopleMax == 15 && peopleMin >= 12, "normal raid fields the military squads (15 worst case); Territory Clash swaps stalkers/bandits out");
        check(factions.equals(Map.of("military", 15)), "normal-raid counting keeps only the always-present military squads");
        check(factions.keySet().equals(Set.of("military")), "excluded groups are covered by the Territory Clash check below");
        check(peopleMax + mutants <= profile.get("maxActive").getAsInt(), "population fits the active budget");
        check(mutants == 45 && baselineGroups == 22, "authored population is 22 base groups: 45 mutants plus military and Territory Clash squads");
        checkReinforcements(profile, "Agroprom", points, boundary, protectedRegions);

        JsonObject svalkaBoundary = boundary(zones, "svalka_boundary");
        int svalkaWorst = 0, zombies = 0, mercs = 0, bloodsuckers = 0, elites = 0, svalkaBaseline = 0;
        Set<String> svalkaIds = new HashSet<>();
        for (JsonElement value : svalka.getAsJsonArray("groups")) {
            JsonObject group = value.getAsJsonObject();
            String id = group.get("id").getAsString();
            boolean gated = group.has("modifier");
            check(svalkaIds.add(id), "unique Svalka group id: " + id);
            check(PopulationSettings.spawnRadius(group) > 0, "every Svalka group has a local spawn area: " + id);
            for (var ref : PopulationSettings.poiReferences(group.getAsJsonArray("pois"))) {
                check(points.containsKey(ref.id()), "Svalka local anchor exists: " + ref.id());
                Position target = ref.at(points.get(ref.id()));
                check(inside(svalkaBoundary, target), "Svalka local destination stays inside raid: " + id);
                check(protectedRegions.stream().noneMatch(region -> inside(region, target)),
                        "Svalka destination avoids safe/extraction ground: " + id);
            }
            if (!gated) svalkaBaseline++;
            int sizeMin = group.has("sizeMin") ? group.get("sizeMin").getAsInt() : group.get("size").getAsInt();
            int sizeMax = group.has("sizeMax") ? group.get("sizeMax").getAsInt() : sizeMin;
            check(sizeMin >= 1 && sizeMin <= sizeMax && sizeMax <= 10,
                    "Svalka group interval within 1..10: " + id);
            if (!gated) svalkaWorst += sizeMax;
            String template = group.get("template").getAsString();
            if (template.startsWith("mutant_")) {
                if (template.equals("mutant_krovosos")) {
                    check(sizeMin >= 2 && sizeMax <= 3, "bloodsuckers patrol in twos or threes: " + id);
                    if (!gated) bloodsuckers += sizeMax;
                } else if (template.equals("mutant_chimera") || template.equals("mutant_pseudogigant")) {
                    check(sizeMin == 1 && sizeMax == 1, "apex mutants are lone animals: " + id);
                    if (!gated) elites += sizeMax;
                } else {
                    check(sizeMin >= 5 && sizeMax <= 8, "tier-two mutant packs are five to eight strong: " + id);
                    check(Set.of("mutant_dog", "mutant_pseudodog", "mutant_snork", "mutant_boar").contains(template),
                            "tier-two mutant species: " + template);
                }
            } else {
                String faction = group.get("faction").getAsString();
                boolean clashMilitary = gated
                        && group.get("modifier").getAsString().equals("territory_clash")
                        && faction.equals("military");
                check(clashMilitary || Set.of("stalker", "bandit", "mercenary", "zombified").contains(faction),
                        "Svalka human faction: " + faction);
                check(group.has("loadoutPool"), "Svalka humans use an explicit loadout pool: " + id);
                if (faction.equals("mercenary")) {
                    check(sizeMin >= 2 && sizeMax <= 3, "mercenary teams are two or three strong: " + id);
                    if (!gated) mercs += sizeMax;
                } else if (faction.equals("zombified")) {
                    check(sizeMin >= 7 && sizeMax <= 10, "infected hordes are seven to ten strong: " + id);
                    if (!gated) zombies += sizeMax;
                }
                String pool = group.get("loadoutPool").getAsString();
                for (JsonElement option : svalka.getAsJsonObject("loadoutPools").getAsJsonArray(pool)) {
                    String base = option.getAsJsonObject().get("template").getAsString();
                    check(loadouts.has(base + "__" + faction),
                            "Svalka faction retains its TACZ variant: " + base + "__" + faction);
                }
            }
        }
        check(mercs > 0 && zombies > 0 && bloodsuckers > 0 && elites > 0,
                "tier-two population includes mercenaries, infected, bloodsuckers and apex mutants");
        check(svalkaWorst <= svalka.get("maxActive").getAsInt(), "tier-two population fits the active budget");
        check(svalkaBaseline == 20, "Svalka fields twenty base groups (Territory Clash military joins only under that modifier)");
        double svalkaSpawnMinDistance = svalka.get("spawnMinDistance").getAsDouble();
        for (String svalkaEntry : List.of("svalka_spawn_west", "svalka_spawn_south", "svalka_spawn_north", "svalka_spawn_east")) {
            Position spawnPos = points.get(svalkaEntry);
            check(spawnPos != null, "Svalka spawn exists: " + svalkaEntry);
            checkPlacement(svalka.getAsJsonArray("groups"), svalkaSpawnMinDistance, points, spawnPos, svalkaBoundary, protectedRegions, false);
            checkPlacement(svalka.getAsJsonArray("groups"), svalkaSpawnMinDistance, points, spawnPos, svalkaBoundary, protectedRegions, true);
        }
        checkReinforcements(svalka, "Svalka", points, svalkaBoundary, protectedRegions);
        JsonObject cordon = object(SimulationProfileSource.resource("/project_y_raid_life_cordon.json"));
        JsonObject kishka = object(SimulationProfileSource.resource("/project_y_raid_life_kishka.json"));
        checkReinforcements(cordon, "Cordon", points, boundary(zones, "cordon_boundary"), protectedRegions);
        checkReinforcements(kishka, "Kishka", points, boundary(zones, "kishka_boundary"), protectedRegions);

        int novices=0, experienced=0, veterans=0;
        for (int raid = 0; raid < 2000; raid++) {
            LoadoutPools rolls = new LoadoutPools(pools);
            List<String> roster = new ArrayList<>();
            for (JsonElement value : profile.getAsJsonArray("groups")) {
                JsonObject group = value.getAsJsonObject();
                if (group.has("loadoutPool")) {
                    int sizeMin = group.has("sizeMin") ? group.get("sizeMin").getAsInt() : group.get("size").getAsInt();
                    int sizeMax = group.has("sizeMax") ? group.get("sizeMax").getAsInt() : sizeMin;
                    int rolled = sizeMin + random.nextInt(sizeMax - sizeMin + 1);
                    for (int i = 0; i < rolled; i++) roster.add(rolls.draw(group.get("loadoutPool").getAsString(), random));
                }
            }

            for (String t : roster) {
                if(t.contains("novice"))novices++;
                else if(t.contains("skilled"))experienced++;
                else if(t.contains("veteran"))veterans++;
            }
            String questPool = profile.get("questLoadoutPool").getAsString();
            for (String t : rolls.draw(questPool,3,random)) check(!t.contains("master"), "quest targets exclude masters");
        }
        int total=novices+experienced+veterans;
        check(Math.abs(novices/(double)total-.85) < .01, "novices remain the majority");
        check(Math.abs(experienced/(double)total-.10) < .006, "experienced rank remains near 10%");
        check(Math.abs(veterans/(double)total-.05) < .006, "veterans remain near 5%");
        JsonObject darkValley = object(SimulationProfileSource.resource("/project_y_raid_life_dark_valley.json"));
        checkRoarGroups("Agroprom", profile, points, null, protectedRegions);
        checkRoarGroups("Svalka", svalka, points, svalkaBoundary, protectedRegions);
        checkRoarGroups("Cordon", cordon, points, boundary(zones, "cordon_boundary"), protectedRegions);
        checkRoarGroups("Kishka", kishka, points, null, protectedRegions);
        checkRoarGroups("Dark Valley", darkValley, points, boundary(zones, "dark_valley_boundary"), protectedRegions);
        checkTerritoryClash(profile, "Agroprom");
        checkTerritoryClash(svalka, "Svalka");
        checkTerritoryClash(cordon, "Cordon");
        checkTerritoryClash(kishka, "Kishka");
        checkTerritoryClash(darkValley, "Dark Valley");
        System.out.println("Population profile: " + checks + " checks passed; local ground references, finite gear and 2000 raids (no game started).");
    }

    /** Territory Clash: no stalker or bandit group or reserve; mercenaries and military present; Colonel boss stays outside this profile gate. */
    private static void checkTerritoryClash(JsonObject profile, String label) {
        Set<String> excluded = new HashSet<>();
        Set<String> clashAdded = new HashSet<>();
        List<JsonObject> entries = new ArrayList<>();
        for (JsonElement value : profile.getAsJsonArray("groups")) entries.add(value.getAsJsonObject());
        JsonObject reinforcements = profile.getAsJsonObject("reinforcements");
        if (reinforcements != null && reinforcements.has("reserves")) {
            for (JsonElement value : reinforcements.getAsJsonArray("reserves")) entries.add(value.getAsJsonObject());
        }
        Set<String> clashFactions = new HashSet<>();
        for (JsonObject entry : entries) {
            if (entry.has("excludeModifiers")) {
                for (JsonElement excludedId : entry.getAsJsonArray("excludeModifiers")) {
                    check(RaidModifier.isKnown(excludedId.getAsString()), label + " excludeModifiers names a known raid modifier: " + entry.get("id"));
                    if (excludedId.getAsString().equals("territory_clash")) excluded.add(entry.get("id").getAsString());
                }
            }
            if (entry.has("modifier") && entry.get("modifier").getAsString().equals("territory_clash")) {
                clashAdded.add(entry.get("id").getAsString());
                clashFactions.add(entry.has("faction") ? entry.get("faction").getAsString() : "bandit");
            }
        }
        check(!excluded.isEmpty(), label + " Territory Clash excludes at least one group or reserve");
        for (JsonObject entry : entries) {
            String id = entry.get("id").getAsString();
            String template = entry.get("template").getAsString();
            boolean mutant = template.startsWith("mutant_");
            String faction = mutant ? "none" : (entry.has("faction") ? entry.get("faction").getAsString() : "bandit");
            boolean joinsClash = (entry.has("modifier") && entry.get("modifier").getAsString().equals("territory_clash"))
                    || (!entry.has("modifier") && !excluded.contains(id));
            if (joinsClash) {
                check(!faction.equals("stalker") && !faction.equals("bandit"), label + " Territory Clash has no stalker or bandit squads: " + id);
            }
            if (entry.has("modifier") && entry.get("modifier").getAsString().equals("territory_clash")) {
                check(faction.equals("mercenary") || faction.equals("military"), label + " Territory Clash squads are mercenary or military: " + id);
            }
        }
        if (!label.equals("Dark Valley")) {
            check(clashFactions.contains("mercenary") || entries.stream().anyMatch(e -> e.has("faction") && e.get("faction").getAsString().equals("mercenary") && !excluded.contains(e.get("id").getAsString())), label + " Territory Clash keeps a mercenary presence");
        }
    }

    private static void checkPlacement(JsonArray groups, double spawnMinDistance, Map<String, Position> points,
                                       Position entry, JsonObject boundary, List<JsonObject> protectedRegions,
                                       boolean includeGated) {
        for (int seed = 0; seed < 100; seed++) {
            Random placement = new Random(seed);
            List<Position> placed = new ArrayList<>();
            for (JsonElement value : groups) {
                JsonObject group = value.getAsJsonObject();
                if (!includeGated && group.has("modifier")) continue;
                List<Position> destinations = PopulationSettings.poiReferences(group.getAsJsonArray("pois"))
                        .stream().map(ref -> ref.at(points.get(ref.id()))).toList();
                Position selected = null;
                for (int attempt = 0; attempt < 600; attempt++) {
                    Position candidate = PopulationSettings.localCandidate(destinations, PopulationSettings.spawnRadius(group), placement);
                    if (inside(boundary, candidate) && candidate.distance(entry) >= spawnMinDistance
                            && protectedRegions.stream().noneMatch(region -> inside(region, candidate))
                            && placed.stream().noneMatch(other -> other.distance(candidate) < 48)) {
                        selected = candidate; break;
                    }
                }
                check(selected != null, "authored spawn areas fit together, seed " + seed + ": " + group.get("id"));
                placed.add(selected);
            }
        }
    }

    private static void checkRoarGroups(String label, JsonObject profile, Map<String, Position> points,
                                        JsonObject boundary, List<JsonObject> protectedRegions) {
        int baselineBodies = 0, gatedBodies = 0, snorks = 0, bloodsuckers = 0;
        for (JsonElement value : profile.getAsJsonArray("groups")) {
            JsonObject group = value.getAsJsonObject();
            int sizeMin = group.has("sizeMin") ? group.get("sizeMin").getAsInt() : group.get("size").getAsInt();
            int sizeMax = group.has("sizeMax") ? group.get("sizeMax").getAsInt() : sizeMin;
            if (!group.has("modifier")) {
                baselineBodies += sizeMax;
                continue;
            }
            String modifier = group.get("modifier").getAsString();
            check(RaidModifier.isKnown(modifier),
                    label + " gated group names a known modifier: " + group.get("id"));
            if (!modifier.equals("scary_roar")) continue;
            String template = group.get("template").getAsString();
            check(template.equals("mutant_snork") || template.equals("mutant_krovosos"),
                    label + " roar group is a snork or bloodsucker: " + group.get("id"));
            check(sizeMin >= 1 && sizeMin <= sizeMax && sizeMax <= 8,
                    label + " roar group size stays within 1..8: " + group.get("id"));
            gatedBodies += sizeMax;
            if (template.equals("mutant_snork")) snorks++;
            else bloodsuckers++;
            if (boundary != null && group.has("pois")) {
                for (var ref : PopulationSettings.poiReferences(group.getAsJsonArray("pois"))) {
                    check(points.containsKey(ref.id()), label + " roar POI exists: " + ref.id());
                    Position target = ref.at(points.get(ref.id()));
                    check(inside(boundary, target), label + " roar POI stays inside the raid: " + group.get("id"));
                    check(protectedRegions.stream().noneMatch(region -> inside(region, target)),
                            label + " roar POI avoids protected ground: " + group.get("id"));
                }
            }
        }
        check(snorks >= 1 && bloodsuckers >= 1, label + " scary_roar adds both snorks and bloodsuckers");
        check(baselineBodies + gatedBodies <= profile.get("maxActive").getAsInt(),
                label + " worst-case population with scary_roar fits the active budget");
    }

    private static JsonObject boundary(JsonObject zones, String id) {
        for (JsonElement value : zones.getAsJsonArray("objects")) {
            JsonObject zone = value.getAsJsonObject();
            if (zone.get("id").getAsString().equals(id)) return zone;
        }
        throw new AssertionError("Missing boundary: " + id);
    }

    private static void checkReinforcements(JsonObject profile, String label, Map<String, Position> points,
                                            JsonObject boundary, List<JsonObject> protectedRegions) {
        JsonObject reinforcements = profile.getAsJsonObject("reinforcements");
        check(reinforcements != null, label + " has a reinforcement reserve");
        int maxPerRaid = reinforcements.get("maxPerRaid").getAsInt();
        int maxBodies = reinforcements.get("maxBodies").getAsInt();
        check(maxPerRaid >= 3 && maxPerRaid <= 4, label + " reserves three to four patrols");
        check(maxBodies >= 4 && maxBodies <= profile.get("maxActive").getAsInt(),
                label + " reserve bodies fit the active budget");
        check(reinforcements.get("triggerLivingShare").getAsDouble() >= .2
                && reinforcements.get("triggerLivingShare").getAsDouble() <= .6,
                label + " reserve trigger is moderate");
        check(reinforcements.get("minGroupDistance").getAsDouble() >= 64,
                label + " reserves keep distance from other squads");
        check(reinforcements.get("candidates").getAsInt() >= 1
                && reinforcements.get("candidates").getAsInt() <= 8,
                label + " reserve candidate count is bounded");
        JsonArray reserves = reinforcements.getAsJsonArray("reserves");
        Set<String> ids = new HashSet<>();
        int mutantBodies = 0, npcBodies = 0, baselineReserves = 0;
        for (JsonElement value : reserves) {
            JsonObject reserve = value.getAsJsonObject();
            String id = reserve.get("id").getAsString();
            boolean gated = reserve.has("modifier");
            check(ids.add(id), label + " reserve id is unique: " + id);
            if (!gated) baselineReserves++;
            String template = reserve.get("template").getAsString();
            boolean mutant = template.startsWith("mutant_");
            if (gated) {
                check(RaidModifier.isKnown(reserve.get("modifier").getAsString()),
                        label + " reserve names a known raid modifier: " + id);
                check(template.equals("mutant_snork") || template.equals("mutant_krovosos"),
                        label + " gated reserve is a snork or bloodsucker: " + id);
            }
            int sizeMin, sizeMax;
            if (reserve.has("sizeMin") || reserve.has("sizeMax")) {
                sizeMin = reserve.has("sizeMin") ? reserve.get("sizeMin").getAsInt() : 1;
                sizeMax = reserve.has("sizeMax") ? reserve.get("sizeMax").getAsInt() : sizeMin;
            } else {
                sizeMin = sizeMax = reserve.get("size").getAsInt();
            }
            check(sizeMin >= 1 && sizeMax <= 10 && sizeMin <= sizeMax,
                    label + " reserve size is valid: " + id);
            if (mutant) {
                if (!gated) mutantBodies += sizeMax;
                check(!reserve.has("loadoutPool"), label + " mutant reserve has no loadout pool: " + id);
            } else {
                if (!gated) npcBodies += sizeMax;
                check(reserve.has("faction"), label + " human reserve has a faction: " + id);
                com.raidpack.simulation.api.Faction.parse(reserve.get("faction").getAsString());
                if (reserve.has("loadoutPool")) {
                    check(profile.getAsJsonObject("loadoutPools").has(reserve.get("loadoutPool").getAsString()),
                            label + " reserve loadout pool exists: " + id);
                }
            }
            for (var ref : PopulationSettings.poiReferences(reserve.getAsJsonArray("pois"))) {
                check(points.containsKey(ref.id()), label + " reserve POI exists: " + ref.id());
                Position target = ref.at(points.get(ref.id()));
                check(inside(boundary, target), label + " reserve POI stays inside the raid: " + id);
                check(protectedRegions.stream().noneMatch(region -> inside(region, target)),
                        label + " reserve POI avoids protected ground: " + id);
            }
            check(PopulationSettings.spawnRadius(reserve) >= 8,
                    label + " reserve uses a local spawn area: " + id);
        }
        check(baselineReserves >= 3 && baselineReserves <= 4, label + " reserves three to four archetypes");
        check(maxPerRaid <= baselineReserves, label + " raid cap is backed by authored reserves");
        check(mutantBodies > 0 && npcBodies > 0, label + " reserve keeps both mutant and NPC patrols");
    }

    private static boolean inside(JsonObject zone, Position point) {
        if (zone.get("shape").getAsString().equals("box")) {
            JsonObject lo=zone.getAsJsonObject("min"),hi=zone.getAsJsonObject("max");
            return point.x()>=lo.get("x").getAsDouble() && point.x()<=hi.get("x").getAsDouble()
                    && point.z()>=lo.get("z").getAsDouble() && point.z()<=hi.get("z").getAsDouble();
        }
        JsonArray polygon=zone.getAsJsonArray("points");
        boolean odd=false;
        for(int i=0,j=polygon.size()-1;i<polygon.size();j=i++) {
            JsonObject a=polygon.get(i).getAsJsonObject(),b=polygon.get(j).getAsJsonObject();
            double ax=a.get("x").getAsDouble(),az=a.get("z").getAsDouble();
            double bx=b.get("x").getAsDouble(),bz=b.get("z").getAsDouble();
            if((az>point.z())!=(bz>point.z()) && point.x()<(bx-ax)*(point.z()-az)/(bz-az)+ax)odd=!odd;
        }
        return odd;
    }
}
