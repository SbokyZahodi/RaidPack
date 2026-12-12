package com.raidpack.weather;

import com.raidpack.Config;
import com.raidpack.ExampleMod;
import com.raidpack.atmosphere.ZoneWeather;
import com.raidpack.blowout.BlowoutPhase;
import com.raidpack.blowout.BlowoutSavedData;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.SyncZoneWeatherPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;
import java.util.Random;

/**
 * Server-authoritative Zone atmosphere director: slow weather cycles between
 * clarifying skies, grey overcast, hanging mist, drizzle and downpour.
 *
 * <p>Vanilla weather is used as the precipitation carrier (its rain level is
 * fed to shaders and particle mods), while Core adds the grey fog palette on
 * top. The director yields to the blowout clock entirely: the emission owns
 * the sky, and the weather resumes with a short clarifying break afterwards.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class WeatherDirector {
    private static final Random RANDOM = new Random();

    private WeatherDirector() {
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel overworld = server == null ? null : server.getLevel(Level.OVERWORLD);
        if (overworld != null) {
            tick(overworld);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        ServerLevel overworld = server == null ? null : server.getLevel(Level.OVERWORLD);
        if (overworld != null) {
            ModNetworking.sendToPlayer(player,
                    new SyncZoneWeatherPacket(ZoneWeatherSavedData.get(overworld).state().id()));
        }
    }

    private static void tick(ServerLevel overworld) {
        ZoneWeatherSavedData data = ZoneWeatherSavedData.get(overworld);
        BlowoutSavedData blowout = BlowoutSavedData.get(overworld);
        long now = overworld.getGameTime();
        boolean blowoutOwnsSky = blowout.phase() != BlowoutPhase.IDLE
                || now < blowout.aftermathRainUntil();
        if (blowoutOwnsSky || !Config.zoneWeatherEnabled) {
            data.setParked(true);
            return;
        }
        if (data.parked()) {
            // A fresh clarifying break after every emission or manual park.
            enter(overworld, data, ZoneWeather.CLEAR, now, spanTicks(120, 300));
            return;
        }
        if (data.phaseEndGameTime() <= 0L) {
            enter(overworld, data, ZoneWeather.CLEAR, now, spanTicks(600, 1500));
            return;
        }
        if (now >= data.phaseEndGameTime()) {
            ZoneWeather next = roll(overworld.random, data.state());
            enter(overworld, data, next, now, rollDurationTicks(next));
        }
        holdRainLevel(overworld, data.state());
    }

    private static void enter(ServerLevel overworld, ZoneWeatherSavedData data,
                              ZoneWeather next, long now, long durationTicks) {
        data.enter(next, now + Math.max(200L, durationTicks));
        if (next.raining()) {
            overworld.setWeatherParameters(0, (int) Math.min(Integer.MAX_VALUE, durationTicks + 200L),
                    true, false);
        } else {
            overworld.setWeatherParameters(
                    (int) Math.min(Integer.MAX_VALUE, durationTicks + 200L), 0, false, false);
        }
        overworld.setThunderLevel(0.0F);
        broadcast(overworld, next);
    }

    /**
     * Vanilla {@code advanceWeatherCycle} always ramps {@code rainLevel} by
     * {@code 0.01F} per tick towards 1.0 while the raining flag is set, so a
     * steady drizzle/rain level needs a per-tick clamp. Below the target the
     * level keeps ramping naturally (fade-in); dry states fade out on their
     * own because the raining flag is off there.
     */
    private static void holdRainLevel(ServerLevel overworld, ZoneWeather state) {
        if (!state.raining()) {
            return;
        }
        float target = state.rainLevel;
        float current = overworld.getRainLevel(1.0F);
        if (current <= target) {
            return;
        }
        overworld.setRainLevel(Math.max(target, current - 0.02F));
    }

    private static void broadcast(ServerLevel overworld, ZoneWeather state) {
        for (ServerPlayer player : overworld.players()) {
            ModNetworking.sendToPlayer(player, new SyncZoneWeatherPacket(state.id()));
        }
    }

    private static final record WeightedState(ZoneWeather state, int weight) {
    }

    private static final List<WeightedState> AFTER_CLEAR = List.of(
            new WeightedState(ZoneWeather.OVERCAST, 40),
            new WeightedState(ZoneWeather.DRIZZLE, 25),
            new WeightedState(ZoneWeather.CLEAR, 35));
    private static final List<WeightedState> AFTER_OVERCAST = List.of(
            new WeightedState(ZoneWeather.DRIZZLE, 35),
            new WeightedState(ZoneWeather.CLEAR, 55),
            new WeightedState(ZoneWeather.RAIN, 10));
    private static final List<WeightedState> AFTER_DRIZZLE = List.of(
            new WeightedState(ZoneWeather.RAIN, 35),
            new WeightedState(ZoneWeather.OVERCAST, 25),
            new WeightedState(ZoneWeather.CLEAR, 40));
    private static final List<WeightedState> AFTER_RAIN = List.of(
            new WeightedState(ZoneWeather.DRIZZLE, 30),
            new WeightedState(ZoneWeather.OVERCAST, 30),
            new WeightedState(ZoneWeather.CLEAR, 40));

    private static ZoneWeather roll(RandomSource random, ZoneWeather from) {
        List<WeightedState> table = switch (from) {
            case CLEAR -> AFTER_CLEAR;
            case OVERCAST -> AFTER_OVERCAST;
            case DRIZZLE -> AFTER_DRIZZLE;
            case RAIN -> AFTER_RAIN;
        };
        return pick(random, table);
    }

    /** Weighted next states per current state. */
    private static ZoneWeather pick(RandomSource random, List<WeightedState> table) {
        int total = table.stream().mapToInt(WeightedState::weight).sum();
        int roll = random.nextInt(total);
        for (int index = 0; index < table.size(); index++) {
            WeightedState entry = table.get(index);
            if (index == table.size() - 1) {
                return entry.state();
            }
            if (roll < entry.weight()) {
                return entry.state();
            }
            roll -= entry.weight();
        }
        return table.get(table.size() - 1).state();
    }

    private static long rollDurationTicks(ZoneWeather next) {
        return switch (next) {
            case CLEAR -> spanTicks(600, 1500);
            case OVERCAST -> spanTicks(360, 840);
            case DRIZZLE -> spanTicks(360, 900);
            case RAIN -> spanTicks(300, 720);
        };
    }

    private static long spanTicks(int minSec, int maxSec) {
        if (maxSec <= minSec) {
            return minSec * 20L;
        }
        return (minSec + RANDOM.nextInt(maxSec - minSec)) * 20L;
    }

    // -- command entry points -----------------------------------------------

    /** Manual transition, e.g. from {@code /raidpack weather set <id>}. */
    /** Returns a translatable error component, or empty when the state was applied. */
    public static Component setState(MinecraftServer server, ZoneWeather forced) {
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            return Component.translatable("g6.weather.no_overworld");
        }
        ZoneWeatherSavedData data = ZoneWeatherSavedData.get(overworld);
        if (forced == ZoneWeather.CLEAR) {
            enter(overworld, data, forced, overworld.getGameTime(), spanTicks(600, 1500));
            return Component.empty();
        }
        if (data.state() == forced) {
            return Component.translatable("g6.weather.already", forced.id());
        }
        enter(overworld, data, forced, overworld.getGameTime(), rollDurationTicks(forced));
        return Component.empty();
    }

    /** Player-visible status as a translatable component. */
    public static Component status(MinecraftServer server) {
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            return Component.translatable("g6.weather.no_overworld");
        }
        ZoneWeatherSavedData data = ZoneWeatherSavedData.get(overworld);
        long now = overworld.getGameTime();
        long left = data.phaseEndGameTime() > 0L ? Math.max(0L, (data.phaseEndGameTime() - now + 19L) / 20L) : 0L;
        if (data.parked()) {
            return Component.translatable("g6.weather.parked");
        }
        return Component.translatable("g6.weather.status", data.state().id(), left);
    }
}
