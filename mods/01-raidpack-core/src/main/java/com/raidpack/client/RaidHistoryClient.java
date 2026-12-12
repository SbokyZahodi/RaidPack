package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.RequestRaidHistoryPacket;
import com.raidpack.pda.RaidArchiveStats;
import com.raidpack.pda.RaidHistoryEntry;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * Client mirror of the server raid archive. Holds the snapshot the PDA renders,
 * the selected report and both scroll offsets, so reopening the screen keeps
 * the player where they were.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class RaidHistoryClient {
    private static final long REQUEST_COOLDOWN_MILLIS = 1_000L;

    private static List<RaidHistoryEntry> entries = List.of();
    private static RaidArchiveStats totals = RaidArchiveStats.EMPTY;
    private static long playTimeTicks;
    private static boolean synced;
    private static long lastRequestAtMillis;
    private static long seenAtMillis;
    private static int selected;
    private static int listScroll;
    private static int detailScroll;

    private RaidHistoryClient() {
    }

    /** Called by the sync packet; the oldest unseen raids stay marked until opened. */
    public static void accept(List<RaidHistoryEntry> snapshot, RaidArchiveStats lifetime, long playTime) {
        entries = snapshot == null ? List.of() : List.copyOf(snapshot);
        totals = lifetime == null ? RaidArchiveStats.EMPTY : lifetime;
        playTimeTicks = Math.max(0L, playTime);
        boolean firstSync = !synced;
        synced = true;
        selected = clamp(selected, 0, Math.max(0, entries.size() - 1));
        // A fresh login must not flood the tab badge with the whole archive.
        if (firstSync) {
            seenAtMillis = newestSettledAt();
        }
    }

    public static void requestSync() {
        long now = System.currentTimeMillis();
        if (now - lastRequestAtMillis < REQUEST_COOLDOWN_MILLIS) {
            return;
        }
        lastRequestAtMillis = now;
        ModNetworking.sendToServer(new RequestRaidHistoryPacket());
    }

    /** Entry point for opening the tab: refresh and mark everything as seen. */
    public static void onOpen() {
        seenAtMillis = Math.max(seenAtMillis, newestSettledAt());
        requestSync();
    }

    public static List<RaidHistoryEntry> entries() {
        return entries;
    }

    public static RaidArchiveStats totals() {
        return totals;
    }

    public static long playTimeTicks() {
        return playTimeTicks;
    }

    /** True once a snapshot has arrived; the tab shows a loading state before that. */
    public static boolean synced() {
        return synced;
    }

    public static int unseenCount() {
        int count = 0;
        for (RaidHistoryEntry entry : entries) {
            if (entry.settledAtMillis() > seenAtMillis) {
                count++;
            } else {
                break;
            }
        }
        return count;
    }

    public static int selected() {
        return clamp(selected, 0, Math.max(0, entries.size() - 1));
    }

    public static void select(int index) {
        selected = clamp(index, 0, Math.max(0, entries.size() - 1));
    }

    public static int listScroll() {
        return listScroll;
    }

    public static void setListScroll(int value) {
        listScroll = Math.max(0, value);
    }

    public static int detailScroll() {
        return detailScroll;
    }

    public static void setDetailScroll(int value) {
        detailScroll = Math.max(0, value);
    }

    private static long newestSettledAt() {
        return entries.isEmpty() ? 0L : entries.get(0).settledAtMillis();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        entries = List.of();
        totals = RaidArchiveStats.EMPTY;
        playTimeTicks = 0L;
        synced = false;
        lastRequestAtMillis = 0L;
        seenAtMillis = 0L;
        selected = 0;
        listScroll = 0;
        detailScroll = 0;
    }
}
