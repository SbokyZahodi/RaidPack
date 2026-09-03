package com.example.examplemod.pda;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.SyncTaskNotificationPacket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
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
     * Completes one run of a task and awards its configured reputation and money.
     * Tasks are intentionally repeatable, so no permanent completed flag blocks
     * a future run.
     */
    public static CompletionResult complete(ServerPlayer player, String taskId) {
        if (ProjectYQuestDirector.tasksDisabled(player)) {
            return CompletionResult.failure("Задания отключены командой сброса.");
        }
        ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(taskId);
        if (task == null) {
            return CompletionResult.failure("Неизвестное задание: " + taskId);
        }
        int reputation = ProjectYReputation.change(player, task.traderIndex(), task.reputationReward());
        int money = ProjectYCurrency.addRoubles(player, task.moneyReward());
        ProjectYReputation.sync(player);
        String traderId = ProjectYPdaCatalog.TRADERS.get(task.traderIndex()).id();
        ModNetworking.sendToPlayer(player,
                new SyncTaskNotificationPacket(task.id(), task.reputationReward(), task.moneyReward()));
        return CompletionResult.success(task.id(), traderId, task.reputationReward(),
                task.moneyReward(), reputation, money);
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

    public record CompletionResult(boolean ok, String taskId, String traderId,
                                   int reputationDelta, int moneyDelta,
                                   int resultingReputation, int resultingMoney,
                                   String message) {
        static CompletionResult success(String taskId, String traderId,
                                        int reputationDelta, int moneyDelta,
                                        int resultingReputation, int resultingMoney) {
            return new CompletionResult(true, taskId, traderId, reputationDelta,
                    moneyDelta, resultingReputation, resultingMoney, "Задание выполнено.");
        }

        static CompletionResult failure(String message) {
            return new CompletionResult(false, "", "", 0, 0, 0, 0, message);
        }
    }
}
