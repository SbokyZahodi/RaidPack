package com.example.examplemod.armor;

import com.example.examplemod.pda.RatingProgression.Rank;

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
        PLATES(0.05F, 0.10F, 0.02F, 150, -0.05F, -0.05F, -0.05F, 0.00F, "armor.examplemod.spec.plates"),
        SIEGE(0.07F, 0.12F, 0.04F, 300, -0.08F, -0.08F, -0.08F, -0.10F, "armor.examplemod.spec.siege"),
        EXO(0.05F, 0.10F, 0.06F, 450, -0.04F, -0.06F, -0.04F, -0.05F, "armor.examplemod.spec.exo"),
        SCOUT(-0.10F, -0.08F, -0.02F, -200, 0.00F, 0.05F, 0.00F, 0.05F, "armor.examplemod.spec.scout"),
        FIELD(-0.03F, 0.05F, 0.00F, -100, 0.05F, 0.05F, 0.05F, 0.00F, "armor.examplemod.spec.field"),
        HAZMAT(-0.05F, 0.00F, 0.00F, -50, 0.12F, 0.05F, 0.12F, 0.05F, "armor.examplemod.spec.hazmat"),
        SEALED(-0.05F, 0.00F, 0.00F, 0, 0.10F, 0.08F, 0.10F, 0.05F, "armor.examplemod.spec.sealed"),
        SCIENCE(-0.03F, 0.00F, 0.00F, -100, 0.08F, 0.05F, 0.08F, 0.10F, "armor.examplemod.spec.science"),
        LIGHT(-0.05F, -0.03F, 0.00F, -80, 0.03F, 0.00F, 0.03F, 0.00F, "armor.examplemod.spec.light"),
        CIVIL(-0.15F, -0.10F, -0.01F, -150, -0.05F, -0.05F, -0.05F, 0.00F, "armor.examplemod.spec.civil");

        private final float dBullet;
        private final float dMutant;
        private final float dKnock;
        private final int dDurability;
        private final float dBio;
        private final float dThermal;
        private final float dRad;
        private final float dPsi;
        private final String titleKey;

        Spec(float dBullet, float dMutant, float dKnock, int dDurability,
             float dBio, float dThermal, float dRad, float dPsi, String titleKey) {
            this.dBullet = dBullet;
            this.dMutant = dMutant;
            this.dKnock = dKnock;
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

    /** Per-suit specialization and optional rank/class overrides; never a price override. */
    public record Row(Spec spec, Rank rank, ArmorProfile.SuitClass suitClass, int tweak) {
        public Row {
            Objects.requireNonNull(spec, "spec");
        }

        public Row(Spec spec) {
            this(spec, null, null, 0);
        }

        public Row(Spec spec, int tweak) {
            this(spec, null, null, tweak);
        }
    }

    /** Direct damage stays under the legion anchor; durability keeps suits repairable. */
    private static final float MAX_BULLET = 0.65F;
    private static final float MAX_MUTANT = 0.60F;

    private static final Map<String, Row> ROWS = Map.ofEntries(
            Map.entry("25001", r(Spec.CIVIL)), // Куртка с повязкой — kyrtka / NOVICE / CLOTHING
            Map.entry("25002", r(Spec.CIVIL)), // Бандитская куртка — gorka / NOVICE / CLOTHING
            Map.entry("25003", r(Spec.FIELD)), // Охотничий костюм — gorka / NOVICE / CLOTHING
            Map.entry("25004", r(Spec.LIGHT)), // Кожаная куртка — gorka / NOVICE / CLOTHING
            Map.entry("25005", r(Spec.FIELD, -40)), // Костюм «Ловчий» — gorka / NOVICE / CLOTHING
            Map.entry("25006", r(Spec.HAZMAT)), // Дождевик — kyrtka / NOVICE / CLOTHING
            Map.entry("25009", r(Spec.SCOUT, 40)), // Маскировочный костюм — gorka / NOVICE / CLOTHING
            Map.entry("25010", r(Spec.PLATES)), // Укреплённая куртка — gorka / NOVICE / CLOTHING
            Map.entry("25011", new Row(Spec.FIELD, null, ArmorProfile.SuitClass.COMBINED, 0)), // Аномальная кожанка — kyrtka / NOVICE / CLOTHING
            Map.entry("25013", r(Spec.FIELD, -80)), // ЗК-1 «Отмычка» — gorka / NOVICE / COMBINED
            Map.entry("25020", r(Spec.PLATES, -20)), // Защитный костюм «Ворса» — altyn / VETERAN / COMBAT
            Map.entry("25021", r(Spec.PLATES)), // Бронекостюм «Гоплит» — altyn / VETERAN / COMBAT
            Map.entry("25022", new Row(Spec.HAZMAT, null, null, 0)), // Костюм «Траппер» — altyn / VETERAN / COMBAT
            Map.entry("25030", r(Spec.HAZMAT)), // ИП-4м — ao1 / EXPERIENCED / COMBINED
            Map.entry("25031", new Row(Spec.CIVIL, Rank.NOVICE, null, 0)), // Плащ — zarya / NOVICE / CLOTHING
            Map.entry("25032", new Row(Spec.CIVIL, Rank.NOVICE, null, -40)), // Бандитский плащ — zarya / NOVICE / CLOTHING
            Map.entry("25034", r(Spec.HAZMAT)), // Комбинезон «Заря» с противогазом — zarya / EXPERIENCED / COMBAT / FILTER
            Map.entry("25035", r(Spec.SEALED)), // Комбинезон «Заря» c баллонами — ao2 / EXPERIENCED / COMBINED / CLOSED_CIRCUIT
            Map.entry("25036", r(Spec.FIELD)), // Комбинезон «Турист» — berill / EXPERIENCED / COMBAT
            Map.entry("25038", r(Spec.HAZMAT, -40)), // Бандитский костюм с противогазом — zarya / EXPERIENCED / COMBAT / FILTER
            Map.entry("25040", r(Spec.SCOUT)), // Костюм «Клептоман» — berill / EXPERIENCED / COMBAT
            Map.entry("25042", r(Spec.SCOUT, -40)), // Бронекостюм «Червь» — berill / EXPERIENCED / COMBAT
            Map.entry("25043", r(Spec.HAZMAT, 80)), // Лечебный Берилл — berill / EXPERIENCED / COMBAT
            Map.entry("25045", r(Spec.SCOUT, -80)), // Маскировочный костюм «Смородина» — berill / EXPERIENCED / COMBAT
            Map.entry("25046", r(Spec.FIELD, -40)), // Защитный костюм «Псарь» — berill / EXPERIENCED / COMBAT
            Map.entry("25047", r(Spec.SCOUT, -120)), // Костюм «Скаут» — berill / EXPERIENCED / COMBAT
            Map.entry("25048", new Row(Spec.PLATES, Rank.VETERAN, null, 0)), // Бронекостюм «Страйкер» — berill / EXPERIENCED / COMBAT
            Map.entry("25051", r(Spec.PLATES)), // Комбинезон «ЖНЕЦ» — tonga / VETERAN / COMBINED
            Map.entry("25052", new Row(Spec.SIEGE, Rank.MASTER, null, 0)), // Tяжёлый бронекостюм «Восход» — altyn / VETERAN / COMBAT
            Map.entry("25053", new Row(Spec.EXO, Rank.MASTER, null, 0)), // Tяжёлый бронекостюм «Громила» — altyn / VETERAN / COMBAT
            Map.entry("25054", r(Spec.SCIENCE)), // КИМ-99 «Янтарь» — seva / EXPERIENCED / SCIENTIFIC
            Map.entry("25055", r(Spec.SCIENCE)), // КИМ-99М — tonga / VETERAN / SCIENTIFIC
            Map.entry("25056", r(Spec.PLATES, 40)), // Бронекостюм «Сокол» — altyn / VETERAN / COMBAT
            Map.entry("25057", new Row(Spec.HAZMAT, null, null, 40)), // Бронекостюм «Пересмешник» — altyn / VETERAN / COMBAT
            Map.entry("25060", r(Spec.SCIENCE)), // КИМ-105 «Топаз» — rigel / MASTER / SCIENTIFIC
            Map.entry("25061", r(Spec.SCIENCE)), // КИМ-113 «Иолит» — ao5 / MASTER / SCIENTIFIC
            Map.entry("25062", r(Spec.SCIENCE, -40)), // КИМ-116 «Изумруд» — ao5 / MASTER / SCIENTIFIC
            Map.entry("25063", r(Spec.SCIENCE, -80)), // КИМ-122 «Аметист» — ao5 / MASTER / SCIENTIFIC
            Map.entry("25067", r(Spec.HAZMAT)), // Защитный костюм «Ош» — legion / MASTER / COMBAT
            Map.entry("25068", r(Spec.EXO)), // Экзоброня «Егерь» — legion / MASTER / COMBAT
            Map.entry("25070", r(Spec.EXO, 40)), // Экзоскелет — legion / MASTER / COMBAT
            Map.entry("25071", r(Spec.EXO, 80)), // Экзоскелет «Масть» — legion / MASTER / COMBAT
            Map.entry("25076", r(Spec.SIEGE)), // Бронекостюм «Пахан» — ao5 / MASTER / COMBINED
            Map.entry("25077", r(Spec.PLATES)), // Бронекостюм «СКАТ-9м» — ao5 / MASTER / COMBINED
            Map.entry("25079", new Row(Spec.SIEGE, null, null, 0)), // Бронескелет «Центурион» — legion / MASTER / COMBAT
            Map.entry("25080", r(Spec.PLATES)), // ПС5-М «Универсальная защита» — zarya / EXPERIENCED / COMBAT
            Map.entry("25081", r(Spec.HAZMAT, -80)), // ПС5-М с противогазом — zarya / EXPERIENCED / COMBAT / FILTER
            Map.entry("25082", r(Spec.SEALED, 40)), // ПС5-М с баллонами — ao2 / EXPERIENCED / COMBINED / CLOSED_CIRCUIT
            Map.entry("25083", r(Spec.PLATES, 40)), // ПС6-Б «Берилл» — berill / EXPERIENCED / COMBAT
            Map.entry("25084", r(Spec.PLATES, 40)), // ПС5-Мд «Универсальная защита» — tonga / VETERAN / COMBINED
            Map.entry("25085", new Row(Spec.SIEGE, Rank.MASTER, null, 20)), // Tяжёлый бронекостюм «Восход» Долга — altyn / VETERAN / COMBAT
            Map.entry("25086", r(Spec.SIEGE, 40)), // ПСЗ-9д «Броня Долга» — ao5 / MASTER / COMBINED
            Map.entry("25087", r(Spec.EXO, 120)), // Экзоскелет Долга — legion / MASTER / COMBAT
            Map.entry("25090", r(Spec.PLATES, 120)), // Комбинезон «Ветер свободы» — zarya / EXPERIENCED / COMBAT
            Map.entry("25091", r(Spec.HAZMAT, -120)), // «Ветер свободы» с противогазом — zarya / EXPERIENCED / COMBAT / FILTER
            Map.entry("25092", r(Spec.SEALED, 80)), // «Ветер свободы» с баллонами — ao2 / EXPERIENCED / COMBINED / CLOSED_CIRCUIT
            Map.entry("25093", r(Spec.PLATES, 80)), // Комбинезон «Страж Свободы» — berill / EXPERIENCED / COMBAT
            Map.entry("25094", r(Spec.FIELD)), // Комбинезон «Луч Свободы»  — tonga / VETERAN / COMBINED
            Map.entry("25095", new Row(Spec.SIEGE, Rank.MASTER, null, 40)), // Tяжёлый бронекостюм «Восход» Свободы — altyn / VETERAN / COMBAT
            Map.entry("25096", r(Spec.PLATES, 80)), // Бронекостюм «Анархия» — ao5 / MASTER / COMBINED
            Map.entry("25097", new Row(Spec.SIEGE, null, null, 40)), // Экзоскелет Свободы — legion / MASTER / COMBAT
            Map.entry("25100", r(Spec.PLATES, 40)), // RS-32 Наёмников — zarya / EXPERIENCED / COMBAT
            Map.entry("25101", r(Spec.HAZMAT, -160)), // RS-32 с противогазом — zarya / EXPERIENCED / COMBAT / FILTER
            Map.entry("25102", r(Spec.SEALED, 120)), // RS-32 с баллонами — ao2 / EXPERIENCED / COMBINED / CLOSED_CIRCUIT
            Map.entry("25103", r(Spec.PLATES, 120)), // RS-40 Наёмников — berill / EXPERIENCED / COMBAT
            Map.entry("25104", r(Spec.PLATES, 80)), // RS-53 Наёмников — tonga / VETERAN / COMBINED
            Map.entry("25105", new Row(Spec.SIEGE, Rank.MASTER, null, 60)), // Tяжёлый бронекостюм «Восход» Наёмников — altyn / VETERAN / COMBAT
            Map.entry("25106", r(Spec.PLATES, 40)), // RS-45 Наёмников — ao5 / MASTER / COMBINED
            Map.entry("25107", r(Spec.EXO, 160)), // Экзоскелет Наёмников — legion / MASTER / COMBAT
            Map.entry("25110", r(Spec.PLATES, 80)), // RS-32 Синдиката — zarya / EXPERIENCED / COMBAT
            Map.entry("25111", r(Spec.HAZMAT, -200)), // RS-32 с противогазом — zarya / EXPERIENCED / COMBAT / FILTER
            Map.entry("25112", r(Spec.SEALED, 160)), // RS-32 с баллонами — ao2 / EXPERIENCED / COMBINED / CLOSED_CIRCUIT
            Map.entry("25113", r(Spec.SIEGE)), // RS-40 Синдиката — berill / EXPERIENCED / COMBAT
            Map.entry("25114", r(Spec.SIEGE)), // RS-53 Синдиката — tonga / VETERAN / COMBINED
            Map.entry("25115", new Row(Spec.SIEGE, Rank.MASTER, null, 80)), // Tяжёлый бронекостюм «Восход» Синдиката — altyn / VETERAN / COMBAT
            Map.entry("25116", r(Spec.SIEGE, 80)), // RS-45 Синдиката — ao5 / MASTER / COMBINED
            Map.entry("25117", new Row(Spec.SIEGE, null, null, 80)), // Экзоскелет Синдиката — legion / MASTER / COMBAT
            Map.entry("25120", r(Spec.FIELD, -80)), // Комбинезон «Неофит» — berill / EXPERIENCED / COMBAT
            Map.entry("25121", r(Spec.HAZMAT, 60)), // «Неофит» с противогазом — berill / EXPERIENCED / COMBAT / FILTER
            Map.entry("25122", r(Spec.SEALED)), // «Неофит» с баллонами — seva / EXPERIENCED / COMBINED / CLOSED_CIRCUIT
            Map.entry("25123", r(Spec.PLATES, 160)), // Комбинезон «Адепт» — berill / EXPERIENCED / COMBAT
            Map.entry("25124", r(Spec.FIELD)), // Комбинезон «Послушник» — albatros_scout / VETERAN / COMBINED
            Map.entry("25125", new Row(Spec.SIEGE, Rank.MASTER, null, 100)), // Tяжёлый бронекостюм «Закат» — altyn / VETERAN / COMBAT
            Map.entry("25126", r(Spec.PLATES)), // Бронекостюм «Проповедник» — alba_m / MASTER / COMBINED
            Map.entry("25127", new Row(Spec.SIEGE, null, null, 120)), // Экзоскелет Монолита — legion / MASTER / COMBAT
            Map.entry("25133", r(Spec.SIEGE, 40)), // Армейский «Берилл-5М» — berill / EXPERIENCED / COMBAT
            Map.entry("25134", r(Spec.SCOUT)), // Бронескелет «Альбатрос-Лазутчик» — tonga / VETERAN / COMBINED
            Map.entry("25136", r(Spec.SIEGE)), // Бронекостюм «Булат» — alba_m / MASTER / COMBINED
            Map.entry("25137", new Row(Spec.PLATES, null, null, 0)), // Бронескелет «Альбатрос-Штурмовик» — legion / MASTER / COMBAT
            Map.entry("25138", r(Spec.EXO, 200)), // Военный экзоскелет — legion / MASTER / COMBAT
            Map.entry("25139", r(Spec.EXO)), // Рабочая броня DIO — ao5 / MASTER
            Map.entry("25140", r(Spec.FIELD)), // Рабочая броня Jotaro — ao5 / MASTER
            Map.entry("25141", new Row(Spec.CIVIL, Rank.NOVICE, ArmorProfile.SuitClass.CLOTHING, -160)), // Тёплый свитер — zarya / NOVICE
            Map.entry("25142", new Row(Spec.CIVIL, null, ArmorProfile.SuitClass.CLOTHING, 0)), // «Заря» PROHelper — alba_m / MASTER
            Map.entry("25143", new Row(Spec.CIVIL, null, ArmorProfile.SuitClass.CLOTHING, 0)), // Плащ рассказчика — ao5 / MASTER
            Map.entry("25144", r(Spec.PLATES, 80)), // «Незнакомец» — altyn / VETERAN / COMBAT
            Map.entry("25145", r(Spec.SCOUT)), // Костюм «Штрих» — gorka / NOVICE / CLOTHING
            Map.entry("25146", r(Spec.CIVIL, -80)), // Костюм «Хулиган» — gorka / NOVICE / CLOTHING
            Map.entry("25147", new Row(Spec.CIVIL, Rank.NOVICE, null, -80)), // «Гражданин» — zarya / NOVICE / CLOTHING
            Map.entry("25148", r(Spec.FIELD, -40)), // «Полярник» — zarya / EXPERIENCED / COMBAT
            Map.entry("25149", r(Spec.SIEGE, 80)), // «Кварц» — berill / EXPERIENCED / COMBAT
            Map.entry("25150", new Row(Spec.FIELD, null, null, -40)), // «Скиталец» — altyn / VETERAN / COMBAT
            Map.entry("25151", new Row(Spec.PLATES, null, null, 40)), // «Абориген» — legion / MASTER / COMBAT
            Map.entry("25152", r(Spec.HAZMAT, -40)), // Защитный бронекостюм «Йорш» — legion / MASTER / COMBAT
            Map.entry("25153", r(Spec.EXO, 40)), // УКАЗ «Спаннер» — ao5 / MASTER / COMBINED
            Map.entry("25154", r(Spec.PLATES)), // Комбинезон «КИМ-85 Д» — seva / EXPERIENCED / COMBINED
            Map.entry("25200", r(Spec.CIVIL, -40)), // Модная куртка — gorka / NOVICE / CLOTHING
            Map.entry("25201", r(Spec.PLATES, 80)), // Укреплённый охотничий костюм — gorka / NOVICE / CLOTHING
            Map.entry("25250", new Row(Spec.LIGHT, null, null, -160)), // Комбинезон «КЗ-1» — berill / EXPERIENCED / COMBAT
            Map.entry("25251", new Row(Spec.PLATES, Rank.VETERAN, null, 200)), // Бронекостюм «КЗ-2» — berill / EXPERIENCED / COMBAT
            Map.entry("25252", r(Spec.LIGHT)), // Укреплённый плащ — zarya / EXPERIENCED / CLOTHING
            Map.entry("25253", new Row(Spec.CIVIL, Rank.NOVICE, null, -120)), // Пальто с шляпой — zarya / NOVICE / CLOTHING
            Map.entry("25301", r(Spec.SCIENCE, -40)), // Комбинезон «Магнит» — seva / EXPERIENCED / COMBINED
            Map.entry("25302", new Row(Spec.PLATES, Rank.MASTER, null, 120)), // Бронекостюм «КЗ-3а» — altyn / VETERAN / COMBAT
            Map.entry("25304", new Row(Spec.PLATES, Rank.MASTER, null, 160)), // Бронекостюм «КЗ-3б» — altyn / VETERAN / COMBAT
            Map.entry("25305", new Row(Spec.SIEGE, null, null, 160)), // Тяжёлый бронекостюм «Туманный охотник» — legion / MASTER / COMBAT
            Map.entry("25306", new Row(Spec.SIEGE, Rank.MASTER, null, 120)), // Тяжёлый комплект «Алтын-Т» — altyn / VETERAN / COMBAT
            Map.entry("25352", r(Spec.EXO, 240)), // Модифицированный экзоскелет — legion / MASTER / COMBAT
            Map.entry("25353", new Row(Spec.SIEGE, null, null, 200)), // SBA TANK — legion / MASTER / COMBAT
            Map.entry("25360", r(Spec.SCIENCE, -120)), // КИМ-100 «Гранат» — ao5 / MASTER / SCIENTIFIC
            Map.entry("25361", r(Spec.SCIENCE, -160)) // КИМ-102 «Циркон» — ao5 / MASTER / SCIENTIFIC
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
     * Applies the spec deltas to a balance-reference stat block. Open-faced
     * suits get halved bio/radiation gains, capped at 25%. Heat insulation
     * is independent of breathing. ArmorProfile then applies role/rank limits.
     */
    public static ArmorStats deriveStats(ArmorStats base, Spec spec,
                                         ArmorProfile.Breathing breathing, int tweak) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(breathing, "breathing");
        boolean open = breathing == ArmorProfile.Breathing.NONE;
        return new ArmorStats(
                clamp(base.knockbackResistance() + spec.dKnock, 0.0F, 1.0F),
                Math.max(100, base.durability() + spec.dDurability + tweak),
                clamp(base.bullet() + spec.dBullet, 0.0F, MAX_BULLET),
                clamp(base.mutant() + spec.dMutant, 0.0F, MAX_MUTANT),
                env(base.bio(), spec.dBio, open),
                clamp(base.thermal() + spec.dThermal, 0.0F, ArmorStats.MAX_PROTECTION),
                env(base.radiation(), spec.dRad, open),
                clamp(base.psi() + spec.dPsi, 0.0F, ArmorStats.MAX_PROTECTION));
    }

    private static float env(float base, float delta, boolean open) {
        float value = open && delta > 0.0F ? base + delta * 0.5F : base + delta;
        return clamp(value, 0.0F, open ? 0.25F : ArmorStats.MAX_PROTECTION);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

}
