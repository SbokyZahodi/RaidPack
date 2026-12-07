package com.example.examplemod.inventory;

import com.example.examplemod.decor.CrateCategory;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Container material and packaged asset contracts, without launching a game. */
public final class LootFoleyTest {
    public static void main(String[] args) throws Exception {
        expect(LootContainerKind.BODY, "minecraft:air", LootSoundProfile.BAG);
        expect(LootContainerKind.BACKPACK, "minecraft:air", LootSoundProfile.BAG);
        expect(LootContainerKind.SAFE, null, LootSoundProfile.METAL);
        expect(LootContainerKind.SAFE, "minecraft:chest", LootSoundProfile.WOOD);
        expect(LootContainerKind.SAFE, "minecraft:trapped_chest", LootSoundProfile.WOOD);
        expect(LootContainerKind.CRATE, "zcraft_decorations:sfz_wuqimuxiang", LootSoundProfile.WOOD);
        expect(LootContainerKind.CRATE, "zcraft_decorations:sfz_duidiewuqimuxiang", LootSoundProfile.WOOD);
        expect(LootContainerKind.CRATE, "zcraft_decorations:sfz_qiangguizi", LootSoundProfile.METAL);
        expect(LootContainerKind.CRATE, "zcraft_decorations:sfz_zhixiang", LootSoundProfile.CONTENTS);
        expect(LootContainerKind.CRATE, "zcraft_decorations:sfz_bingxiang", LootSoundProfile.METAL);
        expect(LootContainerKind.CRATE, "unknown:new_container", LootSoundProfile.CONTENTS);
        for (CrateCategory category : CrateCategory.values()) {
            for (String block : CrateCategory.pathsFor(category)) {
                if (category == CrateCategory.PERSONAL) expect(LootContainerKind.CRATE, block, LootSoundProfile.BAG);
                if (category == CrateCategory.TOOL) expect(LootContainerKind.CRATE, block, LootSoundProfile.TOOLS);
                if (category == CrateCategory.ARCHIVE || category == CrateCategory.MEDICAL) {
                    expect(LootContainerKind.CRATE, block, LootSoundProfile.CONTENTS);
                }
            }
        }
        JsonObject sounds = json("assets/examplemod/sounds.json");
        int groups = 0;
        for (LootSoundProfile profile : LootSoundProfile.values()) {
            for (int ticks : LootSoundProfile.DURATIONS) {
                assets(sounds, "loot_foley_search_" + profile.key() + "_" + ticks, 3);
                groups++;
            }
        }
        for (LootItemMaterial material : LootItemMaterial.values()) {
            assets(sounds, "loot_foley_item_" + material.key(), 2);
            JsonObject tag = json("data/examplemod/tags/items/loot_sound/" + material.key() + ".json");
            check(!tag.get("replace").getAsBoolean(), "sound tags remain extensible");
            groups++;
        }
        tagContains("paper", "examplemod:technical_blueprints");
        tagContains("electronic", "examplemod:encrypted_flash_drive");
        tagContains("metal", "examplemod:tagged_keys"); // Documents category is not a physical material.
        tagContains("can", "minecraft:cooked_beef"); // Project Y stew is a can, despite the vanilla food id.
        tagContains("glass", "minecraft:potion");
        System.out.println("LootFoleyTest OK: " + groups + " sound groups and material/category distinctions");
    }

    private static void expect(LootContainerKind kind, String block, LootSoundProfile expected) {
        check(LootSoundProfile.forContainer(kind, block) == expected, "container " + kind + " / " + block);
    }
    private static JsonObject json(String path) throws Exception {
        try (InputStream stream = LootFoleyTest.class.getClassLoader().getResourceAsStream(path)) {
            check(stream != null, "missing resource " + path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
    private static void assets(JsonObject sounds, String key, int variations) throws Exception {
        check(sounds.has(key), "unregistered asset pool " + key);
        var pool = sounds.getAsJsonObject(key).getAsJsonArray("sounds");
        check(pool.size() == variations, "variations " + key);
        for (var entry : pool) {
            String[] id = entry.getAsString().split(":", 2);
            try (InputStream stream = LootFoleyTest.class.getClassLoader().getResourceAsStream("assets/" + id[0] + "/sounds/" + id[1] + ".ogg")) {
                check(stream != null && java.util.Arrays.equals(stream.readNBytes(4), "OggS".getBytes(StandardCharsets.US_ASCII)), "missing OGG " + entry);
            }
        }
    }
    private static void tagContains(String tag, String id) throws Exception {
        boolean found = false;
        for (var entry : json("data/examplemod/tags/items/loot_sound/" + tag + ".json").getAsJsonArray("values")) {
            if (id.equals(entry.getAsJsonObject().get("id").getAsString())) found = true;
        }
        check(found, "missing material " + tag + " for " + id);
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
