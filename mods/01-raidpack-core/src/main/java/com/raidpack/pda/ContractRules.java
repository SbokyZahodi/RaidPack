package com.raidpack.pda;

import com.raidpack.ai.mutant.MutantPartPrices;
import com.raidpack.content.ArtefactCatalog;
import com.raidpack.content.TradeLootContent;
import com.raidpack.content.TradeLootContent.Definition;
import com.raidpack.content.TradeLootContent.LootCategory;
import com.raidpack.pda.ProjectYPdaCatalog.Type;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Rarity;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/** Rolled contract terms, immutable after acceptance. Legacy fixed orders remain readable. */
public final class ContractRules {
    public static final String TARGET_KEY = "contract_target";
    public static final String COUNT_KEY = "contract_required";
    /** New contracts add a 14–19k premium on top of material value and the work fee. */
    public static final int CONTRACT_BONUS_MIN = 14_000;
    public static final int CONTRACT_BONUS_MAX = 19_000;
    /** Specific-item orders pay 1.5× the fence value of their small hand-in. */
    public static final double SPECIALIZED_MATERIAL_MULTIPLIER = 1.5D;
    /** Artefact family orders carry a fixed fifteen-thousand premium over the shared formula. */
    public static final int ARTEFACT_CONTRACT_BONUS = 15_000;
    /** Tier-2 contracts add +75% on top of the work fee and premium (material stays base). */
    public static final int TIER2_WORK_BONUS_PERCENT = 75;
    private static final int CATEGORY_TARGET_WEIGHT = 8;
    public record Objective(String targetId, int required) {
        public static final Objective NONE = new Objective("", 0);
        public Objective {
            targetId = targetId == null ? "" : targetId;
            required = Math.max(0, Math.min(64, required));
        }
        public void write(CompoundTag tag) {
            tag.putString(TARGET_KEY, targetId);
            tag.putInt(COUNT_KEY, required);
        }
    }
    public record Target(String id, int price, int weight, int effort, int rarity, boolean bulky) { }
    public record Rolled(Type type, Objective objective, int money, int rating, int difficulty,
                         QuestLocation rewardLocation) { }

    private static final List<Target> NPCS = List.of(
            new Target("bandit", 0, 1, 3, 0, false),
            new Target("military", 0, 1, 5, 0, false));
    /** Svalka-only human targets: scrap bandits, mercenary patrols and zombified looters. */
    private static final List<Target> SVALKA_NPCS = List.of(
            new Target("bandit", 0, 1, 3, 0, false),
            new Target("mercenary", 0, 1, 5, 0, false),
            new Target("zombified", 0, 1, 2, 0, false));
    private static final List<Target> PARTS = java.util.stream.Stream.of("dog", "flesh", "tushkan", "cat")
            .map(kind -> new Target("raidpack:mutant_part_" + kind, MutantPartPrices.price(kind),
                    1, switch (kind) { case "dog" -> 4; case "tushkan" -> 2; default -> 3; }, 0, false))
            .toList();
    /** Svalka-only apex trophies: chimera claw and pseudogiant hide (single hand-in). */
    private static final List<Target> SVALKA_PARTS = List.of(
            new Target("raidpack:mutant_part_chimera", MutantPartPrices.price("chimera"), 1, 35, 0, false),
            new Target("raidpack:mutant_part_pseudogigant", MutantPartPrices.price("pseudogigant"), 1, 39, 0, false));
    /** Retired Svalka trophy targets kept readable so already accepted orders can still finish. */
    private static final List<Target> LEGACY_SVALKA_PARTS = List.of(
            new Target("raidpack:mutant_part_snork", MutantPartPrices.price("snork"), 1, 5, 0, false),
            new Target("raidpack:mutant_part_krovosos", MutantPartPrices.price("krovosos"), 1, 7, 0, false));
    /** Mid-tier mutants hunted on the Svalka: packs and bloodsuckers of tier 2. */
    private static final List<Target> SVALKA_MUTANTS = List.of(
            new Target("snork", 0, 1, 4, 0, false),
            new Target("krovosos", 0, 1, 7, 0, false),
            new Target("pseudodog", 0, 1, 3, 0, false),
            new Target("boar", 0, 1, 3, 0, false));
    /** Apex predators of the Svalka: one guaranteed meeting per raid with an open hunt. */
    private static final List<Target> ELITE_MUTANTS = List.of(
            new Target("chimera", 0, 1, 37, 0, false),
            new Target("pseudogigant", 0, 1, 41, 0, false));
    /** The hot-zone vault case: one hand-in, obtainable only from a cleared hot zone stash. */
    private static final List<Target> HOTZONE_CASES = List.of(
            new Target("raidpack:metal_case", 12_000, 1, 0, 2, false));
    private static final List<Target> ITEMS = TradeLootContent.definitions().stream()
            .map(item -> new Target("raidpack:" + item.id(), item.price(), item.weight(), 0,
                    rarityValue(item.rarity()), item.bulky())).toList();
    /** One representative target per item family; the actual hand-in accepts any member. */
    private static final List<Target> CATEGORIES = java.util.Arrays.stream(LootCategory.values())
            .map(ContractRules::categoryTarget)
            .filter(target -> target.price() > 0)
            .toList();
    /**
     * Tier-one artefact families: one representative target per group whose
     * hand-in accepts any tier-one member. Groups without a tier-one drop
     * never roll, so the pool is derived instead of hardcoded.
     */
    private static final List<Target> ARTEFACT_CATEGORIES = ArtefactCatalog.tierOneGroups().stream()
            .map(ContractRules::artefactTarget)
            .toList();

