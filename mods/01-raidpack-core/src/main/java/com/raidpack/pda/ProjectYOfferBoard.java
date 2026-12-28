package com.raidpack.pda;

import com.raidpack.ExampleMod;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.inventory.ProjectYCurrency;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.trade.ProjectYTradeCatalog;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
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
import java.util.function.Predicate;

/**
 * Personal per-player offer board for every grouping contact.
 *
 * <p>Each progression tier tracks its own capacity, accepted contracts included:
 * up to {@link OfferEconomy#MAX_OPEN_CONTRACTS} on T1 and
 * {@link OfferEconomy#MAX_OPEN_TIER2_CONTRACTS} on T2. Accepted offers leave
 * the board and keep their tier's slots taken until completion or abandonment.
 * Every {@link OfferEconomy#ROTATION_MILLIS} of real server time the board tops
 * each tier's untaken offers up to its remaining capacity, spread across the
 * four channels. Rolls are deterministic per player and rotation index, so
 * relogging cannot reroll a bad board. A paid replacement changes one untaken
 * offer, keeping its tier and slot. Untaken offers expire when the next
 * rotation arrives. One active contract per target prevents multiplying one set
 * of kills or one delivery into several identical rewards.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYOfferBoard {
    static final String BOARD_KEY = "project_y_offer_board";
    private static final String OFFERS_KEY = "offers";
    private static final String NEXT_KEY = "project_y_offer_next_rotation";
    private static final String ROTATION_KEY = "rotation_index";
    private static final String PAID_REFRESHES_KEY = "project_y_offer_paid_refreshes";
    private static final String ID_KEY = "id";
    /** Current faction id; {@link #LEGACY_TRADER_KEY} is only read from old saves. */
    private static final String FACTION_KEY = "faction";
    private static final String LEGACY_TRADER_KEY = "trader";
    private static final String TYPE_KEY = "type";
    private static final String TIER_KEY = "tier";
    private static final String LOCATION_KEY = "location";
    private static final String MONEY_KEY = "money";
    // Keep the original storage key so existing quest rewards remain readable.
    private static final String RATING_KEY = "rep";
    private static final String ITEMS_KEY = "items";
    private static final String REWARD_ID_KEY = "reward_id";
    private static final String REWARD_COUNT_KEY = "reward_count";
    private static final String URGENCY_KEY = "urgency";
    private static final String VERSION_KEY = "version";
    /**
     * Bumped when contract families, their payout model or board capacity change;
     * old boards reroll at once. Version 11 switches T2 mutant trophies to apex
     * parts, adds bloodsuckers to T2 culls and raises T2 work pay to +75%.
     */
    private static final int BOARD_VERSION = 11;
    private static final long SEED_XOR = 0x9E3779B97F4A7C15L;

    private ProjectYOfferBoard() {
    }

    public record Offer(String id, int factionIndex, ProjectYPdaCatalog.Type type,
                        QuestLocation location, int baseMoney, int ratingReward,
                        List<QuestRewardTable.RewardItem> items,
                        ProjectYPdaCatalog.Urgency urgency, int refreshes, ContractRules.Objective objective) {
        public Offer(String id, int factionIndex, ProjectYPdaCatalog.Type type,
                     QuestLocation location, int baseMoney, int ratingReward,
                     List<QuestRewardTable.RewardItem> items, ProjectYPdaCatalog.Urgency urgency, int refreshes) {
            this(id, factionIndex, type, location, baseMoney, ratingReward, items, urgency, refreshes,
                    ContractRules.legacy(type));
        }
        public Offer(String id, int factionIndex, ProjectYPdaCatalog.Type type,
                     QuestLocation location, int baseMoney, int ratingReward,
                     List<QuestRewardTable.RewardItem> items, ProjectYPdaCatalog.Urgency urgency) {
            this(id, factionIndex, type, location, baseMoney, ratingReward, items, urgency, 0);
        }

        public int refreshPrice() { return OfferEconomy.refreshPriceFor(refreshes); }
        public int tier() {
            return location.level();
        }

        /** Legacy offers without a stored deadline read as regular work. */
        public ProjectYPdaCatalog.Urgency urgencyOrRegular() {
            return urgency == null ? ProjectYPdaCatalog.Urgency.REGULAR : urgency;
        }

        void write(CompoundTag tag) {
            tag.putString(ID_KEY, id);
            tag.putString(FACTION_KEY, ProjectYPdaCatalog.factionId(factionIndex));
            tag.putString(TYPE_KEY, type.name());
            tag.putInt(TIER_KEY, tier());
            tag.putString(LOCATION_KEY, location.id());
            tag.putInt(MONEY_KEY, baseMoney);
            tag.putInt(RATING_KEY, ratingReward);
            tag.putString(URGENCY_KEY, urgencyOrRegular().name());
            tag.putInt("refreshes", Math.max(0, refreshes));
            if (ContractRules.isContract(type)) objective.write(tag);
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
            int factionIndex = factionOf(tag);
            ProjectYPdaCatalog.Type type = typeOf(tag.getString(TYPE_KEY));
            QuestLocation location = QuestLocation.fromId(tag.getString(LOCATION_KEY));
            if (id.isBlank() || type == null || factionIndex < 0
                    // A board rolled before factions may contain a type that
                    // the mapped channel never issues; drop it instead of
                    // showing up under the wrong grouping contact.
                    || !(ContractRules.typesFor(factionIndex, location.level()).contains(ContractRules.category(type))
                        || ProjectYPdaCatalog.typesFor(factionIndex).contains(type))) {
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
            ProjectYPdaCatalog.Urgency urgency = ProjectYPdaCatalog.Urgency.byName(tag.getString(URGENCY_KEY));
            ContractRules.Objective objective = ContractRules.read(type, tag);
            if (ContractRules.isContract(type) && objective.required() == 0) return null;
            QuestLocation gearLocation = ContractRules.isContract(type) && location.level() < 2
                    ? ContractRules.gearLocation(ContractRules.difficulty(type, objective)) : location;
            return new Offer(id, factionIndex, type, location,
                    Math.max(0, tag.getInt(MONEY_KEY)), Math.max(0, tag.getInt(RATING_KEY)),
                    QuestRewardTable.forLocation(items, gearLocation),
                    urgency == null ? ProjectYPdaCatalog.Urgency.REGULAR : urgency,
                    Math.max(0, tag.getInt("refreshes")), objective);
        }

        /** Reads the current faction id; falls back to the legacy contact index. */
        private static int factionOf(CompoundTag tag) {
            String factionId = tag.getString(FACTION_KEY);
            if (!factionId.isBlank()) {
                return ProjectYPdaCatalog.factionIndex(factionId);
            }
            return ProjectYPdaCatalog.legacyTraderFactionIndex(tag.getInt(LEGACY_TRADER_KEY));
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

    public static List<Offer> offersFor(Player player, int factionIndex) {
        List<Offer> result = new ArrayList<>();
        for (Offer offer : offers(player)) {
            if (offer.factionIndex() == factionIndex) {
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
        // A board rolled by an older contact model has no channel fractions
        // and may hold work the current channels never issue; reroll it once
        // instead of waiting for the rotation deadline.
        boolean currentVersion = player.getPersistentData().getCompound(BOARD_KEY)
                .getInt(VERSION_KEY) == BOARD_VERSION;
        // An emptied board (every offer accepted) must stay empty until the
        // next rotation: only the deadline triggers a reroll.
        if (currentVersion && next > 0L && now < next) {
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
        return OfferEconomy.refreshPriceFor(0);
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
                                                              String offerId, long expectedRevision, int expectedPrice) {
        if (!canRefresh(player)) {
            return ProjectYQuestDirector.TaskResult.failure(
                    Component.translatable("pda.raidpack.task.refresh_hideout_only"));
        }
        tick(player);
        Offer offer = byId(player, offerId);
        if (offer == null) return ProjectYQuestDirector.TaskResult.failure(Component.translatable("pda.raidpack.task.offer_no_longer_available"));
        int price = offer.refreshPrice();
        if (revision(player) != expectedRevision || price != expectedPrice) {
            return ProjectYQuestDirector.TaskResult.failure(
                    Component.translatable("pda.raidpack.task.board_or_price_changed"));
        }
        if (ProjectYCurrency.getRoubles(player) < price) {
            return ProjectYQuestDirector.TaskResult.failure(
                    Component.translatable("pda.raidpack.task.not_enough_money", price));
        }
        long nextRevision = revision(player) + 1;
        Random random = new Random(player.getUUID().getLeastSignificantBits()
                ^ (nextRevision * SEED_XOR) ^ offerId.hashCode());
        Set<String> excluded = activeTargetKeys(player);
        for (Offer other : offers(player)) excluded.add(ContractRules.key(other.type(), other.objective()));
        if (!ContractRules.available(offer.factionIndex(), excluded, offer.tier())) return ProjectYQuestDirector.TaskResult.failure(
                Component.translatable("pda.raidpack.task.no_other_contracts"));
        Set<String> ids = new HashSet<>();
        for (Offer current : offers(player)) ids.add(current.id());
        Offer replacement = contractOffer(random, ids, offer.factionIndex(), excluded,
                Math.min(Integer.MAX_VALUE - 1, offer.refreshes()) + 1, offer.tier());
        CompoundTag board = player.getPersistentData().getCompound(BOARD_KEY);
        if (!replaceOffer(board, offerId, replacement)) {
            return ProjectYQuestDirector.TaskResult.failure(Component.translatable("pda.raidpack.task.contract_changed"));
        }
        player.getPersistentData().put(BOARD_KEY, board);
        player.getPersistentData().putLong(ROTATION_KEY, nextRevision);
        ProjectYCurrency.addRoubles(player, -price);
        return ProjectYQuestDirector.TaskResult.success();
    }

    /** In-place slot replacement keeps every other id, price and reward byte-for-byte intact. */
    static boolean replaceOffer(CompoundTag board, String id, Offer replacement) {
        ListTag stored = board.getList(OFFERS_KEY, Tag.TAG_COMPOUND);
        for (int index = 0; index < stored.size(); index++) {
            if (!id.equals(stored.getCompound(index).getString(ID_KEY))) continue;
            CompoundTag entry = new CompoundTag();
            replacement.write(entry);
            stored.set(index, entry);
            board.put(OFFERS_KEY, stored);
            return true;
        }
        return false;
    }

    /** Removes the obsolete whole-board counter; individual prices live with each offer. */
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
        List<Offer> rolled = rollBoard(random, activeTargetKeys(player),
                ProjectYQuestDirector.activeContractCount(player, 1),
                ProjectYQuestDirector.activeContractCount(player, 2),
                ProjectYTradeCatalog.Offer::isAvailable);

        CompoundTag board = new CompoundTag();
        ListTag stored = new ListTag();
        for (Offer offer : rolled) {
            CompoundTag entry = new CompoundTag();
            offer.write(entry);
            stored.add(entry);
        }
        board.put(OFFERS_KEY, stored);
        board.putInt(VERSION_KEY, BOARD_VERSION);
        data.put(BOARD_KEY, board);
        data.putLong(NEXT_KEY, now + OfferEconomy.ROTATION_MILLIS);
    }

    /**
     * Rolls untaken offers independently for each tier up to its remaining
     * capacity (T1 up to 10, T2 up to 5), avoiding target collisions with
     * accepted contracts and across tiers. Tier 2 rolls first so its smaller
     * Svalka target pool keeps full variety before the larger tier-1 pool runs.
     */
    static List<Offer> rollBoard(Random random, Set<String> activeTargets,
                                 int activeTier1, int activeTier2,
                                 Predicate<ProjectYTradeCatalog.Offer> gearAvailable) {
        List<Offer> rolled = new ArrayList<>();
        Set<String> usedIds = new HashSet<>();
        Set<String> excluded = new HashSet<>(activeTargets);
        rollTier(random, rolled, usedIds, excluded, 2, activeTier2, gearAvailable);
        rollTier(random, rolled, usedIds, excluded, 1, activeTier1, gearAvailable);
        return List.copyOf(rolled);
    }

    private static void rollTier(Random random, List<Offer> rolled, Set<String> usedIds,
                                 Set<String> excluded, int tier, int activeCount,
                                 Predicate<ProjectYTradeCatalog.Offer> gearAvailable) {
        int capacity = OfferEconomy.remainingCapacity(tier, activeCount);
        if (capacity <= 0) {
            return;
        }
        int factionCount = ProjectYPdaCatalog.FACTIONS.size();
        int[] slots = OfferEconomy.slotsFor(capacity, factionCount, random);
        int tierRolled = 0;
        for (int faction = 0; faction < factionCount && tierRolled < capacity; faction++) {
            for (int slot = 0; slot < slots[faction] && tierRolled < capacity; slot++) {
                Offer offer = contractOffer(random, usedIds, faction, excluded, 0, tier, gearAvailable);
                if (offer == null) break;
                rolled.add(offer);
                excluded.add(ContractRules.key(offer.type(), offer.objective()));
                tierRolled++;
            }
        }
        if (tierRolled < capacity) {
            // Channels with smaller pools (Scientists and Trade Association on T2)
            // may exhaust their unique targets; spill remaining slots into other
            // channels of the same tier instead of underfilling or crossing tiers.
            int[] order = new int[factionCount];
            for (int index = 0; index < factionCount; index++) {
                order[index] = index;
            }
            for (int index = factionCount - 1; index > 0; index--) {
                int swap = random.nextInt(index + 1);
                int value = order[index];
                order[index] = order[swap];
                order[swap] = value;
            }
            boolean progress = true;
            while (tierRolled < capacity && progress) {
                progress = false;
                for (int faction : order) {
                    if (tierRolled >= capacity) break;
                    Offer offer = contractOffer(random, usedIds, faction, excluded, 0, tier, gearAvailable);
                    if (offer == null) continue;
                    rolled.add(offer);
                    excluded.add(ContractRules.key(offer.type(), offer.objective()));
                    tierRolled++;
                    progress = true;
                }
            }
        }
    }

    private static Offer contractOffer(Random random, Set<String> ids, int faction,
                                       Set<String> excluded, int refreshes, int tier) {
        return contractOffer(random, ids, faction, excluded, refreshes, tier,
                ProjectYTradeCatalog.Offer::isAvailable);
    }

    private static Offer contractOffer(Random random, Set<String> ids, int faction,
                                       Set<String> excluded, int refreshes, int tier,
                                       Predicate<ProjectYTradeCatalog.Offer> gearAvailable) {
        ContractRules.Rolled terms = ContractRules.roll(random, faction, excluded, tier);
        if (terms == null) return null;
        String id = uniqueId(random, ids, faction, terms.type(), tier);
        ids.add(id);
        var gear = QuestRewardTable.rollContractGear(random, terms.difficulty(), terms.rewardLocation(), gearAvailable);
        QuestLocation location = tier == 2 ? QuestLocation.SVALKA : QuestLocation.AGROPROM;
        return new Offer(id, faction, terms.type(), location, terms.money(), terms.rating(), gear,
                ProjectYPdaCatalog.Urgency.REGULAR, refreshes, terms.objective());
    }

    private static Set<String> activeTargetKeys(Player player) {
        Set<String> result = new HashSet<>();
        for (var task : ProjectYQuestDirector.snapshots(player)) {
            var type = ProjectYPdaCatalog.typeOf(task.type());
            if (ContractRules.isContract(type)) result.add(ContractRules.key(type,
                    new ContractRules.Objective(task.contractTarget(), task.required())));
        }
        return result;
    }

    private static String uniqueId(Random random, Set<String> usedIds,
                                   int faction, ProjectYPdaCatalog.Type type, int tier) {
        for (int attempt = 0; attempt < 8; attempt++) {
            String suffix = Long.toString(Math.abs(random.nextLong()), 36);
            String id = "of" + faction + typeSuffix(type) + tier
                    + suffix.substring(0, Math.min(5, suffix.length()));
            if (usedIds.add(id)) {
                return id;
            }
        }
        return "of" + faction + typeSuffix(type) + tier + usedIds.size();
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
            case CONTRACT_MUTANT_KILL -> 'k';
            case CONTRACT_ELITE_HUNT -> 'x';
            case CONTRACT_HOTZONE_CASE -> 'z';
            default -> 'c';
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
