package com.example.examplemod.pda;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.ProjectYNotifications;
import com.example.examplemod.network.SyncPdaReputationPacket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/** Server-authoritative, persistent reputation for each PDA contact/trader. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYReputation {
    private static final String ROOT_KEY = "project_y_pda_reputation";
    private static final List<String> LEGACY_TRADER_IDS = List.of(
            "sych", "lada", "mark", "tuman", "grom");

    private ProjectYReputation() {
    }

    public static int get(Player player, int traderIndex) {
        if (player == null || traderIndex < 0 || traderIndex >= ProjectYPdaCatalog.TRADERS.size()) {
            return 0;
        }
        CompoundTag reputation = player.getPersistentData().getCompound(ROOT_KEY);
        String traderId = ProjectYPdaCatalog.TRADERS.get(traderIndex).id();
        if (reputation.contains(traderId, Tag.TAG_INT)) {
            return clamp(reputation.getInt(traderId));
        }
        // Preserve values from the first PDA prototype, where these five
        // slots used placeholder IDs before the contacts were renamed.
        String legacyId = LEGACY_TRADER_IDS.get(traderIndex);
        return clamp(reputation.contains(legacyId, Tag.TAG_INT) ? reputation.getInt(legacyId) : 0);
    }

    public static int change(ServerPlayer player, int traderIndex, int delta) {
        if (player == null || traderIndex < 0 || traderIndex >= ProjectYPdaCatalog.TRADERS.size()) {
            return 0;
        }
        CompoundTag reputation = player.getPersistentData().getCompound(ROOT_KEY);
        String traderId = ProjectYPdaCatalog.TRADERS.get(traderIndex).id();
        int next = clamp(get(player, traderIndex) + delta);
        reputation.putInt(traderId, next);
        player.getPersistentData().put(ROOT_KEY, reputation);
        return next;
    }

    private static void set(ServerPlayer player, int traderIndex, int value) {
        if (player == null || traderIndex < 0 || traderIndex >= ProjectYPdaCatalog.TRADERS.size()) {
            return;
        }
        CompoundTag reputation = player.getPersistentData().getCompound(ROOT_KEY);
        String traderId = ProjectYPdaCatalog.TRADERS.get(traderIndex).id();
        reputation.putInt(traderId, value);
        player.getPersistentData().put(ROOT_KEY, reputation);
    }

    public static int[] snapshot(Player player) {
        int[] result = new int[ProjectYPdaCatalog.TRADERS.size()];
        for (int index = 0; index < result.length; index++) {
            result[index] = get(player, index);
        }
        return result;
    }

    /**
     * Applies the failed-raid penalty to the ordering contacts of the active
     * quests only. Contacts without ongoing work are unaffected. Quest
     * reputation never drops below zero on failure, even though the general
     * reputation scale still allows {@code MIN_REPUTATION}.
     */
    public static void applyFailedRaid(ServerPlayer player) {
        applyFailedRaid(player, true);
    }

    public static void applyFailedRaid(ServerPlayer player, boolean notify) {
        List<Integer> traders = ProjectYQuestDirector.activeTraderIndexes(player);
        if (traders.isEmpty()) {
            if (notify) {
                ProjectYNotifications.notify(player, "Рейд провален: активных заданий не было.");
            }
            sync(player);
            return;
        }
        for (int index : traders) {
            int next = Math.min(ProjectYPdaCatalog.MAX_REPUTATION,
                    Math.max(0, get(player, index) - ProjectYPdaCatalog.FAILED_RAID_PENALTY));
            set(player, index, next);
        }
        List<String> names = traders.stream()
                .map(index -> ProjectYPdaCatalog.TRADERS.get(index).id()).toList();
        if (notify) {
            ProjectYNotifications.notify(player, "Рейд провален: −"
                    + ProjectYPdaCatalog.FAILED_RAID_PENALTY + " репутации у заказчиков ("
                    + String.join(", ", names) + ", не ниже 0).");
        }
        sync(player);
    }

    public static void sync(ServerPlayer player) {
        if (player == null) {
            return;
        }
        // The board rotates on wall-clock time, so every sync first rolls an
        // expired board: login, respawn and periodic quest syncs all deliver
        // a fresh board without a dedicated timer packet.
        if (!ProjectYQuestDirector.tasksDisabled(player)) {
            ProjectYOfferBoard.tick(player);
        }
        List<SyncPdaReputationPacket.TaskSnapshot> activeTasks =
                ProjectYQuestDirector.snapshots(player).stream()
                        .map(task -> new SyncPdaReputationPacket.TaskSnapshot(
                                task.activeTaskId(), task.progress(), task.required(), task.targetId(),
                                task.targetX(), task.targetY(), task.targetZ(), task.targetRadius(),
                                task.points().stream()
                                        .map(point -> new SyncPdaReputationPacket.PointView(
                                                point.x(), point.y(), point.z()))
                                        .toList(),
                                task.pointTicks(),
                                task.type(), task.traderIndex(), task.baseMoney(), task.repReward(),
                                itemViews(task.items())))
                        .toList();
        List<SyncPdaReputationPacket.OfferSnapshot> offers =
                ProjectYOfferBoard.offers(player).stream()
                        .map(offer -> new SyncPdaReputationPacket.OfferSnapshot(
                                offer.id(), offer.traderIndex(), offer.type().name(), offer.tier(),
                                offer.baseMoney(), offer.repReward(),
                                itemViews(offer.items())))
                        .toList();
        ModNetworking.sendToPlayer(player, new SyncPdaReputationPacket(
                snapshot(player), ProjectYQuestDirector.tasksDisabled(player)
                        ? List.of() : ProjectYPdaTasks.completedTaskIds(player),
                activeTasks, offers, ProjectYOfferBoard.nextRotationAt(player),
                ProjectYOfferBoard.revision(player), ProjectYOfferBoard.refreshPrice(player),
                com.example.examplemod.inventory.ProjectYCurrency.getRoubles(player),
                ProjectYOfferBoard.canRefresh(player)));
    }

    private static List<SyncPdaReputationPacket.ItemView> itemViews(
            List<QuestRewardTable.RewardItem> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        return items.stream()
                .map(item -> new SyncPdaReputationPacket.ItemView(
                        item.catalogId(), Math.max(1, item.count())))
                .toList();
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag source = event.getOriginal().getPersistentData();
        if (!source.contains(ROOT_KEY, Tag.TAG_COMPOUND)) {
            return;
        }
        event.getEntity().getPersistentData().put(ROOT_KEY,
                source.getCompound(ROOT_KEY).copy());
    }

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }

    private static int clamp(int value) {
        return Math.max(ProjectYPdaCatalog.MIN_REPUTATION,
                Math.min(ProjectYPdaCatalog.MAX_REPUTATION, value));
    }
}
