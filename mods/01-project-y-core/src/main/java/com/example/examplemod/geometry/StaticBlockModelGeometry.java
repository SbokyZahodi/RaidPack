package com.example.examplemod.geometry;

import com.google.gson.*;
import java.util.*;
import java.util.function.Function;

/** Static JSON model geometry, in blocks. No client, renderer or world access. */
public final class StaticBlockModelGeometry {
    private StaticBlockModelGeometry() { }

    public static JsonObject describe(String id, Map<String, String> properties, Function<String, JsonObject> assets) {
        return describe(id, properties, assets, 96);
    }

    /** Geometry consumers can retain individual elements instead of a display-budget bounding box. */
    public static JsonObject describe(String id, Map<String, String> properties, Function<String, JsonObject> assets, int boxLimit) {
        JsonObject result = new JsonObject();
        result.addProperty("source", "static_model_json");
        try {
            JsonObject states = assets.apply(path(id, "blockstates", ""));
            if (states == null || !states.has("variants") || states.has("multipart")) return unknown();
            List<double[]> boxes = new ArrayList<>();
            boolean matched = false;
            for (var entry : states.getAsJsonObject("variants").entrySet()) {
                if (!matches(entry.getKey(), properties)) continue;
                matched = true;
                List<JsonObject> variants = new ArrayList<>();
                if (entry.getValue().isJsonArray()) {
                    result.addProperty("approximate", true); // Union of weighted alternatives, not one guaranteed model.
                    for (JsonElement element : entry.getValue().getAsJsonArray()) variants.add(element.getAsJsonObject());
                } else variants.add(entry.getValue().getAsJsonObject());
                for (JsonObject variant : variants) {
                    JsonArray elements = elements(variant.get("model").getAsString(), assets, new HashSet<>());
                    if (elements == null) return unknown();
                    for (JsonElement element : elements) {
                        JsonObject cube = element.getAsJsonObject();
                        double[] bounds = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                                Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
                        JsonArray from = cube.getAsJsonArray("from"), to = cube.getAsJsonArray("to");
                        for (int corner = 0; corner < 8; corner++) {
                            double[] point = new double[3];
                            for (int axis = 0; axis < 3; axis++)
                                point[axis] = ((corner & (1 << axis)) == 0 ? from : to).get(axis).getAsDouble() / 16;
                            if (cube.has("rotation")) {
                                result.addProperty("approximate", true); // Rotated elements are enclosed by axis-aligned boxes.
                                JsonObject rotation = cube.getAsJsonObject("rotation");
                                String axis = rotation.get("axis").getAsString();
                                double[] origin = new double[3];
                                for (int a = 0; a < 3; a++) origin[a] = rotation.getAsJsonArray("origin").get(a).getAsDouble() / 16;
                                double angle = rotation.get("angle").getAsDouble();
                                if (rotation.has("rescale") && rotation.get("rescale").getAsBoolean()) {
                                    double scale = 1 / Math.cos(Math.toRadians(angle));
                                    int fixed = "xyz".indexOf(axis);
                                    for (int a = 0; a < 3; a++) if (a != fixed) point[a] = origin[a] + (point[a] - origin[a]) * scale;
                                }
                                rotate(point, axis, angle, origin);
                            }
                            // Blockstate rotations are clockwise when looking from above.
                            rotate(point, "x", -number(variant, "x"), new double[]{.5, .5, .5});
                            rotate(point, "y", -number(variant, "y"), new double[]{.5, .5, .5});
                            for (int a = 0; a < 3; a++) { bounds[a] = Math.min(bounds[a], point[a]); bounds[a + 3] = Math.max(bounds[a + 3], point[a]); }
                        }
                        boxes.add(bounds);
                        if (boxes.size() > 2048) return unknown();
                    }
                }
            }
            if (!matched) return unknown();
            JsonArray encoded = new JsonArray();
            double[] total = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                    Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
            for (double[] box : boxes) {
                for (int a = 0; a < 3; a++) { total[a] = Math.min(total[a], box[a]); total[a + 3] = Math.max(total[a + 3], box[a + 3]); }
                if (boxes.size() <= boxLimit) encoded.add(array(box));
            }
            if (!boxes.isEmpty()) {
                result.add("bounds", array(total));
                if (boxes.size() > boxLimit) { encoded.add(array(total)); result.addProperty("approximate", true); }
            }
            result.add("boxes", encoded);
            result.addProperty("known", true);
            return result;
        } catch (RuntimeException error) { return unknown(); }
    }

    private static JsonObject unknown() { JsonObject value = new JsonObject(); value.addProperty("known", false); return value; }
    private static double number(JsonObject value, String key) { return value.has(key) ? value.get(key).getAsDouble() : 0; }
    private static boolean matches(String variant, Map<String, String> properties) {
        if (variant.isEmpty()) return true;
        for (String part : variant.split(",")) {
            String[] pair = part.split("=", 2);
            if (pair.length != 2 || !Arrays.asList(pair[1].split("\\|")).contains(properties.get(pair[0]))) return false;
        }
        return true;
    }
    private static JsonArray elements(String id, Function<String, JsonObject> assets, Set<String> visited) {
        if (!visited.add(id) || visited.size() > 16) return null;
        JsonObject model = assets.apply(path(id, "models", ""));
        if (model == null || model.has("loader")) return null;
        if (model.has("elements")) return model.getAsJsonArray("elements");
        if (model.has("parent")) return elements(model.get("parent").getAsString(), assets, visited);
        return null;
    }
    private static String path(String id, String kind, String suffix) {
        String[] parts = id.contains(":") ? id.split(":", 2) : new String[]{"minecraft", id};
        return "assets/" + parts[0] + "/" + kind + "/" + parts[1] + suffix + ".json";
    }
    private static void rotate(double[] point, String axis, double degrees, double[] origin) {
        int a, b;
        switch (axis) { case "x" -> { a = 1; b = 2; } case "y" -> { a = 2; b = 0; } case "z" -> { a = 0; b = 1; } default -> throw new IllegalArgumentException("axis"); }
        double radians = Math.toRadians(degrees), x = point[a] - origin[a], y = point[b] - origin[b];
        point[a] = origin[a] + x * Math.cos(radians) - y * Math.sin(radians);
        point[b] = origin[b] + x * Math.sin(radians) + y * Math.cos(radians);
    }
    public static JsonArray array(double[] values) {
        JsonArray array = new JsonArray();
        for (double value : values) { if (!Double.isFinite(value)) throw new IllegalArgumentException("Nonfinite geometry"); array.add(Math.rint(value * 10000) / 10000); }
        return array;
    }
}
