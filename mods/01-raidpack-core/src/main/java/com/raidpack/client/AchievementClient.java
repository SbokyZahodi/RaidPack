package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.achievement.AchievementCatalog;
import com.raidpack.achievement.AchievementState;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.RequestAchievementsPacket;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;

/** Client-side read-only mirror of the character's server-authoritative achievements. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class AchievementClient {
    private static final long REQUEST_COOLDOWN_MILLIS = 1_000L;

    private static Map<String, AchievementState.Entry> entries = Map.of();
    private static int extractionStreak;
    private static boolean synced;
    private static long lastRequestAtMillis;
    private static long seenAtMillis;

    private AchievementClient() {}

    public static void accept(Map<String, AchievementState.Entry> snapshot, int streak) {
        entries = snapshot == null ? Map.of() : Map.copyOf(snapshot);
        extractionStreak = Math.max(0, streak);
        boolean firstSync = !synced;
        synced = true;
        if (firstSync) {
            seenAtMillis = newestUnlockedAt();
        }
    }

    public static void requestSync() {
        long now = System.currentTimeMillis();
        if (now - lastRequestAtMillis < REQUEST_COOLDOWN_MILLIS) return;
        lastRequestAtMillis = now;
        ModNetworking.sendToServer(new RequestAchievementsPacket());
    }

    public static void onOpen() {
        seenAtMillis = Math.max(seenAtMillis, newestUnlockedAt());
        requestSync();
    }

    public static AchievementState.Entry entry(String id) {
        return id == null ? AchievementState.Entry.EMPTY : entries.getOrDefault(id, AchievementState.Entry.EMPTY);
    }

    public static int extractionStreak() { return extractionStreak; }
    public static boolean synced() { return synced; }

    public static int unlockedCount() {
        int count = 0;
        for (AchievementCatalog.Definition def : AchievementCatalog.all()) {
            if (entry(def.id()).unlocked()) count++;
        }
        return count;
    }

    public static int unseenCount() {
        int count = 0;
        for (AchievementCatalog.Definition def : AchievementCatalog.all()) {
            AchievementState.Entry e = entry(def.id());
            if (e.unlocked() && e.unlockedAtMillis() > seenAtMillis) count++;
        }
        return count;
    }

    private static long newestUnlockedAt() {
        long newest = 0L;
        for (AchievementState.Entry e : entries.values()) {
            if (e.unlockedAtMillis() > newest) newest = e.unlockedAtMillis();
        }
        return newest;
    }

    @SubscribeEvent
    public static void onAchievementsLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        entries = Map.of();
        extractionStreak = 0;
        synced = false;
        lastRequestAtMillis = 0L;
        seenAtMillis = 0L;
    }
}
