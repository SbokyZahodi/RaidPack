package com.example.examplemod.extraction;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.RaidSquadDirector;
import com.example.examplemod.decor.RaidCrateLoot;
import com.example.examplemod.infection.InfectionLevels;
import com.example.examplemod.infection.InfectionType;
import com.example.examplemod.infection.PlayerInfections;
import com.example.examplemod.simulation.api.RaidSimulationLifecycle;
import com.example.examplemod.inventory.LootSearchHistory;
import com.example.examplemod.inventory.ProjectYArmorStorage;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.inventory.ProjectYInventoryLayout;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.ProjectYNotifications;
import com.example.examplemod.network.RaidTransitionPacket;
import com.example.examplemod.network.SyncRaidHudPacket;
import com.example.examplemod.pda.ProjectYReputation;
import com.example.examplemod.pda.ProjectYQuestDirector;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.example.examplemod.pda.RaidSummary;
import com.example.examplemod.network.ShowRaidSummaryPacket;
import com.example.examplemod.region.ZoneAnnotationStore;
import com.example.examplemod.region.ZoneMarker;
import com.example.examplemod.region.ZonePoint;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkHooks;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small, server-authoritative extraction loop for the Agroprom prototype.
 *
 * <p>Core owns zone geometry. This class only references named regions and
 * points, then applies raid rules to them. It intentionally uses player
 * persistent data for the first playable slice; this keeps the state durable
 * across save/reload without coupling the prototype to the unfinished
 * inventory system.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AgropromRaid {
    public static final String RAID_ID = "agroprom_demo";
    public static final String SAFE_ZONE_ID = "safe_zone";
    public static final String ENTRY_POINT_ID = "raid_spawn_north";
    public static final String RAID_BOUNDARY_ID = "raid_boundary";

    private static final String KEY_ACTIVE = "project_y_raid_active";
    private static final String KEY_RAID_ID = "project_y_raid_id";
    private static final String KEY_DEADLINE = "project_y_raid_deadline";
    private static final String KEY_CHANNEL_END = "project_y_raid_channel_end";
    private static final String KEY_CHANNEL_EXIT = "project_y_raid_channel_exit";
    private static final String KEY_BASE_X = "project_y_raid_base_x";
    private static final String KEY_BASE_Y = "project_y_raid_base_y";
    private static final String KEY_BASE_Z = "project_y_raid_base_z";
    private static final String KEY_BASE_YAW = "project_y_raid_base_yaw";
    private static final String KEY_BASE_PITCH = "project_y_raid_base_pitch";
    private static final String KEY_BASE_DIMENSION = "project_y_raid_base_dimension";
    private static final String KEY_PENDING_RETURN = "project_y_raid_pending_return";
    private static final String KEY_RESULT = "project_y_raid_result";
    private static final String KEY_SUMMARY_REPUTATION = "project_y_raid_summary_reputation";
    private static final String KEY_SUMMARY_FAILED_TASKS = "project_y_raid_summary_failed_tasks";
    private static final String KEY_LAST_STATUS_TICK = "project_y_raid_last_status_tick";
    private static final String KEY_LAST_BOUNDARY_WARNING = "project_y_raid_last_boundary_warning";
    private static final String KEY_LOOT_CACHE = "project_y_loot_cache";

    private static final long RAID_DURATION_TICKS = 15L * 60L * 20L;
    private static final long EXTRACTION_CHANNEL_TICKS = 8L * 20L;
    private static final DustParticleOptions EXIT_SMOKE =
            new DustParticleOptions(new Vector3f(0.72F, 0.12F, 0.08F), 2.4F);
    private static final DustParticleOptions EXIT_OUTLINE =
            new DustParticleOptions(new Vector3f(0.95F, 0.59F, 0.20F), 0.8F);
    /**
     * Safety timeout for the client blackout confirmation: if the ack never
     * arrives (lag, reordered packets), the deploy proceeds anyway so the
     * player never gets stuck on a black screen.
     */
    private static final long FADE_ACK_TIMEOUT_TICKS = 100L;
    /**
     * Black hold after the teleport before the screen fades back in: gives
     * the client time to load the chunks around the entry point, so the
     * player never sees void or popping-in terrain. The client holds full
     * black on its own until the server sends the arrival signal.
     */
    private static final long ARRIVE_DELAY_TICKS = 60L;
    /** Translation keys for the arrival title card (client renders its own locale). */
    private static final String RAID_TITLE_KEY = "pda.examplemod.raid.agroprom.name";
    private static final String RAID_SUBTITLE_KEY = "pda.examplemod.raid.agroprom.subtitle";
    /** Players mid-deploy: fading out, teleported under black, or waiting for the reveal. */
    private static final Map<UUID, PendingDeploy> PENDING_DEPLOYS = new ConcurrentHashMap<>();
    private static final long INFECTION_TICK_INTERVAL = 20L;
    private static final int RADIATION_PER_INTERVAL = 1;
    private static final String KEY_ACTIVE_EXITS = "project_y_raid_active_exits";
    private static final int MAX_ACTIVE_EXITS = 2;
    private static final List<Exit> ALL_EXITS = List.of(
            new Exit("north", "exfil_north", "exfil_north_marker"),
            new Exit("west", "exfil_west", "exfil_west_marker"),
            new Exit("northwest", "exfil_northwest", "exfil_northwest_marker"),
            new Exit("east", "exfil_east", "exfil_east_marker"),
            new Exit("northeast", "exfil_northeast", "exfil_northeast_marker"),
            new Exit("central", "exfil_central", "exfil_central_marker"),
            new Exit("south", "exfil_south", "exfil_south_marker"));

    private AgropromRaid() {
    }

    public static StartResult start(ServerPlayer player) {
        if (isActive(player)) {
            return StartResult.failure("Вы уже находитесь в рейде.");
        }

        ServerLevel level = player.serverLevel();
        String dimensionId = dimensionId(level);
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        ZoneAnnotationStore annotations = ZoneAnnotationStore.get(level);

        ZoneRegion safeZone = regions.find(SAFE_ZONE_ID).orElse(null);
        if (safeZone == null) {
            return StartResult.failure("Не найдена сейв-зона '" + SAFE_ZONE_ID
                    + "'. Выполните /projecty zones import.");
        }
        if (!safeZone.contains(dimensionId, player.blockPosition())) {
            return StartResult.failure("Начать рейд можно только из сейв-зоны Агропрома.");
        }

        ZoneRegion raidBoundary = regions.find(RAID_BOUNDARY_ID).orElse(null);
        if (raidBoundary == null) {
            return StartResult.failure("Не найдена граница рейда '" + RAID_BOUNDARY_ID
                    + "'. Нарисуйте её контур в Zone Studio и выполните /projecty zones import.");
        }

        ZonePoint entry = annotations.findPoint(ENTRY_POINT_ID).orElse(null);
        if (entry == null) {
            return StartResult.failure("Не найдена точка входа '" + ENTRY_POINT_ID
                    + "'. Выполните /projecty zones import.");
        }
        if (!entry.dimensionId().equals(dimensionId)) {
            return StartResult.failure("Точка входа находится в другом измерении.");
        }
        if (!raidBoundary.containsHorizontal(dimensionId, entry.position())) {
            return StartResult.failure("Точка входа находится за пределами границы рейда.");
        }

        List<Exit> exitPool = availableExits(regions);
        if (exitPool.size() < MAX_ACTIVE_EXITS) {
            return StartResult.failure("Найдено только " + exitPool.size() + " из " + MAX_ACTIVE_EXITS
                    + " зон выхода. Выполните /projecty zones import.");
        }
        List<Exit> activeExits = selectRandomExits(exitPool);

        String simulationError = RaidSimulationLifecycle.prepare(player, RAID_ID, entry.position());
        if (!simulationError.isEmpty()) {
            return StartResult.failure(simulationError);
        }

        // Рейдовый лут: все декор-ящики внутри raid_boundary (кроме safe_zone)
        // перезаполняются случайным лутом. Ящики из выгруженных чанков
        // догенерируются при первом открытии (см. RaidCrateLoot.fillIfNeeded).
        RaidCrateLoot.fillOnRaidStart(level);

        CompoundTag data = player.getPersistentData();
        data.putBoolean(KEY_ACTIVE, true);
        data.putString(KEY_RAID_ID, RAID_ID);
        long fadeTimeoutTick = level.getGameTime() + FADE_ACK_TIMEOUT_TICKS;
        data.putLong(KEY_CHANNEL_END, 0L);
        data.putString(KEY_CHANNEL_EXIT, "");
        data.putString(KEY_ACTIVE_EXITS, exitIds(activeExits));
        data.putDouble(KEY_BASE_X, player.getX());
        data.putDouble(KEY_BASE_Y, player.getY());
        data.putDouble(KEY_BASE_Z, player.getZ());
        data.putFloat(KEY_BASE_YAW, player.getYRot());
        data.putFloat(KEY_BASE_PITCH, player.getXRot());
        data.putString(KEY_BASE_DIMENSION, dimensionId);
        data.remove(KEY_PENDING_RETURN);
        data.remove(KEY_RESULT);
        data.putLong(KEY_LAST_STATUS_TICK, -1L);
        data.putLong(KEY_LAST_BOUNDARY_WARNING, -1L);
        RaidDiscovery.begin(player, entry.position());

        // Cinematic entry: fade the client to full black first, teleport onto
        // the dark screen only once the client confirms full black, hold black
        // while chunks load, then fade back in with the map title.
        PENDING_DEPLOYS.put(player.getUUID(), new PendingDeploy(entry.position(), fadeTimeoutTick));
        ModNetworking.sendToPlayer(player, RaidTransitionPacket.fadeOut());
        return StartResult.success();
    }

    /**
     * Teleports a faded-out player into the raid and opens it for real. Runs
     * on the server tick once the client screen has gone fully black. The
     * reveal signal follows later, after the post-teleport hold.
     */
    private static void finishDeploy(ServerPlayer player, PendingDeploy pending) {
        teleportToPos(player, pending.entry);
        RaidSquadDirector.cleanupLegacyPatrolNpcs(player);
        ProjectYQuestDirector.onRaidStarted(player);
        pending.arrivedTick = player.serverLevel().getGameTime() + ARRIVE_DELAY_TICKS;
        player.getPersistentData().putLong(KEY_DEADLINE, pending.arrivedTick + RAID_DURATION_TICKS);
        syncHud(player);
    }

    /**
     * Client confirmed full black: safe moment to teleport. Called from the
     * {@code RaidFadeCompletePacket} handler on the server thread.
     */
    public static void onClientFadeComplete(ServerPlayer player) {
        PendingDeploy pending = PENDING_DEPLOYS.get(player.getUUID());
        if (pending == null || pending.teleported) {
            return;
        }
        pending.teleported = true;
        finishDeploy(player, pending);
    }

    /**
     * Lifts the black veil once the world around the entry point had time to
     * load: fades the client back in and shows the map title card.
     */
    private static void revealDeploy(ServerPlayer player) {
        syncHud(player);
        ModNetworking.sendToPlayer(player,
                RaidTransitionPacket.arrived(RAID_TITLE_KEY, RAID_SUBTITLE_KEY));
    }

    /**
     * Advances a player that is still deploying. Returns {@code true} while
     * any deploy phase is pending so the regular raid rules (boundary
     * pressure, exits, deadline) stay suspended until the reveal.
     */
    private static boolean handlePendingDeploy(ServerPlayer player) {
        PendingDeploy pending = PENDING_DEPLOYS.get(player.getUUID());
        if (pending == null) {
            return false;
        }
        long now = player.serverLevel().getGameTime();
        if (!pending.teleported) {
            if (now < pending.fadeAckDeadline) {
                return true;
            }
            // The client never confirmed full black (lag/reordered packets):
            // teleport anyway so the deploy cannot stall forever.
            pending.teleported = true;
            finishDeploy(player, pending);
            return true;
        }
        if (now < pending.arrivedTick) {
            return true;
        }
        PENDING_DEPLOYS.remove(player.getUUID());
        revealDeploy(player);
        return true;
    }

    public static boolean abort(ServerPlayer player, String reason) {
        if (!isActive(player)) {
            return false;
        }
        returnToBase(player, reason, ChatFormatting.YELLOW);
        return true;
    }

    public static boolean forceExtract(ServerPlayer player) {
        if (!isActive(player)) {
            return false;
        }
        completeExtraction(player);
        return true;
    }

    public static boolean isActive(Player player) {
        return player != null && player.getPersistentData().getBoolean(KEY_ACTIVE);
    }

    public static Status status(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (!data.getBoolean(KEY_ACTIVE)) {
            String result = data.getString(KEY_RESULT);
            return new Status(false, result.isBlank() ? "На базе" : result, 0L, "", 0L,
                    PlayerInfections.get(player).radiation());
        }
        long now = player.serverLevel().getGameTime();
        long remaining = Math.max(0L, data.getLong(KEY_DEADLINE) - now);
        String exit = data.getString(KEY_CHANNEL_EXIT);
        long channelRemaining = Math.max(0L, data.getLong(KEY_CHANNEL_END) - now);
        return new Status(true, "Рейд активен", remaining, exit, channelRemaining,
                PlayerInfections.get(player).radiation());
    }

    public static Validation validate(ServerLevel level) {
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        ZoneAnnotationStore annotations = ZoneAnnotationStore.get(level);
        List<String> missing = new ArrayList<>();
        if (regions.find(SAFE_ZONE_ID).isEmpty()) {
            missing.add("region:" + SAFE_ZONE_ID);
        }
        if (regions.find(RAID_BOUNDARY_ID).isEmpty()) {
            missing.add("region:" + RAID_BOUNDARY_ID);
        }
        if (annotations.findPoint(ENTRY_POINT_ID).isEmpty()) {
            missing.add("point:" + ENTRY_POINT_ID);
        }
        for (Exit exit : ALL_EXITS) {
            if (regions.find(exit.regionId()).isEmpty()) {
                missing.add("region:" + exit.regionId());
            }
        }
        if (availableExits(regions).size() < MAX_ACTIVE_EXITS) {
            missing.add("exits:need " + MAX_ACTIVE_EXITS);
        }
        return new Validation(missing);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) {
            return;
        }
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            tickPlayer(player);
        }
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND
                || event.getLevel().isClientSide
                || !(event.getEntity() instanceof ServerPlayer player)
                || !(event.getLevel().getBlockEntity(event.getPos()) instanceof ChestBlockEntity chest)
                || !isLootCache(chest)) {
            return;
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.CONSUME);
        if (!isActive(player)) {
            ProjectYNotifications.notify(player, "Контейнер доступен только во время рейда.");
            return;
        }
        openLootCache(player, chest);
    }

    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !isActive(player)) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        if (data.getLong(KEY_CHANNEL_END) > 0L) {
            cancelChannel(player, "Эвакуация прервана: получен урон.");
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && isActive(player)) {
            com.example.examplemod.pda.ProjectYOfferBoard.resetRefreshPrice(player);
            RaidDiscovery.finish(player);
            RaidSimulationLifecycle.finish(player);
            // Apply the penalty before PlayerEvent.Clone so the new player
            // entity receives the already-updated persistent reputation.
            player.getPersistentData().putIntArray(KEY_SUMMARY_REPUTATION, ProjectYReputation.snapshot(player));
            player.getPersistentData().putInt(KEY_SUMMARY_FAILED_TASKS,
                    ProjectYQuestDirector.snapshots(player).size());
            ProjectYReputation.applyFailedRaid(player, false);
            ProjectYQuestDirector.onRaidFailed(player, false);
            player.getPersistentData().putBoolean(KEY_PENDING_RETURN, true);
            player.getPersistentData().putString(KEY_RESULT,
                    "Вы погибли. Снаряжение рейда потеряно.");
        }
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (!(event.getOriginal() instanceof ServerPlayer original)
                || !(event.getEntity() instanceof ServerPlayer clone)) {
            return;
        }
        CompoundTag source = original.getPersistentData();
        CompoundTag target = clone.getPersistentData();
        for (String key : RAID_DATA_KEYS) {
            if (source.contains(key)) {
                target.put(key, source.get(key).copy());
            }
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        if (data.getBoolean(KEY_PENDING_RETURN)) {
            ProjectYQuestDirector.onRaidFailed(player, false);
            returnToBase(player, "Вы погибли. Снаряжение рейда потеряно.", ChatFormatting.RED);
        }
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && isActive(player)) {
            PENDING_DEPLOYS.remove(player.getUUID());
            RaidDiscovery.finish(player);
            RaidSimulationLifecycle.finish(player);
            player.getPersistentData().putBoolean(KEY_PENDING_RETURN, true);
            player.getPersistentData().putString(KEY_RESULT,
                    "Рейд прерван выходом из игры");
        }
    }

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        // An interrupted single-player session is terminated, including after a crash.
        if (isActive(player)) {
            RaidSimulationLifecycle.finish(player);
            data.putBoolean(KEY_PENDING_RETURN, true);
        }
        if (data.getBoolean(KEY_PENDING_RETURN)) {
            returnToBase(player, "Рейд прерван после выхода из игры.", ChatFormatting.YELLOW, true);
        } else {
            RaidDiscovery.finish(player);
            syncHud(player);
        }
    }

    private static void tickPlayer(ServerPlayer player) {
        if (handlePendingDeploy(player)) {
            return;
        }
        if (!isActive(player)) {
            return;
        }

        CompoundTag data = player.getPersistentData();
        long now = player.serverLevel().getGameTime();
        if (now % 20L == 0L) {
            RaidDiscovery.tick(player);
        }
        if (now % 10L == 0L) {
            spawnExitFlares(player, activeExits(player.getPersistentData()));
        }
        if (now >= data.getLong(KEY_DEADLINE)) {
            returnToBase(player, "Время рейда вышло. Добыча потеряна.", ChatFormatting.RED, true);
            return;
        }

        ZoneRegion raidBoundary = ZoneRegionStore.get(player.serverLevel()).find(RAID_BOUNDARY_ID).orElse(null);
        if (raidBoundary == null) {
            returnToBase(player, "Граница рейда больше не настроена. Рейд прерван.", ChatFormatting.RED, true);
            return;
        }
        if (!raidBoundary.containsHorizontal(dimensionId(player.serverLevel()), player.blockPosition())) {
            applyBoundaryPressure(player, data, now);
        } else {
            data.putLong(KEY_LAST_BOUNDARY_WARNING, -1L);
        }

        Exit currentExit = findCurrentExit(player, activeExits(data));
        String channelExit = data.getString(KEY_CHANNEL_EXIT);
        long channelEnd = data.getLong(KEY_CHANNEL_END);

        if (currentExit == null) {
            if (!channelExit.isBlank()) {
                cancelChannel(player, "Эвакуация прервана: вы покинули зону выхода.");
            }
        } else if (!currentExit.id().equals(channelExit)) {
            data.putString(KEY_CHANNEL_EXIT, currentExit.id());
            data.putLong(KEY_CHANNEL_END, now + EXTRACTION_CHANNEL_TICKS);
        } else if (channelEnd > 0L && now >= channelEnd) {
            completeExtraction(player);
            return;
        }

        long lastStatus = data.getLong(KEY_LAST_STATUS_TICK);
        if (lastStatus < 0L || now - lastStatus >= 20L) {
            data.putLong(KEY_LAST_STATUS_TICK, now);
            syncHud(player);
        }
    }

    private static void applyBoundaryPressure(ServerPlayer player, CompoundTag data, long now) {
        long lastWarning = data.getLong(KEY_LAST_BOUNDARY_WARNING);
        if (lastWarning < 0L || now - lastWarning >= 100L) {
            data.putLong(KEY_LAST_BOUNDARY_WARNING, now);
            ProjectYNotifications.notify(player,
                    "Вы покинули границу рейда. Вернитесь в зону или погибнете.");
        }
        if (now % INFECTION_TICK_INTERVAL == 0L) {
            PlayerInfections.add(player, InfectionType.RADIATION, RADIATION_PER_INTERVAL);
            player.hurt(player.damageSources().magic(), 4.0F);
        }
    }

    private static Exit findCurrentExit(ServerPlayer player, List<Exit> exits) {
        String dimensionId = dimensionId(player.serverLevel());
        ZoneRegionStore regions = ZoneRegionStore.get(player.serverLevel());
        for (Exit exit : exits) {
            Optional<ZoneRegion> region = regions.find(exit.regionId());
            if (region.isPresent() && region.get().contains(dimensionId, player.blockPosition())) {
                return exit;
            }
        }
        return null;
    }

    /** Personal raid signals: a low flare, red smoke and the authoritative box perimeter. */
    private static void spawnExitFlares(ServerPlayer player, List<Exit> exits) {
        ServerLevel level = player.serverLevel();
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        for (Exit exit : exits) {
            BlockPos marker = markerForExit(level, exit);
            ZoneRegion region = regions.find(exit.regionId()).orElse(null);
            if (marker == null || region == null
                    || !region.dimensionId().equals(dimensionId(level))
                    || !level.hasChunkAt(marker)) {
                continue;
            }

            double x = marker.getX() + 0.5D;
            double z = marker.getZ() + 0.5D;
            double dx = player.getX() - x;
            double dz = player.getZ() - z;
            double distanceSquared = dx * dx + dz * dz;
            if (distanceSquared > 48.0D * 48.0D) {
                continue;
            }
            double baseY = surfaceY(level, marker) + 0.12D;
            level.sendParticles(player, ParticleTypes.FLAME, true, x, baseY, z,
                    3, 0.08D, 0.06D, 0.08D, 0.002D);
            level.sendParticles(player, ParticleTypes.SMOKE, true, x, baseY + 0.3D, z,
                    2, 0.08D, 0.12D, 0.08D, 0.015D);
            for (int layer = 0; layer < 4; layer++) {
                double spread = 0.12D + layer * 0.07D;
                level.sendParticles(player, EXIT_SMOKE, true,
                        x, baseY + 0.5D + layer * 0.55D, z,
                        3, spread, 0.18D, spread, 0.012D);
            }
            if (distanceSquared <= 24.0D * 24.0D && region.shape() == ZoneRegion.Shape.BOX) {
                spawnExitOutline(player, region);
            }
        }
    }

    private static void spawnExitOutline(ServerPlayer player, ZoneRegion region) {
        // Block containment is inclusive: the far edge is max + 1, not max.
        double left = region.min().getX();
        double right = region.max().getX() + 1.0D;
        double north = region.min().getZ();
        double south = region.max().getZ() + 1.0D;
        for (int index = 0; index < 6; index++) {
            double fraction = index / 6.0D;
            spawnExitOutlinePoint(player, left + (right - left) * fraction, north);
            spawnExitOutlinePoint(player, right, north + (south - north) * fraction);
            spawnExitOutlinePoint(player, right - (right - left) * fraction, south);
            spawnExitOutlinePoint(player, left, south - (south - north) * fraction);
        }
    }

    private static void spawnExitOutlinePoint(ServerPlayer player, double x, double z) {
        ServerLevel level = player.serverLevel();
        BlockPos column = BlockPos.containing(x, 0.0D, z);
        if (!level.hasChunkAt(column)) {
            return;
        }
        // Follow the ground at each point instead of drawing through hills.
        double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                column.getX(), column.getZ()) + 0.12D;
        level.sendParticles(player, EXIT_OUTLINE, true, x, y, z,
                1, 0.015D, 0.01D, 0.015D, 0.0D);
    }

    private static boolean isLootCache(BlockEntity blockEntity) {
        return blockEntity != null
                && blockEntity.getPersistentData().getBoolean(KEY_LOOT_CACHE);
    }

    private static BlockPos markerForExit(ServerLevel level, Exit exit) {
        ZoneAnnotationStore annotations = ZoneAnnotationStore.get(level);
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        return annotations.findMarker(exit.markerId())
                .map(ZoneMarker::position)
                .orElseGet(() -> regions.find(exit.regionId())
                        .map(region -> new BlockPos(
                                (region.min().getX() + region.max().getX()) / 2,
                                region.min().getY(),
                                (region.min().getZ() + region.max().getZ()) / 2))
                        .orElse(null));
    }

    private static int surfaceY(ServerLevel level, BlockPos marker) {
        return Math.max(marker.getY(), level.getHeight(
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                marker.getX(), marker.getZ()));
    }

    private static void openLootCache(ServerPlayer player, ChestBlockEntity chest) {
        boolean alreadySearched = LootSearchHistory.checkAndMark(
                chest.getPersistentData(), player.getUUID());
        chest.setChanged();
        int roubles = ProjectYCurrency.getRoubles(player);
        var layout = ProjectYInventoryLayout.loadFor(player);
        var armor = ProjectYArmorStorage.loadFor(player);
        var weaponLoadout = ProjectYWeaponLoadout.loadFor(player);
        Component title = chest.getDisplayName();
        chest.startOpen(player);

        MenuProvider provider = new SimpleMenuProvider(
                (containerId, inventory, menuPlayer) -> ProjectYInventoryMenu.serverLoot(
                        containerId, inventory, roubles, layout, armor, weaponLoadout,
                        chest, chest.getBlockPos(), title, alreadySearched), title);
        NetworkHooks.openScreen(player, provider, buffer -> {
            buffer.writeVarInt(roubles);
            ProjectYInventoryLayout.write(layout, buffer);
            ProjectYArmorStorage.write(armor, buffer);
            ProjectYWeaponLoadout.write(weaponLoadout, buffer);
            buffer.writeBoolean(true);
            buffer.writeVarInt(chest.getContainerSize());
            buffer.writeBlockPos(chest.getBlockPos());
            buffer.writeComponent(title);
            buffer.writeBoolean(alreadySearched);
        });
    }

    private static List<Exit> availableExits(ZoneRegionStore regions) {
        List<Exit> available = new ArrayList<>();
        for (Exit exit : ALL_EXITS) {
            if (regions.find(exit.regionId()).isPresent()) {
                available.add(exit);
            }
        }
        return available;
    }

    /** Picks up to {@link #MAX_ACTIVE_EXITS} random exits for a single raid. */
    private static List<Exit> selectRandomExits(List<Exit> pool) {
        List<Exit> shuffled = new ArrayList<>(pool);
        java.util.Collections.shuffle(shuffled);
        int count = Math.min(MAX_ACTIVE_EXITS, shuffled.size());
        return new ArrayList<>(shuffled.subList(0, count));
    }

    private static String exitIds(List<Exit> exits) {
        StringBuilder ids = new StringBuilder();
        for (Exit exit : exits) {
            if (ids.length() > 0) {
                ids.append(',');
            }
            ids.append(exit.id());
        }
        return ids.toString();
    }

    private static List<Exit> activeExits(CompoundTag data) {
        String ids = data.getString(KEY_ACTIVE_EXITS);
        List<Exit> active = new ArrayList<>();
        for (String id : ids.split(",")) {
            for (Exit exit : ALL_EXITS) {
                if (exit.id().equals(id)) {
                    active.add(exit);
                    break;
                }
            }
        }
        // Fallback for raids started before per-raid exit selection existed.
        if (active.isEmpty()) {
            active.addAll(ALL_EXITS.subList(0, MAX_ACTIVE_EXITS));
        }
        return active;
    }

    private static void cancelChannel(ServerPlayer player, String message) {
        CompoundTag data = player.getPersistentData();
        data.putLong(KEY_CHANNEL_END, 0L);
        data.putString(KEY_CHANNEL_EXIT, "");
        ProjectYNotifications.notify(player, message);
    }

    private static void completeExtraction(ServerPlayer player) {
        returnToBase(player, "", ChatFormatting.GREEN, false, true);
    }

    private static void returnToBase(ServerPlayer player, String message, ChatFormatting color) {
        returnToBase(player, message, color, false, false);
    }

    private static void returnToBase(ServerPlayer player, String message,
                                     ChatFormatting color, boolean failed) {
        returnToBase(player, message, color, failed, false);
    }

    private static void returnToBase(ServerPlayer player, String message,
                                     ChatFormatting color, boolean failed,
                                     boolean successfulExtraction) {
        CompoundTag data = player.getPersistentData();
        if (!data.getBoolean(KEY_ACTIVE) && !data.getBoolean(KEY_PENDING_RETURN)) {
            return;
        }

        // A deploy interrupted before arrival never teleported: just lift the black veil.
        PendingDeploy interruptedDeploy = PENDING_DEPLOYS.remove(player.getUUID());
        boolean wasDeploying = interruptedDeploy != null;
        if (!wasDeploying || interruptedDeploy.teleported) {
            com.example.examplemod.pda.ProjectYOfferBoard.resetRefreshPrice(player);
        }
        boolean died = data.contains(KEY_SUMMARY_REPUTATION);
        int[] reputationBefore = died ? data.getIntArray(KEY_SUMMARY_REPUTATION)
                : ProjectYReputation.snapshot(player);
        int affectedTasks = died ? data.getInt(KEY_SUMMARY_FAILED_TASKS)
                : ProjectYQuestDirector.snapshots(player).size();

        RaidDiscovery.finish(player);
        RaidSimulationLifecycle.finish(player);
        // NPC loot backpacks must not survive the raid: they despawn with it,
        // while quest backpacks keep the lifecycle owned by the quest director.
        RaidSquadDirector.cleanupLootBackpacks(player);
        com.example.examplemod.ai.corpse.CorpseSpawnEvents.cleanupCorpses(player.getServer());

        if (failed) {
            ProjectYReputation.applyFailedRaid(player, false);
            ProjectYQuestDirector.onRaidFailed(player, false);
        }

        double x = data.getDouble(KEY_BASE_X);
        double y = data.getDouble(KEY_BASE_Y);
        double z = data.getDouble(KEY_BASE_Z);
        float yaw = data.getFloat(KEY_BASE_YAW);
        float pitch = data.getFloat(KEY_BASE_PITCH);
        MinecraftServer server = player.getServer();
        ServerLevel overworld = server == null ? null : server.getLevel(Level.OVERWORLD);
        if (overworld != null && player.serverLevel() != overworld) {
            player.teleportTo(overworld, x, y, z, yaw, pitch);
        } else {
            player.teleportTo(x, y, z);
            player.setYRot(yaw);
            player.setXRot(pitch);
        }
        player.setDeltaMovement(0.0, 0.0, 0.0);
        player.fallDistance = 0.0F;
        List<RaidSummary.Task> completedTasks = List.of();
        int questMoney = 0;
        int cashMoney = 0;
        if (successfulExtraction) {
            int moneyBefore = ProjectYCurrency.getRoubles(player);
            completedTasks = ProjectYQuestDirector.onRaidCompleted(player);
            questMoney = ProjectYCurrency.getRoubles(player) - moneyBefore;
            cashMoney = convertCash(player);
        }
        List<RaidSummary.Reputation> reputationChanges = new ArrayList<>();
        int[] reputationAfter = ProjectYReputation.snapshot(player);
        for (int index = 0; index < Math.min(reputationBefore.length, reputationAfter.length); index++) {
            int delta = reputationAfter[index] - reputationBefore[index];
            if (delta != 0) {
                reputationChanges.add(new RaidSummary.Reputation(ProjectYPdaCatalog.TRADERS.get(index).id(), delta));
            }
        }
        RaidSummary.Outcome outcome = successfulExtraction ? RaidSummary.Outcome.EXTRACTED
                : failed || died ? RaidSummary.Outcome.FAILED : RaidSummary.Outcome.ABORTED;
        int remainingTasks = outcome == RaidSummary.Outcome.FAILED ? affectedTasks
                : ProjectYQuestDirector.snapshots(player).size();
        RaidSummary summary = new RaidSummary(outcome, message, questMoney, cashMoney,
                remainingTasks, completedTasks, reputationChanges);
        data.putString(KEY_RESULT, message);
        clearRaidData(data);
        syncHud(player);
        ProjectYReputation.sync(player);
        if (wasDeploying) {
            ModNetworking.sendToPlayer(player, RaidTransitionPacket.cancel());
            ProjectYNotifications.notify(player, message);
        } else {
            ModNetworking.sendToPlayer(player, new ShowRaidSummaryPacket(summary));
        }
    }

    private static void clearRaidData(CompoundTag data) {
        for (String key : RAID_DATA_KEYS) {
            if (!KEY_RESULT.equals(key)) {
                data.remove(key);
            }
        }
    }

    /**
     * Наличные с NPC становятся деньгами только после успешной эвакуации:
     * внутри рейда это предмет, который нужно вынести. Гибель или провал
     * рейда теряет наличные вместе со снаряжением.
     */
    private static int convertCash(ServerPlayer player) {
        net.minecraft.world.item.Item cash = ExampleMod.CASH_ROUBLES.get();
        net.minecraft.world.entity.player.Inventory inventory = player.getInventory();
        long total = 0L;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            net.minecraft.world.item.ItemStack stack = inventory.getItem(slot);
            if (stack.getItem() != cash) {
                continue;
            }
            total += (long) com.example.examplemod.item.CashRoublesItem.getValue(stack) * stack.getCount();
            inventory.setItem(slot, net.minecraft.world.item.ItemStack.EMPTY);
        }
        int converted = (int) Math.min(Integer.MAX_VALUE, total);
        if (converted > 0) {
            int before = ProjectYCurrency.getRoubles(player);
            return ProjectYCurrency.addRoubles(player, converted) - before;
        }
        return 0;
    }

    private static void teleportToEntry(ServerPlayer player, ZonePoint entry) {
        teleportToPos(player, entry.position());
    }

    private static void teleportToPos(ServerPlayer player, BlockPos entryPos) {
        player.teleportTo(entryPos.getX() + 0.5D,
                entryPos.getY() + 1.0D,
                entryPos.getZ() + 0.5D);
        player.setDeltaMovement(0.0, 0.0, 0.0);
        player.fallDistance = 0.0F;
    }

    private static String dimensionId(ServerLevel level) {
        return level.dimension().location().toString();
    }

    private static long seconds(long ticks) {
        return Math.max(0L, (ticks + 19L) / 20L);
    }

    /** Pushes fresh raid/infection values to one player's HUD (e.g. after medical treatment). */
    public static void refreshHud(ServerPlayer player) {
        if (player != null) {
            syncHud(player);
        }
    }

    private static void syncHud(ServerPlayer player) {
        Status status = status(player);
        InfectionLevels infections = PlayerInfections.get(player);
        List<String> activeExitIds = status.active()
                ? activeExits(player.getPersistentData()).stream().map(Exit::regionId).toList()
                : List.of();
        ModNetworking.sendToPlayer(player, new SyncRaidHudPacket(
                status.active(),
                status.result(),
                safeInt(seconds(status.remainingTicks())),
                status.channelExit(),
                safeInt(seconds(status.channelRemainingTicks())),
                infections.bio(), infections.thermal(), infections.radiation(), infections.psi(),
                activeExitIds));
    }

    private static int safeInt(long value) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, value));
    }

    private static final List<String> RAID_DATA_KEYS = List.of(
            KEY_ACTIVE,
            KEY_RAID_ID,
            KEY_DEADLINE,
            KEY_CHANNEL_END,
            KEY_CHANNEL_EXIT,
            KEY_ACTIVE_EXITS,
            KEY_BASE_X,
            KEY_BASE_Y,
            KEY_BASE_Z,
            KEY_BASE_YAW,
            KEY_BASE_PITCH,
            KEY_BASE_DIMENSION,
            KEY_PENDING_RETURN,
            KEY_RESULT,
            KEY_SUMMARY_REPUTATION,
            KEY_SUMMARY_FAILED_TASKS,
            KEY_LAST_STATUS_TICK,
            KEY_LAST_BOUNDARY_WARNING);

    public record Exit(String id, String regionId, String markerId) {
        public String label() {
            return id;
        }
    }

    /**
     * Deploy state for one player: entry point, server tick after which the
     * deploy proceeds even without the client blackout ack, and (set once the
     * teleport happens) the server tick of the reveal.
     */
    private static final class PendingDeploy {
        private final BlockPos entry;
        private final long fadeAckDeadline;
        private volatile long arrivedTick;
        private volatile boolean teleported;

        private PendingDeploy(BlockPos entry, long fadeAckDeadline) {
            this.entry = entry;
            this.fadeAckDeadline = fadeAckDeadline;
        }
    }

    public record StartResult(boolean ok, String message) {
        public static StartResult success() {
            return new StartResult(true, "");
        }

        public static StartResult failure(String message) {
            return new StartResult(false, message);
        }
    }

    public record Validation(List<String> missing) {
        public boolean valid() {
            return missing.isEmpty();
        }
    }

    public record Status(boolean active, String result, long remainingTicks,
                         String channelExit, long channelRemainingTicks, int radiation) {
    }
}
