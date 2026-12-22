package com.raidpack.pda;

import com.raidpack.trade.ProjectYTradeCatalog;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

/**
 * Item rewards for board offers, resolved from the trader catalog (guns,
 * ammo, armor, consumables — everything the trader sells).
 * The quest location controls both category weights and the maximum gear
 * rank. The character's purchase unlocks never raise that ceiling.
 */
public final class QuestRewardTable {
    /** One granted stack: a trader-catalog offer id plus stack count. */
    public record RewardItem(String catalogId, int count) {
    }

    private record PoolEntry(ProjectYTradeCatalog.Sub sub, int weight) {
    }

    private QuestRewardTable() {
    }

    /** One additional gun OR suit, rolled once when a contract appears and kept in its saved terms. */
    public static List<RewardItem> rollContractGear(Random random, int difficulty, QuestLocation ceiling) {
        return rollContractGear(random, difficulty, ceiling, ProjectYTradeCatalog.Offer::isAvailable);
    }

    static List<RewardItem> rollContractGear(Random random, int difficulty, QuestLocation ceiling,
                                            Predicate<ProjectYTradeCatalog.Offer> available) {
        if (random.nextInt(100) >= ContractRules.gearChance(difficulty)) return List.of();
        List<ProjectYTradeCatalog.Offer> pool = ProjectYTradeCatalog.all().stream()
                .filter(offer -> (offer.gunId() != null || offer.category() == ProjectYTradeCatalog.Category.ARMOR
                            && offer.sub() != ProjectYTradeCatalog.Sub.ARMOR_CLOTHING)
                        && offer.price() > 0 && offer.price() <= ContractRules.gearBudget(difficulty)
                        && allows(offer, ceiling) && available.test(offer)).toList();
        boolean armor = random.nextBoolean();
        var categoryPool = pool.stream().filter(offer -> armor
                ? offer.category() == ProjectYTradeCatalog.Category.ARMOR : offer.gunId() != null).toList();
        if (categoryPool.isEmpty()) categoryPool = pool;
        if (categoryPool.isEmpty()) return List.of();
        return List.of(new RewardItem(categoryPool.get(random.nextInt(categoryPool.size())).id(), 1));
    }

    /** Rolls up to {@code count} reward stacks for the given location. */
    public static List<RewardItem> roll(Random random, QuestLocation location, int count) {
        return roll(random, location, count, ProjectYTradeCatalog.Offer::isAvailable);
    }

    /** Availability is supplied separately so metadata-only checks need no game bootstrap. */
    static List<RewardItem> roll(Random random, QuestLocation location, int count,
                                 Predicate<ProjectYTradeCatalog.Offer> available) {
        List<PoolEntry> pool = poolFor(location.level());
        int total = 0;
        for (PoolEntry entry : pool) {
            total += entry.weight();
        }
        List<RewardItem> result = new ArrayList<>();
        List<String> usedIds = new ArrayList<>();
        for (int slot = 0; slot < count; slot++) {
            String picked = pick(random, pool, total, usedIds, location, available);
            if (picked != null) {
                usedIds.add(picked);
                result.add(new RewardItem(picked, 1));
            }
        }
        return List.copyOf(result);
    }

    public static boolean isGear(ProjectYTradeCatalog.Offer offer) {
        return offer != null && (offer.gunId() != null
                || (offer.category() == ProjectYTradeCatalog.Category.ARMOR
                && offer.sub() != ProjectYTradeCatalog.Sub.ARMOR_CLOTHING));
    }

    public static boolean allows(ProjectYTradeCatalog.Offer offer, QuestLocation location) {
        if (offer == null || location == null) {
            return false;
        }
        return isGear(offer) ? location.allows(offer.minRank()) : location.allowsMax(offer.minRank());
    }

