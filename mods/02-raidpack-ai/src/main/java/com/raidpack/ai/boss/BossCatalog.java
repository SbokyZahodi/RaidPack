package com.raidpack.ai.boss;

import com.raidpack.ai.SquadRank;
import com.raidpack.ai.tactics.NpcCombatStyle;
import com.raidpack.simulation.api.Faction;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Server catalog of raid bosses; future locations and gear are data, not code. */
public final class BossCatalog {
    public static final String RESOURCE = "/data/raidpack/bosses.json";
    private static final Map<String, BossDefinition> BY_ID = load();

    private BossCatalog() {
    }

    public static List<BossDefinition> all() {
        return List.copyOf(BY_ID.values());
    }

    public static Optional<BossDefinition> get(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(BY_ID.get(id));
    }

    public static List<BossDefinition> forLocation(String location) {
        if (location == null || location.isBlank()) {
            return List.of();
        }
        return all().stream().filter(boss -> boss.location().equals(location)).toList();
    }

    private static Map<String, BossDefinition> load() {
        Map<String, BossDefinition> result = new LinkedHashMap<>();
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                BossCatalog.class.getResourceAsStream(RESOURCE)), StandardCharsets.UTF_8)) {
            for (JsonElement element : JsonParser.parseReader(reader).getAsJsonArray()) {
                BossDefinition boss = parse(element.getAsJsonObject());
                if (result.putIfAbsent(boss.id(), boss) != null) {
                    throw new IllegalStateException("Duplicate boss id: " + boss.id());
                }
            }
            return Collections.unmodifiableMap(result);
        } catch (Exception error) {
            throw new IllegalStateException("Invalid boss catalog", error);
        }
    }

    private static BossDefinition parse(JsonObject json) {
        JsonObject boss = object(json, "boss");
        JsonObject guards = object(json, "guards");
        JsonObject loot = object(json, "loot");
        List<BossDefinition.Entry> entries = new ArrayList<>();
        for (JsonElement element : array(loot, "items")) {
            JsonObject entry = element.getAsJsonObject();
            entries.add(new BossDefinition.Entry(string(entry, "id"), integer(entry, "count")));
        }
        List<BossDefinition.Zone> zones = new ArrayList<>();
        for (JsonElement element : array(json, "zones")) {
            JsonObject zone = element.getAsJsonObject();
            zones.add(new BossDefinition.Zone(string(zone, "id"), string(zone, "label"),
                    integer(zone, "x"), integer(zone, "z"), integer(zone, "radius")));
        }
        return new BossDefinition(
                string(json, "id"), string(json, "name"), string(json, "location"),
                decimal(json, "spawnChance"), faction(string(json, "faction")),
                string(json, "template"), SquadRank.valueOf(string(json, "rank").toUpperCase()),
                gear(boss), new BossDefinition.Guards(string(guards, "name"), integer(guards, "count"),
                        SquadRank.valueOf(string(guards, "rank").toUpperCase()), gear(guards)),
                new BossDefinition.Loot(integer(loot, "value"), List.copyOf(entries),
                        string(loot, "uniqueWeapon", ""), string(loot, "ammoId", ""),
                        integer(loot, "ammoCount", 0), integer(loot, "medkits", 0)),
                string(json, "announcement"), string(json, "markerLabel"), List.copyOf(zones));
    }

    private static BossDefinition.Gear gear(JsonObject json) {
        Map<String, String> attachments = new LinkedHashMap<>();
        JsonElement attElement = json.get("attachments");
        if (attElement != null && !attElement.isJsonNull()) {
            if (!attElement.isJsonObject()) {
                throw new IllegalArgumentException("Boss gear attachments must be an object");
            }
            for (var entry : attElement.getAsJsonObject().entrySet()) {
                attachments.put(entry.getKey(), entry.getValue().getAsString());
            }
        }
        String styleName = string(json, "combatStyle", "");
        NpcCombatStyle style = styleName.isBlank() ? NpcCombatStyle.STANDARD
                : NpcCombatStyle.valueOf(styleName.trim().toUpperCase(java.util.Locale.ROOT));
        return new BossDefinition.Gear(string(json, "armor"), string(json, "weapon"),
                decimal(json, "health"), attachments, style);
    }

    private static Faction faction(String value) {
        try {
            return Faction.valueOf(value.toUpperCase());
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Unknown boss faction: " + value, error);
        }
    }

    private static JsonObject object(JsonObject json, String name) {
        JsonElement element = json.get(name);
        if (element == null || !element.isJsonObject()) {
            throw new IllegalArgumentException("Missing object: " + name);
        }
        return element.getAsJsonObject();
    }

    private static com.google.gson.JsonArray array(JsonObject json, String name) {
        JsonElement element = json.get(name);
        if (element == null || !element.isJsonArray()) {
            throw new IllegalArgumentException("Missing array: " + name);
        }
        return element.getAsJsonArray();
    }

    private static String string(JsonObject json, String name) {
        JsonElement element = json.get(name);
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("Missing string: " + name);
        }
        return element.getAsString();
    }

    private static String string(JsonObject json, String name, String fallback) {
        JsonElement element = json.get(name);
        return element == null || element.isJsonNull() ? fallback : element.getAsString();
    }

    private static int integer(JsonObject json, String name) {
        JsonElement element = json.get(name);
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("Missing integer: " + name);
        }
        return element.getAsInt();
    }

    private static int integer(JsonObject json, String name, int fallback) {
        JsonElement element = json.get(name);
        return element == null || element.isJsonNull() ? fallback : element.getAsInt();
    }

    private static double decimal(JsonObject json, String name) {
        JsonElement element = json.get(name);
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("Missing number: " + name);
        }
        return element.getAsDouble();
    }
}
