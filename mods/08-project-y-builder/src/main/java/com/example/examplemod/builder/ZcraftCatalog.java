package com.example.examplemod.builder;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.List;

/**
 * Курированный каталог ZCraft для AI-строителя.
 *
 * <p>Проблема сырого {@code modded_ids} (900+ плоских ID): модель тонет в списке,
 * берёт случайные ID и разбрасывает их без логики — получается стерильно.
 * Здесь — только ~150 осмысленных ID, сгруппированных по смыслу, с русскими
 * названиями и хинтами размещения. Чистая Java, без Minecraft-зависимостей,
 * чтобы легко покрывать тестами.</p>
 */
final class ZcraftCatalog {
    /** Куда ставить блок. */
    enum Place {
        FLOOR,        // стоит на полу (мебель, ящики, барьеры)
        TABLETOP,     // мелочь на стол/полку (кружки, бумаги, гильзы)
        WALL,         // крепится на стену (полки-настенные, знаки, часы)
        CORNER,       // прижимать к стене/углу (шкафы, стеллажи)
        SCATTER       // разброс по полу, слой запустения (мусор, кровь, гильзы)
    }

    /** Настроение сцены, где блок уместен. */
    enum Mood {
        BOTH,       // везде
        ABANDONED,  // заброшка: сломанное, мусор, следы
        LIVING,     // живая база: целое, ухоженное
        EXTERIOR    // улица/двор (машины, контейнеры, баррикады)
    }

    record Entry(String id, String ru, Place place, Mood mood) {
    }

    record Group(String key, String title, String hint, List<Entry> entries) {
    }

    private ZcraftCatalog() {
    }