    private ContractRules() { }

    private static int rarityValue(Rarity rarity) {
        return switch (rarity) {
            case UNCOMMON -> 1;
            case RARE, EPIC -> 2;
            default -> 0;
        };
    }

    /**
     * A category order pays for an average family member instead of one named
     * item. Weighted averages follow the authored loot frequency, so common
     * salvage cannot be priced like a rare prototype.
     */
    private static Target categoryTarget(LootCategory category) {
        List<Definition> pool = TradeLootContent.definitionsInCategory(category);
        long priceWeight = 0L, priceTotal = 0L, rarityWeight = 0L, rarityTotal = 0L;
        for (Definition definition : pool) {
            int weight = Math.max(1, definition.weight());
            priceWeight += weight;
            priceTotal += (long) definition.price() * weight;
            rarityWeight += weight;
            rarityTotal += (long) rarityValue(definition.rarity()) * weight;
        }
        int averagePrice = priceWeight == 0L ? 0
                : (int) Math.max(100L, Math.round(priceTotal / (double) priceWeight / 100.0D) * 100L);
        int averageRarity = rarityWeight == 0L ? 0
                : (int) Math.round(rarityTotal / (double) rarityWeight);
        return new Target(category.id(), averagePrice, CATEGORY_TARGET_WEIGHT, 0, averageRarity, false);
    }

    private static Target artefactTarget(String group) {
        List<ArtefactCatalog.Entry> pool = ArtefactCatalog.tierOneEntriesInGroup(group);
        long weightTotal = 0L, priceTotal = 0L, rarityTotal = 0L;
        for (ArtefactCatalog.Entry entry : pool) {
            int weight = Math.max(1, entry.weight());
            weightTotal += weight;
            priceTotal += (long) entry.price() * weight;
            rarityTotal += (long) artefactRarity(entry.tier()) * weight;
        }
        int averagePrice = weightTotal == 0L ? 0
                : (int) Math.max(100L, Math.round(priceTotal / (double) weightTotal / 100.0D) * 100L);
        int averageRarity = weightTotal == 0L ? 0
                : (int) Math.round(rarityTotal / (double) weightTotal);
        return new Target(group, averagePrice, CATEGORY_TARGET_WEIGHT, 0, averageRarity, false);
    }

    private static int artefactRarity(ArtefactCatalog.Tier tier) {
        return switch (tier) {
            case UNCOMMON -> 1;
            case RARE, EPIC -> 2;
            default -> 0;
        };
    }

