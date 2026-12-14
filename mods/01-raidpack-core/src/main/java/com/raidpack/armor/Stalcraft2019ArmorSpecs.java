package com.raidpack.armor;

import com.raidpack.pda.RatingProgression.Rank;

import java.util.Map;
import java.util.Objects;

/**
 * Appearance-based specializations of the 121 imported suits. Rank and class
 * overrides describe the equipment; ArmorProfile constrains the resulting
 * stats to ArmorBalanceRules and prices them with the common formula.
 */
public final class Stalcraft2019ArmorSpecs {
    /** Visible role of a suit, judged from its model; titles live in lang files. */
    public enum Spec {
        PLATES(0.05F, 0.10F, 150, -0.05F, -0.05F, -0.05F, 0.00F, "armor.raidpack.spec.plates"),
        SIEGE(0.07F, 0.12F, 300, -0.08F, -0.08F, -0.08F, -0.10F, "armor.raidpack.spec.siege"),
        EXO(0.05F, 0.10F, 450, -0.04F, -0.06F, -0.04F, -0.05F, "armor.raidpack.spec.exo"),
        SCOUT(-0.10F, -0.08F, -200, 0.00F, 0.05F, 0.00F, 0.05F, "armor.raidpack.spec.scout"),
        FIELD(-0.03F, 0.05F, -100, 0.05F, 0.05F, 0.05F, 0.00F, "armor.raidpack.spec.field"),
        HAZMAT(-0.05F, 0.00F, -50, 0.12F, 0.05F, 0.12F, 0.05F, "armor.raidpack.spec.hazmat"),
        SEALED(-0.05F, 0.00F, 0, 0.10F, 0.08F, 0.10F, 0.05F, "armor.raidpack.spec.sealed"),
        SCIENCE(-0.03F, 0.00F, -100, 0.08F, 0.05F, 0.08F, 0.10F, "armor.raidpack.spec.science"),
        LIGHT(-0.05F, -0.03F, -80, 0.03F, 0.00F, 0.03F, 0.00F, "armor.raidpack.spec.light"),
        CIVIL(-0.15F, -0.10F, -150, -0.05F, -0.05F, -0.05F, 0.00F, "armor.raidpack.spec.civil");

        private final float dBullet;
        private final float dMutant;
        private final int dDurability;
        private final float dBio;
        private final float dThermal;
        private final float dRad;
        private final float dPsi;
        private final String titleKey;

        Spec(float dBullet, float dMutant, int dDurability,
             float dBio, float dThermal, float dRad, float dPsi, String titleKey) {
            this.dBullet = dBullet;
            this.dMutant = dMutant;
            this.dDurability = dDurability;
            this.dBio = dBio;
            this.dThermal = dThermal;
            this.dRad = dRad;
            this.dPsi = dPsi;
            this.titleKey = titleKey;
        }

        public final String titleKey() {
            return titleKey;
        }
    }

    /** Per-suit specialization, optional role/gear overrides and subtle stat shading; never a price override. */
    public record Row(Spec spec, Rank rank, ArmorProfile.SuitClass suitClass, int tweak,
                      ArmorProfile.Breathing breathing, ArmorProfile.WeightClass weight,
                      ArmorProfile.HeadProtection head,
                      float dBullet, float dMutant, float dBio, float dThermal, float dRad, float dPsi) {
        public Row {
            Objects.requireNonNull(spec, "spec");
        }

        public Row(Spec spec) {
            this(spec, null, null, 0, null, null, null, 0, 0, 0, 0, 0, 0);
        }

        public Row(Spec spec, int tweak) {
            this(spec, null, null, tweak, null, null, null, 0, 0, 0, 0, 0, 0);
        }

        public Row(Spec spec, Rank rank, ArmorProfile.SuitClass suitClass, int tweak) {
            this(spec, rank, suitClass, tweak, null, null, null, 0, 0, 0, 0, 0, 0);
        }

        public Row withBreathing(ArmorProfile.Breathing b) {
            return new Row(spec, rank, suitClass, tweak, b, weight, head, dBullet, dMutant, dBio, dThermal, dRad, dPsi);
        }

        public Row withWeight(ArmorProfile.WeightClass w) {
            return new Row(spec, rank, suitClass, tweak, breathing, w, head, dBullet, dMutant, dBio, dThermal, dRad, dPsi);
        }

        public Row withHead(ArmorProfile.HeadProtection h) {
            return new Row(spec, rank, suitClass, tweak, breathing, weight, h, dBullet, dMutant, dBio, dThermal, dRad, dPsi);
        }

        public Row shade(float bullet, float mutant, float bio, float thermal, float rad, float psi) {
            return new Row(spec, rank, suitClass, tweak, breathing, weight, head,
                    dBullet + bullet, dMutant + mutant, dBio + bio, dThermal + thermal, dRad + rad, dPsi + psi);
        }
    }

