package com.example.examplemod.ai.events;

import com.example.examplemod.compat.tacz.TaczAttachmentPool;
import com.example.examplemod.content.ArtefactCatalog;
import com.example.examplemod.pda.RatingProgression.Rank;
import com.example.examplemod.trade.FieldTrade;
import com.example.examplemod.trade.ProjectYTradeCatalog;
import com.example.examplemod.trade.ProjectYTradeCatalog.Category;
import com.example.examplemod.trade.ProjectYTradeCatalog.Sub;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Rolls once per event, using the installed content rather than placeholder items. */
final class RaidEventLoot {
    private RaidEventLoot() {}
    private static ProjectYTradeCatalog.Offer gear(ServerLevel level, Category category) {
        var pool = ProjectYTradeCatalog.all().stream().filter(offer -> offer.category() == category)
                .filter(offer -> category != Category.WEAPONS || offer.gunId() != null)
                .filter(offer -> category != Category.ARMOR || offer.sub() != Sub.ARMOR_CLOTHING)
                .filter(offer -> offer.minRank().ordinal() >= Rank.EXPERIENCED.ordinal()
                        && offer.minRank().ordinal() <= Rank.MASTER.ordinal())
                .filter(ProjectYTradeCatalog.Offer::isAvailable).toList();
        return pool.isEmpty() ? null : pool.get(level.random.nextInt(pool.size()));
    }
    static List<ItemStack> airdrop(ServerLevel level) {
        var weapon = gear(level, Category.WEAPONS);
        var armor = gear(level, Category.ARMOR);
        if (weapon == null || armor == null) return List.of();
        List<ItemStack> items = new ArrayList<>();
        items.add(weapon.createStack());
        items.add(armor.createStack());
        medicine(items, "army_medkit", 5 + level.random.nextInt(3));
        medicine(items, "med_cocktail", 3 + level.random.nextInt(2));
        medicine(items, "sci_medkit", 2 + level.random.nextInt(2));
        return items.stream().anyMatch(ItemStack::isEmpty) ? List.of() : items;
    }
    private static void medicine(List<ItemStack> items, String id, int count) {
        var offer = ProjectYTradeCatalog.byId(id);
        if (offer == null || !offer.isAvailable()) throw new IllegalStateException("Missing military medicine: " + id);
        for (int i = 0; i < count; i++) items.add(offer.createStack());
    }
    static List<FieldTrade.Entry> roamer(ServerLevel level) {
        List<FieldTrade.Entry> offers = new ArrayList<>();
        var attachments = new ArrayList<>(TaczAttachmentPool.ids());
        Collections.shuffle(attachments, new Random(level.random.nextLong()));
        for (var id : attachments) {
            if (offers.size() >= 8) break;
            try {
                ItemStack stack = AttachmentItemBuilder.create().setId(id).build();
                if (stack == null || stack.isEmpty()) continue;
                String path = id.getPath();
                int price = path.contains("scope") ? 6_000 : path.contains("silencer") ? 5_500 : 3_000;
                offers.add(new FieldTrade.Entry("attachment_" + offers.size(), stack, price, 1, Category.WEAPONS, Sub.ATTACHMENTS));
            } catch (IllegalArgumentException ignored) { /* A removed attachment is absent stock. */ }
        }
        if (offers.isEmpty()) return List.of();
        for (String id : List.of("medkit", "army_medkit", "sci_medkit", "med_cocktail", "caffeine_tablets")) {
            var offer = ProjectYTradeCatalog.byId(id);
            if (offer != null && offer.isAvailable()) offers.add(new FieldTrade.Entry(id, offer.createStack(),
                    Math.max(1, offer.price() * 9 / 10), 2 + level.random.nextInt(3), Category.CONSUMABLES, Sub.MEDICINE));
        }
        return offers;
    }
    static List<FieldTrade.Entry> lucky(ServerLevel level) {
        int category = level.random.nextInt(4);
        if (category == 0) {
            var artefact = artefact(level);
            return List.of(new FieldTrade.Entry("find", artefactStack(artefact), discount(artefact.price()),
                    1, Category.DEVICES, Sub.ARTEFACTS));
        }
        ProjectYTradeCatalog.Offer offer;
        if (category == 3) {
            var pool = ProjectYTradeCatalog.all().stream().filter(o -> o.category() == Category.DEVICES)
                    .filter(ProjectYTradeCatalog.Offer::isAvailable).toList();
            if (pool.isEmpty()) return List.of();
            offer = pool.get(level.random.nextInt(pool.size()));
        } else offer = gear(level, category == 1 ? Category.WEAPONS : Category.ARMOR);
        if (offer == null) return List.of();
        return List.of(new FieldTrade.Entry("find", offer.createStack(), discount(offer.price()), 1, offer.category(), offer.sub()));
    }
    private static int discount(int price) { return Math.max(1, (price * 35 + 99) / 100); }
    private static ArtefactCatalog.Entry artefact(ServerLevel level) {
        int roll = level.random.nextInt(100);
        var tier = roll < 65 ? ArtefactCatalog.Tier.COMMON : roll < 90 ? ArtefactCatalog.Tier.UNCOMMON
                : roll < 99 ? ArtefactCatalog.Tier.RARE : ArtefactCatalog.Tier.EPIC;
        var pool = ArtefactCatalog.entries().stream().filter(entry -> entry.tier() == tier)
                .filter(entry -> !artefactStack(entry).isEmpty()).toList();
        if (pool.isEmpty()) throw new IllegalStateException("Missing artefact tier " + tier);
        return pool.get(level.random.nextInt(pool.size()));
    }
    private static ItemStack artefactStack(ArtefactCatalog.Entry entry) {
        var item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("examplemod", "artefact_" + entry.id()));
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }
    static List<ItemStack> reward(ServerLevel level) {
        return List.of(artefactStack(artefact(level)), artefactStack(artefact(level)));
    }
    static List<ItemStack> eventArtefacts(ServerLevel level, boolean unstable) {
        List<ItemStack> result = new ArrayList<>();
        for (int i = 0; i < (unstable ? 1 : AnomalousEventRules.CASE_SLOTS); i++) {
            if (!unstable) result.add(artefactStack(artefact(level)));
            else {
                var tier = AnomalousEventRules.epicUnstableReward(level.random.nextInt(100))
                        ? ArtefactCatalog.Tier.EPIC : ArtefactCatalog.Tier.RARE;
                var pool = ArtefactCatalog.entries().stream().filter(e -> e.tier() == tier)
                        .filter(e -> !artefactStack(e).isEmpty()).toList();
                if (pool.isEmpty()) throw new IllegalStateException("Missing event artefact tier " + tier);
                result.add(artefactStack(pool.get(level.random.nextInt(pool.size()))));
            }
        }
        return result;
    }
}
