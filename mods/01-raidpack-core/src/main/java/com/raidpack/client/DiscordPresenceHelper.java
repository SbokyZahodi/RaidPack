package com.raidpack.client;

import com.raidpack.region.ZoneRegion;
import com.raidpack.world.ActiveRaidState;
import com.raidpack.world.RaidLocations;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.Locale;

/**
 * Read-only status strings for the optional CraftPresence (Discord Rich Presence)
 * integration. CraftPresence reaches this class through its Starscript reflection
 * bridge:
 * <pre>{executeMethod('com.raidpack.client.DiscordPresenceHelper', null, 'raidStatus')}</pre>
 *
 * <p>The method runs on the client thread and may be called from the main menu,
 * so every lookup is guarded and any failure degrades to an empty string.
 * The class is never registered with Forge; it exists only for reflection.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class DiscordPresenceHelper {
    /** Keep in sync with AgropromRaid.RAID_DURATION_TICKS (20 * 60 * 20 ticks). */
    private static final int TOTAL_RAID_SECONDS = 1200;
    /** Keep in sync with AgropromRaid.SAFE_ZONE_ID; core must not reference the extraction module. */
    private static final String SAFE_ZONE_ID = "safe_zone";

    private DiscordPresenceHelper() {
    }

    /**
     * @return the localized raid status line (location name and elapsed time) during a raid,
     *         the localized shelter status inside the safe zone, otherwise an empty string;
     *         the wording follows the client language.
     */
    public static String raidStatus() {
        try {
            Minecraft minecraft = Minecraft.getInstance();
            LocalPlayer player = minecraft.player;
            Level level = minecraft.level;
            if (player == null || level == null) {
                return "";
            }
            RaidHudClient.Snapshot snapshot = RaidHudClient.snapshot();
            if (snapshot.active()) {
                String name = locationName(activeLocationId(player, level));
                String time = elapsedTime(snapshot.remainingSeconds());
                return name.isEmpty()
                        ? I18n.get("discord.raidpack.raid_status_no_name", time)
                        : I18n.get("discord.raidpack.raid_status", name, time);
            }
            if (insideSafeZone(player, level)) {
                return I18n.get("discord.raidpack.in_shelter");
            }
            return "";
        } catch (Throwable failure) {
            return "";
        }
    }

    /**
     * The server-owned id is only readable in the same JVM (singleplayer).
     * On a remote server fall back to matching the synced raid boundary regions.
     */
    private static String activeLocationId(LocalPlayer player, Level level) {
        String id = ActiveRaidState.activeLocationId();
        if (id != null && !id.isBlank()) {
            return id;
        }
        String dimensionId = level.dimension().location().toString();
        BlockPos position = player.blockPosition();
        for (RaidLocations.Location location : RaidLocations.ALL) {
            for (ZoneRegion region : ZoneRegionClientCache.getRegions()) {
                if (region.id().equals(location.boundaryId())
                        && region.contains(dimensionId, position)) {
                    return location.id();
                }
            }
        }
        return "";
    }

    private static String locationName(String id) {
        if (id == null || id.isBlank()) {
            return "";
        }
        String key = "pda.raidpack.raid." + id + ".name";
        String translated = I18n.get(key);
        if (translated == null || translated.isBlank() || translated.equals(key)) {
            return id;
        }
        return translated;
    }

    private static boolean insideSafeZone(LocalPlayer player, Level level) {
        String dimensionId = level.dimension().location().toString();
        BlockPos position = player.blockPosition();
        for (ZoneRegion region : ZoneRegionClientCache.getRegions()) {
            if (region.id().equals(SAFE_ZONE_ID) && region.contains(dimensionId, position)) {
                return true;
            }
        }
        return false;
    }

    private static String elapsedTime(int remainingSeconds) {
        int elapsed = Math.max(0, Math.min(TOTAL_RAID_SECONDS, TOTAL_RAID_SECONDS - remainingSeconds));
        return (elapsed / 60) + ":" + String.format(Locale.ROOT, "%02d", elapsed % 60);
    }
}