    public static boolean isContract(Type type) { return type != null && type.name().startsWith("CONTRACT_"); }
    public static boolean isContract(String type) { return isContract(ProjectYPdaCatalog.typeOf(type)); }

    public static Type category(Type type) {
        if (type == null) return null;
        return switch (type) {
            case CONTRACT_MILITARY, CONTRACT_BANDITS -> Type.CONTRACT_NPC;
            case CONTRACT_WIRE, CONTRACT_DOSIMETERS, CONTRACT_CATEGORY -> Type.CONTRACT_ITEMS;
            case CONTRACT_DOG_TAILS -> Type.CONTRACT_MUTANT_PARTS;
            default -> type;
        };
    }

    /** A broad family order rather than one named item. */
    public static boolean isCategory(Type type) {
        return type == Type.CONTRACT_CATEGORY;
    }

    /** Specific-item delivery (including the legacy wire and dosimeter orders). */
    public static boolean isSpecialized(Type type) {
        return category(type) == Type.CONTRACT_ITEMS && !isCategory(type);
    }

    public static List<Type> typesFor(int faction) {
        return typesFor(faction, 1);
    }

    /** Tier 2 rolls only Svalka work; item and category orders stay a tier-1 chore. */
    public static List<Type> typesFor(int faction, int tier) {
        if (tier < 2) {
            return switch (faction) {
                case 0, 2 -> List.of(Type.CONTRACT_NPC, Type.CONTRACT_ITEMS,
                        Type.CONTRACT_CATEGORY, Type.CONTRACT_ARTEFACT, Type.CONTRACT_MUTANT_PARTS);
                case 1, 3 -> List.of(Type.CONTRACT_ITEMS,
                        Type.CONTRACT_CATEGORY, Type.CONTRACT_ARTEFACT, Type.CONTRACT_MUTANT_PARTS);
                default -> List.of();
            };
        }
        return switch (faction) {
            case 0, 2 -> List.of(Type.CONTRACT_NPC, Type.CONTRACT_MUTANT_KILL,
                    Type.CONTRACT_ELITE_HUNT, Type.CONTRACT_HOTZONE_CASE, Type.CONTRACT_MUTANT_PARTS);
            case 1, 3 -> List.of(Type.CONTRACT_MUTANT_PARTS, Type.CONTRACT_HOTZONE_CASE);
            default -> List.of();
        };
    }

    /** Contracts whose objective is a field kill count rather than a hand-in. */
    public static boolean isKill(Type type) {
        return category(type) == Type.CONTRACT_NPC || type == Type.CONTRACT_MUTANT_KILL
                || type == Type.CONTRACT_ELITE_HUNT;
    }

    public static List<Target> targets(Type type) {
        return targets(type, 1);
    }

    public static List<Target> targets(Type type, int tier) {
        if (tier >= 2) {
            return switch (type) {
                case CONTRACT_NPC -> SVALKA_NPCS;
                case CONTRACT_MUTANT_PARTS -> SVALKA_PARTS;
                case CONTRACT_MUTANT_KILL -> SVALKA_MUTANTS;
                case CONTRACT_ELITE_HUNT -> ELITE_MUTANTS;
                case CONTRACT_HOTZONE_CASE -> HOTZONE_CASES;
                default -> List.of();
            };
        }
        if (type == Type.CONTRACT_ARTEFACT) return ARTEFACT_CATEGORIES;
        if (type == Type.CONTRACT_CATEGORY) return CATEGORIES;
        Type category = category(type);
        if (category == Type.CONTRACT_NPC) return NPCS;
        if (category == Type.CONTRACT_ITEMS) return ITEMS;
        if (category == Type.CONTRACT_MUTANT_PARTS) return PARTS;
        return List.of();
    }

    public static String key(Type type, Objective objective) {
        return category(type) + ":" + objective.targetId();
    }

    public static boolean available(int faction, Set<String> excluded) {
        return available(faction, excluded, 1);
    }