    /**
     * Saved offers may predate location limits. Replace oversized gear with
     * a deterministic item of the same group (or category) without rerolling
     * money, rating or stack counts. Display and payout use this same list.
     */
    public static List<RewardItem> forLocation(List<RewardItem> items, QuestLocation location) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<RewardItem> result = new ArrayList<>();
        for (RewardItem item : items) {
            if (item == null) {
                continue;
            }
            ProjectYTradeCatalog.Offer offer = ProjectYTradeCatalog.byId(item.catalogId());
            if (offer == null) {
                continue;
            }
            if (!allows(offer, location)) {
                List<ProjectYTradeCatalog.Offer> replacements = candidates(offer.sub(), location);
                if (replacements.isEmpty()) {
                    ProjectYTradeCatalog.Category category = offer.category();
                    boolean gunReward = offer.gunId() != null;
                    replacements = ProjectYTradeCatalog.all().stream()
                            .filter(candidate -> candidate.category() == category
                                    && (!gunReward || candidate.gunId() != null)
                                    && allows(candidate, location))
                            .toList();
                }
                if (replacements.isEmpty()) {
                    continue;
                }
                offer = replacements.get(Math.floorMod(item.catalogId().hashCode(), replacements.size()));
            }
            result.add(new RewardItem(offer.id(), Math.max(1, item.count())));
        }
        return List.copyOf(result);
    }

    private static List<ProjectYTradeCatalog.Offer> candidates(ProjectYTradeCatalog.Sub sub,
                                                               QuestLocation location) {
        return ProjectYTradeCatalog.all().stream()
                .filter(offer -> offer.sub() == sub && allows(offer, location))
                .toList();
    }

    /**
     * Client-safe display name component for a reward: the catalog stack's
     * hover name, which the render layer resolves against client language
     * data. Never bake {@code getString()} here — server-side it degrades
     * to raw translation keys like {@code item.tacz.ammo}.
     */
    public static net.minecraft.network.chat.Component displayName(String catalogId) {
        ProjectYTradeCatalog.Offer offer = ProjectYTradeCatalog.byId(catalogId);
        if (offer == null) {
            return net.minecraft.network.chat.Component.literal(
                    catalogId == null ? "?" : catalogId);
        }
        try {
            return offer.previewStack().getHoverName().copy();
        } catch (Exception broken) {
            return net.minecraft.network.chat.Component.literal(offer.id());
        }
    }

    private static String pick(Random random, List<PoolEntry> pool, int total, List<String> usedIds,
                               QuestLocation location, Predicate<ProjectYTradeCatalog.Offer> available) {
        for (int attempt = 0; attempt < 12; attempt++) {
            int dice = random.nextInt(Math.max(1, total));
            ProjectYTradeCatalog.Sub sub = null;
            for (PoolEntry entry : pool) {
                dice -= entry.weight();
                if (dice < 0) {
                    sub = entry.sub();
                    break;
                }
            }
            if (sub == null) {
                sub = ProjectYTradeCatalog.Sub.MEDICINE;
            }
            List<ProjectYTradeCatalog.Offer> offers = candidates(sub, location).stream()
                    .filter(available).toList();
            if (offers.isEmpty()) {
                offers = candidates(ProjectYTradeCatalog.Sub.MEDICINE, location).stream()
                        .filter(available).toList();
            }
            if (offers.isEmpty()) {
                return null;
            }
            String id = offers.get(random.nextInt(offers.size())).id();
            if (!usedIds.contains(id)) {
                return id;
            }
        }
        return null;
    }

    private static List<PoolEntry> poolFor(int tier) {
        if (tier >= 3) {
            return List.of(
                    new PoolEntry(ProjectYTradeCatalog.Sub.MEDICINE, 15),
                    new PoolEntry(ProjectYTradeCatalog.Sub.FOOD, 10),
                    new PoolEntry(ProjectYTradeCatalog.Sub.AMMO, 22),
                    new PoolEntry(ProjectYTradeCatalog.Sub.PISTOL, 4),
                    new PoolEntry(ProjectYTradeCatalog.Sub.SMG, 5),
                    new PoolEntry(ProjectYTradeCatalog.Sub.RIFLE, 12),
                    new PoolEntry(ProjectYTradeCatalog.Sub.SHOTGUN, 8),
                    new PoolEntry(ProjectYTradeCatalog.Sub.SNIPER, 5),
                    new PoolEntry(ProjectYTradeCatalog.Sub.MG, 3),
                    new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_COMBAT, 6),
                    new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_COMBINED, 6),
                    new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_SCIENTIFIC, 3));
        }
        if (tier == 2) {
            return List.of(
                    new PoolEntry(ProjectYTradeCatalog.Sub.MEDICINE, 22),
                    new PoolEntry(ProjectYTradeCatalog.Sub.FOOD, 14),
                    new PoolEntry(ProjectYTradeCatalog.Sub.AMMO, 26),
                    new PoolEntry(ProjectYTradeCatalog.Sub.PISTOL, 6),
                    new PoolEntry(ProjectYTradeCatalog.Sub.SMG, 6),
                    new PoolEntry(ProjectYTradeCatalog.Sub.RIFLE, 10),
                    new PoolEntry(ProjectYTradeCatalog.Sub.SHOTGUN, 6),
                    new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_COMBAT, 4),
                    new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_COMBINED, 4),
                    new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_SCIENTIFIC, 2));
        }
        return List.of(
                new PoolEntry(ProjectYTradeCatalog.Sub.MEDICINE, 30),
                new PoolEntry(ProjectYTradeCatalog.Sub.FOOD, 20),
                new PoolEntry(ProjectYTradeCatalog.Sub.AMMO, 30),
                new PoolEntry(ProjectYTradeCatalog.Sub.PISTOL, 8),
                new PoolEntry(ProjectYTradeCatalog.Sub.SMG, 7),
                new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_COMBAT, 3),
                new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_COMBINED, 1),
                new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_SCIENTIFIC, 1));
    }
}
