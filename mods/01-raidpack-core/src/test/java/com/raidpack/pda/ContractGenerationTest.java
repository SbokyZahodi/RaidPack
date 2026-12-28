package com.raidpack.pda;

import com.raidpack.content.ArtefactCatalog;
import com.raidpack.content.TradeLootContent.LootCategory;
import com.raidpack.pda.ContractRules.Objective;
import com.raidpack.pda.ProjectYPdaCatalog.Type;
import com.raidpack.trade.ProjectYTradeCatalog;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Metadata, real acceptance snapshots and reward policy only; no game/world/renderer is started. */
public final class ContractGenerationTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        generationAndEconomy();
        duplicateTargets();
        savedTerms();
        svalkaTerms();
        boardTierCaps();
        artefactTerms();
        gearRewards();
        System.out.println("Random contracts: " + checks + " checks passed (no game started).");
    }

    private static void svalkaTerms() {
        var document = new Objective("raidpack:technical_blueprints", 2);
        int baseMoney = ContractRules.money(Type.CONTRACT_ITEMS, document);
        int svalkaMoney = ContractRules.money(Type.CONTRACT_ITEMS, document, 2);
        require(baseMoney == 29_500 && svalkaMoney == 48_500,
                "Only the work fee and premium increase (+75%) before rounding");
        Set<String> npcTargets = new HashSet<>(), partTargets = new HashSet<>(),
                mutantTargets = new HashSet<>(), eliteTargets = new HashSet<>(), caseTargets = new HashSet<>();
        Set<Type> rolledTypes = new HashSet<>();
        for (int seed = 0; seed < 400; seed++) {
            var terms = ContractRules.roll(new Random(seed), seed % 4, Set.of(), 2);
            var type = terms.type();
            var objective = terms.objective();
            rolledTypes.add(type);
            require(terms.rating() == ContractRules.rating(type, objective)
                    && terms.money() > ContractRules.money(type, objective), "T2 adds rubles, not rating");
            require(terms.rewardLocation() == QuestLocation.SVALKA,
                    "Tier-2 contracts must always use Svalka veteran gear rewards");
            require(type != Type.CONTRACT_ITEMS && type != Type.CONTRACT_CATEGORY,
                    "Svalka work never reuses the tier-1 fetch families");
            if (type == Type.CONTRACT_NPC) {
                npcTargets.add(objective.targetId());
                if (objective.targetId().equals("zombified")) {
                    require(objective.required() >= 12 && objective.required() <= 15,
                            "the zombified sweep is a big crowd, not a usual squad");
                }
            }
            if (type == Type.CONTRACT_MUTANT_PARTS) {
                partTargets.add(objective.targetId());
                require(objective.required() == 1, "apex trophy hand-ins ask for a single rare part");
            }
            if (type == Type.CONTRACT_MUTANT_KILL) {
                mutantTargets.add(objective.targetId());
                if (objective.targetId().equals("krovosos")) {
                    require(objective.required() >= 2 && objective.required() <= 3,
                            "bloodsucker culls ask for a single pack of two or three");
                } else {
                    require(ContractRules.minCount(type, targetOf(type, objective)) >= 3
                            && ContractRules.maxCount(type, targetOf(type, objective)) <= 6,
                            "mutant sweeps stay a few beasts, not a war");
                }
            }
            if (type == Type.CONTRACT_ELITE_HUNT) {
                eliteTargets.add(objective.targetId());
                require(objective.required() == 1, "an apex predator is one meeting");
            }
            if (type == Type.CONTRACT_HOTZONE_CASE) {
                caseTargets.add(objective.targetId());
                require(objective.required() == 1, "the vault case is one hand-in");
            }
            var offer = new ProjectYOfferBoard.Offer("svalka", seed % 4, type, QuestLocation.SVALKA,
                    terms.money(), terms.rating(), List.of(new QuestRewardTable.RewardItem("pistol_glock", 1)),
                    ProjectYPdaCatalog.Urgency.REGULAR, 0, objective);
            CompoundTag offerTag = new CompoundTag();
            offer.write(offerTag);
            var readOffer = ProjectYOfferBoard.Offer.read(offerTag);
            require(readOffer != null && readOffer.items().size() == 1
                    && ProjectYTradeCatalog.byId(readOffer.items().get(0).catalogId()).minRank()
                    == RatingProgression.Rank.VETERAN,
                    "Reading a T2 board offer must never downgrade gear to novice/experienced");
            CompoundTag active = ProjectYQuestDirector.acceptedContractState(offer);
            require(ProjectYQuestDirector.metaFromState(active, offer.id()).contractTier() == 2,
                    "Accepted T2 contracts retain their source requirement after a reload");
            require(ProjectYQuestDirector.metaFromState(active, offer.id()).items().stream()
                    .allMatch(item -> ProjectYTradeCatalog.byId(item.catalogId()).minRank()
                            == RatingProgression.Rank.VETERAN),
                    "Accepted T2 contracts must keep veteran gear even at low difficulty");
            active.remove("project_y_contract_tier");
            require(ProjectYQuestDirector.metaFromState(active, offer.id()).contractTier() == 1,
                    "Old reward tiers cannot turn existing orders into new Svalka contracts");
        }
        require(npcTargets.equals(Set.of("bandit", "mercenary", "zombified")),
                "Svalka people are its scrap bandits, mercenary patrols and zombified looters");
        require(partTargets.equals(Set.of("raidpack:mutant_part_chimera", "raidpack:mutant_part_pseudogigant")),
                "Svalka trophies are apex-only parts: chimera claw and pseudogiant hide");
        require(mutantTargets.equals(Set.of("snork", "krovosos", "pseudodog", "boar")),
                "mutant sweeps hunt Svalka packs and bloodsuckers");
        require(eliteTargets.equals(Set.of("chimera", "pseudogigant")),
                "apex hunts name one of the two Svalka predators");
        require(caseTargets.equals(Set.of("raidpack:metal_case")),
                "the hot zone order asks for the vault case");
        require(rolledTypes.containsAll(Set.of(Type.CONTRACT_NPC, Type.CONTRACT_MUTANT_PARTS,
                        Type.CONTRACT_MUTANT_KILL, Type.CONTRACT_ELITE_HUNT, Type.CONTRACT_HOTZONE_CASE)),
                "every Svalka family really rolls");
        // Retired Svalka snork/bloodsucker part orders stay readable for existing saves.
        CompoundTag legacySnork = new CompoundTag();
        new Objective("raidpack:mutant_part_snork", 4).write(legacySnork);
        require(ContractRules.read(Type.CONTRACT_MUTANT_PARTS, legacySnork).required() == 4,
                "existing accepted snork-part contracts still load");
        CompoundTag legacyBloodsucker = new CompoundTag();
        new Objective("raidpack:mutant_part_krovosos", 2).write(legacyBloodsucker);
        require(ContractRules.read(Type.CONTRACT_MUTANT_PARTS, legacyBloodsucker).required() == 2,
                "existing accepted bloodsucker-part contracts still load");
    }

    private static void boardTierCaps() {
        boolean sawT1Bandit = false;
        boolean sawT2Bandit = false;
        for (int seed = 0; seed < 200; seed++) {
            var board = ProjectYOfferBoard.rollBoard(new Random(seed * 97L + 13), Set.of(), 0, 0, offer -> true);
            long t1 = board.stream().filter(offer -> offer.tier() == 1).count();
            long t2 = board.stream().filter(offer -> offer.tier() == 2).count();
            require(t1 == OfferEconomy.MAX_OPEN_CONTRACTS && t2 == OfferEconomy.MAX_OPEN_TIER2_CONTRACTS
                            && board.size() == 15,
                    "fresh board rolls 10 T1 and 5 T2 contracts independently");
            Set<String> ids = new HashSet<>();
            Set<String> targetKeys = new HashSet<>();
            for (var offer : board) {
                require(ids.add(offer.id()), "every board offer id is unique");
                String key = ContractRules.key(offer.type(), offer.objective());
                require(targetKeys.add(key), "no duplicate contract target across T1 and T2");
                require(offer.location() == (offer.tier() == 2 ? QuestLocation.SVALKA : QuestLocation.AGROPROM),
                        "board location matches contract tier");
                if ("CONTRACT_NPC:bandit".equals(key)) {
                    if (offer.tier() == 1) sawT1Bandit = true;
                    if (offer.tier() == 2) sawT2Bandit = true;
                }
            }
        }
        require(sawT1Bandit && sawT2Bandit, "both T1 and T2 still roll bandit hunts across boards");

        var fullT1 = ProjectYOfferBoard.rollBoard(new Random(11), Set.of(), 10, 0, offer -> true);
        require(fullT1.stream().filter(offer -> offer.tier() == 1).count() == 0
                        && fullT1.stream().filter(offer -> offer.tier() == 2).count() == 5,
                "ten active T1 contracts never consume T2 slots");

        var fullT2 = ProjectYOfferBoard.rollBoard(new Random(22), Set.of(), 0, 5, offer -> true);
        require(fullT2.stream().filter(offer -> offer.tier() == 1).count() == 10
                        && fullT2.stream().filter(offer -> offer.tier() == 2).count() == 0,
                "five active T2 contracts never consume T1 slots");

        var mixed = ProjectYOfferBoard.rollBoard(new Random(33), Set.of(), 4, 2, offer -> true);
        require(mixed.stream().filter(offer -> offer.tier() == 1).count() == 6
                        && mixed.stream().filter(offer -> offer.tier() == 2).count() == 3,
                "each tier fills only its own remaining capacity");

        var overflow = ProjectYOfferBoard.rollBoard(new Random(44), Set.of(), 12, 7, offer -> true);
        require(overflow.isEmpty(), "legacy saves above per-tier limits roll no extra contracts");

        // Scientists and Trade Association share a 3-target T2 pool; when all three
        // are already active, remaining T2 slots must spill over to Stalker/MercNET
        // rather than shrinking T2 below 5 or bleeding into T1.
        Set<String> smallPoolExhausted = Set.of(
                ContractRules.key(Type.CONTRACT_MUTANT_PARTS, new Objective("raidpack:mutant_part_chimera", 1)),
                ContractRules.key(Type.CONTRACT_MUTANT_PARTS, new Objective("raidpack:mutant_part_pseudogigant", 1)),
                ContractRules.key(Type.CONTRACT_HOTZONE_CASE, new Objective("raidpack:metal_case", 1)));
        for (int seed = 0; seed < 50; seed++) {
            var board = ProjectYOfferBoard.rollBoard(new Random(seed * 41L + 5),
                    smallPoolExhausted, 10, 3, offer -> true);
            long t1 = board.stream().filter(offer -> offer.tier() == 1).count();
            long t2 = board.stream().filter(offer -> offer.tier() == 2).count();
            require(t1 == 0 && t2 == 2,
                    "exhausted small T2 channel pools spill over within T2 without crossing into T1");
            for (var offer : board) {
                require(!smallPoolExhausted.contains(ContractRules.key(offer.type(), offer.objective())),
                        "spillover never duplicates an already active T2 target");
            }
        }
    }

    private static void artefactTerms() {
        List<String> groups = List.of("electra", "jarka", "carousel", "puh", "trampoline");
        require(ArtefactCatalog.tierOneGroups().equals(groups),
                "only groups with a live tier-one drop can be ordered");
        for (int faction = 0; faction < 4; faction++) {
            require(ContractRules.typesFor(faction, 1).contains(Type.CONTRACT_ARTEFACT),
                    "the tier-one board offers artefact families");
            require(!ContractRules.typesFor(faction, 2).contains(Type.CONTRACT_ARTEFACT),
                    "Svalka never asks for tier-one artefacts");
        }
        require(ContractRules.targets(Type.CONTRACT_ARTEFACT, 1).stream()
                        .map(ContractRules.Target::id).toList().equals(groups),
                "the artefact pool covers exactly the tier-one groups, in catalog order");
        require(ContractRules.targets(Type.CONTRACT_ARTEFACT, 2).isEmpty(),
                "no artefact pool exists at tier two");

        int rolls = 0;
        for (int seed = 0; seed < 2_000; seed++) {
            var terms = ContractRules.roll(new Random(seed * 31L + 3), seed % 4, Set.of());
            if (terms.type() != Type.CONTRACT_ARTEFACT) continue;
            rolls++;
            var objective = terms.objective();
            require(groups.contains(objective.targetId()), "the order names a tier-one artefact group");
            require(objective.required() >= 2 && objective.required() <= 3,
                    "two or three finds make a fair order");
            require(ContractRules.itemId(terms.type(), objective).isEmpty(),
                    "a family order has no single named item");
            require(terms.money() > ContractRules.materialValue(terms.type(), objective)
                            && terms.money() % 500 == 0,
                    "the payout beats the hand-in value and stays round");
            int score = ContractRules.difficulty(terms.type(), objective);
            int expectedMoney = ContractRules.materialValue(terms.type(), objective)
                    + 2_000 + score * 250
                    + ContractRules.CONTRACT_BONUS_MIN
                    + Math.min(ContractRules.CONTRACT_BONUS_MAX - ContractRules.CONTRACT_BONUS_MIN, score * 100)
                    + ContractRules.ARTEFACT_CONTRACT_BONUS;
            expectedMoney = ((expectedMoney + 250) / 500) * 500;
            require(terms.money() == expectedMoney, "artefact orders carry the fixed fifteen-thousand premium");
            Set<String> expected = ArtefactCatalog.tierOneEntriesInGroup(objective.targetId()).stream()
                    .map(entry -> "raidpack:artefact_" + entry.id())
                    .collect(java.util.stream.Collectors.toSet());
            require(ContractRules.handInItemIds(terms.type(), objective).equals(expected),
                    "only tier-one members of the ordered group satisfy the hand-in");
            require(ContractRules.artefactCategoryExampleIds(objective.targetId(), 3).size()
                            == Math.min(3, expected.size()),
                    "the card examples come from the same group");
            require(ContractRules.artefactCategoryLabelKey(objective.targetId())
                            .equals("pda.raidpack.contract.artefact.family." + objective.targetId()),
                    "the family label key follows the group id");
            CompoundTag saved = new CompoundTag();
            objective.write(saved);
            require(ContractRules.read(terms.type(), saved).equals(objective),
                    "a saved artefact order reads back unchanged");
            require(ArtefactCatalog.tierOneEntriesInGroup(objective.targetId()).stream()
                            .allMatch(entry -> ArtefactCatalog.availableAsLoot(entry.id())),
                    "every orderable member is live loot");
        }
        require(rolls > 0, "artefact orders really roll on the tier-one board");
        for (String group : groups) {
            Set<String> expected = ArtefactCatalog.tierOneEntriesInGroup(group).stream()
                    .map(entry -> "raidpack:artefact_" + entry.id())
                    .collect(java.util.stream.Collectors.toSet());
            require(ContractRules.handInItemIds(Type.CONTRACT_ARTEFACT, new Objective(group, 2)).equals(expected),
                    "handing in a " + group + " find accepts the whole tier-one family");
        }
        CompoundTag unknown = new CompoundTag();
        new Objective("kissel", 2).write(unknown);
        require(ContractRules.read(Type.CONTRACT_ARTEFACT, unknown) == Objective.NONE,
                "a group without tier-one members is never accepted");
        require(ContractRules.handInItemIds(Type.CONTRACT_ARTEFACT, new Objective("kissel", 2)).isEmpty(),
                "a group without tier-one members accepts nothing");
    }

    private static ContractRules.Target targetOf(Type type, Objective objective) {
        return ContractRules.targets(type, 2).stream()
                .filter(target -> target.id().equals(objective.targetId())).findFirst().orElseThrow();
    }

    private static void generationAndEconomy() {
        Set<String> items = new HashSet<>(), npcs = new HashSet<>(), parts = new HashSet<>();
        Set<String> categories = new HashSet<>();
        Set<Integer> npcCounts = new HashSet<>(), partCounts = new HashSet<>();
        for (int faction = 0; faction < 4; faction++) for (int seed = 0; seed < 5_000; seed++) {
            long hashed = 0x9E3779B97F4A7C15L * (seed + 1L) + 0xBF58476D1CE4E5B9L * faction + 7L;
            var terms = ContractRules.roll(new Random(hashed), faction, Set.of());
            require(terms != null, "each contact has available targets");
            require(terms.equals(ContractRules.roll(new Random(hashed), faction, Set.of())), "seed is repeatable");
            var objective = terms.objective();
            var target = ContractRules.targets(terms.type()).stream()
                    .filter(candidate -> candidate.id().equals(objective.targetId())).findFirst().orElseThrow();
            require(objective.required() >= ContractRules.minCount(terms.type(), target)
                    && objective.required() <= ContractRules.maxCount(terms.type(), target), "generated count respects target limits");
            require(terms.money() > ContractRules.materialValue(terms.type(), objective), "cash compensates hand-in value plus work");
            require(terms.money() >= ContractRules.materialValue(terms.type(), objective)
                    + ContractRules.CONTRACT_BONUS_MIN, "every order carries the new 14–19k premium");
            require(terms.money() % 500 == 0 && terms.rating() >= 60 && terms.rating() <= 80,
                    "contract reputation stays in the 60–80 band");
            if (terms.type() == Type.CONTRACT_NPC) { npcs.add(objective.targetId()); npcCounts.add(objective.required()); }
            if (terms.type() == Type.CONTRACT_ITEMS) {
                items.add(objective.targetId());
                require(objective.required() <= 4, "specific orders are small, not warehouse runs");
                if (target.price() > 5_000) require(objective.required() == 1, "expensive finds are always single-item orders");
                if (target.bulky()) require(objective.required() == 1, "bulky salvage never fills a bundle order");
            }
            if (terms.type() == Type.CONTRACT_CATEGORY) {
                categories.add(objective.targetId());
                require(ContractRules.handInItemIds(terms.type(), objective).size() >= 4,
                        "a category order accepts several kinds of items");
                if (target.price() <= 1_000) require(objective.required() >= 6,
                        "cheap family bundles ask for a real handful");
            }
            if (terms.type() == Type.CONTRACT_MUTANT_PARTS) { parts.add(objective.targetId()); partCounts.add(objective.required()); }
        }
        require(npcs.equals(Set.of("bandit", "military")), "only existing bandits and military are hunted");
        require(parts.equals(Set.of("raidpack:mutant_part_dog", "raidpack:mutant_part_flesh",
                "raidpack:mutant_part_tushkan", "raidpack:mutant_part_cat")), "four allowed common mutant trophies");
        require(npcCounts.equals(Set.of(5, 6, 7, 8, 9, 10)), "NPC quantities really vary from five to ten");
        require(partCounts.equals(Set.of(3, 4, 5, 6, 7, 8)), "trophy quantities really vary from three to eight");
        require(items.size() == ContractRules.targets(Type.CONTRACT_ITEMS).size(), "all authored junk targets can appear");
        require(items.contains("raidpack:sealed_research_container"), "research container is in the pool");
        require(categories.equals(java.util.Arrays.stream(LootCategory.values())
                .map(LootCategory::id).collect(java.util.stream.Collectors.toSet())),
                "every authored item family can be ordered");
        for (Type type : List.of(Type.CONTRACT_NPC, Type.CONTRACT_ITEMS,
                Type.CONTRACT_CATEGORY, Type.CONTRACT_MUTANT_PARTS,
                Type.CONTRACT_MUTANT_KILL, Type.CONTRACT_ELITE_HUNT, Type.CONTRACT_HOTZONE_CASE)) {
            for (var target : ContractRules.targets(type, 2).isEmpty() ? ContractRules.targets(type)
                    : java.util.stream.Stream.concat(ContractRules.targets(type, 1).stream(),
                    ContractRules.targets(type, 2).stream()).toList()) {
                int low = ContractRules.minCount(type, target), high = ContractRules.maxCount(type, target);
                var small = new Objective(target.id(), low);
                var large = new Objective(target.id(), high);
                require(ContractRules.money(type, large) >= ContractRules.money(type, small), "more work cannot pay less");
                require(ContractRules.rating(type, large) >= ContractRules.rating(type, small), "more work cannot give less rating");
            }
        }
        // The user-facing examples: two lighters and three wire coils are now normal small orders.
        var lighter = ContractRules.targets(Type.CONTRACT_ITEMS).stream()
                .filter(target -> target.id().equals("raidpack:lighter")).findFirst().orElseThrow();
        var wire = ContractRules.targets(Type.CONTRACT_ITEMS).stream()
                .filter(target -> target.id().equals("raidpack:copper_wire")).findFirst().orElseThrow();
        require(ContractRules.minCount(Type.CONTRACT_ITEMS, lighter) == 2
                && ContractRules.maxCount(Type.CONTRACT_ITEMS, lighter) == 4, "lighters are asked for in twos and threes");
        require(ContractRules.minCount(Type.CONTRACT_ITEMS, wire) == 2
                && ContractRules.maxCount(Type.CONTRACT_ITEMS, wire) == 4, "wire coils are asked for in small coils");
        var military = new Objective("military", 8);
        var bandits = new Objective("bandit", 8);
        require(ContractRules.money(Type.CONTRACT_NPC, military) > ContractRules.money(Type.CONTRACT_NPC, bandits),
                "military have a higher cash rate than bandits");
        require(ContractRules.rating(Type.CONTRACT_NPC, military) > ContractRules.rating(Type.CONTRACT_NPC, bandits),
                "military have a higher rating rate than bandits");
    }

    private static void duplicateTargets() {
        Set<String> excluded = new HashSet<>();
        for (int slot = 0; slot < 8; slot++) {
            var terms = ContractRules.roll(new Random(slot * 53L), slot % 4, excluded);
            require(terms != null && excluded.add(ContractRules.key(terms.type(), terms.objective())),
                    "board slots and rerolls select different targets, not merely different quantities");
        }
        require(ContractRules.key(Type.CONTRACT_WIRE, ContractRules.legacy(Type.CONTRACT_WIRE))
                        .equals(ContractRules.key(Type.CONTRACT_ITEMS, new Objective("raidpack:copper_wire", 10))),
                "legacy and random contracts for the same item cannot overlap");
        for (Type type : ContractRules.typesFor(0)) for (var target : ContractRules.targets(type))
            excluded.add(ContractRules.key(type, new Objective(target.id(), 1)));
        require(!ContractRules.available(0, excluded) && ContractRules.roll(new Random(1), 0, excluded) == null,
                "exhausted pools fail safely without an infinite reroll");
    }

    private static void savedTerms() throws Exception {
        for (int seed = 0; seed < 500; seed++) {
            var terms = ContractRules.roll(new Random(seed), seed % 4, Set.of());
            var gear = QuestRewardTable.rollContractGear(new Random(seed), terms.difficulty(), terms.rewardLocation(), offer -> true);
            var offer = new ProjectYOfferBoard.Offer("saved_" + seed, seed % 4, terms.type(), terms.rewardLocation(),
                    terms.money(), terms.rating(), gear, ProjectYPdaCatalog.Urgency.REGULAR, 2, terms.objective());
            CompoundTag board = new CompoundTag();
            offer.write(board);
            var restored = ProjectYOfferBoard.Offer.read(TagParser.parseTag(board.toString()));
            require(offer.equals(restored), "board reload retains exact target, count, payout, gear and reroll price");
            CompoundTag active = ProjectYQuestDirector.acceptedContractState(offer);
            active.putInt("project_y_quest_progress", Math.max(0, terms.objective().required() - 1));
            active = TagParser.parseTag(active.toString());
            var meta = ProjectYQuestDirector.metaFromState(active, offer.id());
            require(meta != null && meta.objective().equals(terms.objective()), "real accepted state keeps rolled goal");
            require(meta.baseMoney() == terms.money() && meta.ratingReward() == terms.rating() && meta.items().equals(gear),
                    "accepted rewards never reroll on save/load");
            require(active.getInt("project_y_quest_required") == terms.objective().required(), "accepted progress uses the actual rolled count");
        }
        CompoundTag legacy = new CompoundTag();
        legacy.putString("project_y_quest_offer_type", "CONTRACT_DOSIMETERS");
        legacy.putString("project_y_quest_offer_faction", "scientists");
        legacy.putInt("project_y_quest_offer_money", 30_000);
        legacy.putInt("project_y_quest_offer_rep", 40);
        var meta = ProjectYQuestDirector.metaFromState(legacy, "old_order");
        require(meta.objective().required() == 3 && meta.baseMoney() == 30_000 && meta.ratingReward() == 40,
                "already accepted old fixed orders keep original quantities and rewards");
        CompoundTag invalid = new CompoundTag();
        new Objective("military", 0).write(invalid);
        require(ContractRules.read(Type.CONTRACT_NPC, invalid).required() == 0, "incomplete rolled terms cannot become a free reward");
    }

    private static void gearRewards() {
        Set<String> genres = new HashSet<>();
        int[] scores = {18, 30, 50};
        for (int difficulty : scores) {
            int awarded = 0;
            Random random = new Random(711);
            var ceiling = difficulty >= 40 ? QuestLocation.SVALKA : QuestLocation.AGROPROM;
            for (int roll = 0; roll < 10_000; roll++) {
                var rewards = QuestRewardTable.rollContractGear(random, difficulty, ceiling, offer -> true);
                require(rewards.size() <= 1, "one gun or one suit, never a bundle of gear");
                if (rewards.isEmpty()) continue;
                awarded++;
                var gear = ProjectYTradeCatalog.byId(rewards.get(0).catalogId());
                require(gear.gunId() != null || gear.category() == ProjectYTradeCatalog.Category.ARMOR, "bonus is real gear, not ammo or food");
                require(ceiling.allows(gear.minRank()) && gear.price() <= ContractRules.gearBudget(difficulty),
                        "bonus respects both difficulty rank ceiling and price budget");
                require(rewards.equals(QuestRewardTable.forLocation(rewards, ceiling)), "saved gear cannot change during normalization");
                genres.add(gear.gunId() != null ? "gun" : "armor");
            }
            int expected = ContractRules.gearChance(difficulty) * 100;
            require(Math.abs(awarded - expected) < 250, "observed gear chance follows the declared difficulty tier");
        }
        require(genres.equals(Set.of("gun", "armor")), "both weapons and armor can be awarded");
        require(QuestRewardTable.rollContractGear(new Random(5), 50, QuestLocation.SVALKA, offer -> false).isEmpty(),
                "missing content never creates a phantom bonus");
    }

    private static void require(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
