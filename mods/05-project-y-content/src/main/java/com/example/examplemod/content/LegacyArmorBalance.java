package com.example.examplemod.content;

import com.example.examplemod.armor.ArmorStats;

import java.util.List;

/**
 * Pure balance data for the 28 OFT Legacy suits: no Forge registries, no
 * items, safe to load in plain-JVM unit tests.
 *
 * <p>Balance triangle (STALKER-like, no single best suit):</p>
 * <ul>
 *   <li>scouts/cloth ({@code kyrtka}, {@code gorka}, {@code tonga},
 *   {@code albatros_scout}, {@code abo}) — cheap, weak bullets, modest claws;</li>
 *   <li>stalkers/mid ({@code zarya}, {@code alba_l}, {@code ao1}–{@code ao3},
 *   {@code dio}, {@code atlas}, {@code alba_m}, {@code rigel}) — balanced;</li>
 *   <li>assault ({@code bronj}, {@code bover}, {@code legion},
 *   {@code berill}, {@code zivcas}, {@code ao4}–{@code ao5}, {@code alba_h},
 *   {@code altyn}, {@code bulat}) — bullets and claws first, infections leak;</li>
 *   <li>science/chem ({@code ozk}, {@code seva}, {@code zseva},
 *   {@code bover_balon}) — infections first, physics suffers. {@code bronj}
 *   is the mirror: pure bullet vest with zero chem sealing.</li>
 * </ul>
 *
 * <p>Numbers per suit: vanilla {@code defense} 2..10 (chest only),
 * {@code toughness} 0..3.5, extra {@code bullet} 0.05..0.65, extra
 * {@code mutant} 0.10..0.60, infections 0..0.85 (never immune, 5% floor in
 * {@link ArmorStats}). Tradeoffs are deliberate: {@code altyn} outshoots
 * {@code bulat} but leaks chem; {@code zseva} seals chem but yields claws;
 * {@code bronj} stops bullets and nothing else.</p>
 */
