package com.raidpack.blowout;

import com.raidpack.Config;
import com.raidpack.ExampleMod;
import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.anomalies.AnomalyManager;
import com.raidpack.blowout.BlowoutPhase;
import com.raidpack.infection.InfectionType;
import com.raidpack.infection.PlayerInfections;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.SyncBlowoutPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Server-authoritative global blowout (emission) director.
 *
 * <p>Runs on the overworld game clock only: one state machine per server,
 * synced to every player. The warning sounds give time to hide; the strike
 * floods the open sky with radiation instead of striking directly, so only a
 * roof over the head keeps the dose out (see {@link BlowoutBalance}); the
 * aftermath reshuffles anomaly fields and seeds fresh artefacts. The client
 * only renders what this director broadcasts.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BlowoutDirector {
    private static final Map<UUID, Boolean> SHELTER_CACHE = new HashMap<>();

    private BlowoutDirector() {
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        if (server == null) {
            return;
        }
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            return;
        }
        tick(overworld);
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        ServerLevel overworld = server == null ? null : server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            return;
        }
        BlowoutSavedData data = BlowoutSavedData.get(overworld);
        boolean sheltered = BlowoutShelter.isSheltered(player.serverLevel(), player.blockPosition());
        SHELTER_CACHE.put(player.getUUID(), sheltered);
        ModNetworking.sendToPlayer(player, snapshot(overworld, data, sheltered));
    }

    /**
     * Players outside the overworld are skipped by periodic broadcasts, so a
     * returning client would otherwise hold a stale STRIKE/FADING snapshot
     * (frozen red sky) for the rest of the calm period.
     */
    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        ServerLevel overworld = server == null ? null : server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            return;
        }
        sendSnapshot(overworld, player);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SHELTER_CACHE.clear();
        BlowoutAftermath.clearRuntimeState();
        AnomalyManager.setBlowoutSurge(false);
        CombatAwareness.setBlowoutHold(false);
    }

    private static void tick(ServerLevel overworld) {
        BlowoutSavedData data = BlowoutSavedData.get(overworld);
        long now = overworld.getGameTime();
        if (data.phase() != BlowoutPhase.IDLE && frozenPhaseDeadline(data, now)) {
            // A phase carried over from a rewound world clock would hold its
            // phase-end game time unreachable, freezing the red sky forever.
            ExampleMod.LOGGER.info("[RaidPack] Blowout phase {} frozen at a rewound clock "
                    + "(end={}, now={}) — degrading to idle.",
                    data.phase().id(), data.phaseEndGameTime(), now);
            resetGap(overworld, data, now);
            return;
        }
        if (data.aftermathRainUntil() > 0L && now >= data.aftermathRainUntil()) {
            overworld.setWeatherParameters(12000, 0, false, false);
            data.setAftermathRainUntil(0L);
        }
        if (data.phase() == BlowoutPhase.WARNING || data.phase() == BlowoutPhase.STRIKE) {
            // Also clears weather from an older saved cycle or an external weather command.
            if (raining(overworld)) {
                clearEmissionWeather(overworld, data.phaseEndGameTime() - now + data.strikeTicks());
            }
        }
        switch (data.phase()) {
            case IDLE -> tickIdle(overworld, data, now);
            // Old saves can still contain the removed precursor: start the full warning now.
            case PRESSURE -> enterWarning(overworld, data, now,
                    (long) Config.blowoutWarningSec * 20L, (long) Config.blowoutStrikeSec * 20L);
            case WARNING -> tickWarning(overworld, data, now);
            case STRIKE -> tickStrike(overworld, data, now);
            case FADING -> tickFading(overworld, data, now);
        }
        int radiationRate = BlowoutBalance.radiationPerSecond(data.phase(), phaseRemaining(data, now),
                BlowoutBalance.warningDuration(data.warningTicks()));
        if (radiationRate > 0) {
            applyRadiation(overworld, radiationRate);
        }
        tickFertile(overworld, data, now);
    }

    /**
     * True when an active phase would outlast everything the director can
     * write: pressure, warning and strike are each smaller than the calm
     * interval by design, so a legit deadline never exceeds one full cycle
     * plus the aftermath rain. Anything far beyond that is a rewound clock.
     */
    private static boolean frozenPhaseDeadline(BlowoutSavedData data, long now) {
        long maxSpan = Math.max((long) Config.blowoutIntervalMaxSec * 20L, 72000L)
                + (long) Config.blowoutFadingSec * 20L;
        return data.phaseEndGameTime() > now + maxSpan;
    }

    /**
     * Fertile window upkeep: decaying reticks while the window is open plus
     * periodic decay sweeps so surfaced artefacts vanish after their lifetime
     * and cannot be batch-collected across emissions.
     */
    private static void tickFertile(ServerLevel overworld, BlowoutSavedData data, long now) {
        if (data.artefactsSpawned() <= 0 && data.fertileUntilGameTime() <= 0L) {
            return;
        }
        if (!data.isRaidAftermathPending()
                && ArtefactDropTable.isFertile(now, data.fertileUntilGameTime())
                && (data.phase() == BlowoutPhase.IDLE || data.phase() == BlowoutPhase.FADING)) {
            long interval = (long) Config.artefactRetickSec * 20L;
            if (ArtefactDropTable.shouldRetick(now, data.lastRetickGameTime(), interval)) {
                data.setLastRetick(now);
                BlowoutAftermath.retick(overworld, data);
            }
        }
        if (now % 200L == 0L && data.artefactsSpawned() > 0) {
            BlowoutAftermath.sweepExpired(overworld, (long) Config.artefactLifetimeSec * 20L);
        }
    }

    private static void tickIdle(ServerLevel overworld, BlowoutSavedData data, long now) {
        if (data.nextBlowoutGameTime() <= 0L) {
            scheduleCalm(overworld, data, now,
                    BlowoutBalance.rollCalmTicks(new Random(),
                            Config.blowoutIntervalMinSec, Config.blowoutIntervalMaxSec));
            return;
        }
        if (BlowoutBalance.timetableUnreachable(now, data.nextBlowoutGameTime(),
                data.lastRetickGameTime(), Config.blowoutIntervalMaxSec)) {
            // A restored or copied world often carries its blowout timetable
            // from a larger game-time clock; the stored deadline then sits so
            // far ahead that emissions would never fire again. Re-plan the
            // calendar from the current tick instead of waiting forever.
            ExampleMod.LOGGER.info("[RaidPack] Blowout timetable unreachable "
                    + "(next={}, retick={}, now={}) — re-planning the calendar.",
                    data.nextBlowoutGameTime(), data.lastRetickGameTime(), now);
            resetGap(overworld, data, now);
            return;
        }
        if (!Config.blowoutEnabled) {
            // Parked while disabled; manual commands still work.
            if (data.nextBlowoutGameTime() < now) {
                scheduleCalm(overworld, data, now, 36000L);
            }
            return;
        }
        if (now >= data.nextBlowoutGameTime()) {
            if (raining(overworld)) {
                // Wait for dry weather, then open directly with visible effects.
                data.scheduleNext(BlowoutBalance.holdForRain(now, 0L), data.calmTicks());
                return;
            }
            enterWarning(overworld, data, now,
                    (long) Config.blowoutWarningSec * 20L, (long) Config.blowoutStrikeSec * 20L);
        }
    }

    /** Schedules the next emission and remembers the rolled calm length. */
    private static void scheduleCalm(ServerLevel overworld, BlowoutSavedData data, long now, long calmTicks) {
        data.scheduleNext(now + calmTicks, calmTicks);
    }

    /**
     * Calendar reset for a stale/rewound world clock: release an active phase,
     * drop the fertile window and heal a carried aftermath-rain deadline that
     * would otherwise park the weather director far into the future. The
     * clients receive one clean IDLE broadcast so any stuck red sky clears.
     */
    private static void resetGap(ServerLevel overworld, BlowoutSavedData data, long now) {
        AnomalyManager.setBlowoutSurge(false);
        CombatAwareness.setBlowoutHold(false);
        overworld.setWeatherParameters(12000, 0, false, false);
        data.setAftermathRainUntil(0L);
        data.clearFertile();
        data.setLastRetick(0L);
        data.enter(BlowoutPhase.IDLE, 0L, 0L, 0L);
        scheduleCalm(overworld, data, now, BlowoutBalance.rollCalmTicks(new Random(),
                Config.blowoutIntervalMinSec, Config.blowoutIntervalMaxSec));
        broadcast(overworld, data, now);
    }

    private static void tickWarning(ServerLevel overworld, BlowoutSavedData data, long now) {
        if (phaseRemaining(data, now) <= 0L) {
            enterStrike(overworld, data, now);
            return;
        }
        if (now % BlowoutBalance.STATUS_INTERVAL_TICKS == 0L) {
            refreshShelterCache(overworld);
            broadcast(overworld, data, now);
        }
    }

    private static void tickStrike(ServerLevel overworld, BlowoutSavedData data, long now) {
        long remaining = data.phaseEndGameTime() - now;
        if (remaining <= 0L) {
            enterFading(overworld, data, now);
            return;
        }
        if (now % BlowoutBalance.LIGHTNING_INTERVAL_TICKS == 0L) {
            fakeLightning(overworld);
        }
        if (now % BlowoutBalance.STATUS_INTERVAL_TICKS == 0L) {
            refreshShelterCache(overworld);
            pressureParticles(overworld);
            for (ServerPlayer player : overworld.players()) {
                com.raidpack.achievement.ProjectYAchievements.onBlowoutStrike(player);
            }
            broadcast(overworld, data, now);
        }
    }

    private static void tickFading(ServerLevel overworld, BlowoutSavedData data, long now) {
        if (now % 40L == 0L) {
            settlingDust(overworld);
        }
        if (data.phaseEndGameTime() - now <= 0L) {
            data.enter(BlowoutPhase.IDLE, 0L, 0L, 0L);
            scheduleCalm(overworld, data, now, BlowoutBalance.rollCalmTicks(new Random(),
                    Config.blowoutIntervalMinSec, Config.blowoutIntervalMaxSec));
            // Without this the client never learns the blowout ended: it keeps
            // the last FADING snapshot, so the red sky tint never clears.
            broadcast(overworld, data, now);
        } else if (now % BlowoutBalance.STATUS_INTERVAL_TICKS == 0L) {
            refreshShelterCache(overworld);
            broadcast(overworld, data, now);
        }
    }

    // -- transitions -------------------------------------------------------

    private static void enterWarning(ServerLevel overworld, BlowoutSavedData data, long now,
                                     long warningTicks, long strikeTicks) {
        // A fresh emission wipes the previous cycle: no batch-collecting across blowouts.
        BlowoutAftermath.clearLeftovers(overworld);
        data.clearFertile();
        long warningDuration = BlowoutBalance.warningDuration(warningTicks);
        data.enter(BlowoutPhase.WARNING, now + warningDuration, warningDuration, Math.max(20L, strikeTicks));
        data.setAftermathRainUntil(0L);
        clearEmissionWeather(overworld, data.warningTicks() + data.strikeTicks());
        AnomalyManager.setBlowoutSurge(true);
        CombatAwareness.setBlowoutHold(true);
        refreshShelterCache(overworld);
        broadcast(overworld, data, now);
    }

    private static void enterStrike(ServerLevel overworld, BlowoutSavedData data, long now) {
        data.enter(BlowoutPhase.STRIKE, now + data.strikeTicks(), 0L, 0L);
        clearEmissionWeather(overworld, data.strikeTicks());
        refreshShelterCache(overworld);
        for (ServerPlayer player : overworld.players()) {
            com.raidpack.achievement.ProjectYAchievements.onBlowoutStrike(player);
        }
        broadcast(overworld, data, now);
    }

    private static void enterFading(ServerLevel overworld, BlowoutSavedData data, long now) {
        data.enter(BlowoutPhase.FADING, now + (long) Config.blowoutFadingSec * 20L, 0L, 0L);
        overworld.setWeatherParameters(0, BlowoutBalance.AFTERMATH_RAIN_TICKS, true, false);
        data.setAftermathRainUntil(now + BlowoutBalance.AFTERMATH_RAIN_TICKS);
        AnomalyManager.setBlowoutSurge(false);
        // A short post-emission window: fields keep a faint glow while ash settles.
        AnomalyManager.setBlowoutResidue();
        CombatAwareness.setBlowoutHold(false);
        BlowoutAftermath.onStrikeEnd(overworld);
        refreshShelterCache(overworld);
        broadcast(overworld, data, now);
    }

    // -- per-player pressure ------------------------------------------------

    /** Slow ash settling through the whole fading phase, player-local. */
    private static void settlingDust(ServerLevel overworld) {
        for (ServerPlayer player : overworld.players()) {
            if (!player.isAlive()) {
                continue;
            }
            overworld.sendParticles(ParticleTypes.ASH,
                    player.getX(), player.getY() + 3.0D, player.getZ(),
                    4, 3.0D, 2.0D, 3.0D, 0.01D);
        }
    }

    private static void refreshShelterCache(ServerLevel overworld) {
        for (ServerPlayer player : overworld.players()) {
            SHELTER_CACHE.put(player.getUUID(),
                    BlowoutShelter.isSheltered(overworld, player.blockPosition()));
        }
    }

    /** Applies continuous radiation to players on open ground. */
    private static void applyRadiation(ServerLevel overworld, int ratePerSecond) {
        for (ServerPlayer player : overworld.players()) {
            if (!player.isAlive() || player.isCreative() || player.isSpectator()) {
                continue;
            }
            // Re-check immediately before the dose instead of trusting the
            // once-per-second HUD cache. The dose lands on the same tick the
            // player leaves or reaches a roof, so there is no batched window
            // in which a sheltered player can still be dosed.
            boolean sheltered = BlowoutShelter.isSheltered(
                    player.serverLevel(), player.blockPosition());
            SHELTER_CACHE.put(player.getUUID(), sheltered);
            if (sheltered) {
                continue;
            }
            PlayerInfections.addPerSecond(player, InfectionType.RADIATION, ratePerSecond,
                    BlowoutBalance.RADIATION_TIER);
        }
    }

    private static void pressureParticles(ServerLevel overworld) {
        for (ServerPlayer player : overworld.players()) {
            if (!player.isAlive()) {
                continue;
            }
            boolean sheltered = Boolean.TRUE.equals(SHELTER_CACHE.get(player.getUUID()));
            double x = player.getX();
            double y = player.getY() + 1.0D;
            double z = player.getZ();
            if (sheltered) {
                overworld.sendParticles(ParticleTypes.ASH, x, y, z, 2, 2.0D, 1.0D, 2.0D, 0.01D);
            } else {
                overworld.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y + 1.0D, z,
                        6, 1.0D, 2.0D, 1.0D, 0.05D);
                overworld.sendParticles(ParticleTypes.SMOKE, x, y + 2.0D, z,
                        4, 1.5D, 1.0D, 1.5D, 0.02D);
            }
        }
    }

    // -- weather & sky -------------------------------------------------------

    /**
     * Any precipitation, whether from the Zone weather director (which drives
     * the rain level directly) or from the vanilla weather cycle.
     */
    private static boolean raining(ServerLevel overworld) {
        return overworld.isRaining() || overworld.isThundering()
                || overworld.getRainLevel(1.0F) > 0.0F;
    }

    private static void clearEmissionWeather(ServerLevel overworld, long duration) {
        overworld.setWeatherParameters((int) Math.min(Integer.MAX_VALUE, Math.max(20L, duration + 20L)),
                0, false, false);
        overworld.setRainLevel(0.0F);
        overworld.setThunderLevel(0.0F);
    }

    private static void fakeLightning(ServerLevel overworld) {
        List<ServerPlayer> players = overworld.players();
        if (players.isEmpty()) {
            return;
        }
        List<ServerPlayer> outdoorPlayers = new ArrayList<>(players.size());
        for (ServerPlayer player : players) {
            if (!player.isAlive()) {
                continue;
            }
            BlockPos feet = player.blockPosition();
            if (!BlowoutShelter.isSheltered(overworld, feet) && overworld.canSeeSky(feet.above())) {
                outdoorPlayers.add(player);
            }
        }
        if (outdoorPlayers.isEmpty()) {
            return;
        }
        ServerPlayer target = outdoorPlayers.get(overworld.random.nextInt(outdoorPlayers.size()));
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int attempt = 0; attempt < 6; attempt++) {
            double x = target.getX() + (overworld.random.nextDouble() - 0.5D) * 24.0D;
            double z = target.getZ() + (overworld.random.nextDouble() - 0.5D) * 24.0D;
            int bx = Mth.floor(x);
            int bz = Mth.floor(z);
            probe.set(bx, overworld.getMinBuildHeight(), bz);
            if (!overworld.isLoaded(probe)) {
                continue;
            }
            int surfaceY = Math.max(
                    overworld.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz),
                    overworld.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz));
            if (surfaceY <= overworld.getMinBuildHeight()) {
                continue;
            }
            double y = Math.max(target.getY() + 6.0D, surfaceY + 4.0D);
            probe.set(bx, Mth.floor(y), bz);
            if (!overworld.canSeeSky(probe)) {
                continue;
            }
            // Audio is mixed once per client from the synced phase, independent of player count.
            overworld.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y, z,
                    12, 0.5D, 3.0D, 0.5D, 0.1D);
            return;
        }
    }

    // -- sync -----------------------------------------------------------------

    private static void broadcast(ServerLevel overworld, BlowoutSavedData data, long now) {
        for (ServerPlayer player : overworld.players()) {
            boolean sheltered = Boolean.TRUE.equals(SHELTER_CACHE.get(player.getUUID()));
            ModNetworking.sendToPlayer(player, snapshot(overworld, data, sheltered));
        }
    }

    /** Fresh snapshot for a single client (login, dimension change, manual sync). */
    private static void sendSnapshot(ServerLevel overworld, ServerPlayer player) {
        BlowoutSavedData data = BlowoutSavedData.get(overworld);
        boolean sheltered = BlowoutShelter.isSheltered(player.serverLevel(), player.blockPosition());
        SHELTER_CACHE.put(player.getUUID(), sheltered);
        ModNetworking.sendToPlayer(player, snapshot(overworld, data, sheltered));
    }

    private static SyncBlowoutPacket snapshot(ServerLevel overworld, BlowoutSavedData data, boolean sheltered) {
        BlowoutPhase phase = data.phase();
        long now = overworld.getGameTime();
        long total = switch (phase) {
            case WARNING -> BlowoutBalance.warningDuration(data.warningTicks());
            case STRIKE -> data.strikeTicks();
            case FADING -> (long) Config.blowoutFadingSec * 20L;
            default -> 0L;
        };
        long remaining = phaseRemaining(data, now);
        return new SyncBlowoutPacket(phase.id(),
                (int) BlowoutBalance.secondsLeft(0L, remaining),
                BlowoutBalance.intensity(phase, remaining, total),
                BlowoutPresentation.progress(remaining, total),
                sheltered);
    }

    private static long phaseRemaining(BlowoutSavedData data, long now) {
        long remaining = data.phaseEndGameTime() - now;
        if (data.phase() == BlowoutPhase.WARNING) {
            remaining = BlowoutBalance.warningRemaining(remaining, data.warningTicks());
        }
        return Math.max(0L, remaining);
    }

    // -- command entry points --------------------------------------------------

    /** Manual start, e.g. from {@code /raidpack blowout start}. */
    /** Returns a translatable error component, or empty when the blowout started. */
    public static Component startNow(MinecraftServer server, long warningTicks, long strikeTicks) {
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            return Component.translatable("g6.weather.no_overworld");
        }
        BlowoutSavedData data = BlowoutSavedData.get(overworld);
        if (data.phase().active()) {
            return Component.translatable("g6.blowout.already_running", data.phase().id());
        }
        enterWarning(overworld, data, overworld.getGameTime(), warningTicks, strikeTicks);
        return Component.empty();
    }

    /** Manual stop: event ends, weather clears, next occurrence re-planned. */
    /** Returns a translatable error component, or empty when the blowout stopped. */
    public static Component stopNow(MinecraftServer server) {
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            return Component.translatable("g6.weather.no_overworld");
        }
        BlowoutSavedData data = BlowoutSavedData.get(overworld);
        if (data.phase() == BlowoutPhase.IDLE) {
            return Component.translatable("g6.blowout.not_running");
        }
        AnomalyManager.setBlowoutSurge(false);
        CombatAwareness.setBlowoutHold(false);
        overworld.setWeatherParameters(12000, 0, false, false);
        data.setAftermathRainUntil(0L);
        long now = overworld.getGameTime();
        data.enter(BlowoutPhase.IDLE, 0L, 0L, 0L);
        data.clearFertile();
        scheduleCalm(overworld, data, now, BlowoutBalance.rollCalmTicks(new Random(),
                Config.blowoutIntervalMinSec, Config.blowoutIntervalMaxSec));
        broadcast(overworld, data, now);
        return Component.empty();
    }

    public static Status status(MinecraftServer server) {
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            return new Status("idle", 0L, 0L, 0L, 0, Config.artefactMaxPerBlowout);
        }
        BlowoutSavedData data = BlowoutSavedData.get(overworld);
        long now = overworld.getGameTime();
        long left = data.phase().active()
                ? BlowoutBalance.secondsLeft(0L, phaseRemaining(data, now))
                : BlowoutBalance.secondsLeft(now, data.nextBlowoutGameTime());
        long fertileLeft = ArtefactDropTable.isFertile(now, data.fertileUntilGameTime())
                ? BlowoutBalance.secondsLeft(now, data.fertileUntilGameTime())
                : 0L;
        return new Status(data.phase().id(), left,
                BlowoutBalance.secondsLeft(now, data.nextBlowoutGameTime()),
                fertileLeft, data.artefactsSpawned(), Config.artefactMaxPerBlowout);
    }

    public record Status(String phaseId, long secondsLeft, long nextInSeconds,
                         long fertileSecondsLeft, int artefactsSpawned, int artefactsCap) {
    }
}
