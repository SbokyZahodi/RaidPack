package com.raidpack.hideout;

import com.raidpack.Config;
import com.raidpack.blowout.BlowoutPhase;
import com.raidpack.blowout.BlowoutSavedData;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.network.ProjectYNotifications;
import com.raidpack.world.ActiveRaidState;
import com.raidpack.world.RaidModifier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * Zone broadcast forecast unlocked at Radio Station level III.
 *
 * <p>Provides two practical pre-raid signals:
 * <ul>
 *   <li>An approximate blowout ETA window with a deterministic 3–5 minute spread.</li>
 *   <li>Whether the next raid will experience an anomalous surge (either a
 *       pre-rolled {@link RaidModifier#ANOMALY_SURGE} or a pending post-blowout
 *       aftermath roll).</li>
 * </ul>
 * Also delivers one-shot diegetic radio notifications (with the airwaves sound)
 * when a blowout enters the near window or when an anomalous surge is detected.</p>
 */
public final class RadioForecast {
    public static final int REQUIRED_RADIO_LEVEL = 3;

    /** Send a one-shot radio alert when the upcoming blowout is within this many seconds. */
    public static final long ALERT_BLOWOUT_THRESHOLD_TICKS = 5L * 60L * 20L;

    public static final String KEY_UNLOCKED = "RadioForecastUnlocked";
    public static final String KEY_BLOWOUT_AVAIL = "RadioForecastBlowoutAvail";
    public static final String KEY_BLOWOUT_MIN = "RadioForecastBlowoutMin";
    public static final String KEY_BLOWOUT_MAX = "RadioForecastBlowoutMax";
    public static final String KEY_SURGE_NEXT = "RadioForecastSurgeNext";

    private static final String TAG_LAST_BLOWOUT_ALERT = "RadioLastBlowoutAlert";
    private static final String TAG_SURGE_ALERTED = "RadioSurgeAlerted";

    public record Forecast(
            boolean unlocked,
            boolean blowoutAvailable,
            int blowoutMinMin,
            int blowoutMaxMin,
            boolean surgeNextRaid) { }

    private RadioForecast() { }

    /** Evaluates the current Zone forecast from live overworld blowout and next-raid modifier state. */
    public static Forecast sample(ServerPlayer player, int radioLevel) {
        if (radioLevel < REQUIRED_RADIO_LEVEL || player == null) {
            return new Forecast(false, false, 0, 0, false);
        }
        MinecraftServer server = player.getServer();
        ServerLevel overworld = server == null ? null : server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            return new Forecast(true, false, 0, 0, false);
        }
        BlowoutSavedData data = BlowoutSavedData.get(overworld);
        RaidModifier nextMod = AgropromRaid.isActive(player)
                ? ActiveRaidState.peekNext()
                : ActiveRaidState.peekOrRollNext(overworld.random::nextInt);
        return evaluate(
                radioLevel,
                Config.blowoutEnabled,
                data.phase(),
                overworld.getGameTime(),
                data.nextBlowoutGameTime(),
                data.isRaidAftermathPending(),
                nextMod);
    }

    /** Pure rule evaluation for offline unit testing. */
    public static Forecast evaluate(
            int radioLevel,
            boolean blowoutEnabled,
            BlowoutPhase phase,
            long now,
            long nextBlowoutGameTime,
            boolean raidAftermathPending,
            RaidModifier nextRaidModifier) {
        if (radioLevel < REQUIRED_RADIO_LEVEL) {
            return new Forecast(false, false, 0, 0, false);
        }
        boolean blowoutAvail = false;
        int minMin = 0;
        int maxMin = 0;
        if (blowoutEnabled && (phase == null || phase == BlowoutPhase.IDLE) && nextBlowoutGameTime > now) {
            long remTicks = nextBlowoutGameTime - now;
            int remMin = (int) Math.max(1L, (remTicks + 1199L) / 1200L);
            long h = mix(nextBlowoutGameTime);
            int spread = 3 + (int) (h % 3L); // deterministic 3, 4 or 5 minutes
            int back = (int) ((h / 3L) % (spread + 1L)); // true ETA lies inside [minMin, maxMin]
            minMin = Math.max(1, remMin - back);
            maxMin = minMin + spread;
            blowoutAvail = true;
        }
        boolean surgeNext = raidAftermathPending
                || (nextRaidModifier != null && nextRaidModifier.isAnomalySurge());
        return new Forecast(true, blowoutAvail, minMin, maxMin, surgeNext);
    }

    /**
     * Checks whether a one-shot radio alert should be sent to the player and
     * dispatches it through {@link ProjectYNotifications#radio}.
     */
    public static void tickAlerts(ServerPlayer player) {
        if (player == null) return;
        CompoundTag state = HideoutService.state(player);
        int radioLevel = HideoutProgression.level(state, "radio");
        if (radioLevel < REQUIRED_RADIO_LEVEL) return;

        MinecraftServer server = player.getServer();
        ServerLevel overworld = server == null ? null : server.getLevel(Level.OVERWORLD);
        if (overworld == null) return;

        BlowoutSavedData data = BlowoutSavedData.get(overworld);
        long now = overworld.getGameTime();
        long nextBlowout = data.nextBlowoutGameTime();
        boolean inRaid = AgropromRaid.isActive(player);

        Forecast forecast = sample(player, radioLevel);
        boolean dirty = false;

        // 1. Upcoming blowout alert (once per blowout deadline, within 5 minutes).
        if (forecast.blowoutAvailable()
                && (nextBlowout - now) <= ALERT_BLOWOUT_THRESHOLD_TICKS
                && state.getLong(TAG_LAST_BLOWOUT_ALERT) != nextBlowout) {
            state.putLong(TAG_LAST_BLOWOUT_ALERT, nextBlowout);
            dirty = true;
            ProjectYNotifications.radio(
                    player,
                    Component.translatable("g2.radio.alert_sender"),
                    Component.translatable("g2.radio.alert_blowout",
                            forecast.blowoutMinMin(), forecast.blowoutMaxMin()));
        }

        // 2. Anomalous surge forecast for the next raid (once per pending surge while at base).
        if (!inRaid) {
            boolean alerted = state.getBoolean(TAG_SURGE_ALERTED);
            if (forecast.surgeNextRaid() && !alerted) {
                state.putBoolean(TAG_SURGE_ALERTED, true);
                dirty = true;
                ProjectYNotifications.radio(
                        player,
                        Component.translatable("g2.radio.alert_sender"),
                        Component.translatable("g2.radio.alert_surge"));
            } else if (!forecast.surgeNextRaid() && alerted) {
                state.putBoolean(TAG_SURGE_ALERTED, false);
                dirty = true;
            }
        }

        if (dirty) {
            HideoutData.get(player.serverLevel()).setDirty();
        }
    }

    /** Positive deterministic mixer for stable per-cycle spread windows. */
    private static long mix(long x) {
        long z = x + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        return z & Long.MAX_VALUE;
    }
}
