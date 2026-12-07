package com.example.examplemod.pda;

import net.minecraft.nbt.CompoundTag;

/**
 * Offline checks for grouping contacts: the faction catalog, quest pools,
 * legacy named-contact mapping and per-faction reputation. No game is started.
 */
public final class FactionSystemTest {
    private static int checks;

    private FactionSystemTest() {
    }

    public static void main(String[] args) {
        catalog();
        legacyMigration();
        reputation();
        System.out.println("Faction system: catalog, quest pools, legacy mapping and reputation passed "
                + checks + " checks (no game started).");
    }

    private static void catalog() {
        expect(4, ProjectYPdaCatalog.FACTIONS.size(), "four grouping contacts");
        String[] ids = {"stalker_channel", "scientists", "mercnet", "trade_association"};
        for (int index = 0; index < ids.length; index++) {
            expect(ids[index], ProjectYPdaCatalog.FACTIONS.get(index).id(), "faction id " + index);
            expect(index, ProjectYPdaCatalog.factionIndex(ids[index]), "faction index " + ids[index]);
            expect(ids[index], ProjectYPdaCatalog.factionId(index), "faction id by index");
            expect("pda.examplemod.faction." + ids[index] + ".name",
                    ProjectYPdaCatalog.factionNameKey(ids[index]), "name key " + ids[index]);
            require(!ProjectYPdaCatalog.typesFor(index).isEmpty(),
                    "every faction must issue at least one quest type: " + ids[index]);
        }
        expect(-1, ProjectYPdaCatalog.factionIndex("centa"), "old contact ids are not factions");
        expect(-1, ProjectYPdaCatalog.factionIndex(""), "empty id is unknown");
        expect("", ProjectYPdaCatalog.factionId(-1), "negative index has no id");
        expect("pda.examplemod.faction.unknown.name",
                ProjectYPdaCatalog.factionNameKey("nobody"), "unknown faction fallback name");
        expect(true, ProjectYPdaCatalog.isMerchantFaction(
                ProjectYPdaCatalog.factionIndex("trade_association")), "trade association trades");
        expect(false, ProjectYPdaCatalog.isMerchantFaction(0), "stalker channel does not trade");

        // Every quest type belongs to exactly one faction pool.
        for (ProjectYPdaCatalog.Type type : ProjectYPdaCatalog.Type.values()) {
            if (ContractRules.isContract(type)) {
                require(java.util.stream.IntStream.range(0, 4)
                        .anyMatch(faction -> ContractRules.typesFor(faction).contains(ContractRules.category(type))
                                || ContractRules.typesFor(faction, 2).contains(type)),
                        "every contract has an issuing channel: " + type);
                continue;
            }
            int owners = 0;
            for (ProjectYPdaCatalog.Task task : ProjectYPdaCatalog.TASKS) {
                if (task.type() == type) {
                    owners++;
                }
            }
            expect(1, owners, "one issuing faction for " + type);
        }
        int totalTypes = 0;
        for (int index = 0; index < ProjectYPdaCatalog.FACTIONS.size(); index++) {
            totalTypes += ProjectYPdaCatalog.typesFor(index).size();
        }
        expect(ProjectYPdaCatalog.TASKS.size(), totalTypes,
                "faction pools cover all quest types without duplicates");
        expect(0, ProjectYPdaCatalog.typesFor(-1).size(), "unknown faction pool is empty");
        expect(0, ProjectYPdaCatalog.typesFor(4).size(), "out of range faction pool is empty");
    }

