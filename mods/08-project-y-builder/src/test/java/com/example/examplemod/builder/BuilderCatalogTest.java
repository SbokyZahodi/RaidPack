package com.example.examplemod.builder;

import java.util.List;

/** Standalone semantic checks; no Minecraft/Forge startup. */
public final class BuilderCatalogTest {
    public static void main(String[] args) {
        check(BuilderCatalog.categories("Medical Kit").contains("medical"), "medical kit");
        check(BuilderCatalog.categories("Warehouse Crate").contains("storage"), "crate");
        check(BuilderCatalog.categories("Surgical Bed").containsAll(List.of("medical", "sleeping")), "multiple uses");
        check(BuilderCatalog.categories("Steel Pipe Pile").containsAll(List.of("industrial", "debris")), "pipe pile");
        check(BuilderCatalog.categories("Unknown Prop").equals(List.of("other")), "unknown category");
        var medical = BuilderCatalog.profiles("Обустрой МЕДПУНКТ");
        check(medical.size() == 1 && medical.get(0).id().equals("medical"), "Russian profile");
        check(BuilderCatalog.relevance(BuilderCatalog.categories("Medical Kit"), medical)
                > BuilderCatalog.relevance(BuilderCatalog.categories("Blue Truck"), medical), "medical ranking");
        check(BuilderCatalog.profiles("склад и мастерская").size() == 2, "mixed room");
        check(BuilderCatalog.profiles("laboratory").get(0).id().equals("laboratory"), "English profile");
        check(BuilderCatalog.profiles("укрась комнату").isEmpty(), "unspecified function");
        System.out.println("Builder catalog: 10 checks passed (no Minecraft started).");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