    static List<Group> groups() {
        return List.of(
                new Group("sleep", "Сон и отдых",
                        "Кровати — к стене изголовьем, матрас на пол в заброшке; рядом рюкзак/ящик как тумбочка",
                        List.of(
                                new Entry("zcraft_decorations:bunk_bed", "Двухъярусная кровать", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_tiejiachuang", "Кровать с железным каркасом", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_mubanchuang", "Кровать из досок", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_chuandian_1", "Матрас на полу", Place.FLOOR, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_chuangdian_2", "Матрас 2", Place.FLOOR, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sleepingbag", "Спальный мешок", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_xuejibed", "Кровать в крови (редко!)", Place.CORNER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:scavbed", "Лежанка мародёра", Place.CORNER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:junkbed", "Кровать из хлама", Place.CORNER, Mood.ABANDONED))),
                new Group("tables_chairs", "Столы и стулья (целые — для живых баз)",
                        "Стулья всегда разворачивать К столу (facing), стол — центр кластера, на стол — мелочь",
                        List.of(
                                new Entry("zcraft_decorations:sfz_zhuozi", "Стол", Place.FLOOR, Mood.LIVING),
                                new Entry("zcraft_decorations:sfz_zhuozi_3", "Стол 3", Place.FLOOR, Mood.LIVING),
                                new Entry("zcraft_decorations:sfz_dengzi", "Табурет", Place.FLOOR, Mood.LIVING),
                                new Entry("zcraft_decorations:sfz_hongsedengzi", "Красный табурет", Place.FLOOR, Mood.LIVING),
                                new Entry("zcraft_decorations:sfz_changshafa", "Длинный диван", Place.CORNER, Mood.LIVING),
                                new Entry("zcraft_decorations:sfz_publicseats", "Скамья", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:folding_table", "Складной стол", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:folding_chair_1", "Складной стул", Place.FLOOR, Mood.BOTH))),
                new Group("broken_furniture", "Сломанная и опрокинутая мебель (ядро заброшки)",
                        "Опрокинутое — набок у стены, не по центру; сломанный стул — 1-2 на комнату, не гарнитур",
                        List.of(
                                new Entry("zcraft_decorations:broken_chair_1", "Сломанный стул", Place.FLOOR, Mood.ABANDONED),
                                new Entry("zcraft_decorations:broken_chair_4", "Сломанный стул 4", Place.FLOOR, Mood.ABANDONED),
                                new Entry("zcraft_decorations:broken_table_1", "Сломанный стол", Place.FLOOR, Mood.ABANDONED),
                                new Entry("zcraft_decorations:broken_table_3", "Сломанный стол 3", Place.FLOOR, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_daoxiadehongdengzi", "Опрокинутый табурет", Place.FLOOR, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_daoxiadeyigui", "Опрокинутый шкаф", Place.FLOOR, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_yiduizhuantou", "Куча кирпичей", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_zawudui", "Куча хлама", Place.SCATTER, Mood.ABANDONED))),
                new Group("storage", "Ящики и хранение (лутаемые!)",
                        "Ящики — группами 2-4 у стены, не в линию по комнате; категория лута: медицина/оружие/еда — рядом по смыслу",
                        List.of(
                                new Entry("zcraft_decorations:sfz_yiliaoxiangzi", "Медицинский чемодан (лут: медицина)", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_wuqimuxiang", "Оружейный ящик (лут: оружие)", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_csdanyaoxiang", "Ящик с патронами (лут: патроны)", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_gongjuxiang", "Ящик с инструментами (лут: хлам)", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_baoxiangui", "Сейф (лут: деньги)", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_cangkuxiangzi", "Складской ящик (лут: еда)", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_muxiang", "Деревянный ящик", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_zhixiang", "Картонная коробка", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_zhixiangdui", "Стопка картонных коробок", Place.CORNER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:military_box_1", "Армейский ящик", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_qiangguizi", "Оружейный шкаф", Place.CORNER, Mood.LIVING))),
                new Group("shelves", "Полки и стеллажи",
                        "Всегда к стене спиной; заполненные — для живых, пустые/заваленные — для заброшек",
                        List.of(
                                new Entry("zcraft_decorations:sfz_huojia", "Полка", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_huojiaman", "Заполненная полка", Place.CORNER, Mood.LIVING),
                                new Entry("zcraft_decorations:sfz_huowujia", "Грузовая полка", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_huowujiasan", "Грузовая полка заваленная", Place.CORNER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:warehouse_shelves", "Складской стеллаж", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:full_warehouse_shelves", "Стеллаж заполненный", Place.CORNER, Mood.LIVING),
                                new Entry("zcraft_decorations:shelves", "Полки", Place.WALL, Mood.BOTH))),
                new Group("kitchen", "Кухня и еда",
                        "Кластер: плита/холодильник у стены + стол + 2-3 мелочи (консервы, бутылки); в заброшке — разбросанная еда на полу",
                        List.of(
                                new Entry("zcraft_decorations:sfz_bingxiang", "Холодильник", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:range_1", "Кухонная плита", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_zaotai", "Печь", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_gouhuo", "Костёр", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_dishangguantou_1", "Консервы на полу", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_sanluodeshiwu", "Разбросанная еда", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:foodcabinet_1", "Шкаф для еды", Place.CORNER, Mood.LIVING),
                                new Entry("zcraft_decorations:sfz_shipingui", "Шкаф для еды", Place.CORNER, Mood.BOTH))),
                new Group("medical", "Медицина",
                        "Кластер медпункта: койка + капельница + шкаф с лекарствами; разбросанные лекарства — только в заброшке",
                        List.of(
                                new Entry("zcraft_decorations:medicalbed_1", "Медицинская койка", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_diaozhen", "Капельница", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:medicinecabinet_1", "Аптечный шкаф", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_yaojiazi", "Полка с лекарствами", Place.WALL, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_dakaideyiliaoxiang", "Открытая аптечка", Place.TABLETOP, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_sanluoyaopin", "Разбросанные лекарства", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:medused_1", "Использованные лекарства", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:operatabed", "Операционный стол", Place.FLOOR, Mood.BOTH))),
                new Group("weapon", "Оружие и боевое",
                        "Оружейный угол: шкаф/стойка у стены + ящик патронов рядом; гильзы — веером у окна/двери, не по всей комнате",
                        List.of(
                                new Entry("zcraft_decorations:sfz_qiangjiazi", "Оружейная стойка", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_wqx_11", "Оружейный ящик", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:ammobox_1", "Ящик с боеприпасами", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_lvsewuqixiang", "Зелёный оружейный ящик", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:bulletshell_1", "Гильзы", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_shouqiang", "Сломанный пистолет", Place.TABLETOP, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sandbag_1", "Мешок с песком (позиция)", Place.FLOOR, Mood.BOTH))),
                new Group("tools", "Мастерская и техника",
                        "Кластер мастерской: верстак + ящик инструментов + генератор в углу; провода/трубы — вдоль стен",
                        List.of(
                                new Entry("zcraft_decorations:toolbox_1", "Ящик с инструментами", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:toolcart_1", "Тележка с инструментами", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_fadianji", "Генератор", Place.CORNER, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_dianping", "Аккумулятор", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_diannao", "Компьютер", Place.TABLETOP, Mood.BOTH),
                                new Entry("zcraft_decorations:old_monitor_1", "Старый монитор", Place.TABLETOP, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_shouyinji", "Радиоприёмник", Place.TABLETOP, Mood.BOTH),
                                new Entry("zcraft_decorations:electric_box_1", "Электрощит", Place.WALL, Mood.BOTH))),
                new Group("docs_props", "Бумаги и мелкий антураж (верхний слой)",
                        "ТОЛЬКО на столах/полках, не на пустом полу; 2-4 шт на кластер, не больше",
                        List.of(
                                new Entry("zcraft_decorations:sfz_wenjian_33", "Документ", Place.TABLETOP, Mood.BOTH),
                                new Entry("zcraft_decorations:paper_1", "Бумага", Place.TABLETOP, Mood.BOTH),
                                new Entry("zcraft_decorations:newspaper_1", "Газета", Place.TABLETOP, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_sanluodebaozhi", "Разбросанные газеты", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:map_1", "Карта", Place.WALL, Mood.BOTH),
                                new Entry("zcraft_decorations:coffeecup_1", "Чашка кофе", Place.TABLETOP, Mood.BOTH),
                                new Entry("zcraft_decorations:beer_bottle_1", "Пивная бутылка", Place.TABLETOP, Mood.ABANDONED),
                                new Entry("zcraft_decorations:tabaka_1", "Пепельница", Place.TABLETOP, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_lanzi", "Корзина", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:clock", "Часы", Place.WALL, Mood.BOTH))),
                new Group("trash_decay", "Мусор и разруха (нижний слой заброшки)",
                        "Прижимать к стенам/углам, кучками по 2-5; центр комнаты и проходы держать свободными",
                        List.of(
                                new Entry("zcraft_decorations:sfz_laji", "Мусор", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_laji_4", "Мусор 4", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_lajidai", "Мусорный пакет", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_lajitong", "Мусорный бак", Place.CORNER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_sanluodelanshiwu", "Пустые банки", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_dishangsanluodezhuantou", "Разбросанные кирпичи", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_dishangsanluodemuban", "Разбросанные доски", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:brickbroken_1", "Битый кирпич", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_cssuiboli", "Битое стекло", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_dimiandeyifu", "Одежда на полу", Place.SCATTER, Mood.ABANDONED))),
                new Group("blood_corpse", "Кровь и тела — СТРОГО дозированно",
                        "Максимум 3-5 крови и 0-2 тела на комнату; тело — в углу/у стены, рядом 1-2 гильзы или аптечка = история",
                        List.of(
                                new Entry("zcraft_decorations:blood_1", "Кровь", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_dishangxueye", "Кровь на полу", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_siren_1", "Тело", Place.FLOOR, Mood.ABANDONED),
                                new Entry("zcraft_decorations:deadpmc_2", "Труп наёмника", Place.FLOOR, Mood.ABANDONED))),
                new Group("light", "Свет",
                        "Живая база — рабочие лампы; заброшка — 1 рабочая на 3-4 разбитых; разбитые — у стен, не в центре",
                        List.of(
                                new Entry("zcraft_decorations:sfz_taidengai", "Настольная лампа", Place.TABLETOP, Mood.LIVING),
                                new Entry("zcraft_decorations:sfz_zhaomingsheshi", "Осветительное оборудование", Place.FLOOR, Mood.LIVING),
                                new Entry("zcraft_decorations:brokenlight", "Разбитый светильник", Place.SCATTER, Mood.ABANDONED),
                                new Entry("zcraft_decorations:sfz_yingguangbang", "Светящаяся палочка", Place.TABLETOP, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_jingdeng", "Полицейская мигалка", Place.TABLETOP, Mood.BOTH))),
                new Group("doors_windows", "Двери и окна",
                        "Упавшую дверь — прислонить у проёма, не класть в центр; заколоченные — на входы заброшки",
                        List.of(
                                new Entry("zcraft_decorations:sfz_chuanghu", "Окно", Place.WALL, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_chuanghu_1", "Разбитое окно", Place.WALL, Mood.ABANDONED),
                                new Entry("zcraft_decorations:fallen_door_1", "Упавшая дверь", Place.FLOOR, Mood.ABANDONED),
                                new Entry("zcraft_decorations:doorseal", "Заколоченная дверь", Place.WALL, Mood.ABANDONED),
                                new Entry("zcraft_decorations:woodseal", "Заколоченная дверь 2", Place.WALL, Mood.ABANDONED),
                                new Entry("zcraft_decorations:curtain_1", "Штора", Place.WALL, Mood.BOTH))),
                new Group("barriers", "Баррикады (блокпосты, улица)",
                        "Мешки — дугой/углом у окна/двери, 3-6 шт; проволока — поверх; проходы сужать, не перекрывать полностью",
                        List.of(
                                new Entry("zcraft_decorations:sandbag_1", "Мешок с песком", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sandbag_3", "Мешок с песком 3", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:barbed_wire_1", "Колючая проволока", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_tiesiwang", "Колючая проволока 2", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:conwallblocker_1", "Бетонное заграждение", Place.FLOOR, Mood.EXTERIOR),
                                new Entry("zcraft_decorations:hesco_sandwall", "Габион", Place.FLOOR, Mood.EXTERIOR),
                                new Entry("zcraft_decorations:sfz_luzhang", "Дорожное заграждение", Place.FLOOR, Mood.EXTERIOR),
                                new Entry("zcraft_decorations:camouflagenet", "Маскировочная сеть", Place.WALL, Mood.BOTH))),
                new Group("exterior", "Улица и двор (НЕ ставить внутри!)",
                        "Машины — только на улице, с зазором; бочки/шины — кучками у стен; воронки — снаружи у стен",
                        List.of(
                                new Entry("zcraft_decorations:sfz_luntai", "Шина", Place.FLOOR, Mood.EXTERIOR),
                                new Entry("zcraft_decorations:fierbarrol_1", "Бочка", Place.FLOOR, Mood.EXTERIOR),
                                new Entry("zcraft_decorations:sfz_youtong", "Бочка с маслом", Place.FLOOR, Mood.EXTERIOR),
                                new Entry("zcraft_decorations:sfz_jizhuangx", "Контейнер", Place.FLOOR, Mood.EXTERIOR),
                                new Entry("zcraft_decorations:woodenpallet", "Деревянный поддон", Place.FLOOR, Mood.EXTERIOR),
                                new Entry("zcraft_decorations:crater_1", "Воронка", Place.FLOOR, Mood.EXTERIOR),
                                new Entry("zcraft_decorations:traffic_signs_1", "Дорожный знак", Place.FLOOR, Mood.EXTERIOR),
                                new Entry("zcraft_decorations:sfz_taxi_1", "Такси (улица! машины — только снаружи)", Place.FLOOR, Mood.EXTERIOR),
                                new Entry("zcraft_decorations:sfz_taxi_2", "Такси 2 (улица!)", Place.FLOOR, Mood.EXTERIOR))),
                new Group("personal", "Личные вещи (следы людей)",
                        "Рюкзак у кровати/стены = кто-то жил; чемодан в углу + одежда = спешно уходили; не больше 2-3 на комнату",
                        List.of(
                                new Entry("zcraft_decorations:sfz_dengshanbao", "Походный рюкзак", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_heisebeibao", "Чёрный рюкзак", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_xlx_1", "Чемодан", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:luggage_1", "Чемодан 2", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sports_bag_1", "Спортивная сумка", Place.FLOOR, Mood.BOTH),
                                new Entry("zcraft_decorations:sfz_gongwenbao", "Портфель", Place.TABLETOP, Mood.BOTH))));
    }

    /** Компактный JSON для промпта: группы с хинтами, без воды. */
    static JsonObject toJson() {
        JsonObject root = new JsonObject();
        JsonArray list = new JsonArray();
        for (Group group : groups()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("group", group.key());
            entry.addProperty("title", group.title());
            entry.addProperty("placing", group.hint());
            JsonArray blocks = new JsonArray();
            for (Entry block : group.entries()) {
                JsonObject item = new JsonObject();
                item.addProperty("id", block.id());
                item.addProperty("ru", block.ru());
                item.addProperty("at", block.place().name().toLowerCase());
                item.addProperty("mood", block.mood().name().toLowerCase());
                blocks.add(item);
            }
            entry.add("blocks", blocks);
            list.add(entry);
        }
        root.add("catalog", list);
        return root;
    }
}
