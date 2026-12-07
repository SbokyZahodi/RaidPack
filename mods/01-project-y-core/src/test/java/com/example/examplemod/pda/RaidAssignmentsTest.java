package com.example.examplemod.pda;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Offline state/economy checks: no client, world or server is launched. */
public final class RaidAssignmentsTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        ratingAndDraw();
        settlementAndRecovery();
        legacyQueue();
        individualReroll();
        partialHandIn();
        System.out.println("Contracts and raid assignments: " + checks + " checks passed (no game started).");
    }

    private static void ratingAndDraw() {
        int[] expected = {-60, -30, 0, 30, 60};
        for (int done = 0; done <= 4; done++) {
            require(RaidAssignmentRules.ratingDelta(done, 4) == expected[done], "rating for " + done);
        }
        require(RaidAssignmentRules.ratingDelta(5, 4) == 60, "over-completion cannot multiply rewards");
        require(RaidAssignmentRules.ratingDelta(-5, 4) == -60, "negative completed count");
        require(RaidAssignmentRules.ratingDelta(0, 0) == 0, "no work, no penalty");
        require(RaidAssignmentRules.ratingDelta(0, -1) == 0, "invalid count is harmless");
        var territory = ProjectYPdaCatalog.Type.TERRITORY_CHECK;
        require(RaidAssignmentRules.money(territory, 1) == 1_500, "T1 keeps its payout");
        require(RaidAssignmentRules.money(territory, 2) == 1_875, "T2 adds a quarter of its work payout");
        int elites = 0;
        var variants = new java.util.HashSet<List<ProjectYPdaCatalog.Type>>();
        for (int seed = 0; seed < 1000; seed++) {
            var roll = RaidAssignmentRules.roll(new Random(seed));
            require(roll.size() == ProjectYPdaCatalog.TASKS.size(), "replacement candidates are retained");
            var first = roll.stream().limit(4).map(ProjectYPdaCatalog.Task::type).toList();
            require(new java.util.HashSet<>(first).size() == 4, "four distinct assignments");
            require(first.stream().noneMatch(ContractRules::isContract), "contracts cannot become mandatory raid work");
            variants.add(first);
            if (first.contains(ProjectYPdaCatalog.Type.HUNTER_HUNT)) elites++;
        }
        require(elites < 200, "apex hunts remain rare, instead of appearing in half the raids");
        require(variants.size() > 50, "raid starts have different combinations and order");
        require(ContractRules.required(ProjectYPdaCatalog.Type.CONTRACT_MILITARY) == 10, "small military order");
        require(ContractRules.required(ProjectYPdaCatalog.Type.CONTRACT_WIRE) == 5, "five wire coils");
        require(ContractRules.required(ProjectYPdaCatalog.Type.CONTRACT_DOSIMETERS) == 3, "three dosimeters");
        require(ContractRules.itemId(ProjectYPdaCatalog.Type.CONTRACT_DOG_TAILS).equals("examplemod:mutant_part_dog"),
                "reuse the real authored dog trophy");
        require(ContractRules.isCategory(ProjectYPdaCatalog.Type.CONTRACT_CATEGORY), "category contracts are explicit");
        Set<String> tech = ContractRules.handInItemIds(ProjectYPdaCatalog.Type.CONTRACT_CATEGORY,
                new ContractRules.Objective("tech", 6));
        require(tech.containsAll(Set.of("examplemod:copper_wire", "examplemod:field_compass",
                "examplemod:field_binoculars")), "family order accepts the whole radio-technical pool");
        require(ContractRules.handInItemIds(ProjectYPdaCatalog.Type.CONTRACT_ITEMS,
                new ContractRules.Objective("examplemod:lighter", 2))
                .equals(Set.of("examplemod:lighter")), "specific orders still accept one exact item");
        require(ContractRules.rating(ProjectYPdaCatalog.Type.CONTRACT_CATEGORY,
                new ContractRules.Objective("tech", 6)) >= 60, "category reputation stays in the new band");
    }

    private static CompoundTag assignment(ProjectYPdaCatalog.Type type, boolean ready) {
        CompoundTag data = new CompoundTag();
        data.putBoolean(RaidAssignmentLedger.FLAG, true);
        data.putString("project_y_quest_offer_type", type.name());
        data.putBoolean("test_ready", ready);
        return data;
    }

    private static void settlementAndRecovery() throws Exception {
        for (int done = 0; done <= 4; done++) {
            CompoundTag states = new CompoundTag();
            for (int i = 0; i < 4; i++) states.put("raid_" + i,
                    assignment(ProjectYPdaCatalog.Type.TERRITORY_CHECK, i < done));
            CompoundTag contract = new CompoundTag();
            contract.putString("project_y_quest_offer_type", "CONTRACT_MILITARY");
            contract.putInt("project_y_quest_progress", 7);
            states.put("contract", contract.copy());
            // Exercise a real NBT save/load boundary before settlement.
            states = TagParser.parseTag(states.toString());
            var result = RaidAssignmentLedger.claim(states, true, entry -> entry.data().getBoolean("test_ready"));
            require(result.completed() == done && result.entries().size() == 4, "all issued work settles once");
            require(result.rating() == RaidAssignmentRules.ratingDelta(done, 4), "saved completion controls the result");
            require(states.size() == 1 && contract.equals(states.getCompound("contract")), "contract progress survives settlement");
            var repeated = RaidAssignmentLedger.claim(states, true, entry -> true);
            require(repeated.entries().isEmpty() && repeated.rating() == 0, "replayed extraction cannot pay twice");
        }
        CompoundTag states = new CompoundTag();
        states.put("kill", assignment(ProjectYPdaCatalog.Type.SQUAD_HUNT, true));
        states.put("scout", assignment(ProjectYPdaCatalog.Type.TERRITORY_CHECK, true));
        states.put("cargo", assignment(ProjectYPdaCatalog.Type.STASH_RAID, true));
        states.put("pda", assignment(ProjectYPdaCatalog.Type.INFORMANT_EXTRACTION, true));
        var failed = RaidAssignmentLedger.claim(states, false, entry -> true);
        require(failed.completed() == 2 && failed.rating() == 0, "death keeps field achievements but cannot deliver cargo");
        require(RaidAssignmentLedger.claim(states, false, entry -> true).rating() == 0,
                "respawn/recovery cannot repeat the failure penalty");
        states.put("unavailable", assignment(ProjectYPdaCatalog.Type.MUTANT_HUNT, false));
        states.remove("unavailable");
        require(RaidAssignmentLedger.claim(states, false, entry -> false).rating() == 0,
                "a rejected placement is not an unfinished task");
    }

    private static ProjectYOfferBoard.Offer offer(String id, int count) {
        return new ProjectYOfferBoard.Offer(id, 3, ProjectYPdaCatalog.Type.CONTRACT_WIRE,
                QuestLocation.AGROPROM, 10_000, 25, List.of(), ProjectYPdaCatalog.Urgency.REGULAR, count);
    }

    private static void legacyQueue() {
        CompoundTag states = new CompoundTag();
        for (int index = 0; index < ProjectYPdaCatalog.TASKS.size(); index++) {
            var task = ProjectYPdaCatalog.TASKS.get(index);
            CompoundTag data = new CompoundTag();
            data.putString("project_y_quest_offer_type", task.type().name());
            data.putString("project_y_quest_offer_faction", ProjectYPdaCatalog.factionId(task.factionIndex()));
            data.putString("project_y_quest_offer_location", "agroprom");
            states.put("legacy_" + index, data);
        }
        CompoundTag contract = new CompoundTag();
        contract.putString("project_y_quest_offer_type", "CONTRACT_WIRE");
        contract.putString("project_y_quest_offer_faction", "trade_association");
        states.put("a_contract", contract.copy());
        require(RaidAssignmentLedger.selectLegacy(states, QuestLocation.CORDON).isEmpty(),
                "queued work from another destination cannot enter the current raid");
        for (int raid = 0; raid < 2; raid++) {
            var selected = RaidAssignmentLedger.selectLegacy(states, QuestLocation.AGROPROM);
            require(selected.size() == 4, "eight legacy tasks are split across two four-task raids");
            for (String id : selected) states.getCompound(id).putBoolean(RaidAssignmentLedger.FLAG, true);
            var settled = RaidAssignmentLedger.claim(states, false, entry -> false);
            require(settled.entries().size() == 4 && settled.rating() == -60, "only this raid's issued work is settled");
            require(states.getCompound("a_contract").equals(contract), "legacy migration leaves cumulative contracts intact");
        }
        require(states.size() == 1, "queued work is preserved until its own raid, then cleared exactly once");
    }

    private static void individualReroll() {
        CompoundTag board = new CompoundTag();
        ListTag rows = new ListTag();
        for (String id : List.of("left", "chosen", "right")) {
            CompoundTag row = new CompoundTag();
            offer(id, 0).write(row);
            rows.add(row);
        }
        board.put("offers", rows);
        CompoundTag beforeLeft = rows.getCompound(0).copy(), beforeRight = rows.getCompound(2).copy();
        require(ProjectYOfferBoard.replaceOffer(board, "chosen", offer("new", 1)), "one selected slot replaced");
        require(rows.size() == 3 && beforeLeft.equals(rows.getCompound(0)) && beforeRight.equals(rows.getCompound(2)),
                "other contracts, positions and prices stay unchanged");
        var replacement = ProjectYOfferBoard.Offer.read(rows.getCompound(1));
        require(replacement.refreshPrice() == 40_000, "replacement carries its own higher price");
        require(ProjectYOfferBoard.Offer.read(rows.getCompound(0)).refreshPrice() == 20_000,
                "another card still has its first-reroll price");
        CompoundTag beforeReplay = board.copy();
        require(!ProjectYOfferBoard.replaceOffer(board, "chosen", offer("replay", 2)) && beforeReplay.equals(board),
                "old offer id cannot replace another card or replay the purchase");
    }

    private static void partialHandIn() throws Exception {
        SharedConstants.tryDetectVersion();
        // Registry-only fixture, like the existing inventory checks. Full Bootstrap opens Forge networking.
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        net.minecraft.core.registries.BuiltInRegistries.bootStrap();
        var registry = (net.minecraftforge.registries.ForgeRegistry<Item>) ForgeRegistries.ITEMS;
        registry.unfreeze();
        net.minecraftforge.registries.GameData.unfreezeData();
        Item wire = new Item(new Item.Properties());
        Item unrelated = new Item(new Item.Properties());
        ForgeRegistries.ITEMS.register(new ResourceLocation("projecty_test", "contract_wire"), wire);
        ForgeRegistries.ITEMS.register(new ResourceLocation("projecty_test", "contract_other"), unrelated);
        registry.freeze();
        net.minecraft.core.registries.BuiltInRegistries.ITEM.freeze();
        net.minecraftforge.registries.GameData.vanillaSnapshot();
        var inventory = new SimpleContainer(4);
        inventory.setItem(0, new ItemStack(wire, 2));
        inventory.setItem(1, new ItemStack(unrelated, 8));
        inventory.setItem(2, new ItemStack(wire, 4));
        require(ContractInventory.take(inventory, "projecty_test:contract_wire", 3) == 3, "partial hand-in across slots");
        require(inventory.getItem(0).isEmpty() && inventory.getItem(2).getCount() == 3, "consume exactly the requested units");
        require(inventory.getItem(1).getCount() == 8, "unrelated items retained");
        require(ContractInventory.take(inventory, "projecty_test:contract_wire", 0) == 0, "completed order consumes nothing more");
        require(ContractInventory.take(inventory, "projecty_test:contract_wire", 5) == 3, "last partial hand-in never invents items");
        var family = new SimpleContainer(3);
        family.setItem(0, new ItemStack(wire, 2));
        family.setItem(1, new ItemStack(unrelated, 3));
        family.setItem(2, new ItemStack(wire, 1));
        require(ContractInventory.take(family, Set.of("projecty_test:contract_wire",
                        "projecty_test:contract_other"), 4) == 4,
                "a family order spans several accepted item ids");
        require(family.getItem(0).isEmpty() && family.getItem(1).getCount() == 1,
                "family hand-in consumes exactly the requested mixed units");
        var svalka = new SimpleContainer(3);
        svalka.setItem(0, new ItemStack(wire, 2));
        ItemStack found = new ItemStack(wire, 3);
        ContractLoot.markFound(found);
        svalka.setItem(1, found);
        ItemStack extracted = found.copy();
        ContractLoot.markExtracted(extracted);
        svalka.setItem(2, extracted);
        require(ContractInventory.take(svalka, Set.of("projecty_test:contract_wire"), 5, 2) == 3,
                "T2 accepts only items already extracted from Svalka");
        require(svalka.getItem(0).getCount() == 2 && svalka.getItem(1).getCount() == 3,
                "Stored or unextracted items cannot be consumed by T2 work");
        ContractLoot.markExtracted(svalka.getItem(0));
        require(!ContractLoot.canSubmit(svalka.getItem(0), 2), "Extracting brought supplies cannot turn them into Svalka cargo");
    }

    private static void require(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