    public static boolean available(int faction, Set<String> excluded, int tier) {
        return typesFor(faction, tier).stream().anyMatch(type -> !availableTargets(type, excluded, tier).isEmpty());
    }

    private static List<Target> availableTargets(Type type, Set<String> excluded, int tier) {
        return targets(type, tier).stream()
                .filter(target -> !excluded.contains(key(type, new Objective(target.id(), 1))))
                .toList();
    }

    /** Target weights follow the authored junk loot catalog; very rare valuables remain rare orders. */
    public static Rolled roll(Random random, int faction, Set<String> excluded) {
        return roll(random, faction, excluded, 1);
    }

    public static Rolled roll(Random random, int faction, Set<String> excluded, int tier) {
        List<Type> types = typesFor(faction, tier).stream()
                .filter(type -> !availableTargets(type, excluded, tier).isEmpty()).toList();
        if (types.isEmpty()) return null;
        Type type = types.get(random.nextInt(types.size()));
        List<Target> pool = availableTargets(type, excluded, tier);
        int pick = random.nextInt(pool.stream().mapToInt(Target::weight).sum());
        Target target = pool.get(pool.size() - 1);
        for (Target candidate : pool) {
            pick -= candidate.weight();
            if (pick < 0) { target = candidate; break; }
        }
        int min = minCount(type, target), max = maxCount(type, target);
        Objective objective = new Objective(target.id(), min + random.nextInt(max - min + 1));
        int difficulty = difficulty(type, objective);
        return new Rolled(type, objective, money(type, objective, tier), rating(type, objective), difficulty,
                tier >= 2 ? QuestLocation.SVALKA : gearLocation(difficulty));
    }

    static QuestLocation gearLocation(int difficulty) {
        return difficulty >= 40 ? QuestLocation.SVALKA : QuestLocation.AGROPROM;
    }

    /**
     * Specific orders are deliberately small: two candles or three wire coils
     * are a chore, not a warehouse run. Category orders accept any family
     * member and ask for a larger bundle. Svalka work sizes to its target:
     * zombified crowds ask for a real sweep, apex predators for one meeting.
     */
    public static int minCount(Type type, Target target) {
        Type category = category(type);
        if (type == Type.CONTRACT_ARTEFACT) return 2;
        if (category == Type.CONTRACT_NPC) return "zombified".equals(target.id()) ? 12 : 5;
        if (type == Type.CONTRACT_MUTANT_KILL) {
            return "snork".equals(target.id()) ? 4 : "krovosos".equals(target.id()) ? 2 : 3;
        }
        if (type == Type.CONTRACT_ELITE_HUNT || type == Type.CONTRACT_HOTZONE_CASE) return 1;
        if (category == Type.CONTRACT_MUTANT_PARTS) {
            return switch (target.id()) {
                case "raidpack:mutant_part_chimera",
                        "raidpack:mutant_part_pseudogigant",
                        "raidpack:mutant_part_krovosos" -> 1;
                default -> 3;
            };
        }
        if (isCategory(type)) {
            return target.price() <= 1_000 ? 6 : target.price() <= 2_500 ? 5
                    : target.price() <= 5_000 ? 4 : target.price() <= 8_000 ? 3 : 2;
        }
        if (target.bulky()) return 1;
        return target.price() <= 2_500 ? 2 : 1;
    }

    public static int maxCount(Type type, Target target) {
        Type category = category(type);
        if (type == Type.CONTRACT_ARTEFACT) return 3;
        if (category == Type.CONTRACT_NPC) return "zombified".equals(target.id()) ? 15 : 10;
        if (type == Type.CONTRACT_MUTANT_KILL) {
            return "snork".equals(target.id()) ? 6 : "krovosos".equals(target.id()) ? 3 : 5;
        }
        if (type == Type.CONTRACT_ELITE_HUNT || type == Type.CONTRACT_HOTZONE_CASE) return 1;
        if (category == Type.CONTRACT_MUTANT_PARTS) {
            return switch (target.id()) {
                case "raidpack:mutant_part_chimera", "raidpack:mutant_part_pseudogigant" -> 1;
                case "raidpack:mutant_part_krovosos" -> 2;
                case "raidpack:mutant_part_snork" -> 5;
                default -> 8;
            };
        }
        if (isCategory(type)) {
            return target.price() <= 1_000 ? 10 : target.price() <= 2_500 ? 8
                    : target.price() <= 5_000 ? 6 : target.price() <= 8_000 ? 5 : 4;
        }
        return target.bulky() ? 1 : target.price() <= 1_000 ? 4
                : target.price() <= 2_500 ? 3 : target.price() <= 5_000 ? 2 : 1;
    }

