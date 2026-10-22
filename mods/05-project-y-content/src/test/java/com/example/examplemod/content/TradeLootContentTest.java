package com.example.examplemod.content;

import com.example.examplemod.simulation.api.Faction;
import net.minecraft.world.item.Rarity;

/** Pure catalog checks; does not bootstrap Forge or launch Minecraft. */
public final class TradeLootContentTest {
    private TradeLootContentTest() {
    }

    public static void main(String[] args) {
        var definitions = TradeLootContent.definitions();
        check(definitions.size() == 29, "expected 29 trade-loot definitions");
        check(definitions.stream().filter(value -> value.rarity() == Rarity.COMMON).count() == 18,
                "expected 18 common items");
        check(definitions.stream().filter(value -> value.rarity() == Rarity.UNCOMMON).count() == 7,
                "expected 7 uncommon items");
        check(definitions.stream().filter(value -> value.rarity() == Rarity.RARE).count() == 4,
                "expected 4 rare items");
        check(definitions.stream().mapToInt(TradeLootContent.Definition::weight).sum() == 230,
                "unexpected total loot weight");
        var ticketCounts = new java.util.HashMap<String, Integer>();
        for (int ticket = 0; ticket < 230; ticket++) {
            ticketCounts.merge(TradeLootContent.definitionForTicket(ticket).id(), 1, Integer::sum);
        }
        for (var definition : definitions) {
            check(ticketCounts.getOrDefault(definition.id(), 0) == definition.weight(),
                    "weighted tickets must reach every item exactly: " + definition.id());
        }
        check(definitions.stream().allMatch(value -> value.price() > 0), "all prices must be positive");
        // Logical loot groups: every grouped id must exist and stay within its rarity band.
        var byId = new java.util.HashMap<String, TradeLootContent.Definition>();
        for (var definition : definitions) {
            byId.put(definition.id(), definition);
        }
        check(byId.size() == definitions.size(), "loot ids must be unique");
        var bulkyIds = java.util.Set.of("dead_laptop", "car_alternator", "armor_parts");
        int ordinaryMax = definitions.stream()
                .filter(value -> value.rarity() == Rarity.COMMON && !value.bulky())
                .mapToInt(TradeLootContent.Definition::price).max().orElseThrow();
        for (var definition : definitions) {
            check(definition.bulky() == bulkyIds.contains(definition.id()),
                    "only the three requested salvage items occupy four cells");
            if (definition.bulky()) {
                check(definition.price() > ordinaryMax, "bulky junk must sell above ordinary common junk");
            }
        }
        check(byId.get("wedding_ring_box").rarity() == Rarity.RARE, "wedding ring must stay rare");
        check(TradeLootContent.valuableIds().contains("wedding_ring_box"), "ring must be reachable in safes");
        check(TradeLootContent.techIds().containsAll(java.util.Set.of("dead_laptop", "car_alternator", "hard_drive")),
                "technical salvage must be reachable in technical crates");
        check(TradeLootContent.weaponJunkIds().containsAll(java.util.Set.of("empty_magazine_box", "armor_parts")),
                "magazines and armor parts must be reachable in weapon crates");
        check(TradeLootContent.medicalJunkIds().contains("empty_syringe"), "syringe must be reachable in medical crates");
        check(TradeLootContent.factionIds(Faction.MILITARY).equals(java.util.Set.of("personal_dog_tag", "field_radio")),
                "military signatures");
        check(TradeLootContent.factionIds(Faction.BANDIT).equals(java.util.Set.of("gold_chain", "loot_vodka")),
                "bandit signatures");
        check(TradeLootContent.factionIds(Faction.STALKER).equals(java.util.Set.of("pocket_dosimeter")),
                "stalker reuses the existing dosimeter");
        for (Faction faction : Faction.values()) {
            check(poolTicketResolves(TradeLootContent.factionIds(faction)), "faction tickets stay in their pool");
            for (Faction other : Faction.values()) {
                if (other == faction) continue;
                for (var definition : TradeLootContent.npcFallbackDefinitions(faction)) {
                    check(!TradeLootContent.factionIds(other).contains(definition.id()),
                            "NPC fallback must not leak another faction's signature");
                }
            }
        }
        check(TradeLootContent.factionIds(null).isEmpty(), "unknown faction has no signatures");
        checkGroupsContainOnly(byId, TradeLootContent.techIds(), "tech");
        checkGroupsContainOnly(byId, TradeLootContent.weaponJunkIds(), "weapon junk");
        checkGroupsContainOnly(byId, TradeLootContent.medicalJunkIds(), "medical junk");
        checkGroupsContainOnly(byId, TradeLootContent.valuableIds(), "valuable");
        checkGroupsContainOnly(byId, TradeLootContent.commonJunkIds(), "common junk");
        check(!TradeLootContent.filterDefinitions(TradeLootContent.techIds()).isEmpty(), "tech pool not empty");
        check(!TradeLootContent.filterDefinitions(TradeLootContent.valuableIds()).isEmpty(), "valuable pool not empty");
        check(!TradeLootContent.filterDefinitions(TradeLootContent.commonJunkIds()).isEmpty(), "common pool not empty");
        // Weighted sub-pools must resolve inside their own pool.
        check(poolTicketResolves(TradeLootContent.techIds()), "tech ticket resolves in pool");
        check(poolTicketResolves(TradeLootContent.valuableIds()), "valuable ticket resolves in pool");
        // Safe-crate artefact bonus: rare and epic only, at least the 8 known ones.
        var rare = ArtefactContent.rareDefinitions();
        check(rare.size() == 8, "expected 8 rare/epic artefacts, got " + rare.size());
        check(rare.stream().allMatch(value ->
                        value.rarity() == Rarity.RARE || value.rarity() == Rarity.EPIC),
                "rare pool must hold RARE/EPIC only");
        check(rare.stream().anyMatch(value -> value.id().equals("kristal")), "kristal must be in rare pool");
        // Exhaust every safe-loot ticket: all rare items remain reachable and epic stays rare.
        int total = rare.stream().mapToInt(value -> ArtefactCatalog.entry(value.id()).weight()).sum();
        var counts = new java.util.HashMap<String, Integer>();
        for (int ticket = 0; ticket < total; ticket++) {
            var selected = ArtefactContent.rareDefinitionForTicket(ticket);
            check(selected.rarity() == Rarity.RARE || selected.rarity() == Rarity.EPIC,
                    "safe roll must stay in rare/epic pool");
            counts.merge(selected.id(), 1, Integer::sum);
        }
        check(counts.size() == 8, "all rare/epic artefacts must remain reachable in safes");
        check(counts.get("vivert") > counts.get("night_star"), "cheaper rare must appear more often");
        check(counts.get("night_star") > counts.get("kristal"), "epic must be rarer than expensive rare");
        check(counts.get("kristal") * 20 < total, "epic must occupy less than 5% of safe artefact rolls");
    }

    private static void checkGroupsContainOnly(java.util.Map<String, TradeLootContent.Definition> byId,
                                               java.util.Set<String> ids, String name) {
        check(!ids.isEmpty(), name + " group must not be empty");
        for (String id : ids) {
            check(byId.containsKey(id), name + " group references unknown loot id: " + id);
        }
    }

    private static boolean poolTicketResolves(java.util.Set<String> ids) {
        var pool = TradeLootContent.filterDefinitions(ids);
        int total = pool.stream().mapToInt(TradeLootContent.Definition::weight).sum();
        for (int ticket = 0; ticket < total; ticket++) {
            var resolved = TradeLootContent.definitionForTicket(pool, ticket);
            if (!ids.contains(resolved.id())) {
                return false;
            }
        }
        return true;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
