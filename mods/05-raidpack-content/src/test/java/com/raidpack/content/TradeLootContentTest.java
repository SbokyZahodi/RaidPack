package com.raidpack.content;

import com.raidpack.content.TradeLootContent.LootCategory;
import com.raidpack.simulation.api.Faction;
import net.minecraft.world.item.Rarity;

/** Pure catalog checks; does not bootstrap Forge or launch Minecraft. */
public final class TradeLootContentTest {
    private TradeLootContentTest() {
    }

    public static void main(String[] args) {
        var definitions = TradeLootContent.definitions();
        check(definitions.size() == 42, "expected 42 trade-loot definitions");
        check(definitions.stream().filter(value -> value.rarity() == Rarity.COMMON).count() == 24,
                "expected 24 common items");
        check(definitions.stream().filter(value -> value.rarity() == Rarity.UNCOMMON).count() == 10,
                "expected 10 uncommon items");
        check(definitions.stream().filter(value -> value.rarity() == Rarity.RARE).count() == 8,
                "expected 8 rare items");
        check(definitions.stream().mapToInt(TradeLootContent.Definition::weight).sum() == 324,
                "unexpected total loot weight");
        var ticketCounts = new java.util.HashMap<String, Integer>();
        for (int ticket = 0; ticket < 324; ticket++) {
            ticketCounts.merge(TradeLootContent.definitionForTicket(ticket).id(), 1, Integer::sum);
        }
        for (var definition : definitions) {
            check(ticketCounts.getOrDefault(definition.id(), 0) == definition.weight(),
                    "weighted tickets must reach every item exactly: " + definition.id());
        }
        check(definitions.stream().allMatch(value -> value.price() > 0), "all prices must be positive");
        check(definitions.stream().allMatch(value -> !value.categories().isEmpty()),
                "every loot item must belong to at least one contract category");
        for (LootCategory category : LootCategory.values()) {
            var pool = TradeLootContent.definitionsInCategory(category);
            check(pool.size() >= 4, "category contract has too few items: " + category.id());
            check(pool.stream().allMatch(value -> value.categories().contains(category)),
                    "category pool leaked a foreign item: " + category.id());
            check(TradeLootContent.itemIdsInCategory(category).equals(pool.stream()
                            .map(value -> "raidpack:" + value.id())
                            .collect(java.util.stream.Collectors.toSet())),
                    "category hand-in ids must match its pool: " + category.id());
        }
        check(TradeLootContent.categoriesOf("field_compass").contains(LootCategory.TECH),
                "compass belongs to radio-technical parts");
        check(TradeLootContent.categoriesOf("field_binoculars").contains(LootCategory.TECH),
                "binoculars belong to radio-technical parts");
        check(TradeLootContent.categoriesOf("water_purification_tablets").contains(LootCategory.SURVIVAL),
                "purification tablets belong to survival supplies");
        check(TradeLootContent.categoriesOf("solid_fuel").contains(LootCategory.SURVIVAL),
                "solid fuel belongs to survival supplies");
        check(TradeLootContent.categoriesOf("army_canteen").contains(LootCategory.SURVIVAL),
                "canteen belongs to survival supplies");
        check(TradeLootContent.categoriesOf("technical_blueprints").contains(LootCategory.DOCUMENTS),
                "blueprints belong to documents");
        check(TradeLootContent.categoriesOf("object_y_folder").contains(LootCategory.DOCUMENTS),
                "Object Y folder belongs to documents");
        check(TradeLootContent.categoriesOf("armor_parts").contains(LootCategory.GEAR),
                "armor parts belong to gear");
        check(TradeLootContent.categoriesOf("gold_chain").contains(LootCategory.VALUABLES),
                "gold chain belongs to valuables");
        // Logical loot groups: every grouped id must exist and stay within its rarity band.
        var byId = new java.util.HashMap<String, TradeLootContent.Definition>();
        for (var definition : definitions) {
            byId.put(definition.id(), definition);
        }
        check(byId.size() == definitions.size(), "loot ids must be unique");
        var archiveItems = java.util.Set.of("tagged_keys", "facility_pass", "technical_blueprints",
                "audio_cassette", "building_plan", "secret_file", "object_y_folder");
        check(TradeLootContent.archiveIds().containsAll(archiveItems), "all new items belong to the archive pool");
        check(TradeLootContent.genericDefinitions().stream().noneMatch(value -> archiveItems.contains(value.id())),
                "new archive items do not leak into the generic NPC pool");
        check(TradeLootContent.genericDefinitions().stream()
                        .noneMatch(value -> TradeLootContent.svalkaOnlyIds().contains(value.id())),
                "Svalka T2 trophies do not leak into the generic pool");
        check(poolTicketResolves(TradeLootContent.svalkaOnlyIds()), "Svalka T2 tickets resolve in pool");
        check(poolTicketResolves(TradeLootContent.archiveIds()), "archive tickets resolve in archive pool");
        var bulkyIds = java.util.Set.of("dead_laptop", "armor_parts");
        int ordinaryMax = definitions.stream()
                .filter(value -> value.rarity() == Rarity.COMMON && !value.bulky())
                .mapToInt(TradeLootContent.Definition::price).max().orElseThrow();
        for (var definition : definitions) {
            check(definition.bulky() == bulkyIds.contains(definition.id()),
                    "only the two requested salvage items occupy four cells");
            if (definition.bulky()) {
                check(definition.price() > ordinaryMax, "bulky junk must sell above ordinary common junk");
            }
        }
        check(byId.get("wedding_ring_box").rarity() == Rarity.RARE, "wedding ring must stay rare");
        check(TradeLootContent.valuableIds().contains("wedding_ring_box"), "ring must be reachable in safes");
        check(TradeLootContent.techIds().containsAll(java.util.Set.of("dead_laptop", "hard_drive")),
                "technical salvage must be reachable in technical crates");
        check(TradeLootContent.weaponJunkIds().containsAll(java.util.Set.of("empty_magazine_box", "armor_parts")),
                "magazines and armor parts must be reachable in weapon crates");
        check(TradeLootContent.medicalJunkIds().contains("empty_syringe"), "syringe must be reachable in medical crates");
        var fieldSupplies = java.util.Set.of("field_compass", "gas_mask_filter", "water_purification_tablets",
                "solid_fuel", "army_canteen", "field_binoculars");
        check(TradeLootContent.commonJunkIds().containsAll(fieldSupplies),
                "all six field supplies must be reachable in backpacks and common crates");
        check(TradeLootContent.medicalJunkIds().containsAll(java.util.Set.of(
                "gas_mask_filter", "water_purification_tablets")), "medical crates include protection supplies");
        check(TradeLootContent.weaponJunkIds().containsAll(java.util.Set.of(
                "field_compass", "gas_mask_filter", "field_binoculars")), "weapon crates include field equipment");
        for (Faction faction : Faction.values()) {
            var npcIds = TradeLootContent.npcDefinitions(faction).stream()
                    .map(TradeLootContent.Definition::id).collect(java.util.stream.Collectors.toSet());
            check(npcIds.containsAll(fieldSupplies), "field supplies are shared across NPC factions");
        }
        check(TradeLootContent.factionIds(Faction.MILITARY).equals(java.util.Set.of("personal_dog_tag", "field_radio")),
                "military signatures");
        check(TradeLootContent.factionIds(Faction.BANDIT).equals(java.util.Set.of("gold_chain")),
                "bandit signatures");
        check(TradeLootContent.factionIds(Faction.STALKER).equals(java.util.Set.of("pocket_dosimeter")),
                "stalker reuses the existing dosimeter");
        check(TradeLootContent.factionIds(Faction.MERCENARY).isEmpty(),
                "mercenaries carry generic valuables without a signature trinket");
        check(TradeLootContent.factionIds(Faction.ZOMBIFIED).isEmpty(),
                "the infected carry no signature loot");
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
        // Safe-crate artefact bonus includes old and imported rare/epic items.
        var rare = ArtefactContent.rareDefinitions();
        check(rare.size() == 30, "expected 30 active rare/epic artefacts, got " + rare.size());
        check(rare.stream().noneMatch(value -> value.id().equals("sc2019_11400") || value.id().equals("sc2019_11401")),
                "Christmas ornaments are absent from safe loot");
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
        check(counts.size() == rare.size(), "all rare/epic artefacts must remain reachable in safes");
        check(counts.containsKey("sc2019_11008") && counts.containsKey("sc2019_11303"),
                "imported rare/epic artefacts are reachable in safes");
        check(counts.get("plenka") > counts.get("night_star"), "cheaper rare must appear more often");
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
