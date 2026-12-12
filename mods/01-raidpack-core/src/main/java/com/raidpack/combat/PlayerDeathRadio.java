package com.raidpack.combat;

import java.util.Random;

/**
 * Stalker radio dispatches sent shortly after respawn, reporting the discovery
 * of the player's fallen body and the apparent cause of death in natural Zone voice.
 */
public final class PlayerDeathRadio {
    /** Temporary toggle to disable post-respawn stalker death radio reports without removing them. */
    public static final boolean ENABLED = false;
    public static final int RESPAWN_DELAY_TICKS = 34; // ~1.7 seconds after respawn

    public enum RadioCause {
        HEADSHOT,
        GUNFIRE,
        MUTANT_BLOODSUCKER,
        MUTANT_SNORK,
        MUTANT_CHIMERA,
        MUTANT_DOG,
        MUTANT_PSEUDODOG,
        MUTANT_BOAR,
        MUTANT_FLESH,
        MUTANT_GIANT,
        MUTANT_CAT,
        MUTANT_TUSHKAN,
        MUTANT_GENERIC,
        INFECTION_RADIATION,
        INFECTION_BIO,
        INFECTION_THERMAL,
        INFECTION_PSI,
        INFECTION_TOXICITY,
        ANOMALY_ELECTRA,
        ANOMALY_LIGHTER,
        ANOMALY_KISSEL,
        ANOMALY_STEAM,
        ANOMALY_CAROUSEL,
        ANOMALY_TRAMPOLINE,
        ANOMALY_BLACKHOLE,
        ANOMALY_GENERIC,
        BLOWOUT,
        FALL,
        EXPLOSION,
        FIRE,
        DROWN,
        GENERIC
    }

    public static final String UNKNOWN_STALKER = "Неизвестный сталкер";

    private PlayerDeathRadio() {
    }

    public static String pickSender(Random random) {
        return UNKNOWN_STALKER;
    }

    public static String formatMessage(RadioCause cause, String playerName, Random random) {
        String name = (playerName == null || playerName.isBlank()) ? "неизвестного" : playerName.trim();
        String[] pool = templates(cause == null ? RadioCause.GENERIC : cause);
        String template = pool[random.nextInt(pool.length)];
        return String.format(template, name);
    }

