package com.example.examplemod.simulation.persistence;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Selects current shipped balance for unchanged legacy defaults without writing into saves. */
public final class SimulationProfileSource {
    public record Selected(String json, boolean bundledDefault) {}
    private SimulationProfileSource() {}

    public static Selected select(String worldJson) throws IOException {
        return select(worldJson, "/project_y_raid_life.json", "/project_y_raid_life_legacy.json");
    }
    public static Selected select(String worldJson, String currentResource, String legacyResource) throws IOException {
        JsonElement world = JsonParser.parseString(worldJson);
        JsonElement legacy = JsonParser.parseString(resource(legacyResource));
        for (JsonElement stock : legacy.getAsJsonArray()) {
            // Gson equality ignores whitespace and object field order, but keeps every authored value.
            if (world.equals(stock)) {
                return new Selected(resource(currentResource), true);
            }
        }
        return new Selected(worldJson, false);
    }

    public static String resource(String path) throws IOException {
        try (var stream = SimulationProfileSource.class.getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Missing bundled simulation resource: " + path);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
