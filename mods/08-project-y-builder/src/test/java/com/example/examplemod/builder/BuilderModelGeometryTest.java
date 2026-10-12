package com.example.examplemod.builder;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;

/** Offline asset tests: no Minecraft bootstrap, client or world. */
public final class BuilderModelGeometryTest {
    public static void main(String[] args) throws Exception {
        Map<String, JsonObject> fixture = new HashMap<>();
        fixture.put("assets/test/blockstates/desk.json", json("{\"variants\":{\"facing=north\":{\"model\":\"test:block/desk\"},\"facing=east\":{\"model\":\"test:block/desk\",\"y\":90}}}"));
        fixture.put("assets/test/models/block/desk.json", json("{\"parent\":\"test:block/base\"}"));
        fixture.put("assets/test/models/block/base.json", json("{\"elements\":[{\"from\":[-16,0,0],\"to\":[32,24,16]}]}"));
        JsonObject north = BuilderModelGeometry.describe("test:desk", Map.of("facing", "north"), fixture::get);
        check(north.get("known").getAsBoolean(), "Inherited elements must resolve");
        bounds(north, new double[]{-1,0,0,2,1.5,1});
        bounds(BuilderModelGeometry.describe("test:desk", Map.of("facing", "east"), fixture::get), new double[]{0,0,-1,1,1.5,2});
        fixture.put("assets/test/models/block/base.json", json("{\"parent\":\"test:block/desk\"}"));
        check(!BuilderModelGeometry.describe("test:desk", Map.of("facing", "north"), fixture::get).get("known").getAsBoolean(), "Cyclic parent must remain unknown");
        fixture.put("assets/test/blockstates/desk.json", json("{\"multipart\":[]}"));
        check(!BuilderModelGeometry.describe("test:desk", Map.of(), fixture::get).get("known").getAsBoolean(), "Unsupported multipart must remain unknown");
        fixture.put("assets/test/blockstates/desk.json", json("{\"variants\":{\"\":{\"model\":\"test:block/base\"}}}"));
        fixture.put("assets/test/models/block/base.json", json("{\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16],\"rotation\":{\"axis\":\"y\",\"angle\":45,\"origin\":[8,8,8]}}]}"));
        check(BuilderModelGeometry.describe("test:desk", Map.of(), fixture::get).get("approximate").getAsBoolean(), "Rotated elements need an approximation label");
        if (args.length > 0) try (ZipFile zip = new ZipFile(args[0])) {
            Map<String, JsonObject> cache = new HashMap<>();
            int known = 0, total = 0;
            for (ZcraftCatalog.Group group : ZcraftCatalog.groups()) for (ZcraftCatalog.Entry entry : group.entries()) {
                String statePath = "assets/" + entry.id().replace(":", "/blockstates/") + ".json";
                check(zip.getEntry(statePath) != null, "Missing catalog ID: " + entry.id());
                JsonObject result = BuilderModelGeometry.describe(entry.id(), Map.of("facing", "north"), path -> cache.computeIfAbsent(path, key -> {
                    try { var asset = zip.getEntry(key); if (asset == null) return null;
                        try (var stream = zip.getInputStream(asset)) { return json(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)); }
                    } catch (Exception error) { throw new IllegalArgumentException(error); }
                }));
                total++;
                if (result.get("known").getAsBoolean()) {
                    known++;
                    for (JsonElement cube : result.getAsJsonArray("boxes")) for (JsonElement coordinate : cube.getAsJsonArray())
                        check(Double.isFinite(coordinate.getAsDouble()), "Nonfinite catalog geometry");
                }
            }
            check(known > 0, "Installed ZCraft models must be readable");
            System.out.println("Installed ZCraft static model geometry: " + known + "/" + total + " known (others explicitly unknown)");
        }
        System.out.println("Builder static model geometry: passed");
    }
    private static JsonObject json(String text) { return JsonParser.parseString(text).getAsJsonObject(); }
    private static void bounds(JsonObject model, double[] expected) {
        JsonArray actual = model.getAsJsonArray("bounds");
        for (int i=0;i<6;i++) check(Math.abs(actual.get(i).getAsDouble()-expected[i]) < .0001, "Wrong rotated bounds at axis " + i + ": " + actual);
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
