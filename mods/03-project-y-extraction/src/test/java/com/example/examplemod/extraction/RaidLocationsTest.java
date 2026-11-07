package com.example.examplemod.extraction;

import com.example.examplemod.world.RaidLocations;
import com.google.gson.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

import java.nio.file.*;
import java.util.*;

/** Offline destination isolation, packet and authored geometry checks. No game is started. */
public final class RaidLocationsTest {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        check(RaidLocations.saved("").equals(RaidLocations.AGROPROM), "old saves retain Agroprom");
        check(RaidLocations.saved("agroprom_demo").equals(RaidLocations.AGROPROM), "legacy raid type retained");
        check(RaidLocations.saved("svalka").equals(RaidLocations.SVALKA), "Svalka survives saving");
        check(RaidLocations.saved("kishka").equals(RaidLocations.KISHKA), "Kishka survives saving");
        check(RaidLocations.saved("cordon").equals(RaidLocations.CORDON), "Cordon survives saving");
        check(RaidLocations.CORDON.entries().size() == 3 && RaidLocations.CORDON.exits().size() == 2,
                "Cordon offers three deployment approaches and two extractions");
        check(RaidLocations.find("unknown").isEmpty(), "unknown client destination rejected");
        Map<String, JsonObject> objects = new HashMap<>();
        for (JsonElement element : JsonParser.parseString(Files.readString(Path.of(args[0]))).getAsJsonObject()
                .getAsJsonArray("objects")) {
            JsonObject object = element.getAsJsonObject();
            check(objects.put(object.get("id").getAsString(), object) == null, "unique zone id");
        }
        for (var location : RaidLocations.ALL) {
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                StartRaidPacket.encode(new StartRaidPacket(location.id()), buffer);
                check(StartRaidPacket.decode(buffer).locationId().equals(location.id()), "wire preserves selected map");
                check(buffer.readableBytes() == 0, "packet consumed exactly");
            } finally { buffer.release(); }
            JsonObject boundary = Objects.requireNonNull(objects.get(location.boundaryId()));
            for (String id : location.entries()) {
                if (location.equals(RaidLocations.AGROPROM) && !objects.containsKey(id)) continue;
                JsonObject point = Objects.requireNonNull(objects.get(id));
                check(inside(boundary, point.getAsJsonObject("position")), "entry inside selected boundary: " + id);
            }
            for (String direction : location.exits()) {
                JsonObject exit = Objects.requireNonNull(objects.get(location.exitRegion(direction)));
                check(exit.get("type").getAsString().equals("extraction"), "valid extraction region");
                check(objects.containsKey(location.exitRegion(direction) + "_marker"), "exit marker exists");
                if (location.equals(RaidLocations.AGROPROM)) continue;
                for (String x : List.of("min", "max")) for (String z : List.of("min", "max")) {
                    JsonObject corner = new JsonObject();
                    corner.add("x", exit.getAsJsonObject(x).get("x"));
                    corner.add("z", exit.getAsJsonObject(z).get("z"));
                    check(inside(boundary, corner), "whole exit remains inside raid: " + direction);
                }
            }
        }
        var svalka = objects.get(RaidLocations.SVALKA.boundaryId());
        var agroprom = objects.get(RaidLocations.AGROPROM.boundaryId());
        check(svalka.getAsJsonObject("min").get("x").getAsInt()
                > agroprom.getAsJsonObject("max").get("x").getAsInt(), "destinations do not overlap");
        JsonObject profile = JsonParser.parseString(Files.readString(Path.of(args[1]))).getAsJsonObject();
        check(Files.readString(Path.of(args[1])).equals(Files.readString(Path.of(args[2]))), "authored and bundled populations match");
        for (JsonElement poi : profile.getAsJsonArray("pois")) {
            String id = poi.getAsString();
            check(id.startsWith("svalka_poi_"), "population never routes to Agroprom");
            check(inside(svalka, objects.get(id).getAsJsonObject("position")), "population destination inside Svalka");
        }
        int total = 0;
        for (JsonElement element : profile.getAsJsonArray("groups")) {
            JsonObject group = element.getAsJsonObject();
            int size = group.has("size") ? group.get("size").getAsInt()
                    : group.get("sizeMax").getAsInt();
            total += size;
            check(group.get("behavior").getAsString().equals("project_y:roam"), "supported population behavior");
        }
        check(total <= profile.get("maxActive").getAsInt(), "whole finite population fits active budget");
        JsonObject cordon = objects.get(RaidLocations.CORDON.boundaryId());
        JsonObject cordonProfile = JsonParser.parseString(Files.readString(Path.of(args[3]))).getAsJsonObject();
        check(Files.readString(Path.of(args[3])).equals(Files.readString(Path.of(args[4]))),
                "Cordon authored and bundled populations match");
        Set<String> cordonPois = new HashSet<>();
        for (JsonElement value : cordonProfile.getAsJsonArray("pois")) {
            String id = value.getAsString();
            cordonPois.add(id);
            check(id.startsWith("cordon_poi_") && inside(cordon, objects.get(id).getAsJsonObject("position")),
                    "Cordon population stays on its own territory");
        }
        int cordonTotal = 0;
        for (JsonElement value : cordonProfile.getAsJsonArray("groups")) {
            JsonObject group = value.getAsJsonObject();
            cordonTotal += group.get("size").getAsInt();
            for (JsonElement poi : group.getAsJsonArray("pois")) {
                check(cordonPois.contains(poi.getAsString()), "Cordon group references a local patrol point");
            }
        }
        check(cordonTotal <= cordonProfile.get("maxActive").getAsInt(), "Cordon population fits active budget");
        for (var other : RaidLocations.ALL) {
            if (other.equals(RaidLocations.CORDON)) continue;
            JsonObject otherBoundary = objects.get(other.boundaryId());
            for (JsonElement point : cordon.getAsJsonArray("points")) {
                check(!inside(otherBoundary, point.getAsJsonObject()), "Cordon does not enter another raid");
            }
        }
        check(com.example.examplemod.pda.QuestLocation.fromId("cordon")
                == com.example.examplemod.pda.QuestLocation.CORDON, "Cordon loot resolves its own destination");
        System.out.println("RaidLocationsTest: " + checks + " checks passed");
    }

    private static boolean inside(JsonObject boundary, JsonObject point) {
        double x = point.get("x").getAsDouble(), z = point.get("z").getAsDouble();
        JsonArray polygon = boundary.getAsJsonArray("points");
        boolean inside = false;
        for (int i = 0, j = polygon.size() - 1; i < polygon.size(); j = i++) {
            JsonObject a = polygon.get(i).getAsJsonObject(), b = polygon.get(j).getAsJsonObject();
            double ax = a.get("x").getAsDouble(), az = a.get("z").getAsDouble();
            double bx = b.get("x").getAsDouble(), bz = b.get("z").getAsDouble();
            if ((az > z) != (bz > z) && x < (bx - ax) * (z - az) / (bz - az) + ax) inside = !inside;
        }
        return inside;
    }
}
