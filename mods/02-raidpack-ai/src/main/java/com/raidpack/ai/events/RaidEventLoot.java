package com.raidpack.ai.events;

import com.raidpack.blowout.ArtefactDropTable;
import com.raidpack.compat.tacz.UniqueWeapons;
import com.raidpack.content.ArtefactCatalog;
import com.raidpack.content.artefact.ArtefactItem;
import net.minecraft.world.item.Item;
import com.raidpack.hideout.compat.TaczWorkshop;
import com.raidpack.medical.MedicalContent;
import com.raidpack.pda.RatingProgression.Rank;
import com.raidpack.trade.FieldTrade;
import com.raidpack.trade.ProjectYTradeCatalog;
import com.raidpack.trade.ProjectYTradeCatalog.Category;
import com.raidpack.trade.ProjectYTradeCatalog.Sub;
import com.raidpack.world.RaidTier;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Rolls once per event, using the installed content rather than placeholder items. */
final class RaidEventLoot {
    private RaidEventLoot() {}

    /** Military calibres carried by the drop; rare launcher rounds are excluded. */
    private static final List<String> AIRDROP_AMMO_IDS = List.of(
            "tacz:9mm", "tacz:45acp", "tacz:12g", "tacz:556x45", "tacz:762x39",
            "tacz:57x28", "tacz:58x42", "tacz:308", "tacz:792x57", "tacz:30_06");

