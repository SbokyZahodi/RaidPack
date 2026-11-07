package com.example.examplemod.pda;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.ProjectYNotifications;
import com.example.examplemod.network.SyncPdaRatingPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/** Server-authoritative, persistent global character rating. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYRating {
    private ProjectYRating() {
    }

    public static int get(Player player) {
        return player == null ? 0 : RatingData.get(player.getPersistentData());
    }

    public static int change(ServerPlayer player, int delta) {
        if (player == null) {
            return 0;
        }
        int before = get(player);
        int after = RatingData.change(player.getPersistentData(), delta);
        int direction = RatingProgression.rankDirection(before, after);
        if (direction != 0) {
            // Every rating change funnels through here, so a rank crossing is
            // announced once even when several systems award or penalize in a
            // row. The client renders the localized rank card.
            ProjectYNotifications.rankChanged(player, RatingProgression.rankFor(after), after,
                    direction > 0);
        }
        return after;
    }

    public static void applyFailedRaid(ServerPlayer player) {
        applyFailedRaid(player, true);
    }

    /** One penalty per failed raid with active work: half of each failed quest's own reward. */
    public static void applyFailedRaid(ServerPlayer player, boolean notify) {
        if (player == null) {
            return;
        }
        int penalty = failedQuestsPenalty(player);
        int before = get(player);
        int after = penalty > 0 ? change(player, -penalty) : before;
        if (notify && after < before) {
            ProjectYNotifications.notify(player,
                    "Рейд провален: −" + (before - after) + " рейтинга.");
        }
        sync(player);
    }

    private static int failedQuestsPenalty(ServerPlayer player) {
        return RatingProgression.failedQuestsPenalty(
                ProjectYQuestDirector.snapshots(player).stream()
                        .mapToInt(task -> task.ratingReward())
                        .toArray());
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
        List<SyncPdaRatingPacket.TaskSnapshot> activeTasks =
                ProjectYQuestDirector.snapshots(player).stream()
                        .map(task -> new SyncPdaRatingPacket.TaskSnapshot(
                                task.activeTaskId(), task.progress(), task.required(), task.targetId(),
                                task.targetX(), task.targetY(), task.targetZ(), task.targetRadius(),
                                task.points().stream()
                                        .map(point -> new SyncPdaRatingPacket.PointView(
                                                point.x(), point.y(), point.z()))
                                        .toList(),
                                task.type(), task.factionIndex(), task.tier(),
                                task.baseMoney(), task.ratingReward(),
                                task.urgency(), task.raidsLeft(),
                                itemViews(task.items())))
                        .toList();
        List<SyncPdaRatingPacket.OfferSnapshot> offers =
                ProjectYOfferBoard.offers(player).stream()
                        .map(offer -> new SyncPdaRatingPacket.OfferSnapshot(
                                offer.id(), offer.factionIndex(), offer.type().name(), offer.tier(),
                                offer.baseMoney(), offer.ratingReward(),
                                offer.urgencyOrRegular().name(),
                                itemViews(offer.items())))
                        .toList();
        int[] factionReputations = ProjectYFactionReputation.all(player);
        List<Integer> reputations = new java.util.ArrayList<>(factionReputations.length);
        for (int reputation : factionReputations) {
            reputations.add(reputation);
        }
        ModNetworking.sendToPlayer(player, new SyncPdaRatingPacket(
                get(player), List.copyOf(reputations),
                ProjectYQuestDirector.tasksDisabled(player)
                        ? List.of() : ProjectYPdaTasks.completedTaskIds(player),
                activeTasks, offers, ProjectYOfferBoard.nextRotationAt(player),
                ProjectYOfferBoard.revision(player), ProjectYOfferBoard.refreshPrice(player),
                com.example.examplemod.inventory.ProjectYCurrency.getRoubles(player),
                ProjectYOfferBoard.canRefresh(player)));
    }

    private static List<SyncPdaRatingPacket.ItemView> itemViews(
            List<QuestRewardTable.RewardItem> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        return items.stream()
                .map(item -> new SyncPdaRatingPacket.ItemView(
                        item.catalogId(), Math.max(1, item.count())))
                .toList();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isCreative()
                || player.isSpectator()) {
            return;
        }
        // Runs after AgropromRaid.onDeath (NORMAL), so the raid summary
        // snapshot still reflects the rating before every end-of-raid penalty.
        change(player, -RatingProgression.DEATH_PENALTY);
        sync(player);
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        RatingData.copy(event.getOriginal().getPersistentData(),
                event.getEntity().getPersistentData());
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

}
