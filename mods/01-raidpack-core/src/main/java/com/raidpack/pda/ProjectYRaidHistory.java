package com.raidpack.pda;

import com.raidpack.ExampleMod;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.SyncRaidHistoryPacket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-owned, per-player archive of settled raids with its lifetime totals.
 *
 * <p>It lives in the player's persistent data, so the history survives leaving
 * the world, and it is copied on the death/respawn clone. The client only ever
 * receives read-only snapshots: the archive is never a reward or gameplay
 * authority.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYRaidHistory {
    public static final String ROOT_KEY = "project_y_raid_history";
    /** Newest first; older reports fall off, while the totals keep counting them. */
    public static final int MAX_ENTRIES = 40;
    private static final String ENTRIES_KEY = "Raids";
    private static final String TOTALS_KEY = "Totals";

    private ProjectYRaidHistory() {
    }

    /** Archived reports, newest first. Empty when nothing has been settled yet. */
    public static List<RaidHistoryEntry> entries(Player player) {
        if (player == null) {
            return List.of();
        }
        ListTag saved = player.getPersistentData().getCompound(ROOT_KEY)
                .getList(ENTRIES_KEY, Tag.TAG_COMPOUND);
        List<RaidHistoryEntry> entries = new ArrayList<>(Math.min(saved.size(), MAX_ENTRIES));
        for (int index = 0; index < saved.size() && entries.size() < MAX_ENTRIES; index++) {
            RaidHistoryEntry entry = RaidHistoryEntry.load(saved.getCompound(index));
            if (entry != null) {
                entries.add(entry);
            }
        }
        return List.copyOf(entries);
    }

    public static RaidArchiveStats totals(Player player) {
        if (player == null) {
            return RaidArchiveStats.EMPTY;
        }
        return RaidArchiveStats.load(player.getPersistentData().getCompound(ROOT_KEY)
                .getCompound(TOTALS_KEY));
    }

    /**
     * Appends one settled raid and updates the lifetime totals. Called once per
     * settlement, after the report has been built and the loot decided.
     */
    public static void archive(ServerPlayer player, RaidSummary summary, int durationTicks, long lootValue) {
        if (player == null || summary == null) {
            return;
        }
        CompoundTag root = player.getPersistentData().getCompound(ROOT_KEY);
        ListTag previous = root.getList(ENTRIES_KEY, Tag.TAG_COMPOUND);
        ListTag entries = new ListTag();
        entries.add(new RaidHistoryEntry(System.currentTimeMillis(), durationTicks, summary, lootValue).save());
        for (int index = 0; index < previous.size() && entries.size() < MAX_ENTRIES; index++) {
            CompoundTag saved = previous.getCompound(index);
            if (!saved.isEmpty()) {
                entries.add(saved.copy());
            }
        }
        RaidArchiveStats totals = RaidArchiveStats.load(root.getCompound(TOTALS_KEY)).after(summary, lootValue);

        CompoundTag updated = new CompoundTag();
        updated.put(ENTRIES_KEY, entries);
        updated.put(TOTALS_KEY, totals.save());
        player.getPersistentData().put(ROOT_KEY, updated);
    }

    /** Total time this player has spent in the world, in game ticks (20 ticks = 1 second). */
    public static long playTimeTicks(ServerPlayer player) {
        if (player == null || player.getStats() == null) {
            return 0L;
        }
        return Math.max(0L, player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME)));
    }

    /** Sends the caller's archive snapshot; the PDA requests it when the tab opens. */
    public static void sync(ServerPlayer player) {
        if (player == null) {
            return;
        }
        ModNetworking.sendToPlayer(player, new SyncRaidHistoryPacket(
                entries(player), totals(player), playTimeTicks(player)));
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag source = event.getOriginal().getPersistentData();
        if (source.contains(ROOT_KEY, Tag.TAG_COMPOUND)) {
            event.getEntity().getPersistentData().put(ROOT_KEY,
                    source.getCompound(ROOT_KEY).copy());
        }
    }
}
