package com.example.examplemod.content;

import com.example.examplemod.armor.ArmorProfile;
import com.example.examplemod.armor.ArmorStats;
import com.example.examplemod.armor.Stalcraft2019ArmorData;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Models and icons bound to the shared final stats in ArmorProfile. */
public final class LegacyArmorBalance {
    // knockback, durability, bullet, mutant, bio, thermal, radiation, psi
    private static final List<LegacyArmorDefinition> BASE_DEFINITIONS = List.of(
            new LegacyArmorDefinition("alba_h", "Альба H", "alba_h", "alba_h.png", "alba_h.png", stat("alba_h")),
            new LegacyArmorDefinition("alba_l", "Альба L", "alba_l", "alba_l.png", "alba_l.png", stat("alba_l")),
            new LegacyArmorDefinition("alba_m", "Альба M", "alba_m", "albam_diff.png", "alba_m.png", stat("alba_m")),
            new LegacyArmorDefinition("albatros_scout", "Альбатрос — разведчик", "albatros_scout", "albatros_scout_diff.png", "albatros_scout.png", stat("albatros_scout")),
            new LegacyArmorDefinition("altyn", "Алтын", "altyn", "altyn_diff.png", "altyn.png", stat("altyn")),
            new LegacyArmorDefinition("ao1", "Артефактный охотник М1", "ao1", "ao1_diff.png", "ao1.png", stat("ao1")),
            new LegacyArmorDefinition("ao2", "Артефактный охотник М2", "ao2", "ao2_diff.png", "ao2.png", stat("ao2")),
            new LegacyArmorDefinition("ao3", "Артефактный охотник М3", "ao3", "ao3_diff.png", "ao3.png", stat("ao3")),
            new LegacyArmorDefinition("ao4", "Артефактный охотник М4", "ao4", "ao4_diff.png", "ao4.png", stat("ao4")),
            new LegacyArmorDefinition("ao5", "Артефактный охотник М5", "ao5", "ao5_diff.png", "ao5.png", stat("ao5")),
            new LegacyArmorDefinition("atlas", "Атлас", "atlas", "atlas_diff.png", "atlas.png", stat("atlas")),
            new LegacyArmorDefinition("berill", "Берилл", "berill", "berill_diff.png", "berill.png", stat("berill")),
            new LegacyArmorDefinition("bover", "Боец в ОВЕР", "bover", "bover_diff.png", "bover.png", stat("bover")),
            new LegacyArmorDefinition("bover_balon", "Боец в ОВЕР — баллон", "bover", "bover_diff.png", "bover_balon.png", stat("bover_balon")),
            new LegacyArmorDefinition("bronj", "Бронежилет", "bronj", "bronj_diff.png", "bronj.png", stat("bronj")),
            new LegacyArmorDefinition("bulat", "Булат", "bulat", "bulat_diff.png", "bulat.png", stat("bulat")),
            new LegacyArmorDefinition("gorka", "Горка", "gorka", "gorka.png", "gorka.png", stat("gorka")),
            new LegacyArmorDefinition("kyrtka", "Куртка", "kyrtka", "kyrtka_layer_1.png", "kyrtka.png", stat("kyrtka")),
            new LegacyArmorDefinition("legion", "Легион", "legion", "legion_diff.png", "legion.png", stat("legion")),
            new LegacyArmorDefinition("ozk", "ОЗК", "ozk", "ozk_diff.png", "ozk.png", stat("ozk")),
            new LegacyArmorDefinition("rigel", "Ригель", "rigel", "world_diff.png", "rigel.png", stat("rigel")),
            new LegacyArmorDefinition("seva", "СЕВА", "seva", "seva_diff.png", "seva.png", stat("seva")),
            new LegacyArmorDefinition("tonga", "Тонга", "tonga", "tonga.png", "tonga.png", stat("tonga")),
            new LegacyArmorDefinition("zarya", "Заря", "zarya", "zarya_diff.png", "zarya.png", stat("zarya")),
            new LegacyArmorDefinition("zivcas", "ZIVCAS", "zivcas", "zivcas.png", "zivcas.png", stat("zivcas"))
    );

    public static final List<LegacyArmorDefinition> DEFINITIONS = makeDefinitions();

    private static List<LegacyArmorDefinition> makeDefinitions() {
        List<LegacyArmorDefinition> result = new ArrayList<>();
        for (LegacyArmorDefinition base : BASE_DEFINITIONS) {
            String modelId = Stalcraft2019ArmorData.modelId(base.id());
            result.add(new LegacyArmorDefinition(base.id(), base.displayName(), modelId,
                    "texture.png", base.iconFile(), base.stats()));
        }
        for (Stalcraft2019ArmorData.Addition addition : Stalcraft2019ArmorData.ADDITIONS) {
            ArmorProfile profile = Objects.requireNonNull(ArmorProfile.get(addition.id()),
                    "missing suit profile: " + addition.id());
            ArmorStats stats = profile.stats();
            result.add(new LegacyArmorDefinition(addition.id(), addition.name(), addition.id(),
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
