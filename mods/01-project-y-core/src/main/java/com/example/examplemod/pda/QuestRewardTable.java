package com.example.examplemod.pda;

import com.example.examplemod.trade.ProjectYTradeCatalog;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Item rewards for board offers, resolved from the trader catalog (guns,
 * ammo, armor, consumables — everything the trader sells except furniture).
 * Higher tiers unlock deadlier hardware: tier 1 pays field supplies and
 * sidearms, tier 3 can roll rifles, precision guns and heavy suits, always
 * at low weights.
 */
public final class QuestRewardTable {
    /** One granted stack: a trader-catalog offer id plus stack count. */
    public record RewardItem(String catalogId, int count) {
    }

    private record PoolEntry(ProjectYTradeCatalog.Sub sub, int weight) {
    }

    private QuestRewardTable() {
    }

    /** Rolls up to {@code count} reward stacks for the given tier. */
    public static List<RewardItem> roll(Random random, int tier, int count) {
        List<PoolEntry> pool = poolFor(tier);
        int total = 0;
        for (PoolEntry entry : pool) {
            total += entry.weight();
        }
        List<RewardItem> result = new ArrayList<>();
        List<String> usedIds = new ArrayList<>();
        for (int slot = 0; slot < count; slot++) {
            String picked = pick(random, pool, total, usedIds);
            if (picked != null) {
                usedIds.add(picked);
                result.add(new RewardItem(picked, 1));
            }
        }
        return List.copyOf(result);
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

    private static String pick(Random random, List<PoolEntry> pool, int total, List<String> usedIds) {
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
            List<ProjectYTradeCatalog.Offer> offers = ProjectYTradeCatalog.availableOf(sub);
            if (offers.isEmpty()) {
                offers = ProjectYTradeCatalog.availableOf(ProjectYTradeCatalog.Sub.MEDICINE);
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
                    new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_LIGHT, 5),
                    new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_MEDIUM, 6),
                    new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_HEAVY, 4));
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
                    new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_LIGHT, 5),
                    new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_MEDIUM, 5));
        }
        return List.of(
                new PoolEntry(ProjectYTradeCatalog.Sub.MEDICINE, 30),
                new PoolEntry(ProjectYTradeCatalog.Sub.FOOD, 20),
                new PoolEntry(ProjectYTradeCatalog.Sub.AMMO, 30),
                new PoolEntry(ProjectYTradeCatalog.Sub.PISTOL, 8),
                new PoolEntry(ProjectYTradeCatalog.Sub.SMG, 7),
                new PoolEntry(ProjectYTradeCatalog.Sub.ARMOR_LIGHT, 5));
    }
}
