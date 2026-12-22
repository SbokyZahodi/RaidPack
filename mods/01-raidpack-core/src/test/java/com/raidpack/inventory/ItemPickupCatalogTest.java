package com.raidpack.inventory;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.io.InputStreamReader;
import java.util.HashSet;

/** Named object identity and real bundled recordings; no game or audio playback. */
public final class ItemPickupCatalogTest {
    public static void main(String[] args) throws Exception {
        expect("raidpack:medkit", "medkit");
        expect("raidpack:army_medkit", "medkit");
        expect("raidpack:caffeine_tablets", "tablets");
        expect("raidpack:antirad_tablets", "tablets");
        expect("raidpack:bio_sorbent_tablets", "tablets");
        expect("raidpack:psi_blocker_tablets", "tablets");
        expect("raidpack:enterosorbent_tablets", "tablets");
        expect("raidpack:adrenaline", "stim");
        expect("raidpack:med_cocktail", "stim");
        expect("raidpack:empty_syringe", "syringe");
        expect("raidpack:energy_drink", "energy_drink");
        expect("raidpack:army_canteen", "canteen");
        expect("raidpack:precision_screwdriver_set", "toolkit");
        expect("raidpack:sewing_kit", "sewing");
        expect("raidpack:modification_kit", "repairkit");
        expect("raidpack:small_modification_kit", "repairkit");
        expect("raidpack:field_compass", "compass");
        expect("raidpack:field_binoculars", "optics");
        expect("raidpack:wedding_ring_box", "ring_box");
        expect("raidpack:gold_chain", "jewelry");
        expect("raidpack:silver_cigarette_case", "metal_case");
        expect("raidpack:audio_cassette", "cassette");
        expect("raidpack:wristwatch", "watch");
        expect("raidpack:water_purification_tablets", "tablet_sachet");
        expect("minecraft:bread", "bread");
        expect("minecraft:cooked_beef", "canned_food");
        expect("minecraft:golden_carrot", "snack");
        expect("raidpack:encrypted_flash_drive", "usb");
        expect("raidpack:tagged_keys", "keys");
        expect("raidpack:brass_door_handle", "gun_oil"); // Legacy id, current physical object.
        expect("raidpack:artefact_meduza", "artefact");
        expect("raidpack:rift_artefact_case", "container");
        expect("raidpack:unstable_artefact_case", "container");
        expect("raidpack:rare_artefact_pack", "container");
        require(ItemPickupCatalog.forId("other:artefact_meduza") == null, "prefix respects namespace");
        require(ItemPickupCatalog.forId(null) == null, "no id uses material fallback");
        require(ItemPickupCatalog.gunGroup("pistol").equals("weapon_pistol"), "pistol recording");
        require(ItemPickupCatalog.gunGroup("shotgun").equals("weapon_shotgun"), "shotgun recording");
        require(ItemPickupCatalog.gunGroup("sniper").equals("weapon_dmr"), "long scoped weapon recording");
        require(ItemPickupCatalog.gunGroup(null).equals("weapon_rifle"), "missing optional gun metadata");
        var loader = ItemPickupCatalogTest.class.getClassLoader();
        var sounds = JsonParser.parseReader(new InputStreamReader(loader.getResourceAsStream("assets/raidpack/sounds.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        var uniqueItems = new HashSet<String>();
        int recordings = 0;
        require(ItemPickupCatalog.definitions().size() >= 35, "broad item coverage");
        for (var group : ItemPickupCatalog.definitions()) {
            for (String id : group.items()) require(uniqueItems.add(id), "ambiguous object " + id);
            var entries = sounds.getAsJsonObject("item_pickup_" + group.key()).getAsJsonArray("sounds");
            require(!entries.isEmpty(), "missing recordings " + group.key());
            for (var entry : entries) {
                for (String rejected : new String[]{"inv_items_misctools", "inv_items_toolkit",
                        "inv_items_repairkit_1", "inv_items_repairkit_2", "inv_items_upgradekit", "inv_items_furncooking"}) {
                    require(!entry.getAsString().endsWith("/" + rejected), "functional/scissor montage returned to pickup: " + group.key());
                }
                String[] id = entry.getAsString().split(":", 2);
                try (var stream = loader.getResourceAsStream("assets/" + id[0] + "/sounds/" + id[1] + ".ogg")) {
                    require(stream != null && new String(stream.readNBytes(4), StandardCharsets.US_ASCII).equals("OggS"), "missing audio " + entry);
                }
                recordings++;
            }
        }
        var medkit = sounds.getAsJsonObject("item_pickup_medkit").getAsJsonArray("sounds");
        var energy = sounds.getAsJsonObject("item_pickup_energy_drink").getAsJsonArray("sounds");
        require(!medkit.equals(energy), "medicine and drinks use different sources, not pitch/level presets");
        require(!sounds.getAsJsonObject("item_pickup_toolkit").getAsJsonArray("sounds")
                        .equals(sounds.getAsJsonObject("item_pickup_sewing").getAsJsonArray("sounds")),
                "hard bit case and fabric sewing pouch must not share a random tool-use pool");
        System.out.println("Item pickup catalog: " + ItemPickupCatalog.definitions().size() + " groups, " + uniqueItems.size()
                + " exact IDs, artefact prefix and equipment families; " + recordings + " recorded gestures, no game started.");
    }
    private static void expect(String id, String key) { require(key.equals(ItemPickupCatalog.forId(id)), id); }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