    public static Objective read(Type type, CompoundTag tag) {
        if (!tag.contains(TARGET_KEY)) return legacy(type);
        Objective result = new Objective(tag.getString(TARGET_KEY), tag.getInt(COUNT_KEY));
        if (!isContract(type)) return Objective.NONE;
        Target target = target(type, result);
        if (target == null || result.required() <= 0) return Objective.NONE;
        // Old accepted fixed and rolled orders keep their original quantity
        // (for example ten cheap finds or three dosimeters).
        int min, max;
        if (isCategory(type)) {
            min = 1;
            max = 32;
        } else if (category(type) == Type.CONTRACT_ITEMS) {
            min = 1;
            max = 16;
        } else {
            min = minCount(type, target);
            max = maxCount(type, target);
        }
        if (result.required() < min || result.required() > max) return Objective.NONE;
        return result;
    }

    public static Objective legacy(Type type) {
        if (type == null) return Objective.NONE;
        return switch (type) {
            case CONTRACT_MILITARY -> new Objective("military", 10);
            case CONTRACT_BANDITS -> new Objective("bandit", 10);
            case CONTRACT_WIRE -> new Objective("raidpack:copper_wire", 5);
            case CONTRACT_DOSIMETERS -> new Objective("raidpack:pocket_dosimeter", 3);
            case CONTRACT_DOG_TAILS -> new Objective("raidpack:mutant_part_dog", 5);
            default -> Objective.NONE;
        };
    }

    private static Target target(Type type, Objective objective) {
        // Accepted state is tier-agnostic here: a saved Svalka order must keep
        // resolving even though its target never rolls at tier 1.
        Target found = targets(type, 1).stream()
                .filter(target -> target.id().equals(objective.targetId())).findFirst().orElse(null);
        if (found != null) return found;
        found = targets(type, 2).stream()
                .filter(target -> target.id().equals(objective.targetId())).findFirst().orElse(null);
        if (found != null) return found;
        if (category(type) == Type.CONTRACT_MUTANT_PARTS) {
            return LEGACY_SVALKA_PARTS.stream()
                    .filter(target -> target.id().equals(objective.targetId())).findFirst().orElse(null);
        }
        return null;
    }

    public static int difficulty(Type type, Objective objective) {
        Target target = target(type, objective);
        if (target == null) return 0;
        if (type == Type.CONTRACT_MUTANT_KILL || type == Type.CONTRACT_ELITE_HUNT) {
            return 4 + objective.required() * target.effort();
        }
        if (category(type) == Type.CONTRACT_NPC) return 4 + objective.required() * target.effort();
        if (category(type) == Type.CONTRACT_MUTANT_PARTS) return 6 + objective.required() * target.effort();
        return 6 + objective.required() * (2 + target.rarity()) + 24 / Math.max(1, target.weight())
                + Math.min(16, target.price() / 2_000) + (target.bulky() ? 4 : 0);
    }

    public static int materialValue(Type type, Objective objective) {
        Target target = target(type, objective);
        return target == null ? 0 : target.price() * objective.required();
    }

    public static int money(Type type, Objective objective) {
        return money(type, objective, 1);
    }

