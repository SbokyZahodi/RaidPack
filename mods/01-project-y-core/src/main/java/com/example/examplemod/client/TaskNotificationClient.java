package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Client-only stack for short field notifications sent by the authoritative
 * server. The stack is intentionally transient: notifications are feedback
 * for a live event, not persistent quest state.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class TaskNotificationClient {
    public static final int DISPLAY_TICKS = 110;
    public static final int FADE_TICKS = 12;

    private static final int MAX_NOTIFICATIONS = 4;
    private static final List<ActiveNotification> NOTIFICATIONS = new ArrayList<>();

    private TaskNotificationClient() {
    }

    /** Called by the client packet handler after a successful task completion. */
    public static void showTaskCompleted(String taskId, int reputationDelta, int moneyDelta) {
        if (taskId == null || ProjectYPdaCatalog.task(taskId) == null) {
            return;
        }

        enqueue(new Notification(
                Component.translatable("pda.examplemod.notification.task_completed"),
                Component.translatable("pda.examplemod.task." + taskId + ".title"),
                Component.translatable("pda.examplemod.notification.task_reward",
                        reputationDelta, moneyDelta)));
    }

    /** Called by the client packet handler for an operator-triggered message. */
    public static void showText(String text) {
        if (text == null || text.isBlank()) {
            return;
        }

        enqueue(new Notification(
                Component.translatable("pda.examplemod.notification.message"),
                Component.literal(text.trim()),
                Component.empty()));
    }

    private static void enqueue(Notification notification) {
        if (NOTIFICATIONS.size() >= MAX_NOTIFICATIONS) {
            // Keep the newest feedback visible when a burst is larger than the
            // available stack instead of allowing an unbounded HUD overlay.
            NOTIFICATIONS.remove(0);
        }
        NOTIFICATIONS.add(new ActiveNotification(notification, DISPLAY_TICKS));
    }

    /** Returns the current stack from oldest (top) to newest (bottom). */
    public static List<DisplayedNotification> notifications() {
        List<DisplayedNotification> result = new ArrayList<>(NOTIFICATIONS.size());
        for (ActiveNotification entry : NOTIFICATIONS) {
            result.add(new DisplayedNotification(entry.notification(), entry.remainingTicks()));
        }
        return List.copyOf(result);
    }

    public static void clear() {
        NOTIFICATIONS.clear();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || NOTIFICATIONS.isEmpty()) {
            return;
        }

        Iterator<ActiveNotification> iterator = NOTIFICATIONS.iterator();
        while (iterator.hasNext()) {
            ActiveNotification entry = iterator.next();
            entry.tick();
            if (entry.remainingTicks() <= 0) {
                iterator.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        clear();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    public record Notification(Component completedLabel, Component title, Component rewardLabel) {
    }

    public record DisplayedNotification(Notification notification, int remainingTicks) {
    }

    private static final class ActiveNotification {
        private final Notification notification;
        private int remainingTicks;

        private ActiveNotification(Notification notification, int remainingTicks) {
            this.notification = notification;
            this.remainingTicks = remainingTicks;
        }

        private Notification notification() {
            return notification;
        }

        private int remainingTicks() {
            return remainingTicks;
        }

        private void tick() {
            remainingTicks--;
        }
    }
}