    /** Direct damage stays under the legion anchor; durability keeps suits repairable. */
    private static final float MAX_BULLET = 0.65F;
    private static final float MAX_MUTANT = 0.60F;

    private static final Map<String, Row> ROWS = Map.ofEntries(
            // Novice clothing & early light suits
            Map.entry("25001", r(Spec.CIVIL, 30).shade(0.02F, 0.06F, 0.00F, 0.05F, 0.00F, 0.00F)), // Куртка с повязкой — no longer zero stats
            Map.entry("25002", r(Spec.CIVIL)), // Бандитская куртка — gorka / NOVICE / CLOTHING
            Map.entry("25003", r(Spec.FIELD).shade(0.01F, 0.00F, 0.02F, 0.00F, 0.02F, 0.00F)), // Охотничий костюм — slightly better bullets/env
            Map.entry("25004", r(Spec.LIGHT)), // Кожаная куртка — gorka / NOVICE / CLOTHING
            Map.entry("25005", r(Spec.FIELD, -40).shade(-0.01F, 0.03F, 0.00F, 0.03F, 0.00F, 0.00F)), // Костюм «Ловчий» — anti-mutant focus
            Map.entry("25006", r(Spec.HAZMAT)), // Дождевик — kyrtka / NOVICE / CLOTHING
            Map.entry("25009", r(Spec.SCOUT, 40)), // Маскировочный костюм — gorka / NOVICE / CLOTHING
            Map.entry("25010", r(Spec.PLATES)), // Укреплённая куртка — gorka / NOVICE / CLOTHING
            Map.entry("25011", new Row(Spec.FIELD, null, ArmorProfile.SuitClass.COMBINED, 0).withWeight(ArmorProfile.WeightClass.LIGHT)), // Аномальная кожанка
            Map.entry("25013", r(Spec.FIELD, -80).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.LIGHT).withHead(ArmorProfile.HeadProtection.LIGHT).shade(0.02F, -0.02F, 0.12F, 0.00F, 0.12F, 0.03F)), // ЗК-1 «Отмычка»
            // Veteran combat trio: Vorsa (mutants), Hoplite (pure plates), Sokol (lighter/balanced)
            Map.entry("25020", r(Spec.PLATES, -40).withWeight(ArmorProfile.WeightClass.MEDIUM).shade(-0.09F, -0.10F, 0.04F, 0.08F, 0.04F, 0.02F)), // Защитный костюм «Ворса»
            Map.entry("25021", r(Spec.PLATES, 20).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.HEAVY).shade(0.00F, -0.14F, 0.24F, 0.00F, 0.24F, 0.00F)), // Бронекостюм «Гоплит»
            // Veteran combat pair: Trapper (mutant hunter) vs Peresmeshnik (ballistic/psi)
            Map.entry("25022", r(Spec.HAZMAT, -20).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.MEDIUM).withHead(ArmorProfile.HeadProtection.LIGHT).shade(-0.03F, 0.00F, 0.10F, 0.06F, 0.10F, 0.00F)), // Костюм «Траппер»
            Map.entry("25030", r(Spec.SEALED).withBreathing(ArmorProfile.Breathing.CLOSED_CIRCUIT).withHead(ArmorProfile.HeadProtection.LIGHT).shade(0.00F, 0.00F, 0.17F, 0.00F, 0.17F, 0.05F)), // ИП-4м — ao1 / EXPERIENCED / COMBINED
            // Novice cloaks: Cloak (balanced/env) vs Bandit Cloak (slightly tougher vs claws)
            Map.entry("25031", new Row(Spec.CIVIL, Rank.NOVICE, null, 0).shade(0.00F, -0.01F, 0.03F, 0.02F, 0.03F, 0.02F)), // Плащ
            Map.entry("25032", new Row(Spec.CIVIL, Rank.NOVICE, null, -30).shade(0.01F, 0.02F, -0.02F, -0.02F, -0.02F, -0.02F)), // Бандитский плащ
            // Experienced gas-mask pair: Zarya Gas Mask (stronger env) vs Bandit Gas Mask (lighter/claws)
            Map.entry("25034", r(Spec.HAZMAT).withHead(ArmorProfile.HeadProtection.LIGHT).shade(0.00F, -0.02F, 0.06F, 0.04F, 0.06F, 0.02F)), // Комбинезон «Заря» с противогазом
            Map.entry("25035", r(Spec.SEALED).withHead(ArmorProfile.HeadProtection.LIGHT)), // Комбинезон «Заря» c баллонами
            // Experienced Berill pair: Tourist (ballistic + heat) vs Psar (anti-mutant)
            Map.entry("25036", r(Spec.FIELD).withBreathing(ArmorProfile.Breathing.FILTER).withHead(ArmorProfile.HeadProtection.LIGHT).shade(0.00F, -0.04F, 0.13F, 0.05F, 0.13F, 0.02F)), // Комбинезон «Турист»
            Map.entry("25038", r(Spec.HAZMAT, -40).withWeight(ArmorProfile.WeightClass.LIGHT).withHead(ArmorProfile.HeadProtection.LIGHT).shade(0.02F, 0.02F, -0.02F, 0.00F, -0.02F, -0.02F)), // Бандитский костюм с противогазом
            // Experienced Berill-based quartet: Kleptoman (plates), Cherv (mutants), Smorodina (env/psi light), Scout (fast recon)
            Map.entry("25040", r(Spec.SCOUT, 60).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.MEDIUM).withHead(ArmorProfile.HeadProtection.LIGHT).shade(0.03F, -0.01F, 0.15F, -0.03F, 0.15F, -0.02F)), // Костюм «Клептоман»
            Map.entry("25042", r(Spec.SCOUT, -10).withWeight(ArmorProfile.WeightClass.MEDIUM).withHead(ArmorProfile.HeadProtection.ARMORED).shade(-0.01F, 0.06F, 0.00F, 0.00F, 0.00F, -0.02F)), // Бронекостюм «Червь»
            Map.entry("25045", r(Spec.SCOUT, -60).withWeight(ArmorProfile.WeightClass.LIGHT).withHead(ArmorProfile.HeadProtection.LIGHT).shade(-0.03F, -0.02F, 0.08F, 0.06F, 0.08F, 0.08F)), // Маскировочный костюм «Смородина»
            Map.entry("25046", r(Spec.FIELD, -40).withHead(ArmorProfile.HeadProtection.ARMORED).shade(-0.03F, 0.00F, 0.00F, 0.00F, 0.00F, 0.00F)), // Защитный костюм «Псарь»
            Map.entry("25047", r(Spec.SCOUT, -100).withWeight(ArmorProfile.WeightClass.LIGHT).withHead(ArmorProfile.HeadProtection.LIGHT).shade(-0.02F, 0.00F, 0.02F, 0.02F, 0.02F, 0.02F)), // Костюм «Скаут»
            // Veteran Berill pair: Striker (faster/mutant) vs KZ-2 (heavier/ballistic)
            Map.entry("25048", new Row(Spec.PLATES, Rank.VETERAN, null, 0).withWeight(ArmorProfile.WeightClass.MEDIUM).withHead(ArmorProfile.HeadProtection.ARMORED).shade(-0.02F, 0.00F, 0.03F, 0.04F, 0.03F, 0.03F)), // Бронекостюм «Страйкер»
            Map.entry("25051", r(Spec.PLATES).withHead(ArmorProfile.HeadProtection.LIGHT)), // Комбинезон «ЖНЕЦ» — tonga / VETERAN / COMBINED
            // Master heavy assault pair: Voskhod (gas-mask siege) & Gromila (gas-mask exo), both under Legion's 65/60
            Map.entry("25052", new Row(Spec.SIEGE, Rank.MASTER, null, 0).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.HEAVY).withHead(ArmorProfile.HeadProtection.ARMORED).shade(-0.04F, -0.07F, 0.28F, 0.04F, 0.28F, 0.05F)), // Tяжёлый бронекостюм «Восход»
            Map.entry("25053", new Row(Spec.EXO, Rank.MASTER, null, 0).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.SUPER_HEAVY).withHead(ArmorProfile.HeadProtection.ARMORED).shade(-0.01F, 0.00F, 0.25F, 0.03F, 0.25F, 0.00F)), // Tяжёлый бронекостюм «Громила»
            Map.entry("25054", r(Spec.SCIENCE).withHead(ArmorProfile.HeadProtection.LIGHT)), // КИМ-99 «Янтарь» — seva / EXPERIENCED / SCIENTIFIC
            Map.entry("25055", r(Spec.SCIENCE).withHead(ArmorProfile.HeadProtection.LIGHT)), // КИМ-99М — tonga / VETERAN / SCIENTIFIC
            Map.entry("25056", r(Spec.PLATES, -100).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.MEDIUM).withHead(ArmorProfile.HeadProtection.ARMORED).shade(-0.08F, -0.13F, 0.28F, 0.08F, 0.28F, 0.05F)), // Бронекостюм «Сокол»
            Map.entry("25057", r(Spec.HAZMAT, 40).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.HEAVY).withHead(ArmorProfile.HeadProtection.ARMORED).shade(0.01F, -0.06F, 0.13F, 0.00F, 0.13F, 0.07F)), // Бронекостюм «Пересмешник»
            // Master Scientific KIM line: ALL closed-circuit, true Master tier-3 sealing, 6 distinct niches
            Map.entry("25060", r(Spec.SCIENCE, 50).withBreathing(ArmorProfile.Breathing.CLOSED_CIRCUIT).withWeight(ArmorProfile.WeightClass.MEDIUM).withHead(ArmorProfile.HeadProtection.LIGHT).shade(0.02F, 0.02F, 0.04F, 0.09F, 0.04F, 0.08F)), // КИМ-105 «Топаз» — armored all-rounder
            Map.entry("25061", r(Spec.SCIENCE, 0).withBreathing(ArmorProfile.Breathing.CLOSED_CIRCUIT).withWeight(ArmorProfile.WeightClass.MEDIUM).withHead(ArmorProfile.HeadProtection.LIGHT).shade(-0.03F, -0.02F, -0.01F, -0.01F, 0.02F, 0.04F)), // КИМ-113 «Иолит» — radiation specialist (95% rad)
            Map.entry("25062", r(Spec.SCIENCE, -20).withBreathing(ArmorProfile.Breathing.CLOSED_CIRCUIT).withWeight(ArmorProfile.WeightClass.MEDIUM).withHead(ArmorProfile.HeadProtection.LIGHT).shade(-0.04F, -0.02F, 0.02F, -0.05F, -0.01F, 0.02F)), // КИМ-116 «Изумруд» — bio specialist (95% bio)
            Map.entry("25063", r(Spec.SCIENCE, -60).withBreathing(ArmorProfile.Breathing.CLOSED_CIRCUIT).withWeight(ArmorProfile.WeightClass.MEDIUM).withHead(ArmorProfile.HeadProtection.LIGHT).shade(-0.05F, -0.04F, -0.01F, -0.03F, -0.01F, 0.14F)), // КИМ-122 «Аметист» — psi specialist (92% psi)
            Map.entry("25067", r(Spec.HAZMAT).withWeight(ArmorProfile.WeightClass.HEAVY).withHead(ArmorProfile.HeadProtection.ARMORED)), // Защитный костюм «Ош» — legion / MASTER / COMBAT
            // Master Exoskeleton quartet: Jaeger (lighter/mutant), Exo (balanced), Mast (env/anomaly), Mod Exo (max plates/durability)
            Map.entry("25068", r(Spec.EXO, -80).withWeight(ArmorProfile.WeightClass.HEAVY).shade(-0.08F, -0.10F, 0.03F, 0.04F, 0.03F, 0.04F)), // Экзоброня «Егерь»
            Map.entry("25070", r(Spec.EXO, 0).withWeight(ArmorProfile.WeightClass.SUPER_HEAVY).shade(-0.07F, -0.12F, 0.00F, 0.00F, 0.00F, 0.00F)), // Экзоскелет
            Map.entry("25071", r(Spec.EXO, 40).withWeight(ArmorProfile.WeightClass.SUPER_HEAVY).shade(-0.08F, -0.13F, 0.04F, 0.06F, 0.04F, 0.05F)), // Экзоскелет «Масть»
            Map.entry("25076", r(Spec.SIEGE).withWeight(ArmorProfile.WeightClass.HEAVY).withHead(ArmorProfile.HeadProtection.ARMORED)), // Бронекостюм «Пахан» — ao5 / MASTER / COMBINED
            Map.entry("25077", r(Spec.PLATES).withWeight(ArmorProfile.WeightClass.MEDIUM).withHead(ArmorProfile.HeadProtection.ARMORED)), // Бронекостюм «СКАТ-9м» — ao5 / MASTER / COMBINED
            // Master Heavy Siege trio: Centurion (ballistics), Mist Hunter (env/mobility), SBA TANK (max rupture + durability)
            Map.entry("25079", r(Spec.SIEGE, 40).withWeight(ArmorProfile.WeightClass.SUPER_HEAVY).shade(0.00F, -0.15F, 0.00F, 0.00F, 0.00F, 0.00F)), // Бронескелет «Центурион»
            Map.entry("25080", r(Spec.PLATES).withHead(ArmorProfile.HeadProtection.OPEN)), // ПС5-М «Универсальная защита» — zarya / EXPERIENCED / COMBAT
            Map.entry("25081", r(Spec.HAZMAT, -80).withHead(ArmorProfile.HeadProtection.LIGHT)), // ПС5-М с противогазом
            Map.entry("25082", r(Spec.SEALED, 40).withHead(ArmorProfile.HeadProtection.LIGHT)), // ПС5-М с баллонами
            Map.entry("25083", r(Spec.PLATES, 40).withHead(ArmorProfile.HeadProtection.ARMORED)), // ПС6-Б «Берилл»
            Map.entry("25084", r(Spec.PLATES, 40).withHead(ArmorProfile.HeadProtection.LIGHT)), // ПС5-Мд «Универсальная защита»
            Map.entry("25085", new Row(Spec.SIEGE, Rank.MASTER, null, 20).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.HEAVY).shade(-0.03F, -0.01F, 0.28F, 0.04F, 0.28F, 0.04F)), // Tяжёлый бронекостюм «Восход» Долга
            Map.entry("25086", r(Spec.SIEGE, 40).withWeight(ArmorProfile.WeightClass.HEAVY)), // ПСЗ-9д «Броня Долга»
            Map.entry("25087", r(Spec.EXO, 120)), // Экзоскелет Долга
            Map.entry("25090", r(Spec.PLATES, 120).withHead(ArmorProfile.HeadProtection.OPEN)), // Комбинезон «Ветер свободы»
            Map.entry("25091", r(Spec.HAZMAT, -120).withHead(ArmorProfile.HeadProtection.LIGHT)), // «Ветер свободы» с противогазом
            Map.entry("25092", r(Spec.SEALED, 80).withHead(ArmorProfile.HeadProtection.LIGHT)), // «Ветер свободы» с баллонами
            Map.entry("25093", r(Spec.PLATES, 80).withHead(ArmorProfile.HeadProtection.ARMORED)), // Комбинезон «Страж Свободы»
            Map.entry("25094", r(Spec.FIELD).withWeight(ArmorProfile.WeightClass.LIGHT).withHead(ArmorProfile.HeadProtection.LIGHT)), // Комбинезон «Луч Свободы»
            Map.entry("25095", new Row(Spec.SIEGE, Rank.MASTER, null, 40).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.HEAVY).shade(-0.03F, -0.01F, 0.28F, 0.04F, 0.28F, 0.04F)), // Tяжёлый бронекостюм «Восход» Свободы
            Map.entry("25096", r(Spec.PLATES, 80)), // Бронекостюм «Анархия»
            Map.entry("25097", r(Spec.SIEGE, 40)), // Экзоскелет Свободы
            Map.entry("25100", r(Spec.PLATES, 40).withHead(ArmorProfile.HeadProtection.OPEN)), // RS-32 Наёмников
            Map.entry("25101", r(Spec.HAZMAT, -160).withHead(ArmorProfile.HeadProtection.LIGHT)), // RS-32 с противогазом
            Map.entry("25102", r(Spec.SEALED, 120).withHead(ArmorProfile.HeadProtection.LIGHT)), // RS-32 с баллонами
            Map.entry("25103", r(Spec.PLATES, 120).withHead(ArmorProfile.HeadProtection.ARMORED)), // RS-40 Наёмников
            Map.entry("25104", r(Spec.PLATES, 80).withHead(ArmorProfile.HeadProtection.LIGHT)), // RS-53 Наёмников
            Map.entry("25105", new Row(Spec.SIEGE, Rank.MASTER, null, 60).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.HEAVY).shade(-0.03F, -0.01F, 0.28F, 0.04F, 0.28F, 0.04F)), // Tяжёлый бронекостюм «Восход» Наёмников
            Map.entry("25106", r(Spec.PLATES, 40)), // RS-45 Наёмников
            Map.entry("25107", r(Spec.EXO, 160)), // Экзоскелет Наёмников
            Map.entry("25110", r(Spec.PLATES, 80).withHead(ArmorProfile.HeadProtection.OPEN)), // RS-32 Синдиката
            Map.entry("25111", r(Spec.HAZMAT, -200).withHead(ArmorProfile.HeadProtection.LIGHT)), // RS-32 с противогазом
            Map.entry("25112", r(Spec.SEALED, 160).withHead(ArmorProfile.HeadProtection.LIGHT)), // RS-32 с баллонами
            Map.entry("25113", r(Spec.SIEGE).withHead(ArmorProfile.HeadProtection.ARMORED)), // RS-40 Синдиката
            Map.entry("25114", r(Spec.SIEGE).withHead(ArmorProfile.HeadProtection.LIGHT)), // RS-53 Синдиката
            Map.entry("25115", new Row(Spec.SIEGE, Rank.MASTER, null, 80).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.HEAVY).shade(-0.03F, -0.01F, 0.28F, 0.04F, 0.28F, 0.04F)), // Tяжёлый бронекостюм «Восход» Синдиката
            Map.entry("25116", r(Spec.SIEGE, 80).withWeight(ArmorProfile.WeightClass.HEAVY)), // RS-45 Синдиката
            Map.entry("25117", r(Spec.SIEGE, 80)), // Экзоскелет Синдиката
            Map.entry("25120", r(Spec.FIELD, -80).withHead(ArmorProfile.HeadProtection.OPEN)), // Комбинезон «Неофит»
            Map.entry("25121", r(Spec.HAZMAT, 60).withHead(ArmorProfile.HeadProtection.LIGHT)), // «Неофит» с противогазом
            Map.entry("25122", r(Spec.SEALED).withHead(ArmorProfile.HeadProtection.LIGHT)), // «Неофит» с баллонами
            Map.entry("25123", r(Spec.PLATES, 160).withHead(ArmorProfile.HeadProtection.ARMORED)), // Комбинезон «Адепт»
            Map.entry("25124", r(Spec.FIELD).withHead(ArmorProfile.HeadProtection.LIGHT)), // Комбинезон «Послушник»
            Map.entry("25125", new Row(Spec.SIEGE, Rank.MASTER, null, 100).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.HEAVY).shade(-0.03F, -0.01F, 0.28F, 0.04F, 0.28F, 0.04F)), // Tяжёлый бронекостюм «Закат»
            Map.entry("25126", r(Spec.PLATES).withHead(ArmorProfile.HeadProtection.ARMORED)), // Бронекостюм «Проповедник»
            Map.entry("25127", r(Spec.SIEGE, 120)), // Экзоскелет Монолита
            Map.entry("25133", r(Spec.SIEGE, 40).withHead(ArmorProfile.HeadProtection.ARMORED)), // Армейский «Берилл-5М»
            Map.entry("25134", r(Spec.SCOUT).withWeight(ArmorProfile.WeightClass.LIGHT).withHead(ArmorProfile.HeadProtection.LIGHT)), // Бронескелет «Альбатрос-Лазутчик»
            Map.entry("25136", r(Spec.SIEGE).withWeight(ArmorProfile.WeightClass.HEAVY)), // Бронекостюм «Булат» (sc2019)
            Map.entry("25137", r(Spec.PLATES).withWeight(ArmorProfile.WeightClass.HEAVY)), // Бронескелет «Альбатрос-Штурмовик»
            Map.entry("25138", r(Spec.EXO, 200)), // Военный экзоскелет
            Map.entry("25141", new Row(Spec.CIVIL, Rank.NOVICE, ArmorProfile.SuitClass.CLOTHING, -160)), // Тёплый свитер
            Map.entry("25143", new Row(Spec.CIVIL, null, ArmorProfile.SuitClass.CLOTHING, 0).withHead(ArmorProfile.HeadProtection.LIGHT)), // Плащ рассказчика
            Map.entry("25144", r(Spec.PLATES, 80).withBreathing(ArmorProfile.Breathing.FILTER).withHead(ArmorProfile.HeadProtection.LIGHT).shade(0.00F, 0.00F, 0.25F, 0.00F, 0.25F, 0.00F)), // «Незнакомец»
            Map.entry("25145", r(Spec.SCOUT)), // Костюм «Штрих»
            Map.entry("25146", r(Spec.CIVIL, -80).withBreathing(ArmorProfile.Breathing.FILTER).withHead(ArmorProfile.HeadProtection.LIGHT).shade(0.00F, 0.00F, 0.20F, 0.00F, 0.20F, 0.00F)), // Костюм «Хулиган»
            Map.entry("25147", new Row(Spec.CIVIL, Rank.NOVICE, null, -80)), // «Гражданин»
            Map.entry("25148", r(Spec.FIELD, -40).withBreathing(ArmorProfile.Breathing.FILTER).withHead(ArmorProfile.HeadProtection.LIGHT).shade(0.00F, 0.00F, 0.08F, 0.00F, 0.08F, 0.00F)), // «Полярник»
            Map.entry("25149", r(Spec.SIEGE, 80)), // «Кварц»
            Map.entry("25150", r(Spec.FIELD, -40).withBreathing(ArmorProfile.Breathing.FILTER).shade(0.00F, 0.00F, 0.15F, 0.00F, 0.15F, 0.00F)), // «Скиталец»
            Map.entry("25151", r(Spec.PLATES, 40).withWeight(ArmorProfile.WeightClass.HEAVY)), // «Абориген»
            Map.entry("25152", r(Spec.HAZMAT, -40).withWeight(ArmorProfile.WeightClass.HEAVY).withHead(ArmorProfile.HeadProtection.ARMORED)), // Защитный бронекостюм «Йорш»
            Map.entry("25153", r(Spec.EXO, 40).withBreathing(ArmorProfile.Breathing.CLOSED_CIRCUIT)), // УКАЗ «Спаннер»
            Map.entry("25154", r(Spec.PLATES).withHead(ArmorProfile.HeadProtection.LIGHT)), // Комбинезон «КИМ-85 Д»
            Map.entry("25200", r(Spec.CIVIL, -40)), // Модная куртка
            Map.entry("25201", r(Spec.PLATES, 80)), // Укреплённый охотничий костюм
            Map.entry("25250", new Row(Spec.LIGHT, null, null, -160).withWeight(ArmorProfile.WeightClass.LIGHT).withHead(ArmorProfile.HeadProtection.OPEN)), // Комбинезон «КЗ-1»
            Map.entry("25251", new Row(Spec.PLATES, Rank.VETERAN, null, 200).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.HEAVY).withHead(ArmorProfile.HeadProtection.ARMORED).shade(0.02F, -0.04F, 0.22F, 0.00F, 0.22F, 0.00F)), // Бронекостюм «КЗ-2»
            Map.entry("25252", r(Spec.LIGHT)), // Укреплённый плащ
            Map.entry("25253", new Row(Spec.CIVIL, Rank.NOVICE, null, -120)), // Пальто с шляпой
            // Master KZ-3 pair: KZ-3a (more mobile + respirator/env) vs KZ-3b (higher ballistics + durability, open breathing)
            Map.entry("25302", new Row(Spec.PLATES, Rank.MASTER, null, 80).withBreathing(ArmorProfile.Breathing.FILTER).withWeight(ArmorProfile.WeightClass.MEDIUM).withHead(ArmorProfile.HeadProtection.ARMORED).shade(-0.02F, -0.02F, 0.25F, 0.05F, 0.25F, 0.05F)), // Бронекостюм «КЗ-3а»
            Map.entry("25304", new Row(Spec.PLATES, Rank.MASTER, null, 180).withWeight(ArmorProfile.WeightClass.HEAVY).withHead(ArmorProfile.HeadProtection.ARMORED).shade(0.00F, -0.02F, 0.00F, 0.00F, 0.00F, 0.00F)), // Бронекостюм «КЗ-3б»
            // Mist Hunter: lighter heavy siege with closed-circuit tanks and much better env protection
            Map.entry("25305", r(Spec.SIEGE, 80).withBreathing(ArmorProfile.Breathing.CLOSED_CIRCUIT).withWeight(ArmorProfile.WeightClass.HEAVY).shade(-0.10F, -0.13F, 0.07F, 0.06F, 0.07F, 0.08F)), // Тяжёлый бронекостюм «Туманный охотник»
            // Altyn-T: pure ballistic open-faced heavy, below Legion's 65/60
            Map.entry("25306", new Row(Spec.SIEGE, Rank.MASTER, null, 120).withWeight(ArmorProfile.WeightClass.HEAVY).withHead(ArmorProfile.HeadProtection.ARMORED).shade(-0.02F, -0.11F, 0.00F, 0.00F, 0.00F, 0.00F)), // Тяжёлый комплект «Алтын-Т»
            // Modified Exoskeleton: pinnacle durability + 65/60
            Map.entry("25352", r(Spec.EXO, 250).withWeight(ArmorProfile.WeightClass.SUPER_HEAVY)), // Модифицированный экзоскелет
            // SBA TANK: pinnacle rupture + durability juggernaut (sealed sapper visor without gas mask)
            Map.entry("25353", r(Spec.SIEGE, 300).withBreathing(ArmorProfile.Breathing.NONE).withWeight(ArmorProfile.WeightClass.SUPER_HEAVY).shade(-0.09F, 0.00F, -0.02F, -0.02F, -0.02F, -0.02F)), // SBA TANK
            // Master Scientific KIM-100 Granat (thermal) and KIM-102 Zirkon (light/fast)
            Map.entry("25360", r(Spec.SCIENCE, -80).withBreathing(ArmorProfile.Breathing.CLOSED_CIRCUIT).withWeight(ArmorProfile.WeightClass.MEDIUM).withHead(ArmorProfile.HeadProtection.LIGHT).shade(-0.05F, -0.03F, -0.03F, 0.07F, -0.03F, 0.00F)), // КИМ-100 «Гранат» — thermal specialist (92% thermal)
            Map.entry("25361", r(Spec.SCIENCE, -140).withBreathing(ArmorProfile.Breathing.CLOSED_CIRCUIT).withWeight(ArmorProfile.WeightClass.LIGHT).withHead(ArmorProfile.HeadProtection.LIGHT).shade(-0.06F, -0.05F, -0.01F, -0.05F, -0.01F, -0.02F)) // КИМ-102 «Циркон» — lightweight recon science (+4% speed)
    );
    /** Display roles of the original reference suits. */
    private static final Map<String, Spec> LEGACY_SPECS = Map.ofEntries(
            Map.entry("kyrtka", Spec.CIVIL),
            Map.entry("gorka", Spec.CIVIL),
            Map.entry("zarya", Spec.FIELD),
            Map.entry("bronj", Spec.PLATES),
            Map.entry("berill", Spec.PLATES),
            Map.entry("bover", Spec.LIGHT),
            Map.entry("bover_balon", Spec.SEALED),
            Map.entry("ao1", Spec.FIELD),
            Map.entry("ao2", Spec.FIELD),
            Map.entry("ao3", Spec.FIELD),
            Map.entry("ao4", Spec.FIELD),
            Map.entry("ao5", Spec.FIELD),
            Map.entry("atlas", Spec.SCIENCE),
            Map.entry("alba_l", Spec.FIELD),
            Map.entry("alba_m", Spec.PLATES),
            Map.entry("alba_h", Spec.PLATES),
            Map.entry("altyn", Spec.PLATES),
            Map.entry("bulat", Spec.PLATES),
            Map.entry("seva", Spec.SCIENCE),
            Map.entry("ozk", Spec.HAZMAT),
            Map.entry("tonga", Spec.SEALED),
            Map.entry("albatros_scout", Spec.SCOUT),
            Map.entry("rigel", Spec.PLATES),
            Map.entry("zivcas", Spec.PLATES),
            Map.entry("legion", Spec.EXO)
    );

    /** Plain spec row without overrides. */
    private static Row r(Spec spec) {
        return new Row(spec);
    }

    /** Spec row with a durability/stat tweak (pulls unremarkable suits down). */
    private static Row r(Spec spec, int tweak) {
        return new Row(spec, tweak);
    }

    static {
        for (Stalcraft2019ArmorData.Addition addition : Stalcraft2019ArmorData.ADDITIONS) {
            if (!ROWS.containsKey(addition.sourceId())) {
                throw new IllegalStateException("Missing armor spec row: " + addition.sourceId());
            }
        }
    }

    private Stalcraft2019ArmorSpecs() {
    }

    /** Spec row of an imported suit, or {@code null} for unknown ids. */
    public static Row row(String sourceId) {
        return sourceId == null ? null : ROWS.get(sourceId);
    }

    /** Visible role of a suit id ({@code sc2019_...} or a legacy suit id). */
    public static Spec specOf(String suitId) {
        if (suitId == null) {
            return null;
        }
        if (suitId.startsWith("sc2019_")) {
            Row row = ROWS.get(suitId.substring("sc2019_".length()));
            return row == null ? null : row.spec();
        }
        return LEGACY_SPECS.get(suitId);
    }

    /**
     * Applies the spec deltas and per-model shading to a balance-reference stat block.
     * Open-faced suits get halved bio/radiation gains, capped at 25%. Heat insulation
     * is independent of breathing. ArmorProfile then applies role/rank limits.
     */
    public static ArmorStats deriveStats(ArmorStats base, Row row, ArmorProfile.Breathing breathing) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(row, "row");
        Objects.requireNonNull(breathing, "breathing");
        Spec spec = row.spec();
        boolean open = breathing == ArmorProfile.Breathing.NONE;
        return new ArmorStats(
                Math.max(100, base.durability() + spec.dDurability + row.tweak()),
                clamp(base.bullet() + spec.dBullet + row.dBullet(), 0.0F, MAX_BULLET),
                clamp(base.mutant() + spec.dMutant + row.dMutant(), 0.0F, MAX_MUTANT),
                env(base.bio(), spec.dBio + row.dBio(), open),
                clamp(base.thermal() + spec.dThermal + row.dThermal(), 0.0F, ArmorStats.MAX_PROTECTION),
                env(base.radiation(), spec.dRad + row.dRad(), open),
                clamp(base.psi() + spec.dPsi + row.dPsi(), 0.0F, ArmorStats.MAX_PROTECTION));
    }

    public static ArmorStats deriveStats(ArmorStats base, Spec spec,
                                         ArmorProfile.Breathing breathing, int tweak) {
        return deriveStats(base, new Row(spec, tweak), breathing);
    }

    private static float env(float base, float delta, boolean open) {
        float value = open && delta > 0.0F ? base + delta * 0.5F : base + delta;
        return clamp(value, 0.0F, open ? 0.25F : ArmorStats.MAX_PROTECTION);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

}
