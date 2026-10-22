package com.example.examplemod.content;

import com.example.examplemod.armor.ArmorStats;

import java.util.List;

/**
 * Pure balance data for the 25 OFT Legacy suits: no Forge registries, no
 * items, safe to load in plain-JVM unit tests.
 *
 * <p>Combat suits prioritize plates and rupture protection. Combined suits
 * trade some physical protection for environmental protection; AO-1..5 are
 * artifact-hunter suits with a combat bias. Scientific suits prioritize
 * sealing and breathing systems over plates. Clothing (Kyrtka, Gorka) is the
 * non-armor starter class: the numbers stay as light padding, but these suits
 * are not sold or shown as combat armor. Open faces and helmets without
 * filters do not confer chemical sealing. A filter is weaker than a sealed
 * closed-circuit suit; psi shielding is independent of breathing equipment.</p>
 *
 * <p>Legion is the Master combat anchor, Rigel the high-protection combined
 * anchor, and СЕВА the top scientific sealer. Classes, breathing equipment,
 * prices and ranks live in the shared ArmorProfile catalog. Direct damage
 * reduction stays below full immunity; contamination levels follow the
 * existing 30/60/90% ladder in {@link ArmorStats}.</p>
 */
public final class LegacyArmorBalance {
    // knockback, durability, bullet, mutant, bio, thermal, radiation, psi
    public static final List<LegacyArmorDefinition> DEFINITIONS = List.of(
            // Equipment and coverage are assessed from the shipped suit models/icons.
            new LegacyArmorDefinition("alba_h", "Альба H", "alba_h", "alba_h.png", "alba_h.png",
                    new ArmorStats(0.10F, 800, 0.60F, 0.54F, 0.50F, 0.45F, 0.50F, 0.25F)),
            new LegacyArmorDefinition("alba_l", "Альба L", "alba_l", "alba_l.png", "alba_l.png",
                    new ArmorStats(0.05F, 520, 0.40F, 0.38F, 0.15F, 0.30F, 0.15F, 0.05F)),
            new LegacyArmorDefinition("alba_m", "Альба M", "alba_m", "albam_diff.png", "alba_m.png",
                    new ArmorStats(0.08F, 650, 0.50F, 0.46F, 0.45F, 0.40F, 0.45F, 0.20F)),
            new LegacyArmorDefinition("albatros_scout", "Альбатрос — разведчик", "albatros_scout", "albatros_scout_diff.png", "albatros_scout.png",
                    new ArmorStats(0.05F, 650, 0.45F, 0.40F, 0.75F, 0.65F, 0.75F, 0.50F)),
            // Heavy helmet and plates, without a gas mask.
            new LegacyArmorDefinition("altyn", "Алтын", "altyn", "altyn_diff.png", "altyn.png",
                    new ArmorStats(0.12F, 900, 0.63F, 0.58F, 0.15F, 0.25F, 0.15F, 0.10F)),
            // Artifact hunters: modest plates, progressively better environmental protection.
            new LegacyArmorDefinition("ao1", "АО-1", "ao1", "ao1_diff.png", "ao1.png",
                    new ArmorStats(0.00F, 380, 0.20F, 0.24F, 0.25F, 0.25F, 0.25F, 0.10F)),
            new LegacyArmorDefinition("ao2", "АО-2", "ao2", "ao2_diff.png", "ao2.png",
                    new ArmorStats(0.03F, 450, 0.26F, 0.28F, 0.45F, 0.35F, 0.45F, 0.25F)),
            new LegacyArmorDefinition("ao3", "АО-3", "ao3", "ao3_diff.png", "ao3.png",
                    new ArmorStats(0.05F, 550, 0.32F, 0.32F, 0.60F, 0.50F, 0.60F, 0.40F)),
            new LegacyArmorDefinition("ao4", "АО-4", "ao4", "ao4_diff.png", "ao4.png",
                    new ArmorStats(0.06F, 650, 0.40F, 0.38F, 0.75F, 0.65F, 0.75F, 0.50F)),
            new LegacyArmorDefinition("ao5", "АО-5", "ao5", "ao5_diff.png", "ao5.png",
                    new ArmorStats(0.08F, 750, 0.46F, 0.44F, 0.85F, 0.75F, 0.85F, 0.60F)),
            new LegacyArmorDefinition("atlas", "Атлас", "atlas", "atlas_diff.png", "atlas.png",
                    new ArmorStats(0.04F, 500, 0.32F, 0.32F, 0.55F, 0.45F, 0.55F, 0.30F)),
            new LegacyArmorDefinition("berill", "Берилл", "berill", "berill_diff.png", "berill.png",
                    new ArmorStats(0.08F, 650, 0.52F, 0.45F, 0.15F, 0.25F, 0.15F, 0.05F)),
            // Open protective overalls; the tank version adds a sealed mask and hoses.
            new LegacyArmorDefinition("bover", "Боец в ОВЕР", "bover", "bover_diff.png", "bover.png",
                    new ArmorStats(0.00F, 330, 0.10F, 0.18F, 0.25F, 0.30F, 0.25F, 0.05F)),
            new LegacyArmorDefinition("bover_balon", "Боец в ОВЕР — баллон", "bover", "bover_diff.png", "bover_balon.png",
                    new ArmorStats(0.02F, 550, 0.18F, 0.22F, 0.85F, 0.65F, 0.85F, 0.30F)),
            // Pure bullet vest: stops lead, seals nothing.
            new LegacyArmorDefinition("bronj", "Бронежилет", "bronj", "bronj_diff.png", "bronj.png",
                    new ArmorStats(0.05F, 420, 0.45F, 0.20F, 0.0F, 0.0F, 0.0F, 0.0F)),
            // Heavy filtered assault suit; environmental protection stays below combined suits.
            new LegacyArmorDefinition("bulat", "Булат", "bulat", "bulat_diff.png", "bulat.png",
                    new ArmorStats(0.12F, 1000, 0.60F, 0.58F, 0.50F, 0.45F, 0.50F, 0.25F)),
            new LegacyArmorDefinition("gorka", "Горка", "gorka", "gorka.png", "gorka.png",
                    new ArmorStats(0.00F, 300, 0.08F, 0.15F, 0.05F, 0.10F, 0.05F, 0.00F)),
            // Rookie jacket: weakest overall, still better than naked vs claws.
            new LegacyArmorDefinition("kyrtka", "Куртка", "kyrtka", "kyrtka_layer_1.png", "kyrtka.png",
                    new ArmorStats(0.00F, 250, 0.05F, 0.10F, 0.00F, 0.05F, 0.00F, 0.00F)),
            // Legend combat armor: the heaviest plate coverage in the line-up.
            new LegacyArmorDefinition("legion", "Легион", "legion", "legion_diff.png", "legion.png",
                    new ArmorStats(0.15F, 1100, 0.65F, 0.60F, 0.55F, 0.50F, 0.55F, 0.35F)),
            // Chem cloak: seals bio/radiation, cardboard vs bullets.
            new LegacyArmorDefinition("ozk", "ОЗК", "ozk", "ozk_diff.png", "ozk.png",
                    new ArmorStats(0.00F, 350, 0.05F, 0.12F, 0.75F, 0.45F, 0.75F, 0.10F)),
            // Armored combined suit: high combat and anomaly protection, below science sealing.
            new LegacyArmorDefinition("rigel", "Ригель", "rigel", "world_diff.png", "rigel.png",
                    new ArmorStats(0.10F, 850, 0.55F, 0.50F, 0.75F, 0.70F, 0.75F, 0.65F)),
            new LegacyArmorDefinition("seva", "СЕВА", "seva", "seva_diff.png", "seva.png",
                    new ArmorStats(0.03F, 650, 0.28F, 0.28F, 0.90F, 0.80F, 0.90F, 0.75F)),
            // Sealed visor suit, not a novice cloth jacket.
            new LegacyArmorDefinition("tonga", "Тонга", "tonga", "tonga.png", "tonga.png",
                    new ArmorStats(0.02F, 600, 0.22F, 0.24F, 0.90F, 0.85F, 0.90F, 0.70F)),
            new LegacyArmorDefinition("zarya", "Заря", "zarya", "zarya_diff.png", "zarya.png",
                    new ArmorStats(0.02F, 380, 0.24F, 0.26F, 0.10F, 0.20F, 0.10F, 0.05F)),
            // Armored sealed system: costly Master combined suit.
            new LegacyArmorDefinition("zivcas", "ZIVCAS", "zivcas", "zivcas.png", "zivcas.png",
                    new ArmorStats(0.10F, 900, 0.58F, 0.52F, 0.80F, 0.70F, 0.80F, 0.65F))
    );

    private LegacyArmorBalance() {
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
