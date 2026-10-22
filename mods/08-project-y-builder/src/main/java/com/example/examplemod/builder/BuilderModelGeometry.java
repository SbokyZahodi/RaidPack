package com.example.examplemod.builder;

import com.example.examplemod.geometry.StaticBlockModelGeometry;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Map;
import java.util.function.Function;

/** Builder facade over the common static geometry parser also used by shelter reservations. */
final class BuilderModelGeometry {
    private BuilderModelGeometry() { }
    static JsonObject describe(String id, Map<String,String> properties, Function<String,JsonObject> assets) {
        return StaticBlockModelGeometry.describe(id, properties, assets);
    }
    static JsonArray array(double[] values) { return StaticBlockModelGeometry.array(values); }
}