    private static void legacyMigration() {
        String[] oldIds = {"centa", "grinch", "umnik", "skif", "voron"};
        int[] expected = {3, 0, 1, 0, 2};
        expect(oldIds.length, ProjectYPdaCatalog.legacyTraderIds().size(), "five legacy contacts");
        for (int index = 0; index < oldIds.length; index++) {
            expect(oldIds[index], ProjectYPdaCatalog.legacyTraderIds().get(index),
                    "legacy id " + index);
            expect(expected[index], ProjectYPdaCatalog.factionIndexForTrader(oldIds[index]),
                    "legacy id maps to faction: " + oldIds[index]);
            expect(expected[index], ProjectYPdaCatalog.legacyTraderFactionIndex(index),
                    "legacy index maps to faction: " + index);
        }
        for (int index = 0; index < ProjectYPdaCatalog.FACTIONS.size(); index++) {
            expect(index, ProjectYPdaCatalog.factionIndexForTrader(
                    ProjectYPdaCatalog.factionId(index)), "current faction id resolves to itself");
        }
        expect(-1, ProjectYPdaCatalog.legacyTraderFactionIndex(-1), "negative legacy index");
        expect(-1, ProjectYPdaCatalog.legacyTraderFactionIndex(5), "legacy index past the old five");
        expect(-1, ProjectYPdaCatalog.factionIndexForTrader("unknown"), "unknown trader id");
        expect(-1, ProjectYPdaCatalog.factionIndexForTrader(null), "null trader id");
    }

    private static void reputation() {
        CompoundTag data = new CompoundTag();
        for (int index = 0; index < ProjectYPdaCatalog.FACTIONS.size(); index++) {
            expect(0, FactionReputationData.get(data, index), "new character rep " + index);
        }
        expect(30, FactionReputationData.add(data, 0, 30), "award applied in full");
        expect(30, FactionReputationData.get(data, 0), "award persists");
        expect(0, FactionReputationData.get(data, 1), "other factions unaffected");
        expect(-10, FactionReputationData.add(data, 0, -10), "penalty is reported as a delta");
        expect(20, FactionReputationData.get(data, 0), "penalty persists");

        FactionReputationData.set(data, 1, 9_995);
        expect(5, FactionReputationData.add(data, 1, 500), "award stops at the cap");
        expect(FactionReputationData.MAX_REPUTATION, FactionReputationData.get(data, 1),
                "reputation cap is 10 000");
        expect(0, FactionReputationData.add(data, 1, 100), "no overflow past the cap");
        FactionReputationData.set(data, 2, 20);
        expect(-20, FactionReputationData.add(data, 2, -100), "penalty floors at zero");
        expect(0, FactionReputationData.get(data, 2), "no negative reputation debt");

        FactionReputationData.set(data, 3, 12_345);
        expect(FactionReputationData.MAX_REPUTATION, FactionReputationData.get(data, 3),
                "set clamps high");
        FactionReputationData.set(data, 3, -5);
        expect(0, FactionReputationData.get(data, 3), "set clamps low");

        int[] all = FactionReputationData.all(data);
        expect(4, all.length, "snapshot lists every faction");
        expect(20, all[0], "snapshot order 0");
        expect(FactionReputationData.MAX_REPUTATION, all[1], "snapshot order 1");
        expect(0, all[2], "snapshot order 2");
        expect(0, all[3], "snapshot order 3");

        expect(0, FactionReputationData.add(data, -1, 50), "unknown faction gains nothing");
        expect(0, FactionReputationData.add(data, 4, 50), "out of range faction gains nothing");
        expect(0, FactionReputationData.get(data, "unknown"), "unknown id reads as zero");

        CompoundTag clone = new CompoundTag();
        FactionReputationData.copy(data, clone);
        expect(20, FactionReputationData.get(clone, 0), "reputation survives player cloning");
        FactionReputationData.add(data, 0, 100);
        expect(20, FactionReputationData.get(clone, 0), "clone owns independent reputation");
        expect(120, FactionReputationData.get(data, 0), "source keeps its own value");

        CompoundTag emptyCopy = new CompoundTag();
        FactionReputationData.copy(emptyCopy, clone);
        expect(20, FactionReputationData.get(clone, 0), "copying empty data does not erase values");
    }

    private static void expect(long expected, long actual, String name) {
        checks++;
        if (expected != actual) {
            throw new AssertionError(name + " expected=" + expected + " actual=" + actual);
        }
    }

    private static void expect(Object expected, Object actual, String name) {
        checks++;
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(name + " expected=" + expected + " actual=" + actual);
        }
    }

    private static void require(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