public final class LegacyArmorBalance {
    // defense, toughness, knockback, durability, bullet, mutant, bio, thermal, radiation, psi
    public static final List<LegacyArmorDefinition> DEFINITIONS = List.of(
            // --- Scouts / cloth: cheap entry, weak vs bullets ---
            new LegacyArmorDefinition("abo", "АБО", "abo", "abo_diff.png", "abo.png",
                    new ArmorStats(4, 0.5F, 0.0F, 350, 0.15F, 0.15F, 0.15F, 0.10F, 0.15F, 0.10F)),
            new LegacyArmorDefinition("alba_h", "Альба H", "alba_h", "alba_h.png", "alba_h.png",
                    new ArmorStats(8, 2.5F, 0.1F, 720, 0.58F, 0.52F, 0.30F, 0.25F, 0.30F, 0.20F)),
            new LegacyArmorDefinition("alba_l", "Альба L", "alba_l", "alba_l.png", "alba_l.png",
                    new ArmorStats(4, 0.5F, 0.0F, 380, 0.20F, 0.25F, 0.15F, 0.15F, 0.15F, 0.10F)),
            new LegacyArmorDefinition("alba_m", "Альба M", "alba_m", "albam_diff.png", "alba_m.png",
                    new ArmorStats(6, 1.5F, 0.05F, 500, 0.38F, 0.35F, 0.25F, 0.20F, 0.25F, 0.15F)),
            new LegacyArmorDefinition("albatros_scout", "Альбатрос — разведчик", "albatros_scout", "albatros_scout_diff.png", "albatros_scout.png",
                    new ArmorStats(3, 0.0F, 0.0F, 320, 0.10F, 0.20F, 0.20F, 0.15F, 0.20F, 0.15F)),
            // --- Heavy assault top: best bullet, weak chem ---
            new LegacyArmorDefinition("altyn", "Алтын", "altyn", "altyn_diff.png", "altyn.png",
                    new ArmorStats(9, 3.0F, 0.1F, 800, 0.65F, 0.50F, 0.25F, 0.20F, 0.25F, 0.15F)),
            // --- AO family: steady ladder light -> heavy ---
            new LegacyArmorDefinition("ao1", "АО-1", "ao1", "ao1_diff.png", "ao1.png",
                    new ArmorStats(4, 0.5F, 0.0F, 400, 0.22F, 0.22F, 0.20F, 0.15F, 0.20F, 0.10F)),
            new LegacyArmorDefinition("ao2", "АО-2", "ao2", "ao2_diff.png", "ao2.png",
                    new ArmorStats(5, 1.0F, 0.05F, 450, 0.30F, 0.28F, 0.25F, 0.20F, 0.25F, 0.15F)),
            new LegacyArmorDefinition("ao3", "АО-3", "ao3", "ao3_diff.png", "ao3.png",
                    new ArmorStats(6, 1.5F, 0.05F, 520, 0.40F, 0.38F, 0.30F, 0.25F, 0.30F, 0.20F)),
            new LegacyArmorDefinition("ao4", "АО-4", "ao4", "ao4_diff.png", "ao4.png",
                    new ArmorStats(8, 2.5F, 0.1F, 700, 0.55F, 0.50F, 0.35F, 0.30F, 0.35F, 0.25F)),
            new LegacyArmorDefinition("ao5", "АО-5", "ao5", "ao5_diff.png", "ao5.png",
                    new ArmorStats(9, 3.0F, 0.1F, 800, 0.60F, 0.55F, 0.40F, 0.35F, 0.40F, 0.30F)),
            new LegacyArmorDefinition("atlas", "Атлас", "atlas", "atlas_diff.png", "atlas.png",
                    new ArmorStats(5, 1.0F, 0.05F, 480, 0.32F, 0.30F, 0.30F, 0.25F, 0.30F, 0.20F)),
            new LegacyArmorDefinition("berill", "Берилл", "berill", "berill_diff.png", "berill.png",
                    new ArmorStats(7, 2.0F, 0.05F, 600, 0.50F, 0.40F, 0.35F, 0.30F, 0.35F, 0.20F)),
            new LegacyArmorDefinition("bover", "Боец в ОВЕР", "bover", "bover_diff.png", "bover.png",
                    new ArmorStats(6, 1.5F, 0.05F, 500, 0.35F, 0.35F, 0.25F, 0.20F, 0.25F, 0.15F)),
            new LegacyArmorDefinition("bover_balon", "Боец в ОВЕР — баллон", "bover", "bover_diff.png", "bover_balon.png",
                    new ArmorStats(6, 1.5F, 0.05F, 520, 0.33F, 0.33F, 0.45F, 0.35F, 0.45F, 0.25F)),
            // Pure bullet vest: stops lead, seals nothing.
            new LegacyArmorDefinition("bronj", "Бронежилет", "bronj", "bronj_diff.png", "bronj.png",
                    new ArmorStats(6, 1.0F, 0.05F, 400, 0.45F, 0.20F, 0.0F, 0.0F, 0.0F, 0.0F)),
            // Top tank: best claws, near-best bullets, mid chem.
            new LegacyArmorDefinition("bulat", "Булат", "bulat", "bulat_diff.png", "bulat.png",
                    new ArmorStats(10, 3.5F, 0.1F, 900, 0.62F, 0.60F, 0.40F, 0.35F, 0.40F, 0.30F)),
            new LegacyArmorDefinition("dio", "ДИО", "dio", "dio_diff.png", "dio.png",
                    new ArmorStats(5, 1.0F, 0.05F, 450, 0.30F, 0.30F, 0.20F, 0.20F, 0.20F, 0.15F)),
            new LegacyArmorDefinition("gorka", "Горка", "gorka", "gorka.png", "gorka.png",
                    new ArmorStats(3, 0.0F, 0.0F, 300, 0.10F, 0.15F, 0.10F, 0.10F, 0.10F, 0.05F)),
            // Rookie jacket: weakest overall, still better than naked vs claws.
            new LegacyArmorDefinition("kyrtka", "Куртка", "kyrtka", "kyrtka_layer_1.png", "kyrtka.png",
                    new ArmorStats(2, 0.0F, 0.0F, 250, 0.05F, 0.10F, 0.05F, 0.05F, 0.05F, 0.0F)),
            new LegacyArmorDefinition("legion", "Легион", "legion", "legion_diff.png", "legion.png",
                    new ArmorStats(7, 2.0F, 0.05F, 600, 0.45F, 0.40F, 0.30F, 0.25F, 0.30F, 0.20F)),
            // Chem cloak: seals bio/radiation, cardboard vs bullets.
            new LegacyArmorDefinition("ozk", "ОЗК", "ozk", "ozk_diff.png", "ozk.png",
                    new ArmorStats(3, 0.0F, 0.0F, 350, 0.05F, 0.10F, 0.75F, 0.50F, 0.75F, 0.30F)),
            new LegacyArmorDefinition("rigel", "Ригель", "rigel", "world_diff.png", "rigel.png",
                    new ArmorStats(6, 1.5F, 0.05F, 520, 0.38F, 0.35F, 0.35F, 0.30F, 0.35F, 0.25F)),
            new LegacyArmorDefinition("seva", "СЕВА", "seva", "seva_diff.png", "seva.png",
                    new ArmorStats(5, 1.0F, 0.05F, 500, 0.25F, 0.20F, 0.70F, 0.65F, 0.70F, 0.60F)),
            new LegacyArmorDefinition("tonga", "Тонга", "tonga", "tonga.png", "tonga.png",
                    new ArmorStats(3, 0.0F, 0.0F, 300, 0.10F, 0.20F, 0.10F, 0.10F, 0.10F, 0.05F)),
            new LegacyArmorDefinition("zarya", "Заря", "zarya", "zarya_diff.png", "zarya.png",
                    new ArmorStats(4, 0.5F, 0.0F, 380, 0.20F, 0.20F, 0.25F, 0.20F, 0.25F, 0.15F)),
            // Western plate: strong lead, poor sealing — mirror of science suits.
            new LegacyArmorDefinition("zivcas", "ZIVCAS", "zivcas", "zivcas.png", "zivcas.png",
                    new ArmorStats(7, 2.0F, 0.05F, 580, 0.52F, 0.35F, 0.15F, 0.15F, 0.15F, 0.10F)),
            // Top science: best sealing, decent physics, yields claws to Bulat.
            new LegacyArmorDefinition("zseva", "Z-СЕВА", "zseva", "zseva_diff.png", "placeholder.png",
                    new ArmorStats(6, 2.0F, 0.05F, 650, 0.35F, 0.30F, 0.85F, 0.80F, 0.85F, 0.75F))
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
