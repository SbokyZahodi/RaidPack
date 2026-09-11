package com.example.examplemod.builder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Name-based hints, not claims about block functionality. No game dependencies. */
final class BuilderCatalog {
    record Profile(String id, String keywords, List<String> categories, String layout) { }
    private static final List<Profile> PROFILES = List.of(
            new Profile("warehouse", "склад|warehouse|storage", List.of("storage", "industrial"),
                    "Group cargo on pallets and shelving along walls; leave loading space and aisles."),
            new Profile("medical", "медпункт|медицин|больниц|лазарет|medical|clinic|hospital", List.of("medical", "furniture", "lighting"),
                    "Provide a treatment area with bedside access, medical supplies and a separate waiting seat; keep treatment surfaces tidy."),
            new Profile("workshop", "мастерск|ремонт|workshop|repair", List.of("industrial", "storage", "furniture", "lighting"),
                    "Make a workbench with tools, a task light, parts storage and a small repair area; leave working space in front."),
            new Profile("barracks", "казарм|убежищ|спальн|barracks|shelter|bedroom", List.of("sleeping", "furniture", "storage", "lighting"),
                    "Separate sleeping, personal storage and a small shared sitting area; keep bedside access and group belongings near their owner."),
            new Profile("laboratory", "лаборатор|laboratory|laborator|\\blab\\b", List.of("medical", "electronics", "industrial", "lighting"),
                    "Separate sample handling, instruments and records; use controlled clutter and clear access to equipment."));
    private static final String[][] CATEGORIES = {
            {"medical", "medical|surgical|iv drip|medicine|first aid|медицин|аптеч|хирург|капельниц"},
            {"sleeping", "bed|mattress|bunk|кроват|матрас|койк"},
            {"lighting", "lamp|light|lantern|ламп|светиль|фонар"},
            {"storage", "crate|box|cabinet|shelf|shelving|wardrobe|safe|barrel|drum|pallet|ящик|шкаф|полк|бочк|поддон|сейф"},
            {"furniture", "table|desk|chair|stool|sofa|bench|стол|стул|диван|скам"},
            {"electronics", "computer|monitor|radio|television|electric meter|компьютер|монитор|радио|телевиз"},
            {"industrial", "tool|generator|pipe|rebar|battery|machine|parts|tank|инструмент|генератор|труб|станок|запчаст|аккумулятор"},
            {"debris", "scattered|pile|rubbish|trash|debris|scrap|мусор|облом|разброс|лом"},
            {"structure", "brick|concrete|wall|window|door|beam|plank|кирпич|бетон|стен|окно|двер|балк|доск"},
            {"signage", "sign|poster|знак|плакат|таблич"},
            {"vehicle", " car|truck|jeep|van |humvee|vehicle|bike|машин|грузовик|автомоб|велосипед"}
    };

    static List<String> categories(String name) {
        String text = " " + name.toLowerCase(Locale.ROOT) + " ";
        List<String> result = new ArrayList<>();
        for (String[] rule : CATEGORIES)
            if (java.util.regex.Pattern.compile(rule[1]).matcher(text).find()) result.add(rule[0]);
        return result.isEmpty() ? List.of("other") : List.copyOf(result);
    }

    static List<Profile> profiles(String request) {
        String text = request.toLowerCase(Locale.ROOT);
        return PROFILES.stream().filter(profile -> java.util.regex.Pattern.compile(profile.keywords()).matcher(text).find()).toList();
    }

    static int relevance(List<String> categories, List<Profile> profiles) {
        return profiles.stream().anyMatch(profile -> profile.categories().stream().anyMatch(categories::contains)) ? 200 : 0;
    }
}
