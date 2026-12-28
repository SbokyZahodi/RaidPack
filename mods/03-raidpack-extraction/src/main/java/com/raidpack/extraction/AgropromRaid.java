package com.raidpack.extraction;

import com.raidpack.ExampleMod;
import com.raidpack.ai.RaidSquadDirector;
import com.raidpack.ai.boss.BossDirector;
import com.raidpack.decor.RaidCrateLoot;
import com.raidpack.infection.InfectionLevels;
import com.raidpack.infection.PlayerInfections;
import com.raidpack.infection.InfectionTier;
import com.raidpack.infection.InfectionType;
import com.raidpack.simulation.api.RaidSimulationLifecycle;
import com.raidpack.inventory.LootContainerKind;
import com.raidpack.inventory.LootSearchHistory;
import com.raidpack.inventory.ProjectYArmorStorage;
import com.raidpack.inventory.ProjectYCurrency;
import com.raidpack.inventory.ProjectYInventoryLayout;
import com.raidpack.inventory.ProjectYInventoryMenu;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import com.raidpack.inventory.RaidLootTracker;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.ProjectYNotifications;
import com.raidpack.network.RaidTransitionPacket;
import com.raidpack.network.SyncRaidHudPacket;
import com.raidpack.pda.ProjectYRating;
import com.raidpack.pda.ProjectYQuestDirector;
import com.raidpack.pda.RaidSummary;
import com.raidpack.network.ShowNotificationPacket;
import com.raidpack.network.ShowRaidSummaryPacket;
import com.raidpack.region.ZoneAnnotationStore;
import com.raidpack.region.ZoneMarker;
import com.raidpack.region.ZonePoint;
import com.raidpack.region.ZoneRegion;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.world.RaidLocations;
import com.raidpack.world.RaidTier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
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
import net.minecraft.world.level.GameType;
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
    public static final String ENTRY_POINT_ID = com.raidpack.world.RaidSpawnSafety.ENTRY_POINT_ID;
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
    private static final String KEY_SUMMARY_RATING = "project_y_raid_summary_rating";
    private static final String KEY_SUMMARY_FAILED_TASKS = "project_y_raid_summary_failed_tasks";
    private static final String KEY_SUMMARY_COMPLETED_TASKS = "project_y_raid_summary_completed_tasks";
    private static final String KEY_SUMMARY_DEATH_CAUSE = "project_y_raid_summary_death_cause";
    private static final String KEY_LAST_STATUS_TICK = "project_y_raid_last_status_tick";
    private static final String KEY_OUTSIDE_BOUNDARY = "project_y_raid_outside_boundary";
    private static final String KEY_LOOT_CACHE = "project_y_loot_cache";

    private static final long RAID_DURATION_TICKS = 20L * 60L * 20L;
    private static final long EXTRACTION_CHANNEL_TICKS = 8L * 20L;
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
    /** Players mid-deploy: fading out, teleported under black, or waiting for the reveal. */
    private static final Map<UUID, PendingDeploy> PENDING_DEPLOYS = new ConcurrentHashMap<>();
    /**
     * Last position outside the closed safe zone for each raid participant:
     * the place a player is returned to when the base border is crossed.
     */
    private static final Map<UUID, FieldAnchor> FIELD_ANCHORS = new ConcurrentHashMap<>();
    /** Last tick the closed safe zone card was shown, so a held border does not spam it. */
    private static final Map<UUID, Long> SAFE_ZONE_NOTICE_TICKS = new ConcurrentHashMap<>();
    private static final long SAFE_ZONE_NOTICE_INTERVAL_TICKS = 100L;
    /** Radiation dose outside the raid boundary, in channel units per second. */
    private static final int BOUNDARY_RADIATION_PER_SECOND = 20;
    private static final String KEY_ACTIVE_EXITS = "project_y_raid_active_exits";
    private static final String KEY_EXITS_LOCKED = "project_y_raid_exits_locked";
    private static final String KEY_RAID_MODIFIER = "project_y_raid_modifier";
    private static final int MAX_ACTIVE_EXITS = 2;
    private static final int UNBOUNDED_EXIT_SPAN = 64;
    private static final int EXIT_SURFACE_BELOW = 1;
    private static final int EXIT_SURFACE_ABOVE = 14;

    private AgropromRaid() {
    }

    public static boolean canEditArtefactLoadout(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || isActive(player)
                || PENDING_DEPLOYS.containsKey(player.getUUID())
                || player.getPersistentData().getBoolean(KEY_PENDING_RETURN)
                || com.raidpack.hub.HubVisitData.active(player.getPersistentData())) return false;
        ServerLevel level = player.serverLevel();
        if (level != level.getServer().overworld()) return false;
        String dimension = dimensionId(level);
        return ZoneRegionStore.get(level).find(SAFE_ZONE_ID)
                .filter(safe -> safe.contains(dimension, player.blockPosition())).isPresent();
    }

    @SubscribeEvent
    public static void checkHubTravel(com.raidpack.hub.HubTravelCheckEvent event) {
        ServerPlayer player = event.player;
        ZoneRegion safe = ZoneRegionStore.get(player.serverLevel()).find(SAFE_ZONE_ID).orElse(null);
        // A visit may return even if its visitor stepped outside the yard. Raid state always wins.
        event.error = com.raidpack.hub.HubTravelRules.error(isActive(player),
                PENDING_DEPLOYS.containsKey(player.getUUID()), player.getPersistentData().getBoolean(KEY_PENDING_RETURN),
                com.raidpack.hub.HubVisitData.active(player.getPersistentData()),
                com.raidpack.hub.HubTravel.atHub(player),
                safe != null && safe.contains(dimensionId(player.serverLevel()), player.blockPosition()));
    }

    public static StartResult start(ServerPlayer player) {
        return start(player, RaidLocations.AGROPROM.id());
    }

    /**
     * Deploys into a random location of the selected tier. The client never
     * chooses the exact destination; the roll stays on the server.
     */
    public static StartResult startTier(ServerPlayer player, int tierNumber) {
        RaidTier tier = RaidTier.byNumber(tierNumber);
        if (tier == null) {
            return StartResult.failure(Component.translatable("raid.raidpack.start.unknown_tier"));
        }
        if (tier.locations().isEmpty()) {
            return StartResult.failure(Component.translatable("raid.raidpack.start.no_locations_for_tier"));
        }
        boolean requireTier2Pass = tier.number() == 2 && !player.isCreative();
        if (requireTier2Pass) {
            if (!com.raidpack.hideout.HideoutService.isTier2Unlocked(player)) {
                return StartResult.failure(Component.translatable("raid.raidpack.start.tier2_locked"));
            }
            if (com.raidpack.hideout.HideoutService.countTier2Passes(player) <= 0) {
                return StartResult.failure(Component.translatable("raid.raidpack.start.tier2_pass_required"));
            }
        }
        List<RaidLocations.Location> destinations = tier.locations();
        RaidLocations.Location destination = destinations.get(
                java.util.concurrent.ThreadLocalRandom.current().nextInt(destinations.size()));
        return start(player, destination.id(), requireTier2Pass);
    }

    public static RaidLocations.Location location(net.minecraft.world.entity.player.Player player) {
        return RaidLocations.saved(player.getPersistentData().getString(KEY_RAID_ID));
    }

    private static List<Exit> exits(RaidLocations.Location location) {
        return location.exits().stream().map(direction -> new Exit(direction,
                location.exitRegion(direction), location.exitRegion(direction) + "_marker")).toList();
    }

    public static StartResult start(ServerPlayer player, String locationId) {
        return start(player, locationId, false);
    }

    private static StartResult start(ServerPlayer player, String locationId, boolean consumeTier2Pass) {
        RaidLocations.Location location = RaidLocations.find(locationId).orElse(null);
        if (location == null) {
            return StartResult.failure(Component.translatable("raid.raidpack.start.unknown_location"));
        }
        if (isActive(player)) {
            return StartResult.failure(Component.translatable("raid.raidpack.start.already_in_raid"));
        }

        ServerLevel level = player.serverLevel();
        String dimensionId = dimensionId(level);
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        ZoneAnnotationStore annotations = ZoneAnnotationStore.get(level);

        ZoneRegion safeZone = regions.find(SAFE_ZONE_ID).orElse(null);
        if (safeZone == null) {
            return StartResult.failure(Component.translatable("raid.raidpack.start.missing_safe_zone", SAFE_ZONE_ID));
        }
        if (!safeZone.contains(dimensionId, player.blockPosition())) {
            return StartResult.failure(Component.translatable("raid.raidpack.start.must_be_in_agroprom_safe_zone"));
        }

        ZoneRegion raidBoundary = regions.find(location.boundaryId()).orElse(null);
        if (raidBoundary == null) {
            return StartResult.failure(Component.translatable(
                    "raid.raidpack.start.missing_boundary", location.boundaryId()));
        }

        ZonePoint entry = deployEntry(annotations, raidBoundary, safeZone, dimensionId, location);
        if (entry == null) {
            return StartResult.failure(Component.translatable(
                    "raid.raidpack.start.missing_entries", String.join(", ", location.entries())));
        }

        List<Exit> exitPool = availableExits(regions, location);
        if (exitPool.size() < MAX_ACTIVE_EXITS) {
            return StartResult.failure(Component.translatable(
                    "raid.raidpack.start.missing_exits", exitPool.size(), MAX_ACTIVE_EXITS));
        }
        boolean exitsUnlocked = RaidExitGate.isOpen(location.id(), 0,
                ProjectYQuestDirector.tasksDisabled(player));
        List<Exit> selectedExits = selectRandomExits(exitPool);

        com.raidpack.world.RaidModifier modifier =
                com.raidpack.world.ActiveRaidState.consumeOverrideOrRoll(level.random::nextInt);
        com.raidpack.world.ActiveRaidState.begin(location.id(), modifier);

        Component simulationError = RaidSimulationLifecycle.prepare(player, location.raidType(), entry.position());
        if (!simulationError.getString().isBlank()) {
            com.raidpack.world.ActiveRaidState.clear();
            return StartResult.failure(simulationError);
        }

        if (consumeTier2Pass && !com.raidpack.hideout.HideoutService.consumeTier2Pass(player)) {
            com.raidpack.world.ActiveRaidState.clear();
            return StartResult.failure(Component.translatable("raid.raidpack.start.tier2_pass_required"));
        }

        // Спецхранилище «Гранита» и новые запертые двери снова запечатываются к новому рейду
        // (и при необходимости восстанавливают дверь и сейф до раздачи лута).
        com.raidpack.content.structures.GranitVaultDoorBlock.reseal(level);
        com.raidpack.content.structures.SecurityVaultDoorBlock.resealAll(level);
        // Рейдовый лут: все декор-ящики внутри raid_boundary (кроме safe_zone)
        // перезаполняются случайным лутом. Ящики из выгруженных чанков
        // догенерируются при первом открытии (см. RaidCrateLoot.fillIfNeeded).
        RaidCrateLoot.fillOnRaidStart(level, location.boundaryId());
        // A fresh raid starts a fresh closed-base tracking state.
        forgetFieldTracking(player.getUUID());

        CompoundTag data = player.getPersistentData();
        data.putBoolean(KEY_ACTIVE, true);
        data.putString(KEY_RAID_ID, location.raidType());
        data.putString(KEY_RAID_MODIFIER, modifier.id());
        long fadeTimeoutTick = level.getGameTime() + FADE_ACK_TIMEOUT_TICKS;
        data.putLong(KEY_CHANNEL_END, 0L);
        data.putString(KEY_CHANNEL_EXIT, "");
        data.putString(KEY_ACTIVE_EXITS, exitIds(selectedExits));
        data.putBoolean(KEY_EXITS_LOCKED, !exitsUnlocked);
        data.putDouble(KEY_BASE_X, player.getX());
        data.putDouble(KEY_BASE_Y, player.getY());
        data.putDouble(KEY_BASE_Z, player.getZ());
        data.putFloat(KEY_BASE_YAW, player.getYRot());
        data.putFloat(KEY_BASE_PITCH, player.getXRot());
        data.putString(KEY_BASE_DIMENSION, dimensionId);
        data.remove(KEY_PENDING_RETURN);
        data.remove(KEY_RESULT);
        data.putLong(KEY_LAST_STATUS_TICK, -1L);
        data.putBoolean(KEY_OUTSIDE_BOUNDARY, false);
        RaidDiscovery.begin(player, entry.position());
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                new com.raidpack.hideout.api.HideoutRaidEvent(player, true, entry.position()));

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
        // The raid is played in adventure mode: no block breaking or placing in
        // the field. The switch is silent on purpose, without the chat line the
        // vanilla gamemode command would print.
        setGameModeSilently(player, GameType.ADVENTURE);
        RaidLocations.Location loc = location(player);
        int locationTier = com.raidpack.world.RaidTier.ratingTier(loc.id());
        if (!hasOtherActivePlayerInBoundary(player, loc.boundaryId())) {
            com.raidpack.anomalies.AnomalyZoneSpawner.regenerateRaid(
                    player.serverLevel(), loc.boundaryId(), loc.id(), currentModifier(player));
            com.raidpack.anomalies.roaming.RoamingAnomalySpawner.regenerateRaid(
                    player.serverLevel(), loc.boundaryId(),
                    currentModifier(player).isAnomalySurge());
        } else {
            com.raidpack.anomalies.AnomalyZoneSpawner.sendTo(player);
            com.raidpack.anomalies.roaming.RoamingAnomalyManager.sendToPlayer(player);
        }
        RaidSquadDirector.cleanupLegacyPatrolNpcs(player);
        ProjectYQuestDirector.onRaidStarted(player);
        com.raidpack.ai.events.RaidEventDirector.onRaidStarted(player);
        BossDirector.onRaidStarted(player);
        com.raidpack.ai.mutant.UndergroundMutantDirector.onRaidStarted(player);
        com.raidpack.blowout.ArchAnomalyArtefacts.onRaidStarted(
                player.serverLevel(), loc.boundaryId(), locationTier, currentModifier(player));
        com.raidpack.blowout.BlowoutAftermath.onRaidStarted(
                player.serverLevel(), loc.boundaryId());
        // Everything picked up from now on belongs to this raid: a raid that is
        // lost takes its loot away again.
        RaidLootTracker.begin(player);
        com.raidpack.pda.RatingData.beginRaid(player.getPersistentData());
        com.raidpack.achievement.ProjectYAchievements.onRaidStarted(player);
        pending.arrivedTick = player.serverLevel().getGameTime() + ARRIVE_DELAY_TICKS;
        player.getPersistentData().putLong(KEY_DEADLINE, pending.arrivedTick + RAID_DURATION_TICKS);
        syncHud(player);
    }

    /**
     * Client confirmed full black: safe moment to teleport. Called from the
     * {@code RaidFadeCompletePacket} handler on the server thread.
     */
    public static void onClientFadeComplete(ServerPlayer player) {
        if (com.raidpack.extraction.granit.GranitDungeonInstance.onClientFadeComplete(player)) {
            return;
        }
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
        com.raidpack.world.RaidModifier modifier = currentModifier(player);
        ModNetworking.sendToPlayer(player,
                RaidTransitionPacket.arrived(location(player).titleKey(), location(player).subtitleKey(),
                        modifier.id()));
    }

    public static com.raidpack.world.RaidModifier currentModifier(Player player) {
        if (player == null || !isActive(player)) {
            return com.raidpack.world.RaidModifier.NONE;
        }
        return com.raidpack.world.RaidModifier.fromId(
                player.getPersistentData().getString(KEY_RAID_MODIFIER));
    }

    private static boolean hasOtherActivePlayerInBoundary(ServerPlayer self, String boundaryId) {
        if (self == null || boundaryId == null || boundaryId.isBlank()) {
            return false;
        }
        for (ServerPlayer other : self.serverLevel().players()) {
            if (other == self || other.isSpectator() || !isActive(other)) {
                continue;
            }
            if (boundaryId.equals(location(other).boundaryId())) {
                return true;
            }
        }
        return false;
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

    public static boolean abort(ServerPlayer player, Component reason) {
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
        if (com.raidpack.extraction.granit.GranitDungeonInstance.isInDungeon(player)) {
            return new Status(true, Component.translatable("pda.raidpack.raid.granit.name"),
                    com.raidpack.extraction.granit.GranitDungeonInstance.remainingTicks(player),
                    "", 0L, PlayerInfections.get(player).radiation());
        }
        CompoundTag data = player.getPersistentData();
        if (!data.getBoolean(KEY_ACTIVE)) {
            String result = data.getString(KEY_RESULT);
            Component resultComponent = result.isBlank()
                    ? Component.translatable("raid.raidpack.status.at_base")
                    : RaidSummary.decodeStoredReason(result);
            return new Status(false, resultComponent, 0L, "", 0L,
                    PlayerInfections.get(player).radiation());
        }
        long now = player.serverLevel().getGameTime();
        long remaining = Math.max(0L, data.getLong(KEY_DEADLINE) - now);
        String exit = data.getString(KEY_CHANNEL_EXIT);
        long channelRemaining = Math.max(0L, data.getLong(KEY_CHANNEL_END) - now);
        return new Status(true, Component.translatable("raid.raidpack.status.active"), remaining, exit, channelRemaining,
                PlayerInfections.get(player).radiation());
    }

    public static Validation validate(ServerLevel level) {
        List<String> missing = new ArrayList<>();
        for (RaidLocations.Location location : RaidLocations.ALL) {
            missing.addAll(validate(level, location).missing());
        }
        return new Validation(missing);
    }

    private static Validation validate(ServerLevel level, RaidLocations.Location location) {
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        ZoneAnnotationStore annotations = ZoneAnnotationStore.get(level);
        List<String> missing = new ArrayList<>();
        if (regions.find(SAFE_ZONE_ID).isEmpty()) {
            missing.add("region:" + SAFE_ZONE_ID);
        }
        if (regions.find(location.boundaryId()).isEmpty()) {
            missing.add("region:" + location.boundaryId());
        }
        // Any one deploy entry is enough; missing alternate entries are not an error.
        boolean anyEntry = location.entries().stream()
                .anyMatch(id -> annotations.findPoint(id).isPresent());
        if (!anyEntry) {
            missing.add("point:" + location.entries().get(0));
        }
        for (Exit exit : exits(location)) {
            if (regions.find(exit.regionId()).isEmpty()) {
                missing.add("region:" + exit.regionId());
            }
        }
        if (availableExits(regions, location).size() < MAX_ACTIVE_EXITS) {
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
            ProjectYNotifications.notify(player, Component.translatable("raid.raidpack.cache_requires_raid"));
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
            cancelChannel(player, Component.translatable("raid.raidpack.extraction_interrupted_hurt"));
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        // Always clear Granit dungeon state on death (even if entered via /raidpack granit enter
        // outside an active raid) BEFORE PlayerEvent.Clone copies persistent keys to the respawned player.
        if (com.raidpack.extraction.granit.GranitDungeonInstance.isInDungeon(player)
                || com.raidpack.extraction.granit.GranitDungeonInstance.isTransitioning(player)) {
            com.raidpack.extraction.granit.GranitDungeonInstance.clearForPlayer(player);
        }
        if (isActive(player)) {
            com.raidpack.pda.ProjectYOfferBoard.resetRefreshPrice(player);
            RaidDiscovery.finish(player);
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                    new com.raidpack.hideout.api.HideoutRaidEvent(player, false, BlockPos.ZERO));
            RaidSimulationLifecycle.finish(player);
            // Discard any rating gained during the failed raid before applying
            // the assignment penalty and before PlayerEvent.Clone copies state.
            ProjectYRating.forfeitRaidGain(player);
            player.getPersistentData().putInt(KEY_SUMMARY_RATING, ProjectYRating.get(player));
            player.getPersistentData().putInt(KEY_SUMMARY_FAILED_TASKS,
                    ProjectYQuestDirector.currentRaidTaskCount(player));
            player.getPersistentData().putString(KEY_SUMMARY_DEATH_CAUSE,
                    RaidSummary.encodeReason(com.raidpack.combat.PlayerDeathEvents.summaryDeathCause(
                            event.getSource(), player)));
            var completed = ProjectYQuestDirector.onRaidFailed(player, false);
            ProjectYRating.forfeitRaidGain(player);
            player.getPersistentData().put(KEY_SUMMARY_COMPLETED_TASKS, saveCompletedAssignments(completed));
            // The haul of a dead raid is lost as well. The death drops clear
            // the gear anyway; this keeps a keep-inventory world honest.
            RaidLootTracker.purge(player);
            player.getPersistentData().putBoolean(KEY_PENDING_RETURN, true);
            player.getPersistentData().putString(KEY_RESULT, RaidSummary.encodeReason(
                    Component.translatable("raid.raidpack.result.died")));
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
            returnToBase(player, Component.translatable("raid.raidpack.result.died"), ChatFormatting.RED);
        }
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (com.raidpack.extraction.granit.GranitDungeonInstance.isInDungeon(player)
                || com.raidpack.extraction.granit.GranitDungeonInstance.isTransitioning(player)) {
            com.raidpack.extraction.granit.GranitDungeonInstance.clearForPlayer(player);
        }
        if (isActive(player)) {
            PendingDeploy pending = PENDING_DEPLOYS.remove(player.getUUID());
            forgetFieldTracking(player.getUUID());
            RaidDiscovery.finish(player);
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                    new com.raidpack.hideout.api.HideoutRaidEvent(player, false, BlockPos.ZERO));
            RaidSimulationLifecycle.finish(player);
            CompoundTag data = player.getPersistentData();
            if (pending != null && !pending.teleported) {
                // Disconnected on the blackout before ever leaving the base: cancel cleanly.
                clearRaidData(data);
                com.raidpack.world.ActiveRaidState.clear();
                return;
            }
            data.putBoolean(KEY_PENDING_RETURN, true);
            data.putString(KEY_RESULT, RaidSummary.encodeReason(
                    Component.translatable("raid.raidpack.result.aborted_disconnect")));
        }
    }

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        forgetFieldTracking(player.getUUID());
        CompoundTag data = player.getPersistentData();
        // An interrupted single-player session is terminated, including after a crash.
        if (isActive(player)) {
            RaidSimulationLifecycle.finish(player);
            data.putBoolean(KEY_PENDING_RETURN, true);
        }
        if (data.getBoolean(KEY_PENDING_RETURN)) {
            returnToBase(player, Component.translatable("raid.raidpack.result.aborted_disconnect"), ChatFormatting.YELLOW, true);
        } else {
            // Crash/restart recovery when the player entered Granit outside an active raid
            // (/raidpack granit enter): never leave them inside an empty dead dungeon with activeRun == null.
            if (com.raidpack.extraction.granit.GranitDungeonInstance.isInDungeon(player)) {
                com.raidpack.extraction.granit.GranitDungeonInstance.clearForPlayer(player);
                var dst = com.raidpack.extraction.granit.GranitDungeonLayout.AGROPROM_RETURN_ANCHOR;
                player.teleportTo(player.serverLevel(), dst.x(), dst.y(), dst.z(), dst.yaw(), 0.0F);
                player.setDeltaMovement(0.0D, 0.0D, 0.0D);
                player.fallDistance = 0.0F;
            }
            // A session that ended outside a raid must never keep adventure mode.
            if (player.gameMode.getGameModeForPlayer() == GameType.ADVENTURE) {
                setGameModeSilently(player, GameType.SURVIVAL);
            }
            RaidDiscovery.finish(player);
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                    new com.raidpack.hideout.api.HideoutRaidEvent(player, false, BlockPos.ZERO));
            syncHud(player);
        }
    }

    private static void tickPlayer(ServerPlayer player) {
        if (com.raidpack.extraction.granit.GranitDungeonInstance.handlePendingTransition(player)) {
            return;
        }
        if (handlePendingDeploy(player)) {
            return;
        }
        long now = player.serverLevel().getGameTime();
        if (com.raidpack.extraction.granit.GranitDungeonInstance.isInDungeon(player)) {
            CompoundTag data = player.getPersistentData();
            data.putBoolean(KEY_OUTSIDE_BOUNDARY, false);
            if (com.raidpack.extraction.granit.GranitDungeonInstance.remainingTicks(player) <= 0L) {
                if (isActive(player)) {
                    com.raidpack.extraction.granit.GranitDungeonInstance.clearForPlayer(player);
                    returnToBase(player, Component.translatable("raid.raidpack.granit.timeout"), ChatFormatting.RED, true);
                } else {
                    com.raidpack.extraction.granit.GranitDungeonInstance.tryBeginExit(
                            player.serverLevel(), player.blockPosition(), player);
                }
                return;
            }
            long lastStatus = data.getLong(KEY_LAST_STATUS_TICK);
            if (lastStatus < 0L || now - lastStatus >= 20L) {
                data.putLong(KEY_LAST_STATUS_TICK, now);
                syncHud(player);
            }
            return;
        }
        if (!isActive(player)) {
            if (now % 20L == 0L) {
                restoreBaseGameMode(player);
            }
            return;
        }

        // The base stays closed for the whole raid: only a finished extraction
        // may bring a participant back into the safe zone.
        keepOutOfSafeZone(player, now);

        CompoundTag data = player.getPersistentData();
        if (hasLockedExits(data) && selectedExits(data).isEmpty()
                && ensureLockedExitSelection(player, data)) {
            syncHud(player);
        }
        if (maybeOpenExitGate(player, data)) {
            syncHud(player);
            data.putLong(KEY_LAST_STATUS_TICK, now);
            ProjectYNotifications.radio(player,
                    Component.translatable("g1.extraction.customer"),
                    Component.translatable("g1.extraction.customer_unlocked"));
        }
        if (now % 20L == 0L) {
            RaidDiscovery.tick(player);
        }
        if (now % 10L == 0L) {
            spawnExitFlares(player, activeExits(data));
        }
        if (now >= data.getLong(KEY_DEADLINE)) {
            returnToBase(player, Component.translatable("raid.raidpack.result.timeout"), ChatFormatting.RED, true);
            return;
        }

        ZoneRegion raidBoundary = ZoneRegionStore.get(player.serverLevel()).find(location(player).boundaryId()).orElse(null);
        if (raidBoundary == null) {
            returnToBase(player, Component.translatable("raid.raidpack.result.boundary_missing"), ChatFormatting.RED, false);
            return;
        }
        boolean outsideBoundary = !raidBoundary.containsHorizontal(
                dimensionId(player.serverLevel()), player.blockPosition());
        boolean boundaryChanged = outsideBoundary != data.getBoolean(KEY_OUTSIDE_BOUNDARY);
        data.putBoolean(KEY_OUTSIDE_BOUNDARY, outsideBoundary);
        if (outsideBoundary) {
            applyBoundaryPressure(player);
        }

        Exit currentExit = findCurrentExit(player, activeExits(data));
        String channelExit = data.getString(KEY_CHANNEL_EXIT);
        long channelEnd = data.getLong(KEY_CHANNEL_END);

        boolean channelChanged = false;
        if (currentExit == null) {
            if (!channelExit.isBlank()) {
                cancelChannel(player);
                channelChanged = true;
            }
        } else if (!currentExit.id().equals(channelExit)) {
            data.putString(KEY_CHANNEL_EXIT, currentExit.id());
            data.putLong(KEY_CHANNEL_END, now + EXTRACTION_CHANNEL_TICKS);
            channelChanged = true;
        } else if (channelEnd > 0L && now >= channelEnd) {
            completeExtraction(player);
            return;
        }

        long lastStatus = data.getLong(KEY_LAST_STATUS_TICK);
        if (boundaryChanged || channelChanged || lastStatus < 0L || now - lastStatus >= 20L) {
            data.putLong(KEY_LAST_STATUS_TICK, now);
            syncHud(player);
        }
    }

    /** Adds radiation each server tick outside the boundary, without a direct health strike. */
    private static void applyBoundaryPressure(ServerPlayer player) {
        PlayerInfections.addPerSecond(player, InfectionType.RADIATION,
                BOUNDARY_RADIATION_PER_SECOND, InfectionTier.DEFAULT);
    }

    /**
     * Keeps the base closed for a raid participant. The server tick runs after
     * movement packets are applied, so the check also catches ender pearls and
     * other teleports, not just walking across the border. A player caught
     * inside is returned to the last position in the field; the safe zone
     * itself is only reachable through the extraction channel.
     */
    private static void keepOutOfSafeZone(ServerPlayer player, long now) {
        ServerLevel level = player.serverLevel();
        String dimensionId = dimensionId(level);
        ZoneRegion safeZone = ZoneRegionStore.get(level).find(SAFE_ZONE_ID).orElse(null);
        BlockPos feet = player.blockPosition();
        if (safeZone == null || !RaidSafeZoneGuard.closedAt(safeZone, dimensionId, feet)) {
            FIELD_ANCHORS.put(player.getUUID(), new FieldAnchor(dimensionId,
                    player.getX(), player.getY(), player.getZ()));
            return;
        }

        FieldAnchor anchor = FIELD_ANCHORS.get(player.getUUID());
        if (anchor != null && anchor.dimensionId().equals(dimensionId)) {
            player.teleportTo(anchor.x(), anchor.y(), anchor.z());
        } else {
            BlockPos outside = RaidSafeZoneGuard.nearestOutside(safeZone, dimensionId, feet);
            player.teleportTo(outside.getX() + 0.5D, outside.getY(), outside.getZ() + 0.5D);
        }
        player.setDeltaMovement(0.0D, 0.0D, 0.0D);
        player.fallDistance = 0.0F;

        Long lastNotice = SAFE_ZONE_NOTICE_TICKS.get(player.getUUID());
        if (lastNotice == null || now - lastNotice >= SAFE_ZONE_NOTICE_INTERVAL_TICKS) {
            SAFE_ZONE_NOTICE_TICKS.put(player.getUUID(), now);
            ProjectYNotifications.notify(player, Component.translatable("raid.raidpack.safe_zone_closed_during_raid"));
        }
    }

    private static void forgetFieldTracking(UUID playerId) {
        FIELD_ANCHORS.remove(playerId);
        SAFE_ZONE_NOTICE_TICKS.remove(playerId);
    }

    /**
     * Adventure mode belongs to raids only: a player standing in the base or
     * hideout while not raiding must play in survival. The check is limited to
     * the safe zone so creative and spectator play elsewhere stay untouched.
     */
    private static void restoreBaseGameMode(ServerPlayer player) {
        if (player.gameMode.getGameModeForPlayer() != GameType.ADVENTURE) {
            return;
        }
        ServerLevel level = player.serverLevel();
        ZoneRegion safeZone = ZoneRegionStore.get(level).find(SAFE_ZONE_ID).orElse(null);
        if (safeZone != null && safeZone.contains(dimensionId(level), player.blockPosition())) {
            setGameModeSilently(player, GameType.SURVIVAL);
        }
    }

    /**
     * Switches the player's game mode directly, without the command feedback
     * that would print a mode-change line into the chat. Only the packet that
     * tells the client its local mode is sent.
     */
    private static void setGameModeSilently(ServerPlayer player, GameType gameType) {
        if (player.gameMode.getGameModeForPlayer() == gameType || player.isSpectator()) {
            return;
        }
        player.setGameMode(gameType);
    }

    private static Exit findCurrentExit(ServerPlayer player, List<Exit> exits) {
        ServerLevel level = player.serverLevel();
        String dimensionId = dimensionId(level);
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        BlockPos position = player.blockPosition();
        for (Exit exit : exits) {
            Optional<ZoneRegion> region = regions.find(exit.regionId());
            if (region.isPresent() && isInsideExitRegion(region.get(), dimensionId, position,
                    exitAnchorY(level, exit, region.get()))) {
                return exit;
            }
        }
        return null;
    }

    /**
     * Checks extraction zone containment with a vertical safety band for legacy
     * full-height boxes ({@code sizeY > 64}) so subterranean tunnels/labs under
     * an exit never trigger extraction even before {@code /raidpack zones sync}.
     */
    static boolean isInsideExitRegion(ZoneRegion region, String dimensionId, BlockPos position, int anchorY) {
        if (region == null || !region.contains(dimensionId, position)) {
            return false;
        }
        if (region.sizeY() <= UNBOUNDED_EXIT_SPAN) {
            return true;
        }
        int y = position.getY();
        return y >= anchorY - EXIT_SURFACE_BELOW && y <= anchorY + EXIT_SURFACE_ABOVE;
    }

    private static int exitAnchorY(ServerLevel level, Exit exit, ZoneRegion region) {
        if (region.sizeY() <= UNBOUNDED_EXIT_SPAN) {
            return region.min().getY();
        }
        BlockPos marker = markerForExit(level, exit);
        if (marker == null) {
            return region.min().getY();
        }
        return level.hasChunkAt(marker) ? surfaceY(level, marker) : marker.getY();
    }

    /** Personal raid signals: a flare stick, red smoke and the authoritative box perimeter. */
    private static void spawnExitFlares(ServerPlayer player, List<Exit> exits) {
        ServerLevel level = player.serverLevel();
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        List<BlockPos> lights = new ArrayList<>();
        List<BlockPos> sticks = new ArrayList<>();
        for (Exit exit : exits) {
            BlockPos marker = markerForExit(level, exit);
            ZoneRegion region = regions.find(exit.regionId()).orElse(null);
            if (marker == null || region == null
                    || !region.dimensionId().equals(dimensionId(level))) {
                continue;
            }

            double x = marker.getX() + 0.5D;
            double z = marker.getZ() + 0.5D;
            double dx = player.getX() - x;
            double dz = player.getZ() - z;
            double distanceSquared = dx * dx + dz * dz;
            // Signal within approach range so the plume reads as a nearby landmark without
            // cutting across the whole map through fog.
            if (distanceSquared > 144.0D * 144.0D) {
                continue;
            }

            if (!level.hasChunkAt(marker)) {
                continue;
            }
            int y = surfaceY(level, marker);

            // The client draws the Zcraft signal stick and the procedural red smoke plume
            // in loaded chunks without touching the shaderpack depth buffer.
            BlockPos stick = new BlockPos(marker.getX(), y, marker.getZ());
            if (!level.isOutsideBuildHeight(stick)) {
                sticks.add(stick);
            }

            double baseY = y + 0.12D;
            // Put the light just above the stick, stepping over tall grass without replacing it.
            BlockPos lightBase = BlockPos.containing(x, baseY + 1.0D, z);
            for (int height = 0; height < 3; height++) {
                BlockPos source = lightBase.above(height);
                if (level.isOutsideBuildHeight(source)) break;
                if (level.getBlockState(source).isAir()) {
                    lights.add(source);
                    break;
                }
            }
            if (distanceSquared <= 24.0D * 24.0D && region.shape() == ZoneRegion.Shape.BOX) {
                spawnExitOutline(player, region);
            }
        }
        ModNetworking.sendToPlayer(player,
                new ExitFlareLightPacket(level.dimension().location(), lights, sticks));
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
        boolean alreadySearched = LootSearchHistory.isSearched(
                chest.getPersistentData(), player.getUUID());
        int roubles = ProjectYCurrency.getRoubles(player);
        var layout = ProjectYInventoryLayout.loadFor(player);
        var armor = ProjectYArmorStorage.loadFor(player);
        var nvg = com.raidpack.inventory.ProjectYNvgStorage.loadFor(player);
        var weaponLoadout = ProjectYWeaponLoadout.loadFor(player);
        Component title = chest.getDisplayName();
        chest.startOpen(player);

        MenuProvider provider = new SimpleMenuProvider(
                (containerId, inventory, menuPlayer) -> ProjectYInventoryMenu.serverLoot(
                        containerId, inventory, roubles, layout, armor, weaponLoadout,
                        chest, chest.getBlockPos(), title, alreadySearched, false, null,
                        LootContainerKind.SAFE).whenLootSearchCompleted(() -> {
                            LootSearchHistory.markSearched(chest.getPersistentData(), player.getUUID());
                            chest.setChanged();
                        }), title);
        NetworkHooks.openScreen(player, provider, buffer -> {
            buffer.writeVarInt(roubles);
            ProjectYInventoryLayout.write(layout, buffer);
            ProjectYArmorStorage.write(armor, buffer);
            com.raidpack.inventory.ProjectYNvgStorage.write(nvg, buffer);
            ProjectYWeaponLoadout.write(weaponLoadout, buffer);
            buffer.writeBoolean(true);
            buffer.writeVarInt(chest.getContainerSize());
            buffer.writeBlockPos(chest.getBlockPos());
            buffer.writeComponent(title);
            ProjectYInventoryMenu.writeLootData(buffer, alreadySearched, false, null,
                    LootContainerKind.SAFE);
        });
    }

    /**
     * Picks the deploy entry for one raid. Every candidate point that exists in
     * the raid dimension inside the boundary participates in a survival-style
     * role choice; raids differ before the first minute is played. Missing
     * points are skipped, so new entries light up once they are mapped. A point
     * inside the safe zone is never used: the base is closed during the raid.
     */
    private static ZonePoint deployEntry(ZoneAnnotationStore annotations, ZoneRegion raidBoundary,
                                         ZoneRegion safeZone, String dimensionId, RaidLocations.Location location) {
        List<ZonePoint> candidates = new ArrayList<>();
        for (String id : location.entries()) {
            annotations.findPoint(id)
                    .filter(point -> point.dimensionId().equals(dimensionId))
                    .filter(point -> raidBoundary.containsHorizontal(dimensionId, point.position()))
                    .filter(point -> !safeZone.contains(dimensionId, point.position()))
                    .ifPresent(candidates::add);
        }
        if (candidates.isEmpty()) {
            return null;
        }
        return candidates.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(candidates.size()));
    }

    private static List<Exit> availableExits(ZoneRegionStore regions, RaidLocations.Location location) {
        List<Exit> available = new ArrayList<>();
        for (Exit exit : exits(location)) {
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

    /**
     * Opens tier 2 exits once at least two raid assignments are completed.
     * Once opened, the exits stay available for the rest of the raid.
     */
    private static boolean maybeOpenExitGate(ServerPlayer player, CompoundTag data) {
        if (!hasLockedExits(data)) {
            return false;
        }
        RaidLocations.Location location = location(player);
        int completed = ProjectYQuestDirector.completedRaidAssignmentCount(player, location.id());
        if (!RaidExitGate.isOpen(location.id(), completed,
                ProjectYQuestDirector.tasksDisabled(player))) {
            return false;
        }
        if (selectedExits(data).isEmpty()
                && !ensureLockedExitSelection(player, data)) {
            return false;
        }
        data.putBoolean(KEY_EXITS_LOCKED, false);
        return true;
    }

    private static boolean ensureLockedExitSelection(ServerPlayer player, CompoundTag data) {
        if (!selectedExits(data).isEmpty()) {
            return false;
        }
        RaidLocations.Location location = location(player);
        List<Exit> pool = availableExits(ZoneRegionStore.get(player.serverLevel()), location);
        if (pool.size() < MAX_ACTIVE_EXITS) {
            return false;
        }
        data.putString(KEY_ACTIVE_EXITS, exitIds(selectRandomExits(pool)));
        data.putBoolean(KEY_EXITS_LOCKED, true);
        return true;
    }

    private static boolean hasLockedExits(CompoundTag data) {
        return exitsLocked(data);
    }

    static boolean exitsLocked(CompoundTag data) {
        if (data.contains(KEY_EXITS_LOCKED)) {
            return data.getBoolean(KEY_EXITS_LOCKED);
        }
        // Raids saved before the gate flag existed kept an empty selection while closed.
        return data.contains(KEY_ACTIVE_EXITS) && data.getString(KEY_ACTIVE_EXITS).isEmpty();
    }

    static List<Exit> activeExits(CompoundTag data) {
        return exitsLocked(data) ? List.of() : selectedExits(data);
    }

    /** Exit positions chosen for the raid, including locked exits previewed on the map. */
    static List<Exit> selectedExits(CompoundTag data) {
        List<Exit> pool = exits(RaidLocations.saved(data.getString(KEY_RAID_ID)));
        List<Exit> selected = new ArrayList<>();
        if (data.contains(KEY_ACTIVE_EXITS)) {
            String ids = data.getString(KEY_ACTIVE_EXITS);
            if (ids.isBlank()) {
                return selected;
            }
            for (String id : ids.split(",")) {
                for (Exit exit : pool) {
                    if (exit.id().equals(id)) {
                        selected.add(exit);
                        break;
                    }
                }
            }
            return selected;
        }
        // Fallback for raids started before per-raid exit selection existed.
        selected.addAll(pool.subList(0, Math.min(MAX_ACTIVE_EXITS, pool.size())));
        return selected;
    }

    private static void cancelChannel(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        data.putLong(KEY_CHANNEL_END, 0L);
        data.putString(KEY_CHANNEL_EXIT, "");
    }

    private static void cancelChannel(ServerPlayer player, Component message) {
        cancelChannel(player);
        ProjectYNotifications.notify(player, message);
    }

    private static void completeExtraction(ServerPlayer player) {
        returnToBase(player, Component.empty(), ChatFormatting.GREEN, false, true);
    }

    private static void returnToBase(ServerPlayer player, Component message, ChatFormatting color) {
        returnToBase(player, message, color, false, false);
    }

    private static void returnToBase(ServerPlayer player, Component message,
                                     ChatFormatting color, boolean failed) {
        returnToBase(player, message, color, failed, false);
    }

    private static void returnToBase(ServerPlayer player, Component message,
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
            com.raidpack.pda.ProjectYOfferBoard.resetRefreshPrice(player);
        }
        boolean died = data.contains(KEY_SUMMARY_RATING);
        int ratingBefore = died ? data.getInt(KEY_SUMMARY_RATING)
                : ProjectYRating.get(player);
        if (com.raidpack.pda.RatingData.hasRaid(data)) {
            ratingBefore = com.raidpack.pda.RatingData.raidStart(data);
        }
        int affectedTasks = died ? data.getInt(KEY_SUMMARY_FAILED_TASKS)
                : ProjectYQuestDirector.currentRaidTaskCount(player);
        // Raid length for the archive: combine elapsed surface time and cumulative
        // Granit underground time accurately even if the raid ended while inside Granit.
        long now = player.serverLevel().getGameTime();
        int raidDurationTicks = com.raidpack.extraction.granit.GranitDungeonLayout.computeTotalRaidDurationTicks(
                RAID_DURATION_TICKS,
                data.getLong(KEY_DEADLINE),
                now,
                com.raidpack.extraction.granit.GranitDungeonInstance.isInDungeon(player),
                data.getLong(com.raidpack.extraction.granit.GranitDungeonInstance.KEY_PAUSED_RAID_REMAINING),
                data.getLong(com.raidpack.extraction.granit.GranitDungeonInstance.KEY_ENTER_GAME_TIME),
                data.getLong(com.raidpack.extraction.granit.GranitDungeonInstance.KEY_TOTAL_DUNGEON_TICKS));

        RaidDiscovery.finish(player);
        com.raidpack.extraction.granit.GranitDungeonInstance.clearForPlayer(player);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                new com.raidpack.hideout.api.HideoutRaidEvent(player, false, BlockPos.ZERO));
        RaidSimulationLifecycle.finish(player);
        // NPC loot backpacks must not survive the raid: they despawn with it,
        // while quest backpacks keep the lifecycle owned by the quest director.
        RaidSquadDirector.cleanupLootBackpacks(player);
        com.raidpack.ai.corpse.CorpseSpawnEvents.cleanupCorpses(player.getServer());
        if (!wasDeploying || interruptedDeploy.teleported) {
            RaidLocations.Location finishedLocation = location(player);
            RaidGroundLoot.finish(player.serverLevel(), finishedLocation);
            com.raidpack.blowout.ArchAnomalyArtefacts.finish(player.serverLevel());
            if (!hasOtherActivePlayerInBoundary(player, finishedLocation.boundaryId())) {
                com.raidpack.anomalies.AnomalyZoneSpawner.clearRaidBoundary(
                        player.serverLevel(), finishedLocation.boundaryId());
                com.raidpack.anomalies.roaming.RoamingAnomalySpawner.clearRaidBoundary(
                        player.serverLevel(), finishedLocation.boundaryId());
            }
        }

        boolean isFailedOutcome = !successfulExtraction && (failed || died);
        if (isFailedOutcome) {
            ProjectYRating.forfeitRaidGain(player);
        }
        List<RaidSummary.Task> failedCompletions = !successfulExtraction
                ? ProjectYQuestDirector.onRaidFailed(player, false) : List.of();
        if (isFailedOutcome) {
            ProjectYRating.forfeitRaidGain(player);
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
        // Back at the base/hideout, play resumes in survival mode.
        setGameModeSilently(player, GameType.SURVIVAL);
        List<RaidSummary.Task> completedTasks = died ? loadCompletedAssignments(data) : failedCompletions;
        int questMoney = 0;
        int cashMoney = 0;
        long lootValue = 0L;
        List<net.minecraft.world.item.ItemStack> extractedStacks = List.of();
        if (successfulExtraction) {
            int moneyBefore = ProjectYCurrency.getRoubles(player);
            completedTasks = ProjectYQuestDirector.onRaidCompleted(player);
            questMoney = ProjectYCurrency.getRoubles(player) - moneyBefore;
            // The haul of a finished raid becomes ordinary property: the raid
            // mark is dropped, the stacks stay with the player.
            lootValue = RaidLootTracker.extractedValue(player);
            extractedStacks = RaidLootTracker.extractedLootStacks(player);
            RaidLootTracker.release(player, location(player).equals(RaidLocations.SVALKA));
        } else if (failed && !died && (!wasDeploying || interruptedDeploy.teleported)) {
            // Timeout or leaving the game during an active raid carries the same
            // equipment loss as dying in the field, preventing combat-log escapes.
            if (RaidLootTracker.purgeAllGear(player) > 0) {
                ProjectYNotifications.event(player, ShowNotificationPacket.Kind.WARNING,
                        Component.translatable("raid.raidpack.gear_lost"));
            }
        } else {
            // Admin abort, pre-teleport interruption or post-death cleanup only
            // claims loot marked by this raid session.
            if (RaidLootTracker.purge(player) > 0) {
                ProjectYNotifications.event(player, ShowNotificationPacket.Kind.WARNING,
                        Component.translatable("raid.raidpack.loot_lost"));
            }
        }
        int ratingAfter = ProjectYRating.get(player);
        RaidSummary.Outcome outcome = successfulExtraction ? RaidSummary.Outcome.EXTRACTED
                : failed || died ? RaidSummary.Outcome.FAILED : RaidSummary.Outcome.ABORTED;
        int remainingTasks = Math.max(0, affectedTasks - completedTasks.size());
        String summaryReason = died && !data.getString(KEY_SUMMARY_DEATH_CAUSE).isBlank()
                ? data.getString(KEY_SUMMARY_DEATH_CAUSE) : RaidSummary.encodeReason(message);
        RaidSummary summary = new RaidSummary(outcome, summaryReason, questMoney, cashMoney,
                remainingTasks, completedTasks, ratingBefore, ratingAfter, location(player).id());
        // The archive is written before clearRaidData: it is the player's own
        // long-lived history, not transient raid state.
        com.raidpack.pda.ProjectYRaidHistory.archive(player, summary, raidDurationTicks, lootValue);
        com.raidpack.pda.RatingData.endRaid(data);
        data.putString(KEY_RESULT, RaidSummary.encodeReason(message));
        clearRaidData(data);
        com.raidpack.world.ActiveRaidState.clear();
        forgetFieldTracking(player.getUUID());
        syncHud(player);
        ProjectYRating.sync(player);
        if (wasDeploying) {
            ModNetworking.sendToPlayer(player, RaidTransitionPacket.cancel());
            ProjectYNotifications.notify(player, message);
        } else {
            ModNetworking.sendToPlayer(player, new ShowRaidSummaryPacket(summary, lootValue));
        }
        if (successfulExtraction) {
            com.raidpack.achievement.ProjectYAchievements.onRaidExtracted(
                    player, extractedStacks, completedTasks.size(), remainingTasks, lootValue + cashMoney);
        } else if (outcome == RaidSummary.Outcome.FAILED) {
            com.raidpack.achievement.ProjectYAchievements.onRaidFailed(player);
        } else {
            com.raidpack.achievement.ProjectYAchievements.onRaidAborted(player);
        }
        // Push the refreshed archive so the PDA tab already knows about this raid.
        com.raidpack.pda.ProjectYRaidHistory.sync(player);
    }

    private static void clearRaidData(CompoundTag data) {
        for (String key : RAID_DATA_KEYS) {
            if (!KEY_RESULT.equals(key)) {
                data.remove(key);
            }
        }
        com.raidpack.extraction.granit.GranitDungeonInstance.clearState(data);
    }

    private static net.minecraft.nbt.ListTag saveCompletedAssignments(List<RaidSummary.Task> tasks) {
        var stored = new net.minecraft.nbt.ListTag();
        for (var task : tasks) {
            var entry = new CompoundTag();
            entry.putString("title", task.titleKey());
            entry.putString("faction", task.factionId());
            stored.add(entry);
        }
        return stored;
    }

    private static List<RaidSummary.Task> loadCompletedAssignments(CompoundTag data) {
        var stored = data.getList(KEY_SUMMARY_COMPLETED_TASKS, net.minecraft.nbt.Tag.TAG_COMPOUND);
        List<RaidSummary.Task> tasks = new java.util.ArrayList<>();
        for (int index = 0; index < Math.min(64, stored.size()); index++) {
            var entry = stored.getCompound(index);
            tasks.add(new RaidSummary.Task(entry.getString("title"), entry.getString("faction"),
                    0, 0, 0, List.of()));
        }
        return List.copyOf(tasks);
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
        List<String> activeExitIds = List.of();
        List<String> lockedExitIds = List.of();
        if (status.active() && !com.raidpack.extraction.granit.GranitDungeonInstance.isInDungeon(player)) {
            CompoundTag raidData = player.getPersistentData();
            if (exitsLocked(raidData)) {
                lockedExitIds = selectedExits(raidData).stream().map(Exit::regionId).toList();
            } else {
                activeExitIds = selectedExits(raidData).stream().map(Exit::regionId).toList();
            }
        }
        ModNetworking.sendToPlayer(player, new SyncRaidHudPacket(
                status.active(),
                status.result(),
                safeInt(seconds(status.remainingTicks())),
                status.channelExit(),
                safeInt(seconds(status.channelRemainingTicks())),
                infections.bio(), infections.thermal(), infections.radiation(), infections.psi(),
                com.raidpack.infection.PlayerToxicity.get(player),
                activeExitIds, lockedExitIds,
                status.active() && !PENDING_DEPLOYS.containsKey(player.getUUID())
                        && player.getPersistentData().getBoolean(KEY_OUTSIDE_BOUNDARY)));
    }

    private static int safeInt(long value) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, value));
    }

    private static final List<String> RAID_DATA_KEYS = List.of(
            KEY_ACTIVE,
            KEY_SUMMARY_COMPLETED_TASKS,
            KEY_RAID_ID,
            KEY_RAID_MODIFIER,
            KEY_DEADLINE,
            KEY_CHANNEL_END,
            KEY_CHANNEL_EXIT,
            KEY_ACTIVE_EXITS,
            KEY_EXITS_LOCKED,
            KEY_BASE_X,
            KEY_BASE_Y,
            KEY_BASE_Z,
            KEY_BASE_YAW,
            KEY_BASE_PITCH,
            KEY_BASE_DIMENSION,
            KEY_PENDING_RETURN,
            KEY_RESULT,
            KEY_SUMMARY_RATING,
            KEY_SUMMARY_FAILED_TASKS,
            KEY_SUMMARY_DEATH_CAUSE,
            KEY_LAST_STATUS_TICK,
            KEY_OUTSIDE_BOUNDARY,
            com.raidpack.extraction.granit.GranitDungeonInstance.KEY_IN_DUNGEON,
            com.raidpack.extraction.granit.GranitDungeonInstance.KEY_DUNGEON_DEADLINE,
            com.raidpack.extraction.granit.GranitDungeonInstance.KEY_PAUSED_RAID_REMAINING,
            com.raidpack.extraction.granit.GranitDungeonInstance.KEY_ENTER_GAME_TIME,
            com.raidpack.extraction.granit.GranitDungeonInstance.KEY_TOTAL_DUNGEON_TICKS);

    public record Exit(String id, String regionId, String markerId) {
        public String label() {
            return id;
        }
    }

    /**
     * Last position outside the closed safe zone: the player is returned there
     * after crossing the base border during a raid.
     */
    private record FieldAnchor(String dimensionId, double x, double y, double z) {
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

    public record StartResult(boolean ok, Component message) {
        public static StartResult success() {
            return new StartResult(true, Component.empty());
        }

        public static StartResult failure(Component message) {
            return new StartResult(false, message == null ? Component.empty() : message);
        }

        public static StartResult failure(String message) {
            return failure(message == null ? Component.empty() : Component.literal(message));
        }
    }

    public record Validation(List<String> missing) {
        public boolean valid() {
            return missing.isEmpty();
        }
    }

    public record Status(boolean active, Component result, long remainingTicks,
                         String channelExit, long channelRemainingTicks, int radiation) {
    }
}