    static int money(Type type, Objective objective, int tier) {
        int score = difficulty(type, objective);
        int material = materialValue(type, objective);
        if (isSpecialized(type)) {
            material = (int) Math.round(material * SPECIALIZED_MATERIAL_MULTIPLIER);
        }
        int rate = isKill(type) ? 500 : isSpecialized(type) ? 350 : 250;
        int fee = 2_000 + score * rate;
        int bonus = isSpecialized(type) ? CONTRACT_BONUS_MAX
                : CONTRACT_BONUS_MIN + Math.min(CONTRACT_BONUS_MAX - CONTRACT_BONUS_MIN, score * 100);
        int work = fee + bonus;
        int tier2Bonus = tier >= 2 ? (work * TIER2_WORK_BONUS_PERCENT) / 100 : 0;
        return round500(material + work + tier2Bonus
                + (type == Type.CONTRACT_ARTEFACT ? ARTEFACT_CONTRACT_BONUS : 0));
    }

    /** Contract reputation is the 60–80 band, scaled only by the work itself. */
    public static int rating(Type type, Objective objective) {
        double base = 60.0D + Math.min(20.0D, difficulty(type, objective) * 0.4D);
        return Math.max(60, Math.min(80, (int) Math.round(base / 5.0D) * 5));
    }

    public static int gearChance(int difficulty) { return difficulty >= 40 ? 25 : difficulty >= 25 ? 15 : 8; }
    public static int gearBudget(int difficulty) { return Math.min(125_000, 20_000 + difficulty * 1_500); }
    private static int round500(int value) { return ((value + 250) / 500) * 500; }

    /** Named item for a specific order; empty for kills and family orders. */
    public static String itemId(Type type, Objective objective) {
        return isKill(type) || isCategory(type) || type == Type.CONTRACT_ARTEFACT ? "" : objective.targetId();
    }

    /** Item ids that satisfy one hand-in step of the objective. */
    public static Set<String> handInItemIds(Type type, Objective objective) {
        if (isKill(type)) return Set.of();
        if (type == Type.CONTRACT_ARTEFACT) {
            return ArtefactCatalog.tierOneEntriesInGroup(objective.targetId()).stream()
                    .map(entry -> "raidpack:artefact_" + entry.id())
                    .collect(Collectors.toUnmodifiableSet());
        }
        if (isCategory(type)) {
            LootCategory category = LootCategory.byId(objective.targetId());
            return category == null ? Set.of() : TradeLootContent.itemIdsInCategory(category);
        }
        return objective.targetId().isBlank() ? Set.of() : Set.of(objective.targetId());
    }

    /** Translation key of a family name, e.g. {@code ...contract.category.tech}. */
    public static String categoryLabelKey(String categoryId) {
        return "pda.raidpack.contract.category." + categoryId;
    }

    /** Cheapest family members are the most useful realistic examples on a card. */
    public static List<String> categoryExampleIds(String categoryId, int limit) {
        LootCategory category = LootCategory.byId(categoryId);
        if (category == null || limit <= 0) return List.of();
        return TradeLootContent.definitionsInCategory(category).stream()
                .sorted(Comparator.comparingInt(Definition::price).thenComparing(Definition::id))
                .limit(limit)
                .map(definition -> "raidpack:" + definition.id())
                .toList();
    }

    /** Translation key of an artefact family name, e.g. {@code ...artefact.family.electra}. */
    public static String artefactCategoryLabelKey(String groupId) {
        return "pda.raidpack.contract.artefact.family." + groupId;
    }

    /** Cheapest tier-one members are the most useful realistic examples on a card. */
    public static List<String> artefactCategoryExampleIds(String groupId, int limit) {
        if (limit <= 0) return List.of();
        return ArtefactCatalog.tierOneEntriesInGroup(groupId).stream()
                .sorted(Comparator.comparingInt(ArtefactCatalog.Entry::price)
                        .thenComparing(ArtefactCatalog.Entry::id))
                .limit(limit)
                .map(entry -> "raidpack:artefact_" + entry.id())
                .toList();
    }
    // Compatibility helpers for metadata/tests from the fixed-contract release.
    public static int required(Type type) { return legacy(type).required(); }
    public static String itemId(Type type) { return itemId(type, legacy(type)); }
    public static int money(Type type) { return money(type, legacy(type)); }
    public static int rating(Type type) { return rating(type, legacy(type)); }
}