    private static String[] templates(RadioCause cause) {
        return switch (cause) {
            case HEADSHOT -> new String[]{
                    "Нашёл труп сталкера %s, всё в округе в кровище — голову мужику прострелили. Жуткое зрелище."
            };
            case GUNFIRE -> new String[]{
                    "Только что нашёл труп сталкера %s, кажись застрелили мужика.",
                    "Наткнулся на %s — весь в дырах от пуль, не дотянул до укрытия.",
                    "Видел тело сталкера %s, похоже в перестрелке положили."
            };
            case MUTANT_BLOODSUCKER -> new String[]{
                    "Только что нашёл труп сталкера %s, весь обескровленный — кажись кровосос поработал.",
                    "Видел тело %s, шея разорвана. Будьте осторожнее, тут кровосос ходит."
            };
            case MUTANT_SNORK -> new String[]{
                    "Наткнулся на труп сталкера %s — кажись снорк налетел, броню всю исцарапало.",
                    "Только что видел %s, похоже снорки загнали мужика."
            };
            case MUTANT_CHIMERA -> new String[]{
                    "Только что нашёл труп сталкера %s — разорван пополам, кажись химера рядом бродит.",
                    "Наткнулся на тело %s, шансов не было — химера накрыла."
            };
            case MUTANT_DOG -> new String[]{
                    "Только что нашёл труп сталкера %s, кажись стая собак загрызла.",
                    "Видел тело %s — слепые псы растащили мужика."
            };
            case MUTANT_PSEUDODOG -> new String[]{
                    "Наткнулся на труп сталкера %s, кажись псевдособака задрала.",
                    "Видел %s на тропе — похоже псевдопёс мужика порешил."
            };
            case MUTANT_BOAR -> new String[]{
                    "Только что нашёл труп сталкера %s — кажись кабан затоптал.",
                    "Наткнулся на тело %s, весь переломанный — похоже кабан налетел."
            };
            case MUTANT_FLESH -> new String[]{
                    "Видел труп сталкера %s, кажись плоть зашибла мужика."
            };
            case MUTANT_GIANT -> new String[]{
                    "Нашёл останки сталкера %s — в лепёшку просто, кажись псевдогигант рядом топает."
            };
            case MUTANT_CAT -> new String[]{
                    "Только что нашёл труп сталкера %s, весь полосованый — кажись коты загнали."
            };
            case MUTANT_TUSHKAN -> new String[]{
                    "Наткнулся на труп сталкера %s, кажись тушканы загрызли мужика."
            };
            case MUTANT_GENERIC -> new String[]{
                    "Только что нашёл труп сталкера %s, кажись мутанты загрызли.",
                    "Наткнулся на тело %s — зверьё порвало в клочья.",
                    "Видел %s на земле, походу мутанты загнали и добили."
            };
            case INFECTION_RADIATION -> new String[]{
                    "Только что нашёл труп сталкера %s — дозиметр рядом трещит как бешеный, кажись фон добил.",
                    "Видел тело %s, без ран, а кровь изо рта — походу смертельную дозу схватил."
            };
            case INFECTION_BIO -> new String[]{
                    "Только что нашёл труп сталкера %s, кажись надышался заразы — маска не спасла.",
                    "Наткнулся на тело %s — походу биозаражение скрутило мужика."
            };
            case INFECTION_THERMAL -> new String[]{
                    "Только что нашёл труп сталкера %s — спёкся мужик, жаром накрыло.",
                    "Видел тело %s, комбез аж оплавился — кажись термополе добило."
            };
            case INFECTION_PSI -> new String[]{
                    "Только что нашёл труп сталкера %s — ни царапины, а глаза пустые. Кажись пси-излучение выжгло.",
                    "Видел тело %s возле пси-поля, похоже мозги выжгло напрочь."
            };
            case INFECTION_TOXICITY -> new String[]{
                    "Наткнулся на труп сталкера %s, рядом пустые упаковки от таблеток — кажись перебрал химии."
            };
            case ANOMALY_ELECTRA -> new String[]{
                    "Только что нашёл труп сталкера %s, кажись поджарился в электре.",
                    "Наткнулся на %s возле электры — обуглило разрядом, пахнет озоном."
            };
            case ANOMALY_LIGHTER -> new String[]{
                    "Только что нашёл труп сталкера %s, кажись сгорел в жарке.",
                    "Видел тело %s — пепел один, в жарку влетел мужик."
            };
            case ANOMALY_KISSEL -> new String[]{
                    "Только что нашёл труп сталкера %s, кажись в кисель вляпался — сапоги и комбез разъело.",
                    "Наткнулся на %s у химической лужи, похоже кисель его доел."
            };
            case ANOMALY_STEAM -> new String[]{
                    "Нашёл тело сталкера %s, кажись паром в аномалии ошпарило."
            };
            case ANOMALY_CAROUSEL, ANOMALY_BLACKHOLE -> new String[]{
                    "Только что видел, что осталось от сталкера %s — кажись в гравианомалию затянуло.",
                    "Наткнулся на труп %s, все кости перекручены — похоже карусель покрутила."
            };
            case ANOMALY_TRAMPOLINE -> new String[]{
                    "Только что нашёл труп сталкера %s, кажись трамплином подбросило и приложило о землю."
            };
            case ANOMALY_GENERIC -> new String[]{
                    "Только что нашёл труп сталкера %s, кажись в аномалию влетел.",
                    "Видел тело %s — не заметил аномалию, не повезло мужику."
            };
            case BLOWOUT -> new String[]{
                    "Только что нашёл труп сталкера %s — не успел в укрытие, выбросом накрыло."
            };
            case FALL -> new String[]{
                    "Только что нашёл труп сталкера %s, кажись сорвался откуда-то и разбился насмерть.",
                    "Видел тело %s внизу — походу упал с высоты и шею свернул."
            };
            case EXPLOSION -> new String[]{
                    "Только что нашёл труп сталкера %s, кажись на гранате или мине подорвался.",
                    "Наткнулся на %s — воронка рядом, взрывом накрыло мужика."
            };
            case FIRE -> new String[]{
                    "Видел труп сталкера %s, кажись сгорел заживо."
            };
            case DROWN -> new String[]{
                    "Наткнулся на труп сталкера %s у воды — кажись захлебнулся мужик."
            };
            case GENERIC -> new String[]{
                    "Только что нашёл труп сталкера %s — не дошёл мужик до базы.",
                    "Видел тело %s на маршруте, похоже Зона забрала ещё одного."
            };
        };
    }
}