    /** Field rations of the military drop, one stack per roll. */
    private static final List<String> AIRDROP_FOOD_IDS = List.of(
            "ration_bread", "ration_beef", "ration_sausage", "ration_energy_drink");
    private static ProjectYTradeCatalog.Offer gear(ServerLevel level, Category category,
                                                    Rank minRank, Rank maxRank) {
        var pool = ProjectYTradeCatalog.all().stream().filter(offer -> offer.category() == category)
                .filter(offer -> category != Category.WEAPONS || offer.gunId() != null)
                .filter(offer -> category != Category.ARMOR || offer.sub() != Sub.ARMOR_CLOTHING)
                .filter(offer -> offer.minRank().ordinal() >= minRank.ordinal()
                        && offer.minRank().ordinal() <= maxRank.ordinal())
                .filter(ProjectYTradeCatalog.Offer::isAvailable).toList();
        return pool.isEmpty() ? null : pool.get(level.random.nextInt(pool.size()));
    }
    private static ProjectYTradeCatalog.Offer gear(ServerLevel level, Category category) {
        return gear(level, category, Rank.EXPERIENCED, Rank.MASTER);
    }
    private static ProjectYTradeCatalog.Offer gear(ServerLevel level, Category category, Rank exactRank) {
        return gear(level, category, exactRank, exactRank);
    }
    /**
     * Fills the military drop: gear is a chance roll that may be skipped,
     * while ammo, food and medicine always arrive. The worst roll stays
     * within 28 stacks of the 30-slot crate capacity (2 gear, 2 ammo,
     * 3 food, 21 medicine stacks).
     */
    static List<ItemStack> airdrop(ServerLevel level, int locationLevel) {
        Rank gearRank = RaidEventBalance.airdropGearRank(locationLevel);
        List<ItemStack> items = new ArrayList<>();
        if (level.random.nextDouble() < RaidEventBalance.airdropWeaponChance(locationLevel)) {
            var weapon = gear(level, Category.WEAPONS, gearRank);
            if (weapon != null) items.add(weapon.createStack());
        }
        if (level.random.nextDouble() < RaidEventBalance.airdropArmorChance(locationLevel)) {
            var armor = gear(level, Category.ARMOR, gearRank);
            if (armor != null) items.add(armor.createStack());
        }
        for (int i = 0; i < 2; i++) {
            ItemStack ammo = ammoStack(level, 30 + level.random.nextInt(31));
            if (!ammo.isEmpty()) items.add(ammo);
        }
        for (int i = 0, rolls = 2 + level.random.nextInt(2); i < rolls; i++) {
            stacks(items, AIRDROP_FOOD_IDS.get(level.random.nextInt(AIRDROP_FOOD_IDS.size())), 1);
        }
        stacks(items, "army_medkit", 4 + level.random.nextInt(2));
        stacks(items, "med_cocktail", 3);
        stacks(items, "sci_medkit", 2);
        stacks(items, "antirad_tablets", 2 + level.random.nextInt(2));
        stacks(items, "bio_sorbent_tablets", 2 + level.random.nextInt(2));
        stacks(items, "psi_blocker_tablets", 1 + level.random.nextInt(2));
        stacks(items, "caffeine_tablets", 2 + level.random.nextInt(2));
        return items.stream().anyMatch(ItemStack::isEmpty) ? List.of() : items;
    }
    /** One random military ammo stack of {@code count} rounds, or empty when the calibre is absent. */
    private static ItemStack ammoStack(ServerLevel level, int count) {
        String ammoId = AIRDROP_AMMO_IDS.get(level.random.nextInt(AIRDROP_AMMO_IDS.size()));
        try {
            ItemStack ammo = AmmoItemBuilder.create()
                    .setId(new ResourceLocation(ammoId))
                    .setCount(count)
                    .build();
            if (ammo == null || ammo.isEmpty()) return ItemStack.EMPTY;
            if (ammo.getCount() > ammo.getMaxStackSize()) ammo.setCount(ammo.getMaxStackSize());
            return ammo;
        } catch (Exception ignored) {
            return ItemStack.EMPTY;
        }
    }
    /** Adds {@code count} purchased stacks of one catalogue offer; a missing offer fails the roll. */
    private static void stacks(List<ItemStack> items, String id, int count) {
        var offer = ProjectYTradeCatalog.byId(id);
        if (offer == null || !offer.isAvailable()) throw new IllegalStateException("Missing military loot: " + id);
        for (int i = 0; i < count; i++) items.add(offer.createStack());
    }
    /**
     * Deterministic caravan stock: every unique weapon that drew a base
     * catalogue offer (boss exclusives stay with the boss) plus the two
     * specialised injectors. The gun price carries half the fitted
     * attachments on top plus a 30k markup, scaled 1.5x for rarity.
     */
    static List<FieldTrade.Entry> roamer(ServerLevel level) {
        List<FieldTrade.Entry> offers = new ArrayList<>();
        for (UniqueWeapons.Blueprint blueprint : UniqueWeapons.forRewards()) {
            ItemStack stack = UniqueWeapons.create(blueprint.id());
            // Missing TaCZ content leaves the blueprint out of stock.
            if (stack.isEmpty()) continue;
            ProjectYTradeCatalog.Offer base = ProjectYTradeCatalog.all().stream()
                    .filter(offer -> offer.gunId() != null && offer.gunId().equals(blueprint.gun()))
                    .findFirst().orElse(null);
            if (base == null) continue;
            int attachmentValue = 0;
            for (var part : blueprint.attachments().entrySet()) {
                ResourceLocation attachmentId = new ResourceLocation(part.getValue());
                int magazineLevel = TimelessAPI.getCommonAttachmentIndex(attachmentId)
                        .map(index -> index.getData().getExtendedMagLevel()).orElse(0);
                attachmentValue += TaczWorkshop.price(attachmentId, part.getKey(), magazineLevel);
            }
            int price = (base.price() + attachmentValue / 2 + 30_000) * 3 / 2;
            offers.add(new FieldTrade.Entry("unique_" + blueprint.id(), stack, price, 1,
                    Category.WEAPONS, base.sub()));
        }
        // One jab item each: the caravan keeps a small, repeatable medical stock.
        offers.add(new FieldTrade.Entry("adrenaline", new ItemStack(MedicalContent.ADRENALINE.get()),
                10_000, 4, Category.CONSUMABLES, Sub.MEDICINE));
        offers.add(new FieldTrade.Entry("morphine", new ItemStack(MedicalContent.MORPHINE.get()),
                7_000, 4, Category.CONSUMABLES, Sub.MEDICINE));
        return offers;
    }
    static List<FieldTrade.Entry> lucky(ServerLevel level) {
        int category = level.random.nextInt(4);
        if (category == 0) {
            var artefact = artefact(level);
            return List.of(new FieldTrade.Entry("find", ArtefactItem.createFind(artefactItem(artefact), level.random), discount(artefact.price()),
                    1, Category.DEVICES, Sub.ARTEFACTS));
        }
        ProjectYTradeCatalog.Offer offer;
        if (category == 3) {
            var pool = ProjectYTradeCatalog.all().stream().filter(o -> o.category() == Category.DEVICES && o.sub() != Sub.ARTEFACT_CONTAINERS)
                    .filter(ProjectYTradeCatalog.Offer::isAvailable).toList();
            if (pool.isEmpty()) return List.of();
            offer = pool.get(level.random.nextInt(pool.size()));
        } else offer = gear(level, category == 1 ? Category.WEAPONS : Category.ARMOR);
        if (offer == null) return List.of();
        return List.of(new FieldTrade.Entry("find", offer.createStack(), discount(offer.price()), 1, offer.category(), offer.sub()));
    }
    private static int discount(int price) { return Math.max(1, (price * 35 + 99) / 100); }
    private static ArtefactCatalog.Entry artefact(ServerLevel level, int locationLevel) {
        var tier = RaidEventBalance.assistanceArtefactTier(locationLevel, level.random.nextInt(100));
        var pool = ArtefactCatalog.lootEntries().stream().filter(entry -> entry.tier() == tier)
                .filter(entry -> artefactItem(entry) instanceof ArtefactItem).toList();
        if (pool.isEmpty()) throw new IllegalStateException("Missing artefact tier " + tier);
        return pool.get(level.random.nextInt(pool.size()));
    }
    private static ArtefactCatalog.Entry artefact(ServerLevel level) {
        return artefact(level, 1);
    }
    private static Item artefactItem(ArtefactCatalog.Entry entry) {
        return ForgeRegistries.ITEMS.getValue(new ResourceLocation("raidpack", "artefact_" + entry.id()));
    }
    static List<ItemStack> assistanceArtifacts(ServerLevel level, int locationLevel) {
        return List.of(ArtefactItem.createFind(artefactItem(artefact(level, locationLevel)), level.random),
                ArtefactItem.createFind(artefactItem(artefact(level, locationLevel)), level.random));
    }
    /**
     * The rift pays artefacts of the anomaly field that actually opened:
     * three distinct finds from that type's thematic pool, preferred in the
     * location's reward tier. A type whose pool has too few tier entries
     * falls back to the whole pool so the case is never short.
     */
    static List<ItemStack> riftArtefacts(ServerLevel level, int locationLevel,
                                         com.raidpack.anomalies.AnomalyType type) {
        var tier = AnomalousEventRules.riftRewardTier(locationLevel);
        List<ArtefactDropTable.WeightedDrop> pool = ArtefactDropTable.poolFor(type.id());
        List<ArtefactDropTable.WeightedDrop> tiered = pool.stream()
                .filter(drop -> ArtefactCatalog.entry(drop.artefactId()).tier() == tier).toList();
        List<ArtefactDropTable.WeightedDrop> source = tiered.size() >= AnomalousEventRules.RIFT_ARTEFACTS
                ? tiered : pool;
        List<ItemStack> result = new ArrayList<>();
        // One entry per artefact id, so the three finds are always distinct.
        List<ArtefactDropTable.WeightedDrop> remaining = new ArrayList<>();
        for (ArtefactDropTable.WeightedDrop drop : source) {
            if (remaining.stream().noneMatch(other -> other.artefactId().equals(drop.artefactId())))
                remaining.add(drop);
        }
        while (result.size() < AnomalousEventRules.RIFT_ARTEFACTS && !remaining.isEmpty()) {
            int total = ArtefactDropTable.totalWeight(remaining);
            int ticket = level.random.nextInt(Math.max(1, total));
            int picked = remaining.size() - 1;
            for (int i = 0; i < remaining.size(); i++) {
                ticket -= Math.max(1, remaining.get(i).weight());
                if (ticket < 0) { picked = i; break; }
            }
            ArtefactDropTable.WeightedDrop drop = remaining.remove(picked);
            result.add(ArtefactItem.createFind(
                    artefactItem(ArtefactCatalog.entry(drop.artefactId())), level.random));
        }
        // Last resort: the thematic pool is shorter than the case, take the
        // remaining matching entries from the global pool without weights.
        if (result.size() < AnomalousEventRules.RIFT_ARTEFACTS) {
            for (ArtefactCatalog.Entry entry : ArtefactCatalog.lootEntries()) {
                if (result.size() >= AnomalousEventRules.RIFT_ARTEFACTS) break;
                if (entry.tier() != tier) continue;
                if (pool.stream().anyMatch(drop -> drop.artefactId().equals(entry.id()))) continue;
                if (artefactItem(entry) instanceof ArtefactItem item)
                    result.add(ArtefactItem.createFind(item, level.random));
            }
        }
        return result;
    }
    static List<ItemStack> unstableArtefacts(ServerLevel level, RaidTier raidTier) {
        return distinctArtefacts(level, AnomalousEventRules.UNSTABLE_ARTEFACTS,
                () -> AnomalousEventRules.unstableRewardTier(raidTier, level.random.nextInt(100)));
    }
    static List<ItemStack> rareTier2Artefacts(ServerLevel level) {
        List<ArtefactCatalog.Entry> available = new ArrayList<>(ArtefactCatalog.lootEntries().stream()
                .filter(entry -> entry.profile().tier() == AnomalousEventRules.RARE_PACK_TIER
                        && entry.tier() == ArtefactCatalog.Tier.RARE)
                .filter(entry -> artefactItem(entry) instanceof ArtefactItem)
                .toList());
        if (available.size() < AnomalousEventRules.RARE_PACK_ARTEFACTS) {
            throw new IllegalStateException("Not enough rare T2 artefacts for barter pack");
        }
        List<ItemStack> result = new ArrayList<>(AnomalousEventRules.RARE_PACK_ARTEFACTS);
        for (int i = 0; i < AnomalousEventRules.RARE_PACK_ARTEFACTS; i++) {
            var picked = available.remove(level.random.nextInt(available.size()));
            int brightness = AnomalousEventRules.rarePackBrightness(level.random.nextInt(100));
            result.add(ArtefactItem.withBrightness(new ItemStack(artefactItem(picked)), brightness));
        }
        return result;
    }
    static List<ItemStack> convoyArtefacts(ServerLevel level, RaidTier raidTier) {
        return distinctArtefacts(level, AnomalousEventRules.RIFT_ARTEFACTS, () -> {
            int roll = level.random.nextInt(100);
            if (raidTier != null && raidTier.number() >= 2) {
                return AnomalousEventRules.unstableRewardTier(raidTier, roll);
            }
            return roll < 70 ? ArtefactCatalog.Tier.COMMON
                    : roll < 92 ? ArtefactCatalog.Tier.UNCOMMON
                    : roll < 99 ? ArtefactCatalog.Tier.RARE : ArtefactCatalog.Tier.EPIC;
        });
    }
    private static List<ItemStack> distinctArtefacts(ServerLevel level, int count, Supplier<ArtefactCatalog.Tier> rollTier) {
        List<ItemStack> result = new ArrayList<>();
        List<ArtefactCatalog.Entry> available = new ArrayList<>(ArtefactCatalog.lootEntries());
        for (int i = 0; i < count; i++) {
            var tier = rollTier.get();
            var pool = available.stream().filter(entry -> entry.tier() == tier)
                    .filter(entry -> artefactItem(entry) instanceof ArtefactItem).toList();
            if (pool.isEmpty()) throw new IllegalStateException("Missing event artefact tier " + tier);
            var picked = pool.get(level.random.nextInt(pool.size()));
            available.remove(picked);
            result.add(ArtefactItem.createFind(artefactItem(picked), level.random));
        }
        return result;
    }
}
