package com.raidpack.pda;

import com.raidpack.ExampleMod;
import com.raidpack.inventory.ProjectYCurrency;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.SyncTaskNotificationPacket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/** First task completion hook for the PDA prototype. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYPdaTasks {
    private static final String COMPLETED_ROOT_KEY = "project_y_pda_completed_tasks";

    private ProjectYPdaTasks() {
    }

    /**
     * Completes one accepted quest and awards its tier-adjusted rating,
     * reputation with the issuing faction, money and rolled item stacks.
     * Items land in the backpack first (same path as trader
     * purchases); whatever does not fit drops at the player's feet —
     * completion always happens at the base.
     */
    public static CompletionResult complete(ServerPlayer player, String activeId) {
        return complete(player, activeId, true);
    }

    /** Raid settlement collects the result instead of emitting a HUD card per task. */
    public static CompletionResult complete(ServerPlayer player, String activeId, boolean notify) {
        if (ProjectYQuestDirector.tasksDisabled(player)) {
            return CompletionResult.failure(Component.translatable("pda.raidpack.task.disabled_by_reset_short"));
        }
        ProjectYQuestDirector.ActiveMeta meta = ProjectYQuestDirector.metaOf(player, activeId);
        if (meta == null) {
            return CompletionResult.failure(Component.translatable("pda.raidpack.task.unknown", activeId));
        }
        int money = OfferEconomy.moneyFor(meta.baseMoney());
        int ratingBefore = ProjectYRating.get(player);
        int rating = ProjectYRating.applyWork(player, meta.ratingReward(), meta.contractTier());
        int ratingDelta = rating - ratingBefore;
        // Faction reputation grows with the work that faction issued; it has
        // no benefits yet, so the award never touches the global rating rules.
        int reputationDelta = ProjectYFactionReputation.add(player, meta.factionIndex(),
                meta.ratingReward());
        int credited = ProjectYCurrency.addRoubles(player, money);
        grantItems(player, meta.items());
        ProjectYRating.sync(player);
        String factionId = ProjectYPdaCatalog.factionId(meta.factionIndex());
        if (notify) {
            String titleKey = ContractRules.isCategory(meta.type())
                    ? ContractRules.categoryLabelKey(meta.objective().targetId())
                    : ProjectYPdaCatalog.titleKey(meta.type());
            ModNetworking.sendToPlayer(player,
                    new SyncTaskNotificationPacket(titleKey,
                            ratingDelta, money, packetItems(meta.items())));
        }
        return CompletionResult.success(activeId, factionId, reputationDelta, ratingDelta,
                money, rating, credited);
    }

    private static List<com.raidpack.network.SyncPdaRatingPacket.ItemView> packetItems(
            List<QuestRewardTable.RewardItem> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        return items.stream()
                .map(item -> new com.raidpack.network.SyncPdaRatingPacket.ItemView(
                        item.catalogId(), Math.max(1, item.count())))
                .toList();
    }

    private static void grantItems(ServerPlayer player,
                                   List<QuestRewardTable.RewardItem> items) {
        if (player == null || items == null || items.isEmpty()) {
            return;
        }
        for (QuestRewardTable.RewardItem reward : items) {
            com.raidpack.trade.ProjectYTradeCatalog.Offer catalog =
                    com.raidpack.trade.ProjectYTradeCatalog.byId(reward.catalogId());
            if (catalog == null || !catalog.isAvailable()) {
                continue;
            }
            for (int stack = 0; stack < Math.max(1, reward.count()); stack++) {
                net.minecraft.world.item.ItemStack handed = catalog.createStack();
                if (handed.isEmpty()) {
                    break;
                }
                net.minecraft.world.item.ItemStack remainder =
                        com.raidpack.inventory.ProjectYPickupRelay.addBackpackFirst(
                                player.getInventory(), handed);
                if (!remainder.isEmpty()) {
                    player.drop(remainder, false);
                }
            }
        }
    }

    public static boolean isCompleted(Player player, String taskId) {
        if (player == null || taskId == null || taskId.isBlank()) {
            return false;
        }
        CompoundTag completed = player.getPersistentData().getCompound(COMPLETED_ROOT_KEY);
        return completed.contains(taskId, Tag.TAG_BYTE) && completed.getBoolean(taskId);
    }

    public static List<String> completedTaskIds(Player player) {
        // The initial UI used this list for one-time tasks. Repeatable tasks
        // are active or available, never permanently completed.
        return List.of();
    }

    public static void reset(Player player) {
        if (player != null) {
            player.getPersistentData().remove(COMPLETED_ROOT_KEY);
        }
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag source = event.getOriginal().getPersistentData();
        if (!source.contains(COMPLETED_ROOT_KEY, Tag.TAG_COMPOUND)) {
            return;
        }
        event.getEntity().getPersistentData().put(COMPLETED_ROOT_KEY,
                source.getCompound(COMPLETED_ROOT_KEY).copy());
    }

    public record CompletionResult(boolean ok, String taskId, String factionId,
                                   int factionReputationDelta, int ratingDelta,
                                   int moneyDelta, int resultingRating, int resultingMoney,
                                   Component message) {
        static CompletionResult success(String taskId, String factionId,
                                        int factionReputationDelta, int ratingDelta,
                                        int moneyDelta, int resultingRating, int resultingMoney) {
            return new CompletionResult(true, taskId, factionId, factionReputationDelta,
                    ratingDelta, moneyDelta, resultingRating, resultingMoney,
                    Component.translatable("pda.raidpack.task.completed"));
        }

        static CompletionResult failure(Component message) {
            return new CompletionResult(false, "", "", 0, 0, 0, 0, 0,
                    message == null ? Component.empty() : message);
        }

        static CompletionResult failure(String message) {
            return failure(message == null ? Component.empty() : Component.literal(message));
        }
    }
}
