package com.example.examplemod.hub;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/** Authored locations and NPC stations; no client supplied coordinates are accepted. */
public final class FactionHubs {
    public record Position(double x, double y, double z, float yaw) { }
    public record Bounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public boolean contains(double x, double y, double z) {
            return x >= minX && x < maxX + 1 && y >= minY && y < maxY + 1
                    && z >= minZ && z < maxZ + 1;
        }
    }
    public record Station(String id, String name, String role, String suit, Position position) { }
    public record Hub(String id, int faction, String title, Bounds bounds, Position arrival,
                      List<Station> stations) { }
    public static final List<Hub> ALL = load();
    private FactionHubs() { }
    private static List<Hub> load() {
        try (var stream = FactionHubs.class.getResourceAsStream("/project_y_faction_hubs.json")) {
            if (stream == null) throw new IllegalStateException("Missing faction hub catalog");
            var hubs = new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), Hub[].class);
            return List.copyOf(Arrays.asList(hubs));
        } catch (java.io.IOException error) {
            throw new IllegalStateException("Cannot read faction hub catalog", error);
        }
    }
    public static Hub forFaction(int faction) {
        return ALL.stream().filter(h -> h.faction() == faction).findFirst().orElse(null);
    }
    public static Hub byId(String id) {
        return ALL.stream().filter(h -> h.id().equals(id)).findFirst().orElse(null);
    }
    public static Station station(String id) {
        return ALL.stream().flatMap(h -> h.stations().stream()).filter(s -> s.id().equals(id))
                .findFirst().orElse(null);
    }
}
