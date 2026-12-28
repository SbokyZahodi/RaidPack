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
    private static final String TAG_BLOWOUT_ALERTED = "RadioBlowoutAlerted";
    private static final String TAG_LAST_BLOWOUT_CYCLE = "RadioLastBlowoutCycle";
    private static final String TAG_SURGE_ALERTED = "RadioSurgeAlerted";

    public record Forecast(
            boolean unlocked,
            boolean blowoutAvailable,
            int blowoutMinMin,
            int blowoutMaxMin,
            boolean surgeNextRaid) { }

    public record BlowoutAlertDecision(
            boolean sendAlert,
            boolean nextAlerted,
            long nextAlertCycle) { }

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
        long spreadSeed = data.calmTicks() > 0L
                ? (data.blowoutCycle() * 0x9E3779B97F4A7C15L) ^ data.calmTicks()
                : data.nextBlowoutGameTime();
        return evaluate(
                radioLevel,
                Config.blowoutEnabled,
                data.phase(),
                overworld.getGameTime(),
                data.nextBlowoutGameTime(),
                spreadSeed,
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
        return evaluate(radioLevel, blowoutEnabled, phase, now, nextBlowoutGameTime,
                nextBlowoutGameTime, raidAftermathPending, nextRaidModifier);
    }

    /** Pure rule evaluation with an explicit stable per-cycle seed for the ETA spread. */
    public static Forecast evaluate(
            int radioLevel,
            boolean blowoutEnabled,
            BlowoutPhase phase,
            long now,
            long nextBlowoutGameTime,
            long spreadSeed,
            boolean raidAftermathPending,
            RaidModifier nextRaidModifier) {
        if (radioLevel < REQUIRED_RADIO_LEVEL) {
            return new Forecast(false, false, 0, 0, false);
        }
        boolean blowoutAvail = false;
        int minMin = 0;
        int maxMin = 0;
        if (blowoutEnabled && (phase == null || phase == BlowoutPhase.IDLE) && nextBlowoutGameTime > 0L) {
            long remTicks = Math.max(0L, nextBlowoutGameTime - now);
            int remMin = (int) Math.max(1L, (remTicks + 1199L) / 1200L);
            long h = mix(spreadSeed);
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
     * Pure state transition for the one-shot upcoming-blowout radio alert.
     *
     * <p>Rain holds shift {@code nextBlowoutGameTime} forward in 5-second steps
     * without starting the emission or advancing {@code blowoutCycle}. Tracking
     * entry/exit of the alert window together with {@code blowoutCycle} guarantees
     * at most one radio alert per blowout cycle even through an arbitrarily long
     * rain hold.</p>
     */
    public static BlowoutAlertDecision evaluateBlowoutAlert(
            boolean blowoutEnabled,
            BlowoutPhase phase,
            long now,
            long nextBlowoutGameTime,
            long blowoutCycle,
            boolean wasAlerted,
            long lastAlertCycle) {
        boolean idleWithSchedule = blowoutEnabled
                && (phase == null || phase == BlowoutPhase.IDLE)
                && nextBlowoutGameTime > 0L;
        if (!idleWithSchedule) {
            return new BlowoutAlertDecision(false, false, lastAlertCycle);
        }
        long remaining = nextBlowoutGameTime - now;
        if (remaining > ALERT_BLOWOUT_THRESHOLD_TICKS) {
            return new BlowoutAlertDecision(false, false, lastAlertCycle);
        }
        if (!wasAlerted || lastAlertCycle != blowoutCycle) {
            return new BlowoutAlertDecision(true, true, blowoutCycle);
        }
        return new BlowoutAlertDecision(false, true, lastAlertCycle);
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

        // 1. Upcoming blowout alert (once per blowout cycle, within 5 minutes, stable across rain holds).
        boolean wasAlerted = state.getBoolean(TAG_BLOWOUT_ALERTED);
        long lastAlertCycle = state.getLong(TAG_LAST_BLOWOUT_CYCLE);
        BlowoutAlertDecision alert = evaluateBlowoutAlert(
                Config.blowoutEnabled,
                data.phase(),
                now,
                nextBlowout,
                data.blowoutCycle(),
                wasAlerted,
                lastAlertCycle);
        if (alert.nextAlerted() != wasAlerted
                || alert.nextAlertCycle() != lastAlertCycle
                || state.contains(TAG_LAST_BLOWOUT_ALERT)) {
            state.putBoolean(TAG_BLOWOUT_ALERTED, alert.nextAlerted());
            state.putLong(TAG_LAST_BLOWOUT_CYCLE, alert.nextAlertCycle());
            state.remove(TAG_LAST_BLOWOUT_ALERT);
            dirty = true;
        }
        if (alert.sendAlert() && forecast.blowoutAvailable()) {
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
