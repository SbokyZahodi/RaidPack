package com.raidpack.extraction;

import com.raidpack.pda.QuestLocation;
import com.raidpack.world.RaidLocations;
import com.raidpack.world.RaidModifier;
import com.raidpack.world.RaidTier;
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
        check(RaidLocations.saved("dark_valley").equals(RaidLocations.DARK_VALLEY), "Dark Valley survives saving");
        check(RaidLocations.DARK_VALLEY.entries().size() == 3 && RaidLocations.DARK_VALLEY.exits().size() == 2,
                "Dark Valley offers three deployment approaches and two extractions");
        check(RaidLocations.find("unknown").isEmpty(), "unknown client destination rejected");
        Set<RaidLocations.Location> grouped = new HashSet<>();
        for (RaidTier tier : RaidTier.values()) {
            check(tier.number() >= 1 && tier.number() <= 3, "tier number stays in the visible T1-T3 range");
            check(!tier.locations().isEmpty(), "every visible tier has at least one destination");
            for (RaidLocations.Location location : tier.locations()) {
                check(RaidLocations.ALL.contains(location), "tier references a known destination");
                check(grouped.add(location), "a destination belongs to exactly one tier");
            }
            FriendlyByteBuf tierBuffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                StartRaidTierPacket.encode(new StartRaidTierPacket(tier.number()), tierBuffer);
                check(StartRaidTierPacket.decode(tierBuffer).tier() == tier.number(),
                        "tier packet preserves the server roll request");
                check(tierBuffer.readableBytes() == 0, "tier packet consumed exactly");
            } finally { tierBuffer.release(); }
        }
        check(RaidTier.SOUTH.locations().equals(List.of(RaidLocations.AGROPROM)),
                "T1 currently contains only Agroprom");
        check(RaidTier.MIDDLE.locations().equals(List.of(RaidLocations.SVALKA)),
                "T2 PDA deployment only rolls Svalka");
        check(RaidLocations.find("dark_valley").orElseThrow().equals(RaidLocations.DARK_VALLEY),
                "Dark Valley is registered for direct deployment");
        check(RaidTier.ratingTier("dark_valley") == 2
                        && QuestLocation.fromId("dark_valley") == QuestLocation.DARK_VALLEY
                        && QuestLocation.DARK_VALLEY.level() == 2,
                "Dark Valley uses T2 progression and loot");
        check(!grouped.contains(RaidLocations.CORDON) && !grouped.contains(RaidLocations.KISHKA),
                "Cordon and Kishka stay outside the tier rotation until assigned");
        check(RaidTier.values().length == 2 && RaidTier.byNumber(3) == null,
                "there is no T3 yet");
        check(RaidTier.byNumber(1) == RaidTier.SOUTH && RaidTier.byNumber(2) == RaidTier.MIDDLE,
                "visible tier numbering matches the current T1-T2 order");
        check(RaidTier.byNumber(0) == null && RaidTier.byNumber(99) == null,
                "invalid tier numbers never select a fallback");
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
        for (JsonElement element : profile.getAsJsonArray("groups")) {
            JsonObject group = element.getAsJsonObject();
            check(group.get("behavior").getAsString().equals("project_y:roam"), "supported population behavior");
        }
        for (RaidModifier modifier : RaidModifier.values()) {
            check(populationFor(profile, modifier) <= profile.get("maxActive").getAsInt(),
                    "whole finite population fits active budget for " + modifier.id());
        }
        JsonObject cordon = objects.get(RaidLocations.CORDON.boundaryId());
        checkLocalPopulation(RaidLocations.CORDON, objects, args[3], args[4]);
        checkLocalPopulation(RaidLocations.DARK_VALLEY, objects, args[5], args[6]);
        JsonObject valley = objects.get(RaidLocations.DARK_VALLEY.boundaryId());
        for (var other : RaidLocations.ALL) {
            if (other.equals(RaidLocations.DARK_VALLEY)) continue;
            JsonObject otherBoundary = objects.get(other.boundaryId());
            check(disjoint(valley, otherBoundary, "x") || disjoint(valley, otherBoundary, "z"),
                    "Dark Valley does not overlap " + other.id());
        }
        for (var other : RaidLocations.ALL) {
            if (other.equals(RaidLocations.CORDON)) continue;
            JsonObject otherBoundary = objects.get(other.boundaryId());
            for (JsonElement point : cordon.getAsJsonArray("points")) {
                check(!inside(otherBoundary, point.getAsJsonObject()), "Cordon does not enter another raid");
            }
        }
        check(QuestLocation.fromId("cordon") == QuestLocation.CORDON, "Cordon loot resolves its own destination");
        System.out.println("RaidLocationsTest: " + checks + " checks passed");
    }

    private static void checkLocalPopulation(RaidLocations.Location location, Map<String, JsonObject> objects,
                                             String authoredPath, String bundledPath) throws Exception {
        String authored = Files.readString(Path.of(authoredPath));
        String id = location.id();
        check(authored.equals(Files.readString(Path.of(bundledPath))), id + " authored and bundled populations match");
        JsonObject profile = JsonParser.parseString(authored).getAsJsonObject();
        JsonObject boundary = objects.get(location.boundaryId());
        Set<String> pois = new HashSet<>();
        for (JsonElement value : profile.getAsJsonArray("pois")) {
            String poi = value.getAsString();
            check(pois.add(poi), id + " population uses unique POIs");
            check(poi.startsWith(location.zonePrefix() + "poi_")
                            && inside(boundary, objects.get(poi).getAsJsonObject("position")),
                    id + " population stays on its own territory");
        }
        for (JsonElement value : profile.getAsJsonArray("groups")) {
            JsonObject group = value.getAsJsonObject();
            for (JsonElement poi : group.getAsJsonArray("pois")) {
                check(pois.contains(poi.getAsString()), id + " group references a local patrol point");
            }
        }
        for (RaidModifier modifier : RaidModifier.values()) {
            check(populationFor(profile, modifier) <= profile.get("maxActive").getAsInt(),
                    id + " population fits active budget for " + modifier.id());
        }
    }

    private static int populationFor(JsonObject profile, RaidModifier modifier) {
        String id = modifier.id();
        int total = 0;
        for (JsonElement value : profile.getAsJsonArray("groups")) {
            JsonObject group = value.getAsJsonObject();
            if (group.has("excludeModifiers")) {
                boolean excluded = false;
                for (JsonElement item : group.getAsJsonArray("excludeModifiers")) {
                    if (id.equals(item.getAsString())) {
                        excluded = true;
                        break;
                    }
                }
                if (excluded) continue;
            }
            if (group.has("modifier") && !id.equals(group.get("modifier").getAsString())) continue;
            total += group.has("size") ? group.get("size").getAsInt() : group.get("sizeMax").getAsInt();
        }
        return total;
    }

    private static boolean disjoint(JsonObject a, JsonObject b, String axis) {
        return a.getAsJsonObject("max").get(axis).getAsInt() < b.getAsJsonObject("min").get(axis).getAsInt()
                || b.getAsJsonObject("max").get(axis).getAsInt() < a.getAsJsonObject("min").get(axis).getAsInt();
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
