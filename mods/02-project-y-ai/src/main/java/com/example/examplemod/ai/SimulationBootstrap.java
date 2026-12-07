package com.example.examplemod.ai;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.awareness.CombatAwareness;
import com.example.examplemod.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.SyncSimulationSquadsPacket;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import com.example.examplemod.simulation.api.RaidSimulationLifecycle;
import com.example.examplemod.simulation.persistence.RaidSimulationSavedData;
import com.example.examplemod.simulation.persistence.SimulationProfileLoader;
import com.example.examplemod.simulation.runtime.BehaviorRegistry;
import com.example.examplemod.simulation.runtime.SimulationRuntime;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/** Application composition root. Only this wiring layer knows both Zone and TACZ implementations. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class SimulationBootstrap implements RaidSimulationLifecycle.Service {
    private static SimulationBootstrap instance;
    private SimulationRuntime runtime;
    private TaczSimulationAdapter adapter;
    private SimulationProfileLoader.Loaded population;
    private final java.util.Random equipmentRandom = new java.util.Random();
    private ServerLevel level;
    private UUID owner;
    private String hash = "", message = "Рейд ещё не запускался.";
    private long lastCostNanos, maxCostNanos;
    @SubscribeEvent public static void starting(ServerAboutToStartEvent event) {
        instance = new SimulationBootstrap();
        RaidSimulationLifecycle.install(instance);
    }
    @SubscribeEvent public static void started(ServerStartedEvent event) {
        RaidSimulationSavedData.get(event.getServer().overworld()).terminateInterrupted();
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        if (instance != null) instance.close();
        instance = null; RaidSimulationLifecycle.clear();
    }
    @Override public String prepare(ServerPlayer player, String raidType, BlockPos entry) {
        if (runtime != null && !runtime.finished()) return "Симуляция предыдущего рейда ещё активна.";
        level = player.serverLevel(); owner = player.getUUID();
        try {
            if (!RaidSimulationSavedData.get(level).supported()) return "Неподдерживаемая версия сохранения симуляции.";
            var location = com.example.examplemod.world.RaidLocations.saved(raidType);
            var loaded = SimulationProfileLoader.load(level, entry, location);
            hash = loaded.hash(); message = loaded.message();
            var boundary = ZoneRegionStore.get(level).find(location.boundaryId()).orElseThrow();
            List<ZoneRegion> protectedZones = protectedZones(level);
            adapter = new TaczSimulationAdapter(level,
                    pos -> boundary.containsHorizontal(level.dimension().location().toString(), pos),
                    pos -> {
                        // Keep the insertion point protected even before the player
                        // teleports there and after the observer walks away from it.
                        if (com.example.examplemod.world.RaidSpawnSafety.near(pos.getX() + .5, pos.getZ() + .5,
                                entry.getX() + .5, entry.getZ() + .5)) return true;
                        String dimension = level.dimension().location().toString();
                        for (ZoneRegion zone : protectedZones) {
                            if (zone.containsHorizontal(dimension, pos)) return true;
                        }
                        return false;
                    });
            runtime = new SimulationRuntime(loaded.profile(), adapter, new BehaviorRegistry(),
                    loaded.reinforcements(), loaded.loadouts());
            population = loaded;
            CombatAwareness.bind(level, adapter::isRestricted);
            Position spawn = new Position(entry.getX() + 0.5, entry.getY() + 1, entry.getZ() + 0.5);
            if (!runtime.prepare(spawn)) {
                message = "Подготовка населения отклонена: отряд появился бы слишком близко к заброске.";
                checkpoint(); return message;
            }
            checkpoint();
            com.example.examplemod.ai.events.RaidEventDirector.begin(player, runtime, adapter);
            if (loaded.profile().groups().isEmpty()) player.sendSystemMessage(Component.literal(message));
            return "";
        } catch (Exception error) {
            close();
            message = "Ошибка профиля симуляции: " + error.getMessage();
            return message;
        }
    }
    @Override public void finish(ServerPlayer player) {
        if (player.getUUID().equals(owner)) close();
    }
    private void close() {
        com.example.examplemod.ai.boss.BossDirector.finish();
        com.example.examplemod.ai.events.RaidEventDirector.finish();
        if (runtime != null) { runtime.finish(); checkpoint(); }
        CombatAwareness.unbind();
        clearClientSquads();
    }
    private void clearClientSquads() {
        if (level == null || owner == null) return;
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
        if (player != null) ModNetworking.sendToPlayer(player, new SyncSimulationSquadsPacket(
                level.dimension().location().toString(), List.of()));
    }
    private void checkpoint() {
        if (level != null && runtime != null) RaidSimulationSavedData.get(level).checkpoint(runtime, hash);
    }
    /** Quest targets use this raid's configured equipment pool; legacy profiles keep their rank rolls. */
    public static java.util.Optional<String> questLoadout(ServerLevel requestedLevel) {
        if (instance == null || instance.level != requestedLevel || instance.runtime == null
                || instance.runtime.finished() || instance.population == null
                || instance.population.questLoadoutPool().isEmpty()) return java.util.Optional.empty();
        return java.util.Optional.of(instance.population.loadouts().draw(
                instance.population.questLoadoutPool(), instance.equipmentRandom));
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || instance == null || instance.runtime == null || instance.runtime.finished()) return;
        SimulationBootstrap current = instance;
        ServerPlayer player = event.getServer().getPlayerList().getPlayer(current.owner);
        if (player == null || player.serverLevel() != current.level || !player.isAlive()) { current.close(); return; }
        Position observer = new Position(player.getX(), player.getEyeY(), player.getZ());
        if (current.level.getGameTime() % 20 == 0) {
            current.adapter.observe(observer);
            current.syncSquads(player);
        }
        long start = System.nanoTime();
        try {
            com.example.examplemod.ai.events.RaidEventDirector.tick(player);
            current.runtime.tick(observer);
        } catch (RuntimeException error) {
            current.message = "Симуляция остановлена из-за ошибки: " + error.getMessage();
            current.close();
            player.sendSystemMessage(Component.literal(current.message));
            com.mojang.logging.LogUtils.getLogger().error("Raid simulation stopped", error);
        }
        current.lastCostNanos = System.nanoTime() - start;
        current.maxCostNanos = Math.max(current.maxCostNanos, current.lastCostNanos);
        if (current.runtime.tickCount() % 100 == 0) current.checkpoint();
    }
    /** Zones whose ground squads must never enter: safe saves and extraction exits. */
    private static List<ZoneRegion> protectedZones(ServerLevel level) {
        String dimension = level.dimension().location().toString();
        List<ZoneRegion> result = new ArrayList<>();
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if ((region.type().equalsIgnoreCase("safe") || region.type().equalsIgnoreCase("extraction"))
                    && region.dimensionId().equals(dimension)) {
                result.add(region);
            }
        }
        return result;
    }
    private void syncSquads(ServerPlayer player) {
        if (runtime == null || level == null) return;
        List<SyncSimulationSquadsPacket.Squad> squads = new ArrayList<>();
        for (GroupView view : runtime.views()) {
            squads.add(new SyncSimulationSquadsPacket.Squad(
                    view.id(), view.name(), view.presence().name(), view.generation(),
                    view.behavior(), view.waypoint(), view.position().x(), view.position().y(),
                    view.position().z(), (int) view.living(), view.members().size(),
                    view.denial().name(), view.tick(), view.denialDetail()));
        }
        ModNetworking.sendToPlayer(player, new SyncSimulationSquadsPacket(
                level.dimension().location().toString(), squads));
    }
    @SubscribeEvent public static void join(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !event.getEntity().getTags().contains(TaczSimulationAdapter.TAG)) return;
        var entity = event.getEntity();
        boolean accepted = instance != null && instance.runtime != null && !instance.runtime.finished()
                && instance.level == event.getLevel()
                && (instance.adapter.isStaged(entity.getUUID()) || TaczSimulationAdapter.identity(entity)
                    .map(id -> instance.runtime.accepts(id, entity.getUUID())).orElse(false));
        if (!accepted) { event.setCanceled(true); entity.discard(); }
        else if (entity instanceof net.minecraft.world.entity.Mob mob) TaczSimulationAdapter.configureMovement(mob);
    }
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        if (instance == null || instance.runtime == null || event.getEntity().level().isClientSide) return;
        TaczSimulationAdapter.identity(event.getEntity()).ifPresent(identity -> {
            if (instance.runtime.died(identity, event.getEntity().getUUID())) instance.checkpoint();
        });
    }
    @SubscribeEvent public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("projecty").requires(source -> source.hasPermission(2))
                .then(Commands.literal("simulation")
                    .then(Commands.literal("status").executes(context -> {
                        context.getSource().sendSuccess(() -> Component.literal(status()), false); return 1;
                    }))
                    .then(Commands.literal("validate").executes(context -> {
                        try {
                            var loaded = SimulationProfileLoader.load(context.getSource().getLevel());
                            context.getSource().sendSuccess(() -> Component.literal(loaded.message()
                                    + " Структура проверена; проходимость и видимость требуют проверки в мире."), false);
                            return loaded.profile().groups().isEmpty() ? 0 : 1;
                        } catch (Exception error) {
                            context.getSource().sendFailure(Component.literal("Симуляция: " + error.getMessage())); return 0;
                        }
                    }))
                    .then(Commands.literal("inspect").then(Commands.argument("group", StringArgumentType.word())
                        .executes(context -> {
                            String name = StringArgumentType.getString(context, "group");
                            if (instance == null || instance.runtime == null) return 0;
                            var group = instance.runtime.views().stream().filter(g -> g.name().equals(name)).findFirst();
                            if (group.isEmpty()) { context.getSource().sendFailure(Component.literal("Группа не найдена: " + name)); return 0; }
                            context.getSource().sendSuccess(() -> Component.literal(group.get().toString()), false); return 1;
                        })))));
    }
    private static String status() {
        if (instance == null || instance.runtime == null) return "Симуляция не активна.";
        var views = instance.runtime.views();
        return instance.message + " session=" + instance.runtime.session() + " finished=" + instance.runtime.finished()
                + " active=" + views.stream().filter(g -> g.presence() == Presence.ACTIVE).count()
                + " virtual=" + views.stream().filter(g -> g.presence() == Presence.VIRTUAL).count()
                + " NPC=" + instance.runtime.bindings().size() + " rollbacks=" + instance.runtime.failures()
                + " fights=" + instance.runtime.encounters().size() + " virtualBodies=" + instance.runtime.bodies().size()
                + " " + instance.runtime.reinforcementSummary()
                + " tickMs=" + instance.lastCostNanos / 1_000_000.0 + " maxMs=" + instance.maxCostNanos / 1_000_000.0
                + " error=" + instance.runtime.lastError() + " TACZ: обратная виртуализация включена.";
    }
}
