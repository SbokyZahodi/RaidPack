package com.raidpack.content;

import com.raidpack.armor.ArmorProfile;
import com.raidpack.armor.ArmorStats;
import com.raidpack.armor.Stalcraft2019ArmorData;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Models and icons bound to the shared final stats in ArmorProfile. */
public final class LegacyArmorBalance {
    // durability, bullet, mutant, bio, thermal, radiation, psi
    private static final List<LegacyArmorDefinition> BASE_DEFINITIONS = List.of(
            new LegacyArmorDefinition("alba_h", "item.raidpack.legacy_armor_alba_h", "alba_h", "alba_h.png", "alba_h.png", stat("alba_h")),
            new LegacyArmorDefinition("alba_l", "item.raidpack.legacy_armor_alba_l", "alba_l", "alba_l.png", "alba_l.png", stat("alba_l")),
            new LegacyArmorDefinition("alba_m", "item.raidpack.legacy_armor_alba_m", "alba_m", "albam_diff.png", "alba_m.png", stat("alba_m")),
            new LegacyArmorDefinition("albatros_scout", "item.raidpack.legacy_armor_albatros_scout", "albatros_scout", "albatros_scout_diff.png", "albatros_scout.png", stat("albatros_scout")),
            new LegacyArmorDefinition("altyn", "item.raidpack.legacy_armor_altyn", "altyn", "altyn_diff.png", "altyn.png", stat("altyn")),
            new LegacyArmorDefinition("ao1", "item.raidpack.legacy_armor_ao1", "ao1", "ao1_diff.png", "ao1.png", stat("ao1")),
            new LegacyArmorDefinition("ao2", "item.raidpack.legacy_armor_ao2", "ao2", "ao2_diff.png", "ao2.png", stat("ao2")),
            new LegacyArmorDefinition("ao3", "item.raidpack.legacy_armor_ao3", "ao3", "ao3_diff.png", "ao3.png", stat("ao3")),
            new LegacyArmorDefinition("ao4", "item.raidpack.legacy_armor_ao4", "ao4", "ao4_diff.png", "ao4.png", stat("ao4")),
            new LegacyArmorDefinition("ao5", "item.raidpack.legacy_armor_ao5", "ao5", "ao5_diff.png", "ao5.png", stat("ao5")),
            new LegacyArmorDefinition("atlas", "item.raidpack.legacy_armor_atlas", "atlas", "atlas_diff.png", "atlas.png", stat("atlas")),
            new LegacyArmorDefinition("berill", "item.raidpack.legacy_armor_berill", "berill", "berill_diff.png", "berill.png", stat("berill")),
            new LegacyArmorDefinition("bover", "item.raidpack.legacy_armor_bover", "bover", "bover_diff.png", "bover.png", stat("bover")),
            new LegacyArmorDefinition("bover_balon", "item.raidpack.legacy_armor_bover_balon", "bover", "bover_diff.png", "bover_balon.png", stat("bover_balon")),
            new LegacyArmorDefinition("bronj", "item.raidpack.legacy_armor_bronj", "bronj", "bronj_diff.png", "bronj.png", stat("bronj")),
            new LegacyArmorDefinition("bulat", "item.raidpack.legacy_armor_bulat", "bulat", "bulat_diff.png", "bulat.png", stat("bulat")),
            new LegacyArmorDefinition("gorka", "item.raidpack.legacy_armor_gorka", "gorka", "gorka.png", "gorka.png", stat("gorka")),
            new LegacyArmorDefinition("kyrtka", "item.raidpack.legacy_armor_kyrtka", "kyrtka", "kyrtka_layer_1.png", "kyrtka.png", stat("kyrtka")),
            new LegacyArmorDefinition("legion", "item.raidpack.legacy_armor_legion", "legion", "legion_diff.png", "legion.png", stat("legion")),
            new LegacyArmorDefinition("ozk", "item.raidpack.legacy_armor_ozk", "ozk", "ozk_diff.png", "ozk.png", stat("ozk")),
            new LegacyArmorDefinition("rigel", "item.raidpack.legacy_armor_rigel", "rigel", "world_diff.png", "rigel.png", stat("rigel")),
            new LegacyArmorDefinition("seva", "item.raidpack.legacy_armor_seva", "seva", "seva_diff.png", "seva.png", stat("seva")),
            new LegacyArmorDefinition("tonga", "item.raidpack.legacy_armor_tonga", "tonga", "tonga.png", "tonga.png", stat("tonga")),
            new LegacyArmorDefinition("zarya", "item.raidpack.legacy_armor_zarya", "zarya", "zarya_diff.png", "zarya.png", stat("zarya")),
            new LegacyArmorDefinition("zivcas", "item.raidpack.legacy_armor_zivcas", "zivcas", "zivcas.png", "zivcas.png", stat("zivcas"))
    );

    /** Identical armor textures deduplicated onto a single shared directory. */
    private static final Map<String, String> SHARED_TEXTURE_DIRS = Map.ofEntries(
            Map.entry("sc2019_25001", "sc2019_25000"),
            Map.entry("sc2019_25010", "sc2019_25002"),
            Map.entry("sc2019_25011", "sc2019_25004"),
            Map.entry("sc2019_25035", "sc2019_25034"),
            Map.entry("sc2019_25039", "sc2019_25038"),
            Map.entry("sc2019_25082", "sc2019_25081"),
            Map.entry("sc2019_25092", "sc2019_25091"),
            Map.entry("sc2019_25102", "sc2019_25101"),
            Map.entry("sc2019_25112", "sc2019_25111"),
            Map.entry("sc2019_25122", "sc2019_25121"),
            Map.entry("sc2019_25306", "sc2019_25303")
    );

    public static final List<LegacyArmorDefinition> DEFINITIONS = makeDefinitions();

    private static String textureDir(String modelId) {
        return SHARED_TEXTURE_DIRS.getOrDefault(modelId, modelId);
    }

    private static List<LegacyArmorDefinition> makeDefinitions() {
        List<LegacyArmorDefinition> result = new ArrayList<>();
        for (LegacyArmorDefinition base : BASE_DEFINITIONS) {
            String modelId = Stalcraft2019ArmorData.modelId(base.id());
            result.add(new LegacyArmorDefinition(base.id(), base.displayName(), textureDir(modelId),
                    "texture.png", base.iconFile(), base.stats()));
        }
        for (Stalcraft2019ArmorData.Addition addition : Stalcraft2019ArmorData.ADDITIONS) {
            ArmorProfile profile = Objects.requireNonNull(ArmorProfile.get(addition.id()),
                    "missing suit profile: " + addition.id());
            ArmorStats stats = profile.stats();
            result.add(new LegacyArmorDefinition(addition.id(), addition.name(), textureDir(addition.id()),
                    "texture.png", addition.id() + ".png", stats));
        }
        return List.copyOf(result);
    }

    private LegacyArmorBalance() {
    }

    /** Item stats are the exact same final block used to calculate the shop price. */
    private static ArmorStats stat(String baseId) {
        return Objects.requireNonNull(ArmorProfile.get(baseId), "unknown reference: " + baseId).stats();
    }

    /** Finds the suit definition by id, or {@code null} when unknown. */
    public static LegacyArmorDefinition definition(String id) {
        if (id == null) {
            return null;
        }
        for (LegacyArmorDefinition definition : DEFINITIONS) {
            if (definition.id().equals(id)) {
                return definition;
            }
        }
        return null;
    }
}
