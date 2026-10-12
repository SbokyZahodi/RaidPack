package com.example.examplemod.pda;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.region.ZoneRegionStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Personal per-player offer board for every PDA contact.
 *
 * <p>Each trader rolls {@code 0..2} quest offers every
 * {@link OfferEconomy#ROTATION_MILLIS} of real server time. Rolls are
 * deterministic per player and rotation index, so relogging cannot reroll a
 * bad board. Accepted offers leave the board and become active tasks owned by
 * {@link ProjectYQuestDirector}; untaken offers expire when the next rotation
 * arrives. Duplicate quest types across traders are allowed: every offer has
 * its own id and can be accepted independently.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYOfferBoard {
    static final String BOARD_KEY = "project_y_offer_board";
    private static final String OFFERS_KEY = "offers";
    private static final String NEXT_KEY = "project_y_offer_next_rotation";
    private static final String ROTATION_KEY = "rotation_index";
    private static final String PAID_REFRESHES_KEY = "project_y_offer_paid_refreshes";
    private static final String ID_KEY = "id";
    private static final String TRADER_KEY = "trader";
    private static final String TYPE_KEY = "type";
    private static final String TIER_KEY = "tier";
    private static final String MONEY_KEY = "money";
    private static final String REP_KEY = "rep";
    private static final String ITEMS_KEY = "items";
    private static final String REWARD_ID_KEY = "reward_id";
    private static final String REWARD_COUNT_KEY = "reward_count";
    private static final long SEED_XOR = 0x9E3779B97F4A7C15L;

    private ProjectYOfferBoard() {
    }

    public record Offer(String id, int traderIndex, ProjectYPdaCatalog.Type type,
                        int tier, int baseMoney, int repReward,
                        List<QuestRewardTable.RewardItem> items) {
        void write(CompoundTag tag) {
            tag.putString(ID_KEY, id);
            tag.putInt(TRADER_KEY, traderIndex);
            tag.putString(TYPE_KEY, type.name());
            tag.putInt(TIER_KEY, tier);
            tag.putInt(MONEY_KEY, baseMoney);
            tag.putInt(REP_KEY, repReward);
            ListTag stored = new ListTag();
            for (QuestRewardTable.RewardItem item : items) {
                if (item == null || item.catalogId() == null || item.catalogId().isBlank()) {
                    continue;
                }
                CompoundTag entry = new CompoundTag();
                entry.putString(REWARD_ID_KEY, item.catalogId());
                entry.putInt(REWARD_COUNT_KEY, Math.max(1, item.count()));
                stored.add(entry);
            }
            tag.put(ITEMS_KEY, stored);
        }

        static Offer read(CompoundTag tag) {
            String id = tag.getString(ID_KEY);
            int traderIndex = tag.getInt(TRADER_KEY);
            ProjectYPdaCatalog.Type type = typeOf(tag.getString(TYPE_KEY));
            int tier = Math.max(1, Math.min(3, tag.getInt(TIER_KEY)));
            if (id.isBlank() || type == null
                    || traderIndex < 0 || traderIndex >= ProjectYPdaCatalog.TRADERS.size()) {
                return null;
            }
            List<QuestRewardTable.RewardItem> items = new ArrayList<>();
            ListTag stored = tag.getList(ITEMS_KEY, Tag.TAG_COMPOUND);
            for (int index = 0; index < stored.size()
                    && items.size() < OfferEconomy.MAX_REWARD_ITEMS; index++) {
                CompoundTag entry = stored.getCompound(index);
                String rewardId = entry.getString(REWARD_ID_KEY);
                if (!rewardId.isBlank()) {
                    items.add(new QuestRewardTable.RewardItem(rewardId,
                            Math.max(1, entry.getInt(REWARD_COUNT_KEY))));
                }
            }
            return new Offer(id, traderIndex, type, tier,
                    Math.max(0, tag.getInt(MONEY_KEY)), Math.max(0, tag.getInt(REP_KEY)),
                    List.copyOf(items));
        }

        private static ProjectYPdaCatalog.Type typeOf(String name) {
            if (name == null || name.isBlank()) {
                return null;
            }
            try {
                return ProjectYPdaCatalog.Type.valueOf(name);
            } catch (IllegalArgumentException unknown) {
                return null;
            }
        }
    }

    /** Current untaken offers; empty when no board was rolled yet. */
    public static List<Offer> offers(Player player) {
        List<Offer> result = new ArrayList<>();
        if (player == null) {
            return result;
        }
        ListTag stored = player.getPersistentData().getCompound(BOARD_KEY)
                .getList(OFFERS_KEY, Tag.TAG_COMPOUND);
        for (int index = 0; index < stored.size(); index++) {
            Offer offer = Offer.read(stored.getCompound(index));
            if (offer != null) {
                result.add(offer);
            }
        }
        return List.copyOf(result);
    }

    public static Offer byId(Player player, String offerId) {
        if (player == null || offerId == null || offerId.isBlank()) {
            return null;
        }
        for (Offer offer : offers(player)) {
            if (offer.id().equals(offerId)) {
                return offer;
            }
        }
        return null;
    }

    public static List<Offer> offersFor(Player player, int traderIndex) {
        List<Offer> result = new ArrayList<>();
        for (Offer offer : offers(player)) {
            if (offer.traderIndex() == traderIndex) {
                result.add(offer);
            }
        }
        return List.copyOf(result);
    }

    /** Absolute wall-clock time of the next rotation, or {@code 0} when unknown. */
    public static long nextRotationAt(Player player) {
        if (player == null) {
            return 0L;
        }
        return player.getPersistentData().getLong(NEXT_KEY);
    }

    /**
     * Rolls a fresh board when the rotation expired (or none exists).
     * Accepted tasks are stored separately and are never touched here.
     *
     * @return true when the board changed and clients need a sync.
     */
    public static boolean tick(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        long next = nextRotationAt(player);
        // An emptied board (every offer accepted) must stay empty until the
        // next rotation: only the deadline triggers a reroll.
        if (next > 0L && now < next) {
            return false;
        }
        roll(player, now);
        return true;
    }

    /** Test/admin hook: discards untaken offers and rolls immediately. */
    public static void forceRefresh(ServerPlayer player) {
        if (player != null) {
            roll(player, System.currentTimeMillis());
        }
    }

    public static long revision(Player player) {
        return player == null ? 0L : player.getPersistentData().getLong(ROTATION_KEY);
    }

    public static int refreshPrice(Player player) {
        return OfferEconomy.refreshPriceFor(player == null ? 0
                : player.getPersistentData().getInt(PAID_REFRESHES_KEY));
    }

    public static boolean canRefresh(ServerPlayer player) {
        if (player == null || !player.isAlive() || ProjectYQuestDirector.tasksDisabled(player)
                || AgropromRaid.isActive(player)) {
            return false;
        }
        return ZoneRegionStore.get(player.serverLevel()).find(AgropromRaid.SAFE_ZONE_ID)
                .filter(zone -> zone.contains(player.serverLevel().dimension().location().toString(),
                        player.blockPosition())).isPresent();
    }

    /** Server checks the displayed price and board revision before charging exactly once. */
    public static ProjectYQuestDirector.TaskResult paidRefresh(ServerPlayer player,
                                                              long expectedRevision, int expectedPrice) {
        if (!canRefresh(player)) {
            return ProjectYQuestDirector.TaskResult.failure(
                    "Обновление заданий доступно только в сейв-зоне до начала рейда.");
        }
        tick(player);
        int price = refreshPrice(player);
        if (revision(player) != expectedRevision || price != expectedPrice) {
            return ProjectYQuestDirector.TaskResult.failure(
                    "Доска или цена уже изменились. Проверьте ПДА и нажмите ещё раз.");
        }
        if (ProjectYCurrency.getRoubles(player) < price) {
            return ProjectYQuestDirector.TaskResult.failure(
                    "Недостаточно денег для обновления заданий: нужно " + price + " ₽.");
        }
        forceRefresh(player);
        ProjectYCurrency.addRoubles(player, -price);
        int count = player.getPersistentData().getInt(PAID_REFRESHES_KEY);
        player.getPersistentData().putInt(PAID_REFRESHES_KEY, Math.min(2, Math.max(0, count)) + 1);
        return ProjectYQuestDirector.TaskResult.success();
    }

    /** Called only when a deployed raid ends, including death, failure and abort. */
    public static void resetRefreshPrice(ServerPlayer player) {
        if (player != null) {
            player.getPersistentData().remove(PAID_REFRESHES_KEY);
        }
    }

    /** Removes one offer (on accept). Returns false when already gone. */
    public static boolean consume(ServerPlayer player, String offerId) {
        if (player == null || offerId == null || offerId.isBlank()) {
            return false;
        }
        CompoundTag board = player.getPersistentData().getCompound(BOARD_KEY);
        ListTag stored = board.getList(OFFERS_KEY, Tag.TAG_COMPOUND);
        ListTag remaining = new ListTag();
        boolean removed = false;
        for (int index = 0; index < stored.size(); index++) {
            CompoundTag entry = stored.getCompound(index);
            if (!removed && offerId.equals(entry.getString(ID_KEY))) {
                removed = true;
                continue;
            }
            remaining.add(entry);
        }
        if (!removed) {
            return false;
        }
        board.put(OFFERS_KEY, remaining);
        player.getPersistentData().put(BOARD_KEY, board);
        return true;
    }

    /** Clears the whole board (quest reset flow). */
    public static void clear(ServerPlayer player) {
        if (player != null) {
            player.getPersistentData().remove(BOARD_KEY);
            player.getPersistentData().remove(NEXT_KEY);
            player.getPersistentData().remove(PAID_REFRESHES_KEY);
        }
    }

    private static void roll(ServerPlayer player, long now) {
        CompoundTag data = player.getPersistentData();
        long rotationIndex = data.getLong(ROTATION_KEY) + 1L;
        data.putLong(ROTATION_KEY, rotationIndex);

        Random random = new Random(player.getUUID().getMostSignificantBits()
                ^ player.getUUID().getLeastSignificantBits() ^ (rotationIndex * SEED_XOR));
        List<Offer> rolled = new ArrayList<>();
        Set<String> usedIds = new HashSet<>();
        for (int trader = 0; trader < ProjectYPdaCatalog.TRADERS.size(); trader++) {
            int slots = OfferEconomy.slotsFor(random.nextFloat());
            for (int slot = 0; slot < slots; slot++) {
                ProjectYPdaCatalog.Type type = OfferEconomy.typeFor(random.nextFloat());
                int tier = OfferEconomy.tierFor(random.nextFloat());
                int rep = OfferEconomy.MIN_REP_REWARD
                        + random.nextInt(OfferEconomy.MAX_REP_REWARD - OfferEconomy.MIN_REP_REWARD + 1);
                // Item quests pay symbolic money; pure-money quests roll 5k..20k.
                List<QuestRewardTable.RewardItem> items = QuestRewardTable.roll(random, tier,
                        Math.min(OfferEconomy.itemCountFor(random.nextFloat()),
                                OfferEconomy.MAX_REWARD_ITEMS));
                int money = items.isEmpty()
                        ? OfferEconomy.moneyBaseFor(random.nextFloat())
                        : OfferEconomy.lowMoneyFor(random.nextFloat());
                String id = uniqueId(random, usedIds, trader, type, tier);
                usedIds.add(id);
                rolled.add(new Offer(id, trader, type, tier, money, rep, items));
            }
        }

        CompoundTag board = new CompoundTag();
        ListTag stored = new ListTag();
        for (Offer offer : rolled) {
            CompoundTag entry = new CompoundTag();
            offer.write(entry);
            stored.add(entry);
        }
        board.put(OFFERS_KEY, stored);
        data.put(BOARD_KEY, board);
        data.putLong(NEXT_KEY, now + OfferEconomy.ROTATION_MILLIS);
    }

    private static String uniqueId(Random random, Set<String> usedIds,
                                   int trader, ProjectYPdaCatalog.Type type, int tier) {
        for (int attempt = 0; attempt < 8; attempt++) {
            String suffix = Long.toString(Math.abs(random.nextLong()), 36);
            String id = "of" + trader + typeSuffix(type) + tier
                    + suffix.substring(0, Math.min(5, suffix.length()));
            if (usedIds.add(id)) {
                return id;
            }
        }
        return "of" + trader + typeSuffix(type) + tier + usedIds.size();
    }

    private static char typeSuffix(ProjectYPdaCatalog.Type type) {
        return switch (type) {
            case TERRITORY_CHECK -> 't';
            case SQUAD_HUNT -> 'h';
            case STASH_RAID -> 'd';
            case INFORMANT_EXTRACTION -> 'i';
            case POTERYASHKA -> 'p';
            case MUTANT_HUNT -> 'm';
            case HUNTER_HUNT -> 'e';
            case ARTIFACT_DELIVERY -> 'a';
        };
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag source = event.getOriginal().getPersistentData();
        if (source.contains(BOARD_KEY, Tag.TAG_COMPOUND)) {
            event.getEntity().getPersistentData().put(BOARD_KEY,
                    source.getCompound(BOARD_KEY).copy());
        }
        if (source.contains(NEXT_KEY, Tag.TAG_LONG)) {
            event.getEntity().getPersistentData().putLong(NEXT_KEY, source.getLong(NEXT_KEY));
        }
        if (source.contains(ROTATION_KEY, Tag.TAG_LONG)) {
            event.getEntity().getPersistentData().putLong(ROTATION_KEY, source.getLong(ROTATION_KEY));
        }
        if (source.contains(PAID_REFRESHES_KEY, Tag.TAG_INT)) {
            event.getEntity().getPersistentData().putInt(PAID_REFRESHES_KEY,
                    source.getInt(PAID_REFRESHES_KEY));
        }
    }
}
