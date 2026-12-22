package com.raidpack.extraction;

import com.raidpack.network.SyncRaidHudPacket;
import com.raidpack.pda.QuestLocation;
import com.raidpack.world.RaidLocations;
import com.raidpack.world.RaidModifier;
import com.raidpack.world.RaidTier;
import com.google.gson.*;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;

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
        check(RaidLocations.SVALKA.entries().size() == 4 && RaidLocations.SVALKA.exits().size() == 6,
                "Svalka offers four deployment approaches and six extractions");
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
        check(!RaidExitGate.requiresAssignments("agroprom"), "T1 exits work without raid assignments");
        check(RaidExitGate.requiresAssignments("svalka") && RaidExitGate.requiresAssignments("dark_valley"),
                "T2 destinations gate their exits behind raid assignments");
        check(RaidExitGate.isOpen("agroprom", 0, false),
                "T1 exits are open without completed assignments");
        check(!RaidExitGate.isOpen("svalka", 0, false)
                        && !RaidExitGate.isOpen("svalka", 1, false),
                "T2 exits stay closed with fewer than two completed assignments");
        check(RaidExitGate.isOpen("svalka", 2, false),
                "T2 exits open after two completed assignments");
        check(RaidExitGate.isOpen("dark_valley", 2, false)
                        && !RaidExitGate.isOpen("dark_valley", 1, false),
                "Dark Valley follows the same T2 exit gate");
        check(RaidExitGate.isOpen("svalka", 0, true),
                "disabled tasks never trap the player in a T2 raid");
        CompoundTag lockedRaid = new CompoundTag();
        lockedRaid.putString("project_y_raid_id", RaidLocations.SVALKA.raidType());
        lockedRaid.putString("project_y_raid_active_exits", "");
        check(AgropromRaid.activeExits(lockedRaid).isEmpty(),
                "locked T2 raid exposes no active exits");
        String firstExit = RaidLocations.SVALKA.exits().get(0);
        CompoundTag unlockedRaid = new CompoundTag();
        unlockedRaid.putString("project_y_raid_id", RaidLocations.SVALKA.raidType());
        unlockedRaid.putString("project_y_raid_active_exits", firstExit);
        var unlockedExits = AgropromRaid.activeExits(unlockedRaid);
        check(unlockedExits.size() == 1
                        && unlockedExits.get(0).regionId().equals(RaidLocations.SVALKA.exitRegion(firstExit)),
                "unlocked T2 raid exposes only its selected exits");
        CompoundTag previewedRaid = new CompoundTag();
        previewedRaid.putString("project_y_raid_id", RaidLocations.SVALKA.raidType());
        previewedRaid.putString("project_y_raid_active_exits", firstExit);
        previewedRaid.putBoolean("project_y_raid_exits_locked", true);
        check(AgropromRaid.activeExits(previewedRaid).isEmpty(),
                "locked T2 raid hides selected exits from extraction");
        var previewedExits = AgropromRaid.selectedExits(previewedRaid);
        check(previewedExits.size() == 1
                        && previewedExits.get(0).regionId().equals(RaidLocations.SVALKA.exitRegion(firstExit)),
                "locked T2 raid keeps its selected exits for the map preview");
        previewedRaid.putBoolean("project_y_raid_exits_locked", false);
        var openedExits = AgropromRaid.activeExits(previewedRaid);
        check(openedExits.size() == 1
                        && openedExits.get(0).regionId().equals(RaidLocations.SVALKA.exitRegion(firstExit)),
                "unlocking reveals the same preselected exits");
        CompoundTag legacyRaid = new CompoundTag();
        legacyRaid.putString("project_y_raid_id", RaidLocations.SVALKA.raidType());
        check(AgropromRaid.activeExits(legacyRaid).size() == 2,
                "legacy raids without stored exit selection keep fallback exits");
        FriendlyByteBuf hudBuffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SyncRaidHudPacket.encode(new SyncRaidHudPacket(true, Component.literal("ok"), 120,
                    "", 0, 0, 0, 0, 0, 0, List.of(),
                    List.of(RaidLocations.SVALKA.exitRegion(firstExit)), false), hudBuffer);
            SyncRaidHudPacket decoded = SyncRaidHudPacket.decode(hudBuffer);
            check(decoded.activeExits().isEmpty()
                            && decoded.lockedExits().equals(List.of(RaidLocations.SVALKA.exitRegion(firstExit)))
                            && hudBuffer.readableBytes() == 0,
                    "raid HUD snapshot carries locked exit previews separately");
        } finally { hudBuffer.release(); }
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
        checkLocalPopulation(RaidLocations.SVALKA, objects, args[1], args[2]);
        check(HideoutDelivery.supportsDelivery(RaidLocations.AGROPROM)
                        && HideoutDelivery.supportsDelivery(RaidLocations.SVALKA),
                "hideout delivery supports both Agroprom and Svalka");
        List<JsonObject> svalkaProtected = objects.values().stream()
                .filter(obj -> "region".equals(obj.get("kind").getAsString()))
                .filter(obj -> {
                    String type = obj.get("type").getAsString();
                    return type.equals("safe") || type.equals("extraction") || type.startsWith("anomaly");
                }).toList();
        for (int[] site : HideoutDelivery.sitesFor(RaidLocations.SVALKA)) {
            JsonObject pos = new JsonObject();
            pos.addProperty("x", site[0]);
            pos.addProperty("z", site[1]);
            check(inside(svalka, pos), "Svalka delivery site stays inside raid: " + site[0] + "," + site[1]);
            check(svalkaProtected.stream().noneMatch(region -> insideRegion(region, pos)),
                    "Svalka delivery site avoids protected or anomaly ground: " + site[0] + "," + site[1]);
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

    private static boolean insideRegion(JsonObject region, JsonObject point) {
        if ("box".equals(region.get("shape").getAsString())) {
            JsonObject lo = region.getAsJsonObject("min"), hi = region.getAsJsonObject("max");
            double x = point.get("x").getAsDouble(), z = point.get("z").getAsDouble();
            return x >= lo.get("x").getAsDouble() && x <= hi.get("x").getAsDouble()
                    && z >= lo.get("z").getAsDouble() && z <= hi.get("z").getAsDouble();
        }
        return inside(region, point);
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
