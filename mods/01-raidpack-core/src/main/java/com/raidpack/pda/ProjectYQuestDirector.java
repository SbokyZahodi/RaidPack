package com.raidpack.pda;

import com.raidpack.ExampleMod;
import com.raidpack.ai.LootBackpackEntity;
import com.raidpack.ai.RaidSquadDirector;
import com.raidpack.ai.mutant.RaidMutantDirector;
import com.raidpack.ai.corpse.CorpseContent;
import com.raidpack.ai.corpse.NpcCorpseEntity;
import com.raidpack.ai.trade.InformantEntity;
import com.raidpack.anomalies.AnomalyManager;
import com.raidpack.content.ArtefactContent;
import com.raidpack.content.artefact.ArtefactItem;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.inventory.ProjectYPickupRelay;
import com.raidpack.inventory.ProjectYBackpackInventory;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import com.raidpack.network.ProjectYNotifications;
import com.raidpack.region.ZoneRegion;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.world.RaidSpawnSafety;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Server-authoritative cumulative contracts and optional one-raid assignments.
 * Contracts are accepted and handed in at the base; assignments are generated
 * after arrival, shown on the map and settled once on every raid outcome.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYQuestDirector {
    public static final String INFORMANT_TAG = "project_y_quest_informant";
    public static final String QUEST_ENTITY_TASK_KEY = "project_y_quest_entity_task";
    public static final String QUEST_ENTITY_OWNER_KEY = "project_y_quest_entity_owner";
    /** Canonical stash-raider quest id; {@code supply_run} is its legacy alias. */
    public static final String STASH_RAID_ID = ProjectYPdaCatalog.STASH_RAID_ID;
    /** Find-a-corpse quest id (Потеряшка). */
    public static final String POTERYASHKA_ID = ProjectYPdaCatalog.POTERYASHKA_ID;
    /** Bring-the-artefact quest id: tip points at a wide search zone. */
    public static final String ARTIFACT_DELIVERY_ID = ProjectYPdaCatalog.ARTIFACT_DELIVERY_ID;
    private static final String LEGACY_SUPPLY_RUN_ID = ProjectYPdaCatalog.LEGACY_SUPPLY_RUN_ID;

    private static final String ACTIVE_KEY = "project_y_quest_active";
    private static final String TASK_STATES_KEY = "project_y_quest_states";
    private static final String TASKS_DISABLED_KEY = "project_y_quest_tasks_disabled";
    private static final String ASSIGNMENT_KEY = RaidAssignmentLedger.FLAG;
    private static final String TARGET_KEY = "project_y_quest_target";
    private static final String TARGET_X_KEY = "project_y_quest_target_x";
    private static final String TARGET_Y_KEY = "project_y_quest_target_y";
    private static final String TARGET_Z_KEY = "project_y_quest_target_z";
    private static final String PROGRESS_KEY = "project_y_quest_progress";
    private static final String REQUIRED_KEY = "project_y_quest_required";
    private static final String REMAINING_KEY = "project_y_quest_remaining";
    private static final String FIELD_VISITED_KEY = "project_y_quest_field_visited";
    private static final String ENTITY_IDS_KEY = "project_y_quest_entity_ids";
    private static final String ITEM_TASK_KEY = "project_y_quest_item";
    /** Runner-event case tag; mirrored without a hard dependency on the AI module. */
    private static final String RUNNER_CASE_TAG = "project_y_runner_case";
    // Offer snapshot copied into the active state on accept: the reward and
    // the issuing faction travel with the quest, the board offer is consumed.
    private static final String STATE_TYPE_KEY = "project_y_quest_offer_type";
    /** Current faction id of the issuing grouping contact. */
    private static final String STATE_FACTION_KEY = "project_y_quest_offer_faction";
    /** Legacy named-contact index, only read from states written before factions. */
    private static final String STATE_TRADER_KEY = "project_y_quest_offer_trader";
    private static final String STATE_LOCATION_KEY = "project_y_quest_offer_location";
    private static final String STATE_MONEY_KEY = "project_y_quest_offer_money";
    // Keep the original storage key so existing quest rewards remain readable.
    private static final String STATE_RATING_KEY = "project_y_quest_offer_rep";
    private static final String STATE_CONTRACT_TIER_KEY = "project_y_contract_tier";
    private static final String STATE_ITEMS_KEY = "project_y_quest_offer_items";
    private static final String STATE_REWARD_ID_KEY = "reward_id";
    private static final String STATE_REWARD_COUNT_KEY = "reward_count";
    // Legacy deadline keys remain readable; new assignments last one raid,
    // while cumulative contracts never receive a deadline.
    private static final String URGENCY_KEY = "project_y_quest_urgency";
    private static final String RAIDS_LEFT_KEY = "project_y_quest_raids_left";
    /** Number of field points a single territory-check quest asks to verify. */
    private static final int TERRITORY_POINT_COUNT = TerritoryCheckRules.POINT_COUNT;
    private static final int TERRITORY_TARGET_RADIUS = TerritoryCheckRules.TARGET_RADIUS;
    /** District placements tried before a territory quest gives up on its roll. */
    private static final int TERRITORY_DISTRICT_ATTEMPTS = 32;
    /** Horizontal distance at which the mutant pack is materialized in live chunks. */
    private static final int PACK_MATERIALIZE_RADIUS = 64;
    private static final String SPAWN_ATTEMPTS_KEY = "assignment_spawn_attempts";
    private static final String NEXT_SPAWN_KEY = "assignment_next_spawn";
    private static final String UNAVAILABLE_KEY = "assignment_unavailable";
    private static final int MAX_SPAWN_ATTEMPTS = 5;
    private static final String TERRITORY_POINTS_KEY = "project_y_quest_points";
    private static final String TERRITORY_CHECKED_KEY = "checked";
    // Artifact-delivery keys: the client only ever sees the broad search-zone
    // centre (TARGET_*), the exact artefact column stays server-side.
    private static final String ARTEFACT_X_KEY = "project_y_quest_artefact_x";
    private static final String ARTEFACT_Y_KEY = "project_y_quest_artefact_y";
    private static final String ARTEFACT_Z_KEY = "project_y_quest_artefact_z";
    /** Horizontal radius (blocks) of the fake "navodka" search zone on the map. */
    private static final int ARTEFACT_SEARCH_RADIUS = 64;
    /** Distance between the search-zone centre and the actual artefact spawn. */
    private static final int ARTEFACT_ZONE_OFFSET_MIN = 24;
    private static final int ARTEFACT_ZONE_OFFSET_RANGE = 32;
    /** Radius at which the detector starts clicking near the buried artefact. */
    private static final int ARTEFACT_HINT_RADIUS = 14;
    /** Horizontal clearance every quest objective keeps from the safe-zone border. */
    private static final int SAFE_ZONE_CLEARANCE = 64;
    /** Angle retries when placing the artefact tip zone away from the base. */
    private static final int ARTEFACT_ZONE_ATTEMPTS = 8;
    private static final int RANDOM_POSITION_ATTEMPTS = 256;
    private static final int SPAWN_FLATNESS_TOLERANCE = 2;
    private static final long INFORMANT_SWEEP_TICKS = 100L;
    private static long informantSweepCounter;

    private ProjectYQuestDirector() {
    }

    /** Accepts one board offer while the player is standing in the configured base. */
    public static TaskResult start(ServerPlayer player, String offerId) {
        if (player == null || !player.isAlive()) return TaskResult.failure(Component.translatable("pda.raidpack.task.contract_unavailable"));
        if (tasksDisabled(player)) {
            return TaskResult.failure(Component.translatable("pda.raidpack.task.disabled_by_reset"));
        }
        migrateLegacySupplyRun(player);
        if (hasActiveTask(player, offerId)) {
            return submitContract(player, offerId);
        }
        ProjectYOfferBoard.tick(player);
        ProjectYOfferBoard.Offer offer = ProjectYOfferBoard.byId(player, offerId);
        if (offer == null) {
            return TaskResult.failure(Component.translatable("pda.raidpack.task.board_refreshed"));
        }
        if (hasActiveTask(player, offer.id())) {
            return TaskResult.failure(Component.translatable("pda.raidpack.task.already_in_progress"));
        }

        ServerLevel level = player.serverLevel();
        String dimensionId = dimensionId(level);
        ZoneRegion safeZone = ZoneRegionStore.get(level).find(AgropromRaid.SAFE_ZONE_ID).orElse(null);
        if (safeZone == null) {
            return TaskResult.failure(Component.translatable("pda.raidpack.task.missing_safe_zone"));
        }
        if (!safeZone.contains(dimensionId, player.blockPosition())) {
            return TaskResult.failure(Component.translatable("pda.raidpack.task.accept_in_agroprom_safe_zone"));
        }
        if (AgropromRaid.isActive(player)) {
            return TaskResult.failure(Component.translatable("pda.raidpack.task.accept_before_raid"));
        }
        if (!ContractRules.isContract(offer.type())) {
            return TaskResult.failure(Component.translatable("pda.raidpack.task.assignments_at_raid_start"));
        }
        if (activeTaskIds(player).stream().map(id -> metaOf(player, id))
                .anyMatch(meta -> meta != null && ContractRules.isContract(meta.type())
                        && ContractRules.key(meta.type(), meta.objective())
                        .equals(ContractRules.key(offer.type(), offer.objective())))) {
            return TaskResult.failure(Component.translatable("pda.raidpack.task.same_contact_in_progress"));
        }
        int contractTier = OfferEconomy.contractTier(offer.tier());
        int tierLimit = OfferEconomy.maxOpenContracts(contractTier);
        if (activeContractCount(player, contractTier) >= tierLimit) {
            return TaskResult.failure(Component.translatable(
                    "pda.raidpack.task.contract_limit_tier", contractTier, tierLimit));
        }
        if (activeTaskIds(player).size() >= 32) {
            return TaskResult.failure(Component.translatable("pda.raidpack.task.finish_one_first"));
        }
        CompoundTag data = acceptedContractState(offer);
        putTaskState(player, offer.id(), data);
        ProjectYOfferBoard.consume(player, offer.id());

        ProjectYRating.sync(player);
        return TaskResult.success();
    }

    /** Exact accepted terms; kept separate so persistence can be checked without a live player. */
    static CompoundTag acceptedContractState(ProjectYOfferBoard.Offer offer) {
        CompoundTag data = new CompoundTag();
        // Cumulative contracts track ordinary encounters/items and have no spawned target.
        data.putString(TARGET_KEY, "");
        data.putInt(PROGRESS_KEY, 0);
        data.putInt(REQUIRED_KEY, offer.objective().required());
        offer.objective().write(data);
        data.putInt(REMAINING_KEY, 0);
        data.putBoolean(FIELD_VISITED_KEY, false);
        data.put(ENTITY_IDS_KEY, new ListTag());
        data.putString(STATE_TYPE_KEY, offer.type().name());
        data.putString(STATE_FACTION_KEY, ProjectYPdaCatalog.factionId(offer.factionIndex()));
        data.putString(STATE_LOCATION_KEY, offer.location().id());
        data.putInt(STATE_MONEY_KEY, offer.baseMoney());
        data.putInt(STATE_RATING_KEY, offer.ratingReward());
        data.putInt(STATE_CONTRACT_TIER_KEY, offer.tier());
        data.put(STATE_ITEMS_KEY, writeRewardItems(offer.items()));
        return data;
    }

    /** Random work is generated only after arrival, then placed within this destination. */
    public static void onRaidStarted(ServerPlayer player) {
        if (tasksDisabled(player)) return;
        migrateLegacySupplyRun(player);
        prepareRaidAssignments(player);
        Set<ProjectYPdaCatalog.Type> attempted = new java.util.HashSet<>();
        for (String id : activeTaskIds(player)) {
            ActiveMeta meta = metaOf(player, id);
            if (meta == null || !taskState(player, id).getBoolean(ASSIGNMENT_KEY)
                    || ContractRules.isContract(meta.type())
                    || !meta.location().id().equals(AgropromRaid.location(player).id())) continue;
            attempted.add(meta.type());
            createAssignmentObjective(player, id, meta);
        }
        // A failed placement does not cost rating. Try another distinct type before giving up a slot.
        QuestLocation location = QuestLocation.fromId(AgropromRaid.location(player).id());
        for (var task : RaidAssignmentRules.roll(new java.util.Random(player.getRandom().nextLong()))) {
            if (currentRaidTaskCount(player) >= RaidAssignmentRules.COUNT) break;
            if (!attempted.add(task.type())) continue;
            String id = addRaidAssignment(player, task, location);
            createAssignmentObjective(player, id, metaOf(player, id));
        }
        ProjectYRating.sync(player);
    }

    private static void createAssignmentObjective(ServerPlayer player, String activeId, ActiveMeta meta) {
        ServerLevel level = player.serverLevel();
        CompoundTag data = taskState(player, activeId);
        // Legacy accepted field work may still reference an older objective.
        cleanupEntities(player, data);
        data.put(ENTITY_IDS_KEY, new ListTag());
        data.putBoolean(FIELD_VISITED_KEY, true);
        data.putInt(PROGRESS_KEY, 0);
        data.putInt(REQUIRED_KEY, initialRequiredCount(meta.type()));
        data.putInt(REMAINING_KEY, switch (meta.type()) {
            case SQUAD_HUNT, MUTANT_HUNT -> 3;
            case HUNTER_HUNT -> 1;
            default -> 0;
        });
        switch (meta.type()) {
            case TERRITORY_CHECK -> {
                List<BlockPos> targets = randomTerritoryPoints(player);
                if (targets.isEmpty()) {
                    failToStart(player, activeId, "Could not choose a territory check area.");
                    return;
                }
                data.putInt(REQUIRED_KEY, targets.size());
                ListTag points = new ListTag();
                for (BlockPos target : targets) {
                    CompoundTag entry = new CompoundTag();
                    entry.putInt("x", target.getX());
                    entry.putInt("y", target.getY());
                    entry.putInt("z", target.getZ());
                    entry.putBoolean(TERRITORY_CHECKED_KEY, false);
                    points.add(entry);
                }
                data.put(TERRITORY_POINTS_KEY, points);
                // The primary target mirrors the first point so the legacy
                // target fields and command output keep showing something.
                saveTargetPosition(data, targets.get(0));
                data.putString(TARGET_KEY, "pda.raidpack.objective.territory_points." + TERRITORY_POINT_COUNT
                        + "|" + targets.stream().map(ProjectYQuestDirector::formatTarget)
                        .collect(java.util.stream.Collectors.joining("; ")));
            }
            case SQUAD_HUNT -> {
                BlockPos target = randomPositionInRaid(player);
                if (target == null) {
                    failToStart(player, activeId, "Could not choose a hunt zone.");
                    return;
                }
                saveTargetPosition(data, target);
                RaidSquadDirector.SpawnResult result =
                        RaidSquadDirector.spawnQuestSquad(player, activeId, target);
                if (!result.ok()) {
                    failToStart(player, activeId, result.message());
                    return;
                }
                data.putInt(REQUIRED_KEY, result.memberIds().size());
                data.putInt(REMAINING_KEY, result.memberIds().size());
                data.put(ENTITY_IDS_KEY, writeEntityIds(result.memberIds()));
                data.putString(TARGET_KEY, result.targetId());
            }
            case MUTANT_HUNT -> {
                BlockPos target = randomPositionInRaid(player);
                if (target == null) {
                    failToStart(player, activeId, "Could not choose a fauna hunt zone.");
                    return;
                }
                // Only the marker is issued at raid start; the pack is
                // materialized by trySpawnQuestMutantPack when the player
                // walks close enough for the chunk to be live.
                saveTargetPosition(data, target);
            }
            case HUNTER_HUNT -> {
                BlockPos target = randomPositionInRaid(player);
                if (target == null) {
                    failToStart(player, activeId, "Could not choose a predator hunt zone.");
                    return;
                }
                // Same deferred materialization as the mutant pack: the
                // elite is created next to the marker once the player is
                // close enough for its chunk to tick.
                saveTargetPosition(data, target);
            }
            case STASH_RAID -> {
                BlockPos spawn = randomPositionInRaid(player);
                if (spawn == null) {
                    failToStart(player, activeId, "Could not choose a stash point.");
                    return;
                }
                LootBackpackEntity backpack = spawnQuestStash(level, player, activeId, spawn);
                if (backpack == null) {
                    failToStart(player, activeId, "Could not create the quest stash.");
                    return;
                }
                saveTargetPosition(data, spawn);
                data.put(ENTITY_IDS_KEY, writeEntityIds(List.of(backpack.getUUID())));
            }
            case INFORMANT_EXTRACTION -> {
                BlockPos spawn = randomPositionInRaid(player);
                if (spawn == null) {
                    failToStart(player, activeId, "Could not choose an informant point.");
                    return;
                }
                InformantEntity informant = spawnInformant(level, player, activeId, spawn);
                if (informant == null) {
                    failToStart(player, activeId, "Could not create the informant.");
                    return;
                }
                saveTargetPosition(data, spawn);
                data.put(ENTITY_IDS_KEY, writeEntityIds(List.of(informant.getUUID())));
            }
            case POTERYASHKA -> {
                BlockPos spawn = randomPositionInRaid(player);
                if (spawn == null) {
                    failToStart(player, activeId, "Could not choose a body point.");
                    return;
                }
                NpcCorpseEntity corpse = spawnQuestCorpse(level, activeId, spawn);
                if (corpse == null) {
                    failToStart(player, activeId, "Could not create the body with the container.");
                    return;
                }
                saveTargetPosition(data, spawn);
                data.put(ENTITY_IDS_KEY, writeEntityIds(List.of(corpse.getUUID())));
            }
            case ARTIFACT_DELIVERY -> {
                BlockPos spawn = randomPositionInRaid(player);
                if (spawn == null) {
                    failToStart(player, activeId, "Could not choose a search zone.");
                    return;
                }
                ItemEntity artefact = spawnQuestArtefact(level, player, activeId, spawn);
                if (artefact == null) {
                    failToStart(player, activeId, "Could not create the artifact.");
                    return;
                }
                saveArtefactPosition(data, spawn);
                // The map marker shows only the broad tip zone, offset away
                // from the artefact so the exact column stays hidden.
                saveTargetPosition(data, randomSearchCenter(level, spawn));
                data.putString(TARGET_KEY, "pda.raidpack.objective.search_zone");
                data.put(ENTITY_IDS_KEY, writeEntityIds(List.of(artefact.getUUID())));
            }
        }
        putTaskState(player, activeId, data);
    }

    public static TaskResult abandon(ServerPlayer player) {
        migrateLegacySupplyRun(player);
        List<String> taskIds = activeTaskIds(player).stream()
                .filter(id -> !taskState(player, id).getBoolean(ASSIGNMENT_KEY)).toList();
        if (taskIds.isEmpty()) {
            return TaskResult.failure(Component.translatable("pda.raidpack.task.no_active"));
        }
        for (String taskId : taskIds) {
            cleanupEntities(player, taskState(player, taskId));
        }
        for (String taskId : taskIds) removeTaskState(player, taskId);
        ProjectYNotifications.notify(player, Component.translatable("pda.raidpack.task.removed"));
        ProjectYRating.sync(player);
        return TaskResult.success();
    }

    /** Clears all prototype task state and disables future quest updates for this player. */
    public static TaskResult resetAndDisable(ServerPlayer player) {
        for (String taskId : activeTaskIds(player)) {
            cleanupEntities(player, taskState(player, taskId));
        }
        CompoundTag legacyData = player.getPersistentData();
        cleanupEntities(player, legacyData);
        clearLegacyActive(legacyData);
        clearAllTaskStates(player);
        ProjectYOfferBoard.clear(player);
        CompoundTag data = player.getPersistentData();
        ProjectYPdaTasks.reset(player);
        data.putBoolean(TASKS_DISABLED_KEY, true);
        ProjectYNotifications.notify(player, Component.translatable("pda.raidpack.task.reset_and_disabled"));
        // Send one empty task snapshot so an already open PDA immediately clears
        // its active/progress/completed state; subsequent quest syncs are empty.
        ProjectYRating.sync(player);
        return TaskResult.success();
    }

    /** Re-enables the prototype task flow after a test reset. */
    public static TaskResult enable(ServerPlayer player) {
        player.getPersistentData().remove(TASKS_DISABLED_KEY);
        ProjectYNotifications.notify(player, Component.translatable("pda.raidpack.task.reenabled"));
        ProjectYRating.sync(player);
        return TaskResult.success();
    }

    /**
     * Commits objectives completed during the raid after a successful extraction.
     * The player is already back at the safe zone when this method is called.
     */
    public static List<RaidSummary.Task> onRaidCompleted(ServerPlayer player) {
        if (player == null || tasksDisabled(player)) {
            return List.of();
        }
        settleContractElites(player);
        returnRunnerCases(player);
        List<RaidSummary.Task> results = settleAssignments(player, true);
        ProjectYRating.sync(player);
        return List.copyOf(results);
    }

    /** Failed raids settle assignments and clear their cargo; cumulative contracts survive. */
    public static List<RaidSummary.Task> onRaidFailed(ServerPlayer player) {
        return onRaidFailed(player, true);
    }

    public static List<RaidSummary.Task> onRaidFailed(ServerPlayer player, boolean notify) {
        migrateLegacySupplyRun(player);
        List<RaidSummary.Task> completed = settleAssignments(player, false);
        settleContractElites(player);
        returnRunnerCases(player);
        removeQuestItems(player);
        cleanupEntities(player, player.getPersistentData());
        clearLegacyActive(player.getPersistentData());
        ProjectYRating.sync(player);
        return completed;
    }

    /** Creates up to four distinct, destination-bound objectives; old accepted field work is kept once. */
    private static void prepareRaidAssignments(ServerPlayer player) {
        QuestLocation location = QuestLocation.fromId(AgropromRaid.location(player).id());
        int issued = 0;
        Set<ProjectYPdaCatalog.Type> types = new java.util.HashSet<>();
        List<String> selected = RaidAssignmentLedger.selectLegacy(taskStates(player), location);
        for (String id : activeTaskIds(player)) {
            ActiveMeta meta = metaOf(player, id);
            if (meta == null || ContractRules.isContract(meta.type()) || meta.location() != location) continue;
            CompoundTag data = taskState(player, id);
            if (!selected.contains(id)) {
                cleanupEntities(player, data);
                data.remove(ASSIGNMENT_KEY);
                data.remove(TARGET_X_KEY);
                data.remove(TARGET_Y_KEY);
                data.remove(TARGET_Z_KEY);
                putTaskState(player, id, data);
                continue;
            }
            configureAssignment(data, meta.type(), meta.factionIndex(), location);
            putTaskState(player, id, data);
            types.add(meta.type());
            issued++;
        }
        List<ProjectYPdaCatalog.Task> pool = RaidAssignmentRules.roll(new java.util.Random(player.getRandom().nextLong()));
        for (ProjectYPdaCatalog.Task task : pool) {
            if (issued >= RaidAssignmentRules.COUNT) break;
            if (!types.add(task.type())) continue;
            addRaidAssignment(player, task, location);
            issued++;
        }
        spawnContractElites(player);
    }

    /**
     * While an elite-hunt contract is open, every Svalka raid guarantees its
     * apex predator: the beast spawns once near a random in-boundary column
     * and roams like a natural mutant. The kill itself counts through the
     * ordinary mutant kill path, so a natural chimera fulfils the order too.
     */
    private static void spawnContractElites(ServerPlayer player) {
        if (!com.raidpack.world.RaidLocations.SVALKA.equals(AgropromRaid.location(player))) return;
        for (String id : activeTaskIds(player)) {
            ActiveMeta meta = metaOf(player, id);
            if (meta == null || meta.type() != ProjectYPdaCatalog.Type.CONTRACT_ELITE_HUNT
                    || meta.contractTier() < 2) continue;
            CompoundTag data = taskState(player, id);
            if (data.getInt(PROGRESS_KEY) >= meta.objective().required()) continue;
            if (!readEntityIds(data).isEmpty()) continue;
            for (int attempt = 0; attempt < 8; attempt++) {
                BlockPos anchor = randomPositionInRaid(player);
                if (anchor == null) break;
                RaidSquadDirector.SpawnResult result = RaidMutantDirector.spawnContractElite(
                        player, id, meta.objective().targetId(), anchor);
                if (result.ok()) {
                    saveTargetPosition(data, anchor);
                    data.put(ENTITY_IDS_KEY, writeEntityIds(result.memberIds()));
                    break;
                }
            }
            putTaskState(player, id, data);
        }
        ProjectYRating.sync(player);
    }

    /** Contract-spawned elites do not outlive their raid; the next raid spawns a fresh beast. */
    private static void settleContractElites(ServerPlayer player) {
        for (String id : activeTaskIds(player)) {
            ActiveMeta meta = metaOf(player, id);
            if (meta == null || meta.type() != ProjectYPdaCatalog.Type.CONTRACT_ELITE_HUNT) continue;
            CompoundTag data = taskState(player, id);
            if (readEntityIds(data).isEmpty()) continue;
            cleanupEntities(player, data);
            data.put(ENTITY_IDS_KEY, new ListTag());
            putTaskState(player, id, data);
        }
    }

    private static String addRaidAssignment(ServerPlayer player, ProjectYPdaCatalog.Task task, QuestLocation location) {
        CompoundTag data = new CompoundTag();
        configureAssignment(data, task.type(), task.factionIndex(), location);
        data.putInt(REQUIRED_KEY, initialRequiredCount(task.type()));
        data.putInt(REMAINING_KEY, switch (task.type()) {
            case SQUAD_HUNT, MUTANT_HUNT -> 3;
            case HUNTER_HUNT -> 1;
            default -> 0;
        });
        String id = "ra_" + UUID.randomUUID().toString().replace("-", "");
        putTaskState(player, id, data);
        return id;
    }

    private static void configureAssignment(CompoundTag data, ProjectYPdaCatalog.Type type,
                                            int faction, QuestLocation location) {
        data.putBoolean(ASSIGNMENT_KEY, true);
        data.putString(STATE_TYPE_KEY, type.name());
        data.putString(STATE_FACTION_KEY, ProjectYPdaCatalog.factionId(faction));
        data.putString(STATE_LOCATION_KEY, location.id());
        int tier = com.raidpack.world.RaidTier.ratingTier(location.id());
        data.putInt(STATE_MONEY_KEY, RaidAssignmentRules.money(type, tier));
        data.putInt(STATE_RATING_KEY, RaidAssignmentRules.RATING_PER_TASK);
        data.put(STATE_ITEMS_KEY, new ListTag());
        data.putString(URGENCY_KEY, "URGENT");
        data.putInt(RAIDS_LEFT_KEY, 1);
        data.remove(SPAWN_ATTEMPTS_KEY);
        data.remove(NEXT_SPAWN_KEY);
        data.remove(UNAVAILABLE_KEY);
    }

    /** Removing the settled states makes death/respawn/recovery settlement idempotent. */
    private static List<RaidSummary.Task> settleAssignments(ServerPlayer player, boolean extracted) {
        int tier = com.raidpack.world.RaidTier.ratingTier(AgropromRaid.location(player).id());
        var settlement = RaidAssignmentLedger.claim(taskStates(player), extracted,
                entry -> isReadyForCompletion(player, entry.type(), entry.id(), entry.data()));
        List<RaidSummary.Task> results = new ArrayList<>();
        for (var entry : settlement.entries()) {
            String id = entry.id();
            CompoundTag data = entry.data();
            ActiveMeta meta = metaFromState(data, id);
            boolean ready = meta != null && isReadyForCompletion(player, entry.type(), id, data)
                    && (extracted || !RaidAssignmentRules.delivery(entry.type()));
            if (ready) {
                int money = extracted ? OfferEconomy.moneyFor(RaidAssignmentRules.money(meta.type(), tier)) : 0;
                if (extracted) {
                    int before = com.raidpack.inventory.ProjectYCurrency.getRoubles(player);
                    com.raidpack.inventory.ProjectYCurrency.addRoubles(player, money);
                    money = com.raidpack.inventory.ProjectYCurrency.getRoubles(player) - before;
                    consumeAssignmentCargo(player, meta.type(), id);
                }
                results.add(new RaidSummary.Task(ProjectYPdaCatalog.titleKey(meta.type()),
                        ProjectYPdaCatalog.factionId(meta.factionIndex()), 0, 0, money, List.of()));
            }
            cleanupEntities(player, data);
            removeTaskState(player, id);
        }
        ProjectYRating.applyWork(player, settlement.rating(), tier);
        return List.copyOf(results);
    }

    private static void consumeAssignmentCargo(ServerPlayer player, ProjectYPdaCatalog.Type type, String id) {
        switch (type) {
            case STASH_RAID -> consumeQuestItem(player, id);
            case INFORMANT_EXTRACTION -> consumeQuestPda(player, id);
            case POTERYASHKA -> consumeQuestContainer(player, id);
            case ARTIFACT_DELIVERY -> consumeQuestArtefact(player, id);
            default -> { }
        }
    }

    /**
     * The same base-only action serves two explicit steps: while the objective
     * is short, it hands in the carried items; once the objective reads as
     * complete, it claims the reward. Handing in the last item only completes
     * the objective, so the card keeps the payout until the player presses
     * "Получить награду".
     */
    private static TaskResult submitContract(ServerPlayer player, String id) {
        ActiveMeta meta = metaOf(player, id);
        if (meta == null || !ContractRules.isContract(meta.type()) || !ProjectYOfferBoard.canRefresh(player)) {
            return TaskResult.failure(Component.translatable("pda.raidpack.task.submit_hideout_only"));
        }
        CompoundTag data = taskState(player, id);
        int required = meta.objective().required();
        int progress = Math.max(0, Math.min(required, data.getInt(PROGRESS_KEY)));
        if (progress < required) {
            Set<String> handInItems = ContractRules.handInItemIds(meta.type(), meta.objective());
            if (handInItems.isEmpty()) {
                return TaskResult.failure(Component.translatable("pda.raidpack.task.contract_not_completed"));
            }
            int handed = ContractInventory.take(player, handInItems, required - progress, meta.contractTier());
            if (handed == 0 && meta.contractTier() >= 2) {
                return TaskResult.failure(Component.translatable("pda.raidpack.contract.svalka.no_cargo"));
            }
            if (handed == 0) return TaskResult.failure(Component.translatable("pda.raidpack.task.no_items_in_backpack"));
            data.putInt(PROGRESS_KEY, progress + handed);
            putTaskState(player, id, data);
            ProjectYRating.sync(player);
            return TaskResult.success();
        }
        var result = ProjectYPdaTasks.complete(player, id, false);
        if (!result.ok()) return TaskResult.failure(result.message());
        removeTaskState(player, id);
        com.raidpack.achievement.ProjectYAchievements.onContractCompleted(player);
        ProjectYRating.sync(player);
        return TaskResult.success();
    }

    /** Called only for a uniquely claimed, hostile, player-attributed NPC kill in an active raid. */
    public static void onContractKill(ServerPlayer player, String faction, BlockPos victimPosition) {
        if (tasksDisabled(player)) return;
        boolean svalka = AgropromRaid.location(player).equals(com.raidpack.world.RaidLocations.SVALKA)
                && ContractLoot.insideSvalka(player.serverLevel(), victimPosition);
        for (String id : activeTaskIds(player)) {
            ActiveMeta meta = metaOf(player, id);
            if (meta == null || ContractRules.category(meta.type()) != ProjectYPdaCatalog.Type.CONTRACT_NPC
                    || !meta.objective().targetId().equals(faction)
                    || meta.contractTier() >= 2 && !svalka) continue;
            CompoundTag data = taskState(player, id);
            int required = meta.objective().required();
            data.putInt(PROGRESS_KEY, Math.min(required, Math.min(required, Math.max(0, data.getInt(PROGRESS_KEY))) + 1));
            putTaskState(player, id, data);
        }
        ProjectYRating.sync(player);
    }

    /**
     * Player-attributed mutant kill in an active raid: the Svalka kill orders
     * (mutant sweeps and the guaranteed elite hunt). Natural and quest-spawned
     * beasts count alike; the raid-rating claim guard keeps one kill to one
     * progress step.
     */
    public static void onContractMutantKill(ServerPlayer player, String mutantKind, BlockPos victimPosition) {
        if (tasksDisabled(player) || mutantKind == null || mutantKind.isBlank()) return;
        boolean svalka = AgropromRaid.location(player).equals(com.raidpack.world.RaidLocations.SVALKA)
                && ContractLoot.insideSvalka(player.serverLevel(), victimPosition);
        for (String id : activeTaskIds(player)) {
            ActiveMeta meta = metaOf(player, id);
            if (meta == null || meta.contractTier() < 2 || !svalka) continue;
            if (meta.type() != ProjectYPdaCatalog.Type.CONTRACT_MUTANT_KILL
                    && meta.type() != ProjectYPdaCatalog.Type.CONTRACT_ELITE_HUNT) continue;
            if (!meta.objective().targetId().equals(mutantKind)) continue;
            CompoundTag data = taskState(player, id);
            int required = meta.objective().required();
            data.putInt(PROGRESS_KEY, Math.min(required, Math.max(0, data.getInt(PROGRESS_KEY)) + 1));
            putTaskState(player, id, data);
        }
        ProjectYRating.sync(player);
    }

    /**
     * Removes every quest-bound item the player carries: the stash cargo, the
     * informant's PDA, a corpse container and a quest artefact. The items live
     * in the backpack and in the quick slots of the weapon card.
     */
    /**
     * Undelivered runner cases do not survive the raid: the event ends with
     * the raid, so a case still carried at extraction or death is removed
     * wherever it sits (raid backpack, weapon card or vanilla inventory).
     * The case bonus inside the stash crate is cleaned up by the event
     * itself on expiry.
     */
    public static void returnRunnerCases(ServerPlayer player) {
        ProjectYBackpackInventory inventory = ProjectYBackpackInventory.of(player);
        boolean backpackChanged = false;
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            if (isRaidEventQuestItem(inventory.getItem(slot))) {
                inventory.setItem(slot, ItemStack.EMPTY);
                backpackChanged = true;
            }
        }
        if (backpackChanged) {
            inventory.setChanged();
        }
        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        boolean loadoutChanged = false;
        for (int slot = 0; slot < ProjectYWeaponLoadout.SLOT_COUNT; slot++) {
            if (isRaidEventQuestItem(loadout.getItem(slot))) {
                loadout.setItem(slot, ItemStack.EMPTY);
                loadoutChanged = true;
            }
        }
        if (loadoutChanged) {
            loadout.setChanged();
            com.raidpack.inventory.WeaponLoadoutSync.syncPlayer(player);
        }
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (isRaidEventQuestItem(player.getInventory().getItem(slot))) {
                player.getInventory().setItem(slot, ItemStack.EMPTY);
            }
        }
    }

    private static boolean isRaidEventQuestItem(ItemStack stack) {
        return isRunnerCase(stack)
                || (!stack.isEmpty() && stack.getItem() instanceof com.raidpack.ai.events.AnomalyScannerItem);
    }

    private static boolean isRunnerCase(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(ExampleMod.METAL_CASE.get())) {
            return false;
        }
        CompoundTag tag = stack.getTag();
        return tag != null && !tag.getString(RUNNER_CASE_TAG).isBlank();
    }

    private static void removeQuestItems(ServerPlayer player) {
        ProjectYBackpackInventory inventory = ProjectYBackpackInventory.of(player);
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            if (isQuestBound(inventory.getItem(slot))) {
                inventory.setItem(slot, ItemStack.EMPTY);
            }
        }
        inventory.setChanged();
        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        boolean loadoutChanged = false;
        for (int slot = 0; slot < ProjectYWeaponLoadout.SLOT_COUNT; slot++) {
            if (isQuestBound(loadout.getItem(slot))) {
                loadout.setItem(slot, ItemStack.EMPTY);
                loadoutChanged = true;
            }
        }
        if (loadoutChanged) {
            loadout.setChanged();
            com.raidpack.inventory.WeaponLoadoutSync.syncPlayer(player);
        }
        // Runner cases can also sit in the vanilla inventory (hotbar by
        // hand); the quest sweep must reach them everywhere on raid end.
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (isQuestBound(player.getInventory().getItem(slot))) {
                player.getInventory().setItem(slot, ItemStack.EMPTY);
            }
        }
    }

    /**
     * True for a stack that belongs to a quest, whatever the task type is.
     * Shared with the client hover card so bound cargo, containers, the
     * informant PDA and quest artefacts read as quest items where they lie.
     */
    public static boolean isQuestBound(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        CompoundTag tag = stack.getTag();
        if (tag == null) {
            return false;
        }
        String taskId = tag.getString(ITEM_TASK_KEY);
        if (taskId.isBlank()) {
            return false;
        }
        if (stack.is(Items.PAPER)) {
            return true;                                          // stash cargo
        }
        if (stack.is(ExampleMod.QUEST_PDA.get())) {
            return true;                                          // informant PDA
        }
        if (stack.is(ExampleMod.ARTIFACT_CONTAINER.get())) {
            return true;                                          // corpse container
        }
        if (stack.is(ExampleMod.METAL_CASE.get())
                && !tag.getString(RUNNER_CASE_TAG).isBlank()) {
            return true;                                          // runner case
        }
        if (stack.getItem() instanceof com.raidpack.ai.events.AnomalyScannerItem) {
            return true;                                          // scientist field scanner
        }
        return isQuestArtefact(stack, taskId);                     // quest artefact
    }

    /** Called by the AI module when one member of a quest squad dies. */
    public static void onQuestSquadMemberDeath(ServerPlayer player, String taskId) {
        onQuestPackMemberDeath(player, taskId, ProjectYPdaCatalog.Type.SQUAD_HUNT);
    }

    /** Called by the AI module when one beast of a quest mutant pack dies. */
    public static void onQuestMutantDeath(ServerPlayer player, String taskId) {
        onQuestPackMemberDeath(player, taskId, ProjectYPdaCatalog.Type.MUTANT_HUNT);
    }

    /**
     * Called by the AI module when any quest wilderness beast dies. The active
     * task's own type decides whether the kill counted for a fauna pack or for
     * the single elite target of the hunter hunt.
     */
    public static void onQuestWildBeastDeath(ServerPlayer player, String taskId) {
        ActiveMeta meta = metaOf(player, taskId);
        if (meta == null) {
            return;
        }
        switch (meta.type()) {
            case MUTANT_HUNT -> onQuestPackMemberDeath(player, taskId,
                    ProjectYPdaCatalog.Type.MUTANT_HUNT);
            case HUNTER_HUNT -> onQuestPackMemberDeath(player, taskId,
                    ProjectYPdaCatalog.Type.HUNTER_HUNT);
            default -> {
            }
        }
    }

    private static void onQuestPackMemberDeath(ServerPlayer player, String taskId,
                                               ProjectYPdaCatalog.Type expectedType) {
        if (player == null || taskId == null || !hasActiveTask(player, taskId)) {
            return;
        }
        ActiveMeta meta = metaOf(player, taskId);
        if (meta == null || meta.type() != expectedType) {
            return;
        }

        // Kill progress is shown by the PDA/HUD counters only: no chat line
        // about the remaining beasts, so the hunt stays quiet.
        CompoundTag data = taskState(player, taskId);
        int remaining = Math.max(0, data.getInt(REMAINING_KEY) - 1);
        data.putInt(REMAINING_KEY, remaining);
        data.putInt(PROGRESS_KEY, Math.max(0, data.getInt(REQUIRED_KEY) - remaining));
        putTaskState(player, taskId, data);
        ProjectYRating.sync(player);
    }

    /** Hands over the informant's PDA. The informant stays until the raid ends. */
    public static void onInformantInteract(ServerPlayer player, Entity entity) {
        if (!entity.getTags().contains(INFORMANT_TAG)) {
            return;
        }
        String taskId = entity.getPersistentData().getString(QUEST_ENTITY_TASK_KEY);
        ActiveMeta meta = metaOf(player, taskId);
        if (meta == null || meta.type() != ProjectYPdaCatalog.Type.INFORMANT_EXTRACTION
                || !hasActiveTask(player, taskId)) {
            ProjectYNotifications.notify(player, Component.translatable("pda.raidpack.task.not_your_contact"));
            return;
        }
        if (!AgropromRaid.isActive(player)) {
            ProjectYNotifications.notify(player, Component.translatable("pda.raidpack.task.informant_raid_only"));
            return;
        }
        if (hasQuestPda(player, taskId)) {
            ProjectYNotifications.notify(player, Component.translatable("pda.raidpack.task.pda_already_yours"));
            return;
        }

        ItemStack pda = new ItemStack(ExampleMod.QUEST_PDA.get());
        pda.getOrCreateTag().putString(ITEM_TASK_KEY, taskId);
        ItemStack pdaRemainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), pda);
        if (!pdaRemainder.isEmpty()) {
            player.drop(pdaRemainder, false);
            ProjectYNotifications.event(player,
                    com.raidpack.network.ShowNotificationPacket.Kind.BACKPACK,
                    Component.translatable("pda.raidpack.notification.pda_dropped_no_space"));
        } else {
            ProjectYNotifications.itemReceived(player, pda,
                    Component.translatable("pda.raidpack.notification.extract_item"));
        }
        // The informant stays in the world until the raid ends: raid-end
        // cleanup (onRaidCompleted/onRaidFailed) owns its lifetime, so the
        // player can come back and re-read the handover state if needed.
        CompoundTag data = taskState(player, taskId);
        data.putInt(PROGRESS_KEY, 1);
        putTaskState(player, taskId, data);
        ProjectYRating.sync(player);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) {
            return;
        }
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            tickPlayer(player);
        }
        informantSweepCounter++;
        if (informantSweepCounter % INFORMANT_SWEEP_TICKS == 0L) {
            sweepOrphanInformants(event.getServer());
            sweepFinishedQuestStashes(event.getServer());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND
                || event.getLevel().isClientSide
                || !(event.getEntity() instanceof ServerPlayer player)
                || !event.getTarget().getTags().contains(INFORMANT_TAG)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.CONSUME);
        onInformantInteract(player, event.getTarget());
    }

    public static String activeId(net.minecraft.world.entity.player.Player player) {
        List<String> taskIds = activeTaskIds(player);
        return taskIds.isEmpty() ? null : taskIds.get(0);
    }

    public static boolean tasksDisabled(net.minecraft.world.entity.player.Player player) {
        return player != null && player.getPersistentData().getBoolean(TASKS_DISABLED_KEY);
    }

    public static boolean isActive(net.minecraft.world.entity.player.Player player, String taskId) {
        return hasActiveTask(player, taskId);
    }

    /** Only contracts for the deployed destination can be affected by its result. */
    public static int currentRaidTaskCount(ServerPlayer player) {
        return (int) activeTaskIds(player).stream().filter(taskId -> {
            ActiveMeta meta = metaOf(player, taskId);
            return meta != null && taskState(player, taskId).getBoolean(ASSIGNMENT_KEY);
        }).count();
    }

    /**
     * Raid assignments of the current destination whose field work is done:
     * hunt targets are eliminated, territory points are checked, or delivery
     * cargo is ready in the backpack. Delivery counts here before extraction
     * because it opens the raid exits; the final reward still requires the
     * cargo to be handed in.
     */
    public static int completedRaidAssignmentCount(ServerPlayer player, String locationId) {
        if (player == null || locationId == null || locationId.isBlank() || tasksDisabled(player)) {
            return 0;
        }
        int completed = 0;
        for (String taskId : activeTaskIds(player)) {
            CompoundTag data = taskState(player, taskId);
            if (!data.getBoolean(ASSIGNMENT_KEY) || data.getBoolean(UNAVAILABLE_KEY)) continue;
            ActiveMeta meta = metaFromState(data, taskId);
            if (meta == null || ContractRules.isContract(meta.type())
                    || !meta.location().id().equals(locationId)) continue;
            if (isReadyForCompletion(player, meta.type(), taskId, data)) {
                completed++;
            }
        }
        return completed;
    }

    /**
     * Accepted contracts held at once across all tiers, including completed
     * ones waiting for their reward.
     */
    public static int activeContractCount(net.minecraft.world.entity.player.Player player) {
        int count = 0;
        for (Snapshot snapshot : snapshots(player)) {
            if (ContractRules.isContract(ProjectYPdaCatalog.typeOf(snapshot.type()))) {
                count++;
            }
        }
        return count;
    }

    /**
     * Accepted contracts of one progression tier held at once, including
     * completed ones waiting for their reward. Each tier tracks its own
     * capacity independently so T1 and T2 boards never steal slots from each
     * other.
     */
    public static int activeContractCount(net.minecraft.world.entity.player.Player player, int tier) {
        int targetTier = OfferEconomy.contractTier(tier);
        int count = 0;
        for (Snapshot snapshot : snapshots(player)) {
            if (ContractRules.isContract(ProjectYPdaCatalog.typeOf(snapshot.type()))
                    && OfferEconomy.contractTier(snapshot.tier()) == targetTier) {
                count++;
            }
        }
        return count;
    }

    public static Snapshot snapshot(net.minecraft.world.entity.player.Player player) {
        List<Snapshot> snapshots = snapshots(player);
        return snapshots.isEmpty() ? Snapshot.empty() : snapshots.get(0);
    }

    public static List<Snapshot> snapshots(net.minecraft.world.entity.player.Player player) {
        if (tasksDisabled(player)) {
            return List.of();
        }
        migrateLegacySupplyRun(player);
        List<Snapshot> result = new ArrayList<>();
        for (String taskId : activeTaskIds(player)) {
            ActiveMeta meta = metaOf(player, taskId);
            if (meta == null) {
                continue;
            }
            CompoundTag data = taskState(player, taskId);
            if (!ContractRules.isContract(meta.type()) && !data.getBoolean(ASSIGNMENT_KEY)) continue;
            BlockPos target = targetPosition(data);
            result.add(new Snapshot(taskId,
                    Math.max(0, data.getInt(PROGRESS_KEY)),
                    Math.max(0, data.getInt(REQUIRED_KEY)),
                    ContractRules.isContract(meta.type())
                            ? (ContractRules.category(meta.type()) == ProjectYPdaCatalog.Type.CONTRACT_NPC
                                    ? "pda.raidpack.objective.kills" : "pda.raidpack.objective.handin")
                            : data.getString(TARGET_KEY),
                    target == null ? 0 : target.getX(),
                    target == null ? 0 : target.getY(),
                    target == null ? 0 : target.getZ(),
                    target == null ? 0 : targetRadius(meta.type()),
                    snapshotPoints(data, meta.type()),
                    meta.type().name(), meta.factionIndex(), ContractRules.isContract(meta.type()) ? meta.contractTier()
                            : com.raidpack.world.RaidTier.ratingTier(meta.location().id()),
                    meta.baseMoney(), meta.ratingReward(),
                    meta.items(),
                    ContractRules.isContract(meta.type()) ? ""
                            : data.getBoolean(ASSIGNMENT_KEY) ? "RAID" : urgencyOf(data).name(),
                    // Legacy states predate the deadline: they are granted a
                    // fresh regular deadline on their first carry-over raid.
                    ContractRules.isContract(meta.type()) ? 0 : data.getInt(RAIDS_LEFT_KEY),
                    meta.objective().targetId()));
        }
        return List.copyOf(result);
    }

    private static void tickPlayer(ServerPlayer player) {
        if (tasksDisabled(player)) {
            return;
        }
        // The offer board rotates on real time even outside raids; quest
        // objectives only tick inside a raid.
        boolean boardChanged = ProjectYOfferBoard.tick(player);
        if (!AgropromRaid.isActive(player)) {
            if (boardChanged) {
                ProjectYRating.sync(player);
            }
            return;
        }
        migrateLegacySupplyRun(player);

        boolean changed = boardChanged;
        for (String taskId : activeTaskIds(player)) {
            ActiveMeta meta = metaOf(player, taskId);
            if (meta != null && taskState(player, taskId).getBoolean(ASSIGNMENT_KEY)
                    && !ContractRules.isContract(meta.type())
                    && meta.location().id().equals(AgropromRaid.location(player).id())
                    && tickTask(player, taskId, meta.type())) {
                changed = true;
            }
        }
        if (changed || player.serverLevel().getGameTime() % 20L == 0L) {
            ProjectYRating.sync(player);
        }
    }

    private static boolean tickTask(ServerPlayer player, String taskId, ProjectYPdaCatalog.Type type) {
        CompoundTag data = taskState(player, taskId);
        data.putBoolean(FIELD_VISITED_KEY, true);

        boolean changed = false;
        switch (type) {
            case TERRITORY_CHECK -> {
                ListTag points = data.getList(TERRITORY_POINTS_KEY, Tag.TAG_COMPOUND);
                if (points.isEmpty() && hasTarget(data)) {
                    // Legacy in-progress quest from an older save: upgrade it
                    // in place to a single-point variant of the new scheme.
                    BlockPos legacy = targetPosition(data);
                    CompoundTag entry = new CompoundTag();
                    entry.putInt("x", legacy.getX());
                    entry.putInt("y", legacy.getY());
                    entry.putInt("z", legacy.getZ());
                    entry.putBoolean(TERRITORY_CHECKED_KEY, false);
                    points.add(entry);
                    data.put(TERRITORY_POINTS_KEY, points);
                }
                List<TerritoryCheckRules.Point> previous = new ArrayList<>(points.size());
                for (int index = 0; index < points.size(); index++) {
                    CompoundTag point = points.getCompound(index);
                    previous.add(new TerritoryCheckRules.Point(point.getInt("x"), point.getInt("y"),
                            point.getInt("z"), point.getBoolean(TERRITORY_CHECKED_KEY)));
                }
                BlockPos position = player.blockPosition();
                // Visiting a marker verifies it immediately: no hold timer.
                TerritoryCheckRules.Progress progress = TerritoryCheckRules.visit(previous,
                        position.getX(), position.getY(), position.getZ());
                for (int index = 0; index < points.size(); index++) {
                    CompoundTag point = points.getCompound(index);
                    TerritoryCheckRules.Point updated = progress.points().get(index);
                    point.putBoolean(TERRITORY_CHECKED_KEY, updated.checked());
                    changed |= updated.checked() != previous.get(index).checked();
                }
                if (progress.checked() > previous.stream().filter(TerritoryCheckRules.Point::checked).count()) {
                    // A transient field-HUD card plus the removed map marker is
                    // the whole feedback: nothing else has to be watched.
                    ProjectYNotifications.event(player, com.raidpack.network.ShowNotificationPacket.Kind.CHECKPOINT,
                            Component.translatable("pda.raidpack.checkpoint.checked",
                                    progress.checked(), points.size()));
                }
                data.putInt(REQUIRED_KEY, points.size());
                data.putInt(PROGRESS_KEY, progress.checked());
                data.put(TERRITORY_POINTS_KEY, points);
                if (progress.wrongHeight()
                        && player.serverLevel().getGameTime() % 100L == 0L) {
                    // The point may sit on a roof or a mound: without this hint
                    // walking through the marker silently does nothing.
                    player.displayClientMessage(Component.translatable("pda.raidpack.assignments.wrong_height"), true);
                }
            }
            case SQUAD_HUNT -> {
                // The hunt is complete in the field, but its reward is
                // committed only by onRaidCompleted after extraction.
            }
            case MUTANT_HUNT -> {
                // The pack materializes only when the player comes near the
                // marked point: the raid-start anchor usually sits in chunks
                // that are untouched at that moment, and entities force-spawned
                // there never appear in the world (same rule the raid life
                // simulation obeys with its VIRTUAL groups). Deaths are
                // counted by onQuestMutantDeath and the reward is committed by
                // onRaidCompleted after extraction.
                if (data.getInt(REMAINING_KEY) > 0 && readEntityIds(data).isEmpty()) {
                    trySpawnQuestMutantPack(player, taskId, data);
                }
            }
            case HUNTER_HUNT -> {
                // The elite is materialized only when the player comes near the
                // marked point, exactly like the mutant pack: raid-start anchors
                // often sit in chunks that are not live yet, and entities
                // force-spawned there never appear in the world.
                if (data.getInt(REMAINING_KEY) > 0 && readEntityIds(data).isEmpty()) {
                    trySpawnQuestHunter(player, taskId, data);
                }
            }
            case STASH_RAID -> {
                ItemStack cargo = findQuestItem(player, taskId);
                if (!cargo.isEmpty()) {
                    if (data.getInt(PROGRESS_KEY) != 1) {
                        data.putInt(PROGRESS_KEY, 1);
                        changed = true;
                    }
                    // The opened stash stays in the world until the raid ends:
                    // taking the cargo must not steal the bonus loot from the
                    // player. Raid-end cleanup owns its lifetime.
                }
            }
            case INFORMANT_EXTRACTION -> {
                if (hasQuestPda(player, taskId)) {
                    if (data.getInt(PROGRESS_KEY) != 1) {
                        data.putInt(PROGRESS_KEY, 1);
                        changed = true;
                    }
                }
            }
            case POTERYASHKA -> {
                ItemStack containerStack = findQuestContainer(player, taskId);
                if (!containerStack.isEmpty()) {
                    if (data.getInt(PROGRESS_KEY) != 1) {
                        data.putInt(PROGRESS_KEY, 1);
                        changed = true;
                    }
                    // The container is safe in the inventory, but the body
                    // must stay in the world: it is removed only by the
                    // raid-end cleanup, like any other corpse.
                } else {
                    // The body may expire (lifetime/cap) before the loot is
                    // taken: reset the progress so the quest becomes
                    // completable again on the next raid (a new body spawns).
                    if (readEntityIds(data).stream()
                            .noneMatch(id -> findEntity(player.getServer(), id) != null)) {
                        if (data.getInt(PROGRESS_KEY) != 0) {
                            data.putInt(PROGRESS_KEY, 0);
                            changed = true;
                        }
                    }
                }
            }
            case ARTIFACT_DELIVERY -> {
                ItemStack artefactStack = findQuestArtefact(player, taskId);
                if (!artefactStack.isEmpty()) {
                    if (data.getInt(PROGRESS_KEY) != 1) {
                        data.putInt(PROGRESS_KEY, 1);
                        changed = true;
                    }
                    // Artefact is safe in the inventory: its ItemEntity copy
                    // (or the ground spawn) is no longer needed in the world.
                    discardStoredEntities(player, data);
                } else {
                    BlockPos artefact = artefactPosition(data);
                    if (artefact != null) {
                        changed |= tickArtefactHints(player, data, artefact);
                    }
                }
            }
        }
        if (data.getBoolean(UNAVAILABLE_KEY)) {
            cleanupEntities(player, data);
            removeTaskState(player, taskId);
            return true;
        }
        // Delivery progress is a live inventory check, including dropping/transferring the cargo.
        if (RaidAssignmentRules.delivery(type)) {
            int progress = isReadyForCompletion(player, type, taskId, data) ? 1 : 0;
            changed |= data.getInt(PROGRESS_KEY) != progress;
            data.putInt(PROGRESS_KEY, progress);
        }
        putTaskState(player, taskId, data);
        return changed;
    }

    private static boolean isReadyForCompletion(ServerPlayer player,
                                                ProjectYPdaCatalog.Type type,
                                                String taskId,
                                                CompoundTag data) {
        return switch (type) {
            case TERRITORY_CHECK -> territoryPointsChecked(data);
            case SQUAD_HUNT, MUTANT_HUNT, HUNTER_HUNT -> data.getInt(REMAINING_KEY) <= 0;
            case STASH_RAID -> hasQuestItem(player, taskId);
            case INFORMANT_EXTRACTION -> hasQuestPda(player, taskId);
            case POTERYASHKA -> hasQuestContainer(player, taskId);
            case ARTIFACT_DELIVERY -> hasQuestArtefact(player, taskId);
            default -> false;
        };
    }

    private static void failToStart(ServerPlayer player, String taskId, String reason) {
        CompoundTag data = taskState(player, taskId);
        cleanupEntities(player, data);
        removeTaskState(player, taskId);
        com.mojang.logging.LogUtils.getLogger().warn("Raid assignment {} unavailable: {}", taskId, reason);
    }

    /** Reads the stored urgency; legacy saves without the key count as regular. */
    private static ProjectYPdaCatalog.Urgency urgencyOf(CompoundTag data) {
        ProjectYPdaCatalog.Urgency urgency = data.contains(URGENCY_KEY)
                ? ProjectYPdaCatalog.Urgency.byName(data.getString(URGENCY_KEY)) : null;
        return urgency == null ? ProjectYPdaCatalog.Urgency.REGULAR : urgency;
    }

    private static LootBackpackEntity spawnQuestStash(ServerLevel level, ServerPlayer owner,
                                                        String taskId, BlockPos position) {
        if (position == null) {
            return null;
        }
        LootBackpackEntity backpack = ExampleMod.LOOT_BACKPACK.get().create(level);
        if (backpack == null) {
            return null;
        }
        backpack.setPos(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D);
        backpack.setLootOwner(owner.getUUID());
        backpack.setRaidId(AgropromRaid.RAID_ID);
        backpack.setQuestId(taskId);
        backpack.setCustomName(Component.translatable("entity.raidpack.lost_backpack"));
        backpack.setItem(0, questItem(taskId));
        ActiveMeta meta = metaOf(owner, taskId);
        QuestStashLoot.fillExtra(backpack, level.random,
                meta == null ? ProjectYPdaCatalog.QUEST_LOCATION : meta.location());
        return level.addFreshEntity(backpack) ? backpack : null;
    }

    private static InformantEntity spawnInformant(ServerLevel level, ServerPlayer owner,
                                                   String taskId, BlockPos position) {
        if (position == null) {
            return null;
        }
        InformantEntity informant = ExampleMod.INFORMANT.get().create(level);
        if (informant == null) {
            return null;
        }
        informant.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D,
                level.random.nextFloat() * 360.0F, 0.0F);
        informant.setInvulnerable(true);
        informant.setPersistenceRequired();
        informant.addTag(INFORMANT_TAG);
        informant.getPersistentData().putString(QUEST_ENTITY_TASK_KEY, taskId);
        informant.getPersistentData().putUUID(QUEST_ENTITY_OWNER_KEY, owner.getUUID());
        informant.applyInformantName(Component.translatable("pda.raidpack.informant.name").getString());
        return level.addFreshEntity(informant) ? informant : null;
    }

    /**
     * Spawns a physical NPC corpse of a lost stalker with the quest artifact
     * container inside its loot. The player must open the body and take the
     * container, then extract it to the shelter.
     */
    private static NpcCorpseEntity spawnQuestCorpse(ServerLevel level, String taskId,
                                                    BlockPos position) {
        if (position == null) {
            return null;
        }
        NpcCorpseEntity corpse = CorpseContent.NPC_CORPSE.get().create(level);
        if (corpse == null) {
            return null;
        }
        corpse.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D,
                level.random.nextFloat() * 360.0F, 0.0F);
        // Default presentation data: no killed operator is behind this body.
        corpse.launch(Vec3.ZERO);
        corpse.setCustomName(Component.translatable("entity.raidpack.lost_stalker"));
        corpse.getPersistentData().putString(QUEST_ENTITY_TASK_KEY, taskId);
        corpse.setItem(0, questContainer(taskId));
        return level.addFreshEntity(corpse) ? corpse : null;
    }

    /**
     * Picks a random surface column from the whole raid boundary. No quest
     * point annotation is required; the boundary is the only map contract.
     * Candidates are rejected unless they offer dry, standable ground with
     * free body space: heightmap-only selection used to drop objectives into
     * water or onto building roofs where field entities became unreachable.
     * Anomaly hazard footprints are rejected as well so no objective spawns
     * inside an anomaly zone or a spawned field.
     */
    public static BlockPos randomPositionInRaid(ServerLevel level) {
        return randomPositionInRaid(level, AgropromRaid.RAID_BOUNDARY_ID);
    }

    public static BlockPos randomPositionInRaid(ServerPlayer player) {
        return randomPositionInRaid(player.serverLevel(), AgropromRaid.location(player).boundaryId());
    }

    private static BlockPos randomPositionInRaid(ServerLevel level, String boundaryId) {
        String dimensionId = dimensionId(level);
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        ZoneRegion boundary = regions.find(boundaryId).orElse(null);
        if (boundary == null) {
            return null;
        }

        int width = boundary.sizeX();
        int depth = boundary.sizeZ();
        if (width <= 0 || depth <= 0) {
            return null;
        }
        ZoneRegion safeZone = regions.find(AgropromRaid.SAFE_ZONE_ID).orElse(null);
        // Objectives must also stay out of anomaly hazards: zone footprints,
        // spawned raid fields, wand singles and legacy editor regions.
        List<ZoneRegion> anomalyHazards = AnomalyManager.hazardRegions(level);
        for (int attempt = 0; attempt < RANDOM_POSITION_ATTEMPTS; attempt++) {
            int x = boundary.min().getX() + level.random.nextInt(width);
            int z = boundary.min().getZ() + level.random.nextInt(depth);
            BlockPos column = new BlockPos(x, boundary.min().getY(), z);
            if (!boundary.containsHorizontal(dimensionId, column)
                    || (safeZone != null && safeZone.containsHorizontal(dimensionId, column))
                    || (safeZone != null && safeZoneDistance(safeZone, x, z) < SAFE_ZONE_CLEARANCE)
                    || RaidSpawnSafety.protectedCharacterSpawn(level, column)) {
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos position = new BlockPos(x, y, z);
            if (!insideAnomalyHazard(anomalyHazards, dimensionId, position)
                    && level.getWorldBorder().isWithinBounds(position) && isStandableSpawn(level, position)) {
                return position;
            }
        }
        return null;
    }

    /**
     * Horizontal distance from a column to the safe-zone border: zero inside,
     * otherwise the gap to the nearest edge of the bounding box that contains
     * the actual (box or polygon) zone shape.
     */
    private static double safeZoneDistance(ZoneRegion safeZone, int x, int z) {
        BlockPos min = safeZone.min();
        BlockPos max = safeZone.max();
        double dx = Math.max(Math.max(min.getX() - x, x - max.getX()), 0.0D);
        double dz = Math.max(Math.max(min.getZ() - z, z - max.getZ()), 0.0D);
        return Math.hypot(dx, dz);
    }

    /** Whether a 3D position falls into one of the anomaly hazards (box regions respect Y). */
    private static boolean insideAnomalyHazard(List<ZoneRegion> hazards, String dimensionId,
                                               BlockPos position) {
        for (ZoneRegion hazard : hazards) {
            if (AnomalyManager.containsHazardRegion(hazard, dimensionId, position)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Selects a complete district; retries another district instead of
     * spreading points across the whole map. Points are intentionally far
     * apart and the district itself is wide, so the run between them is the
     * objective.
     */
    private static List<BlockPos> randomTerritoryPoints(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        ZoneRegion boundary = regions.find(AgropromRaid.location(player).boundaryId()).orElse(null);
        if (boundary == null) {
            return List.of();
        }
        ZoneRegion safeZone = regions.find(AgropromRaid.SAFE_ZONE_ID).orElse(null);
        String dimension = dimensionId(level);
        List<ZoneRegion> anomalyHazards = AnomalyManager.hazardRegions(level);
        int radius = TerritoryCheckRules.AREA_RADIUS;
        for (int district = 0; district < TERRITORY_DISTRICT_ATTEMPTS; district++) {
            BlockPos center = randomPositionInRaid(player);
            if (center == null) {
                return List.of();
            }
            List<BlockPos> targets = new ArrayList<>(TERRITORY_POINT_COUNT);
            List<TerritoryCheckRules.Point> selected = new ArrayList<>(TERRITORY_POINT_COUNT);
            targets.add(center);
            selected.add(new TerritoryCheckRules.Point(center.getX(), center.getY(), center.getZ(), false));
            for (int attempt = 0; attempt < RANDOM_POSITION_ATTEMPTS; attempt++) {
                int x = center.getX() + level.random.nextInt(radius * 2 + 1) - radius;
                int z = center.getZ() + level.random.nextInt(radius * 2 + 1) - radius;
                if (!TerritoryCheckRules.fitsArea(x, z, center.getX(), center.getZ(), selected)) {
                    continue;
                }
                BlockPos column = new BlockPos(x, boundary.min().getY(), z);
                if (!boundary.containsHorizontal(dimension, column)
                        || (safeZone != null && safeZone.containsHorizontal(dimension, column))
                        || (safeZone != null
                        && safeZoneDistance(safeZone, x, z) < SAFE_ZONE_CLEARANCE)) {
                    continue;
                }
                BlockPos point = new BlockPos(x,
                        level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                if (insideAnomalyHazard(anomalyHazards, dimension, point)
                        || !level.getWorldBorder().isWithinBounds(point) || !isStandableSpawn(level, point)) {
                    continue;
                }
                targets.add(point);
                selected.add(new TerritoryCheckRules.Point(x, point.getY(), z, false));
                if (targets.size() == TERRITORY_POINT_COUNT) {
                    return List.copyOf(targets);
                }
            }
        }
        return List.of();
    }

    /**
     * A quest objective point must be dry, flat solid ground with room for a
     * body. Water columns are excluded (MOTION_BLOCKING_NO_LEAVES treats the
     * water surface as the top block), and columns whose neighbourhood drops
     * away are rejected: tree trunks and cliff edges pass a single-column
     * check but spawned entities fall off them as soon as they tick.
     */
    public static boolean isStandableSpawn(ServerLevel level, BlockPos position) {
        if (level == null || position == null) {
            return false;
        }
        BlockPos below = position.below();
        if (!level.getFluidState(position).isEmpty()
                || !level.getFluidState(position.above()).isEmpty()) {
            return false;
        }
        if (!level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP)) {
            return false;
        }
        net.minecraft.world.phys.AABB body = new net.minecraft.world.phys.AABB(
                position.getX() + 0.3D, position.getY(), position.getZ() + 0.3D,
                position.getX() + 0.7D, position.getY() + 1.9D, position.getZ() + 0.7D);
        if (!level.noCollision(body)) {
            return false;
        }
        // The surface must be locally flat: a tree-trunk top or an outcrop
        // stands far above the surrounding ground under the canopy.
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int neighbourY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        position.getX() + dx, position.getZ() + dz);
                if (Math.abs(neighbourY - position.getY()) > SPAWN_FLATNESS_TOLERANCE) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Returns whether a horizontal position belongs to the active raid area. */
    public static boolean isInsideRaid(ServerLevel level, BlockPos position) {
        if (level == null || position == null) {
            return false;
        }
        return ZoneRegionStore.get(level).find(AgropromRaid.RAID_BOUNDARY_ID)
                .map(boundary -> boundary.containsHorizontal(dimensionId(level), position))
                .orElse(false);
    }

    public static boolean isInsideRaid(ServerPlayer player, BlockPos position) {
        return position != null && ZoneRegionStore.get(player.serverLevel())
                .find(AgropromRaid.location(player).boundaryId())
                .map(boundary -> boundary.containsHorizontal(dimensionId(player.serverLevel()), position))
                .orElse(false);
    }

    public static String formatTarget(BlockPos position) {
        return "X=" + position.getX() + " Y=" + position.getY() + " Z=" + position.getZ();
    }

    private static ItemStack questItem(String taskId) {
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.getOrCreateTag().putString(ITEM_TASK_KEY, taskId);
        // The binding tag stays unique per accepted offer; the visible name
        // is shared so parallel stash quests read the same in the inventory.
        stack.setHoverName(Component.translatable("item.raidpack.stash_cargo"));
        return stack;
    }

    private static boolean hasQuestItem(ServerPlayer player, String taskId) {
        return !findQuestItem(player, taskId).isEmpty();
    }

    private static ItemStack findQuestItem(ServerPlayer player, String taskId) {
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            ItemStack stack = ProjectYBackpackInventory.of(player).getItem(slot);
            if (isQuestItem(stack, taskId)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private static boolean hasQuestPda(ServerPlayer player, String taskId) {
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            ItemStack stack = ProjectYBackpackInventory.of(player).getItem(slot);
            CompoundTag tag = stack.getTag();
            if (stack.is(ExampleMod.QUEST_PDA.get()) && tag != null
                    && taskId.equals(tag.getString(ITEM_TASK_KEY))) {
                return true;
            }
        }
        return false;
    }

    private static void consumeQuestItem(ServerPlayer player, String taskId) {
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            if (isQuestItem(ProjectYBackpackInventory.of(player).getItem(slot), taskId)) {
                ProjectYBackpackInventory.of(player).getItem(slot).shrink(1);
                ProjectYBackpackInventory.of(player).setChanged();
                return;
            }
        }
    }

    private static void consumeQuestPda(ServerPlayer player, String taskId) {
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            ItemStack stack = ProjectYBackpackInventory.of(player).getItem(slot);
            CompoundTag tag = stack.getTag();
            if (stack.is(ExampleMod.QUEST_PDA.get()) && tag != null
                    && taskId.equals(tag.getString(ITEM_TASK_KEY))) {
                stack.shrink(1);
                ProjectYBackpackInventory.of(player).setChanged();
                return;
            }
        }
    }

    private static ItemStack questContainer(String taskId) {
        ItemStack stack = new ItemStack(ExampleMod.ARTIFACT_CONTAINER.get());
        stack.getOrCreateTag().putString(ITEM_TASK_KEY, taskId);
        stack.setHoverName(Component.translatable("item.raidpack.artifact_container_quest"));
        return stack;
    }

    private static boolean isQuestContainer(ItemStack stack, String taskId) {
        CompoundTag tag = stack.getTag();
        return stack.is(ExampleMod.ARTIFACT_CONTAINER.get()) && tag != null
                && taskId.equals(tag.getString(ITEM_TASK_KEY));
    }

    private static boolean hasQuestContainer(ServerPlayer player, String taskId) {
        return !findQuestContainer(player, taskId).isEmpty();
    }

    /** Returns the bound quest container held in the backpack, or an empty stack. */
    private static ItemStack findQuestContainer(ServerPlayer player, String taskId) {
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            ItemStack stack = ProjectYBackpackInventory.of(player).getItem(slot);
            if (isQuestContainer(stack, taskId)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private static void consumeQuestContainer(ServerPlayer player, String taskId) {
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            ItemStack stack = ProjectYBackpackInventory.of(player).getItem(slot);
            if (isQuestContainer(stack, taskId)) {
                stack.shrink(1);
                ProjectYBackpackInventory.of(player).setChanged();
                return;
            }
        }
    }

    /**
     * Rolls one quest artefact with rarity weights: commons dominate, rarities
     * stay possible, an epic is a rare stroke of luck. The stack keeps its
     * original name — the hard part is finding it, not identifying it.
     */
    private static ItemStack rollQuestArtefact(ServerLevel level) {
        List<ArtefactContent.Entry> catalog = ArtefactContent.lootEntries().stream()
                .filter(entry -> entry.definition().price() > 0)
                .toList();
        if (catalog.isEmpty()) {
            return ItemStack.EMPTY;
        }
        int total = 0;
        int[] weights = new int[catalog.size()];
        for (int index = 0; index < catalog.size(); index++) {
            Rarity rarity = catalog.get(index).definition().rarity();
            weights[index] = switch (rarity) {
                case COMMON -> 50;
                case UNCOMMON -> 30;
                case RARE -> 15;
                default -> 5; // EPIC and any future rarity tiers
            };
            total += weights[index];
        }
        int roll = level.random.nextInt(total);
        for (int index = 0; index < catalog.size(); index++) {
            roll -= weights[index];
            if (roll < 0) {
                return ArtefactItem.createFind(catalog.get(index).item().get(), level.random);
            }
        }
        return ItemStack.EMPTY;
    }

    /**
     * Drops the quest artefact on the ground as an unlimited-lifetime item
     * entity bound to the task. It follows the BlowoutAftermath pattern, plus
     * a spawn pulse so a nearby player can spot it in grass.
     */
    private static ItemEntity spawnQuestArtefact(ServerLevel level, ServerPlayer owner,
                                                  String taskId, BlockPos position) {
        if (position == null) {
            return null;
        }
        ItemStack stack = rollQuestArtefact(level);
        if (stack.isEmpty()) {
            return null;
        }
        stack.getOrCreateTag().putString(ITEM_TASK_KEY, taskId);
        ItemEntity artefact = new ItemEntity(level,
                position.getX() + 0.5D, position.getY() + 1.0D, position.getZ() + 0.5D, stack);
        artefact.setDefaultPickUpDelay();
        artefact.setUnlimitedLifetime();
        artefact.getPersistentData().putString(QUEST_ENTITY_TASK_KEY, taskId);
        artefact.getPersistentData().putUUID(QUEST_ENTITY_OWNER_KEY, owner.getUUID());
        if (!level.addFreshEntity(artefact)) {
            return null;
        }
        level.sendParticles(ParticleTypes.END_ROD,
                position.getX() + 0.5D, position.getY() + 1.2D, position.getZ() + 0.5D,
                8, 0.4D, 0.5D, 0.4D, 0.02D);
        return artefact;
    }

    private static void saveArtefactPosition(CompoundTag data, BlockPos position) {
        data.putInt(ARTEFACT_X_KEY, position.getX());
        data.putInt(ARTEFACT_Y_KEY, position.getY());
        data.putInt(ARTEFACT_Z_KEY, position.getZ());
    }

    private static BlockPos artefactPosition(CompoundTag data) {
        if (!data.contains(ARTEFACT_X_KEY, Tag.TAG_INT)
                || !data.contains(ARTEFACT_Y_KEY, Tag.TAG_INT)
                || !data.contains(ARTEFACT_Z_KEY, Tag.TAG_INT)) {
            return null;
        }
        return new BlockPos(data.getInt(ARTEFACT_X_KEY), data.getInt(ARTEFACT_Y_KEY),
                data.getInt(ARTEFACT_Z_KEY));
    }

    /**
     * The map marker only shows the tip zone: a random offset keeps the exact
     * artefact column away from the marker centre while staying inside the
     * advertised radius, so a player walking the whole zone cannot miss it.
     * Angles that would put the advertised circle over the safe-zone base are
     * rejected; when every attempt fails the angle farthest from the base wins.
     */
    private static BlockPos randomSearchCenter(ServerLevel level, BlockPos artefact) {
        ZoneRegion safeZone = ZoneRegionStore.get(level).find(AgropromRaid.SAFE_ZONE_ID).orElse(null);
        double bestAngle = level.random.nextDouble() * Math.PI * 2.0D;
        double bestDistance = Double.NEGATIVE_INFINITY;
        for (int attempt = 0; attempt < ARTEFACT_ZONE_ATTEMPTS; attempt++) {
            double angle = level.random.nextDouble() * Math.PI * 2.0D;
            double distance = ARTEFACT_ZONE_OFFSET_MIN
                    + level.random.nextDouble() * ARTEFACT_ZONE_OFFSET_RANGE;
            int x = (int) Math.round(artefact.getX() + Math.cos(angle) * distance);
            int z = (int) Math.round(artefact.getZ() + Math.sin(angle) * distance);
            if (safeZone == null) {
                return new BlockPos(x, artefact.getY(), z);
            }
            double clearance = safeZoneDistance(safeZone, x, z);
            if (clearance >= ARTEFACT_SEARCH_RADIUS) {
                return new BlockPos(x, artefact.getY(), z);
            }
            if (clearance > bestDistance) {
                bestDistance = clearance;
                bestAngle = angle;
            }
        }
        double distance = ARTEFACT_ZONE_OFFSET_MIN
                + level.random.nextDouble() * ARTEFACT_ZONE_OFFSET_RANGE;
        int x = (int) Math.round(artefact.getX() + Math.cos(bestAngle) * distance);
        int z = (int) Math.round(artefact.getZ() + Math.sin(bestAngle) * distance);
        return new BlockPos(x, artefact.getY(), z);
    }

    private static boolean isQuestArtefact(ItemStack stack, String taskId) {
        CompoundTag tag = stack.getTag();
        if (tag == null) {
            return false;
        }
        if (!taskId.equals(tag.getString(ITEM_TASK_KEY))) {
            return false;
        }
        for (ArtefactContent.Entry entry : ArtefactContent.entries()) {
            if (stack.is(entry.item().get())) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasQuestArtefact(ServerPlayer player, String taskId) {
        return !findQuestArtefact(player, taskId).isEmpty();
    }

    /** Returns the bound quest artefact held in the backpack, or an empty stack. */
    private static ItemStack findQuestArtefact(ServerPlayer player, String taskId) {
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            ItemStack stack = ProjectYBackpackInventory.of(player).getItem(slot);
            if (isQuestArtefact(stack, taskId)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private static void consumeQuestArtefact(ServerPlayer player, String taskId) {
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            if (isQuestArtefact(ProjectYBackpackInventory.of(player).getItem(slot), taskId)) {
                ProjectYBackpackInventory.of(player).getItem(slot).shrink(1);
                ProjectYBackpackInventory.of(player).setChanged();
                return;
            }
        }
    }

    /**
     * Only visual searching aid: a faint end-rod pulse marks the artefact
     * column while the player sweeps the advertised zone (BlowoutAftermath
     * style), repeating faster inside detector range. No chat hints, no
     * distance readouts — the player must find the exact spot on their own.
     */
    private static boolean tickArtefactHints(ServerPlayer player, CompoundTag data,
                                              BlockPos artefact) {
        ServerLevel level = player.serverLevel();
        long gameTime = level.getGameTime();
        long dx = (long) player.blockPosition().getX() - artefact.getX();
        long dz = (long) player.blockPosition().getZ() - artefact.getZ();
        long distanceSqr = dx * dx + dz * dz;
        if (distanceSqr > (long) ARTEFACT_SEARCH_RADIUS * ARTEFACT_SEARCH_RADIUS
                || !hasTarget(data)) {
            return false;
        }
        boolean near = distanceSqr <= (long) ARTEFACT_HINT_RADIUS * ARTEFACT_HINT_RADIUS;
        if (near && gameTime % 60L == 0L) {
            level.sendParticles(ParticleTypes.END_ROD,
                    artefact.getX() + 0.5D, artefact.getY() + 1.2D, artefact.getZ() + 0.5D,
                    3, 0.3D, 0.4D, 0.3D, 0.01D);
        } else if (!near && gameTime % 200L == 0L) {
            level.sendParticles(ParticleTypes.END_ROD,
                    artefact.getX() + 0.5D, artefact.getY() + 1.2D, artefact.getZ() + 0.5D,
                    1, 0.2D, 0.4D, 0.2D, 0.0D);
        }
        return false;
    }

    /** Identifies stash cargo for presentation without changing saved quest bindings. */
    public static boolean isStashCargo(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return stack.is(Items.PAPER) && tag != null && !tag.getString(ITEM_TASK_KEY).isEmpty();
    }

    private static boolean isQuestItem(ItemStack stack, String taskId) {
        CompoundTag tag = stack.getTag();
        if (!stack.is(Items.PAPER) || tag == null) {
            return false;
        }
        String itemTask = tag.getString(ITEM_TASK_KEY);
        return taskId.equals(itemTask)
                || (isStashTaskId(taskId) && isStashTaskId(itemTask));
    }

    private static boolean isStashTaskId(String taskId) {
        return STASH_RAID_ID.equals(taskId) || LEGACY_SUPPLY_RUN_ID.equals(taskId);
    }

    private static void saveTargetPosition(CompoundTag data, BlockPos position) {
        data.putInt(TARGET_X_KEY, position.getX());
        data.putInt(TARGET_Y_KEY, position.getY());
        data.putInt(TARGET_Z_KEY, position.getZ());
        data.putString(TARGET_KEY, formatTarget(position));
    }

    private static BlockPos targetPosition(CompoundTag data) {
        if (!data.contains(TARGET_X_KEY, net.minecraft.nbt.Tag.TAG_INT)
                || !data.contains(TARGET_Y_KEY, net.minecraft.nbt.Tag.TAG_INT)
                || !data.contains(TARGET_Z_KEY, net.minecraft.nbt.Tag.TAG_INT)) {
            return null;
        }
        return new BlockPos(data.getInt(TARGET_X_KEY), data.getInt(TARGET_Y_KEY),
                data.getInt(TARGET_Z_KEY));
    }

    /** True when every stored territory-check point is verified. */
    private static boolean territoryPointsChecked(CompoundTag data) {
        ListTag points = data.getList(TERRITORY_POINTS_KEY, Tag.TAG_COMPOUND);
        if (points.isEmpty()) {
            return false;
        }
        for (int index = 0; index < points.size(); index++) {
            if (!points.getCompound(index).getBoolean(TERRITORY_CHECKED_KEY)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Materializes the quest mutant pack once the player is close enough for
     * the anchor chunks to be live and ticking. Retries quietly until the
     * pack stands: a single failure must never strand the quest.
     */
    private static boolean trySpawnQuestMutantPack(ServerPlayer player, String taskId,
                                                   CompoundTag data) {
        BlockPos target = targetPosition(data);
        if (target == null) {
            return false;
        }
        ServerLevel level = player.serverLevel();
        long dx = (long) player.blockPosition().getX() - target.getX();
        long dz = (long) player.blockPosition().getZ() - target.getZ();
        boolean close = dx * dx + dz * dz <= (long) PACK_MATERIALIZE_RADIUS * PACK_MATERIALIZE_RADIUS
                && Math.abs(player.blockPosition().getY() - target.getY()) <= 32;
        if (!close || level.getGameTime() < data.getLong(NEXT_SPAWN_KEY)) {
            return false;
        }
        RaidSquadDirector.SpawnResult result =
                RaidMutantDirector.spawnQuestPack(player, taskId, target);
        if (!result.ok()) {
            recordSpawnFailure(player, taskId, data, result.message());
            return false;
        }
        data.putInt(REQUIRED_KEY, result.memberIds().size());
        data.putInt(REMAINING_KEY, result.memberIds().size());
        data.put(ENTITY_IDS_KEY, writeEntityIds(result.memberIds()));
        return true;
    }

    /**
     * Materializes the single elite predator of the hunter hunt once the
     * player is close enough for the anchor chunks to tick. Retries quietly
     * until the beast stands so a transient spawn failure never strands the
     * objective.
     */
    private static boolean trySpawnQuestHunter(ServerPlayer player, String taskId,
                                               CompoundTag data) {
        BlockPos target = targetPosition(data);
        if (target == null) {
            return false;
        }
        ServerLevel level = player.serverLevel();
        long dx = (long) player.blockPosition().getX() - target.getX();
        long dz = (long) player.blockPosition().getZ() - target.getZ();
        boolean close = dx * dx + dz * dz <= (long) PACK_MATERIALIZE_RADIUS * PACK_MATERIALIZE_RADIUS
                && Math.abs(player.blockPosition().getY() - target.getY()) <= 32;
        if (!close || level.getGameTime() < data.getLong(NEXT_SPAWN_KEY)) {
            return false;
        }
        RaidSquadDirector.SpawnResult result =
                RaidMutantDirector.spawnQuestElite(player, taskId, target);
        if (!result.ok()) {
            recordSpawnFailure(player, taskId, data, result.message());
            return false;
        }
        data.putInt(REQUIRED_KEY, result.memberIds().size());
        data.putInt(REMAINING_KEY, result.memberIds().size());
        data.put(ENTITY_IDS_KEY, writeEntityIds(result.memberIds()));
        return true;
    }

    private static void recordSpawnFailure(ServerPlayer player, String taskId, CompoundTag data, String reason) {
        int attempts = data.getInt(SPAWN_ATTEMPTS_KEY) + 1;
        data.putInt(SPAWN_ATTEMPTS_KEY, attempts);
        data.putLong(NEXT_SPAWN_KEY, player.serverLevel().getGameTime() + 20L);
        if (attempts >= MAX_SPAWN_ATTEMPTS) {
            data.putBoolean(UNAVAILABLE_KEY, true);
            com.mojang.logging.LogUtils.getLogger().warn("Raid assignment {} removed after failed placement: {}", taskId, reason);
        }
    }

    private static int targetRadius(ProjectYPdaCatalog.Type type) {
        return switch (type) {
            case TERRITORY_CHECK -> TERRITORY_TARGET_RADIUS;
            case SQUAD_HUNT, MUTANT_HUNT, HUNTER_HUNT -> 18;
            case STASH_RAID, INFORMANT_EXTRACTION -> 10;
            case POTERYASHKA -> 10;
            case ARTIFACT_DELIVERY -> ARTEFACT_SEARCH_RADIUS;
            default -> 0;
        };
    }

    private static boolean isNearTarget(ServerPlayer player, CompoundTag data, int radius) {
        return isNearTargetHorizontal(player, data, radius)
                && isNearTargetVertical(player, data, radius);
    }

    private static boolean hasTarget(CompoundTag data) {
        return data.contains(TARGET_X_KEY, net.minecraft.nbt.Tag.TAG_INT)
                && data.contains(TARGET_Y_KEY, net.minecraft.nbt.Tag.TAG_INT)
                && data.contains(TARGET_Z_KEY, net.minecraft.nbt.Tag.TAG_INT);
    }

    private static boolean isNearTargetHorizontal(ServerPlayer player, CompoundTag data, int radius) {
        if (!hasTarget(data)) {
            return false;
        }
        long dx = (long) player.blockPosition().getX() - data.getInt(TARGET_X_KEY);
        long dz = (long) player.blockPosition().getZ() - data.getInt(TARGET_Z_KEY);
        return dx * dx + dz * dz <= (long) radius * radius;
    }

    private static boolean isNearTargetVertical(ServerPlayer player, CompoundTag data, int radius) {
        if (!hasTarget(data)) {
            return false;
        }
        return Math.abs((long) player.blockPosition().getY() - data.getInt(TARGET_Y_KEY))
                <= Math.max(3, radius);
    }

    private static String dimensionId(ServerLevel level) {
        return level.dimension().location().toString();
    }

    private static void discardStoredEntities(ServerPlayer player, CompoundTag data) {
        for (UUID id : readEntityIds(data)) {
            Entity entity = findEntity(player.getServer(), id);
            if (entity != null) {
                entity.discard();
            }
        }
    }

    private static void cleanupEntities(ServerPlayer player, CompoundTag data) {
        discardStoredEntities(player, data);
    }

    /**
     * Informants are persistent invulnerable NPCs, so UUID-based cleanup
     * misses any whose chunk is unloaded at the moment a quest fails or is
     * abandoned: after the task state is cleared nobody would ever remove
     * them. The sweep discards every loaded informant that its owner's active
     * task no longer references, which also removes informants stranded by
     * earlier failed raids. Legacy villager informants from older saves match
     * the same tag and are swept as well.
     */
    private static void sweepOrphanInformants(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            List<Entity> orphans = new ArrayList<>();
            for (Entity entity : level.getAllEntities()) {
                if ((entity instanceof InformantEntity || entity instanceof Villager)
                        && entity.getTags().contains(INFORMANT_TAG)
                        && !isReferencedByActiveTask(server, entity)) {
                    orphans.add(entity);
                }
            }
            for (Entity orphan : orphans) {
                orphan.discard();
            }
        }
    }

    /**
     * Quest stashes are exempt from the generic backpack despawn timer so an
     * opened stash stays lootable until the raid ends. Raid-end cleanup
     * removes them by UUID, but a stash whose chunk was unloaded at that
     * moment would survive in the save; the sweep discards such leftovers as
     * soon as their chunk is live again, unless the owning quest still points
     * at this exact backpack. Legacy NPC bags are left to
     * {@link RaidSquadDirector#cleanupLootBackpacks}.
     */
    private static void sweepFinishedQuestStashes(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            List<LootBackpackEntity> orphans = new ArrayList<>();
            for (LootBackpackEntity backpack
                    : level.getEntities(ExampleMod.LOOT_BACKPACK.get(), candidate -> true)) {
                if (backpack.isQuestBackpack() && !isActiveQuestStash(server, backpack)) {
                    orphans.add(backpack);
                }
            }
            for (LootBackpackEntity orphan : orphans) {
                orphan.discard();
            }
        }
    }

    /** True while the stash is the current world objective of a running raid. */
    private static boolean isActiveQuestStash(MinecraftServer server, LootBackpackEntity backpack) {
        UUID ownerId = backpack.getLootOwner();
        String taskId = backpack.getQuestId();
        if (ownerId == null || taskId == null || taskId.isBlank()) {
            return false;
        }
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        if (owner == null || !AgropromRaid.isActive(owner) || !hasActiveTask(owner, taskId)) {
            return false;
        }
        return readEntityIds(taskState(owner, taskId)).contains(backpack.getUUID());
    }

    private static boolean isReferencedByActiveTask(MinecraftServer server, Entity entity) {
        if (!entity.getPersistentData().hasUUID(QUEST_ENTITY_OWNER_KEY)) {
            return false;
        }
        ServerPlayer owner = server.getPlayerList().getPlayer(
                entity.getPersistentData().getUUID(QUEST_ENTITY_OWNER_KEY));
        if (owner == null) {
            return false;
        }
        String taskId = entity.getPersistentData().getString(QUEST_ENTITY_TASK_KEY);
        if (taskId.isBlank() || !hasActiveTask(owner, taskId)) {
            return false;
        }
        return readEntityIds(taskState(owner, taskId)).contains(entity.getUUID());
    }

    private static Entity findEntity(MinecraftServer server, UUID id) {
        if (server == null || id == null) {
            return null;
        }
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(id);
            if (entity != null) {
                return entity;
            }
        }
        return null;
    }

    private static CompoundTag taskStates(net.minecraft.world.entity.player.Player player) {
        return player == null ? new CompoundTag()
                : player.getPersistentData().getCompound(TASK_STATES_KEY);
    }

    /**
     * Renames the legacy {@code supply_run} task state to {@code stash_raid}.
     * The stored world-objective entity ids move with the state, so an
     * in-progress legacy quest keeps its stash and map target after the
     * rebrand. When both keys exist the orphaned legacy objective is removed.
     */
    private static void migrateLegacySupplyRun(net.minecraft.world.entity.player.Player player) {
        if (player == null) {
            return;
        }
        CompoundTag states = player.getPersistentData().getCompound(TASK_STATES_KEY);
        if (!states.contains(LEGACY_SUPPLY_RUN_ID, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            return;
        }
        if (player instanceof ServerPlayer server
                && states.contains(STASH_RAID_ID, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            cleanupEntities(server, states.getCompound(LEGACY_SUPPLY_RUN_ID));
        }
        if (!states.contains(STASH_RAID_ID, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            states.put(STASH_RAID_ID, states.getCompound(LEGACY_SUPPLY_RUN_ID).copy());
        }
        states.remove(LEGACY_SUPPLY_RUN_ID);
        if (states.isEmpty()) {
            player.getPersistentData().remove(TASK_STATES_KEY);
        } else {
            player.getPersistentData().put(TASK_STATES_KEY, states);
        }
    }

    private static boolean hasActiveTask(net.minecraft.world.entity.player.Player player, String taskId) {
        return taskId != null && taskStates(player).contains(taskId, net.minecraft.nbt.Tag.TAG_COMPOUND);
    }

    private static CompoundTag taskState(net.minecraft.world.entity.player.Player player, String taskId) {
        return taskStates(player).getCompound(taskId);
    }

    private static List<String> activeTaskIds(net.minecraft.world.entity.player.Player player) {
        if (player == null) {
            return List.of();
        }
        // Active states are keyed by accepted offer id (plus legacy template
        // ids from older saves), so the key set itself is the source of truth.
        return List.copyOf(new TreeSet<>(taskStates(player).getAllKeys()));
    }

    /**
     * Offer snapshot bound to one active quest. New quests store it in their
     * state on accept; legacy template quests fall back to the catalog entry
     * so old saves keep their original fixed rewards.
     */
    public record ActiveMeta(ProjectYPdaCatalog.Type type, int factionIndex,
                             QuestLocation location,
                             int baseMoney, int ratingReward,
                             List<QuestRewardTable.RewardItem> items, ContractRules.Objective objective, int contractTier) {
        public ActiveMeta(ProjectYPdaCatalog.Type type, int factionIndex, QuestLocation location,
                          int baseMoney, int ratingReward, List<QuestRewardTable.RewardItem> items,
                          ContractRules.Objective objective) {
            this(type, factionIndex, location, baseMoney, ratingReward, items, objective, 1);
        }
        public ActiveMeta(ProjectYPdaCatalog.Type type, int factionIndex, QuestLocation location,
                          int baseMoney, int ratingReward, List<QuestRewardTable.RewardItem> items) {
            this(type, factionIndex, location, baseMoney, ratingReward, items, ContractRules.legacy(type));
        }
    }

    public static ActiveMeta metaOf(net.minecraft.world.entity.player.Player player, String activeId) {
        if (player == null || activeId == null || activeId.isBlank()) {
            return null;
        }
        return metaFromState(taskState(player, activeId), activeId);
    }

    /** Reads the accepted reward snapshot without requiring a live player or world. */
    static ActiveMeta metaFromState(CompoundTag data, String activeId) {
        if (data.contains(STATE_TYPE_KEY, Tag.TAG_STRING)) {
            try {
                ProjectYPdaCatalog.Type type =
                        ProjectYPdaCatalog.Type.valueOf(data.getString(STATE_TYPE_KEY));
                int factionIndex = factionFromState(data);
                if (factionIndex < 0) {
                    return null;
                }
                QuestLocation location = QuestLocation.fromId(data.getString(STATE_LOCATION_KEY));
                ContractRules.Objective objective = ContractRules.read(type, data);
                if (ContractRules.isContract(type) && objective.required() == 0) return null;
                boolean tieredContract = ContractRules.isContract(type) && data.contains(STATE_CONTRACT_TIER_KEY);
                int contractTier = tieredContract && location == QuestLocation.SVALKA
                        && data.getInt(STATE_CONTRACT_TIER_KEY) == 2 ? 2 : 1;
                QuestLocation gearLocation = tieredContract && contractTier < 2
                        ? ContractRules.gearLocation(ContractRules.difficulty(type, objective)) : location;
                return new ActiveMeta(type, factionIndex, location,
                        Math.max(0, data.getInt(STATE_MONEY_KEY)),
                        Math.max(0, data.getInt(STATE_RATING_KEY)),
                        QuestRewardTable.forLocation(readRewardItems(data), gearLocation), objective, contractTier);
            } catch (IllegalArgumentException unknownType) {
                return null;
            }
        }
        ProjectYPdaCatalog.Task legacy = ProjectYPdaCatalog.task(activeId);
        if (legacy == null) {
            return null;
        }
        return new ActiveMeta(legacy.type(), legacy.factionIndex(), ProjectYPdaCatalog.QUEST_LOCATION,
                legacy.moneyReward(), legacy.ratingReward(), List.of());
    }

    /** Current faction id wins; older states fall back to the named-contact index. */
    private static int factionFromState(CompoundTag data) {
        String factionId = data.getString(STATE_FACTION_KEY);
        if (!factionId.isBlank()) {
            return ProjectYPdaCatalog.factionIndex(factionId);
        }
        return ProjectYPdaCatalog.legacyTraderFactionIndex(data.getInt(STATE_TRADER_KEY));
    }

    private static void putTaskState(ServerPlayer player, String taskId, CompoundTag state) {
        CompoundTag states = taskStates(player);
        states.put(taskId, state);
        player.getPersistentData().put(TASK_STATES_KEY, states);
    }

    private static void removeTaskState(ServerPlayer player, String taskId) {
        CompoundTag states = taskStates(player);
        states.remove(taskId);
        if (states.isEmpty()) {
            player.getPersistentData().remove(TASK_STATES_KEY);
        } else {
            player.getPersistentData().put(TASK_STATES_KEY, states);
        }
    }

    private static void clearAllTaskStates(ServerPlayer player) {
        player.getPersistentData().remove(TASK_STATES_KEY);
    }

    private static void clearLegacyActive(CompoundTag data) {
        data.remove(ACTIVE_KEY);
        data.remove(TARGET_KEY);
        data.remove(TARGET_X_KEY);
        data.remove(TARGET_Y_KEY);
        data.remove(TARGET_Z_KEY);
        data.remove(PROGRESS_KEY);
        data.remove(REQUIRED_KEY);
        data.remove(REMAINING_KEY);
        data.remove(FIELD_VISITED_KEY);
        data.remove(ENTITY_IDS_KEY);
    }

    @SubscribeEvent
    public static void onClone(net.minecraftforge.event.entity.player.PlayerEvent.Clone event) {
        CompoundTag source = event.getOriginal().getPersistentData();
        if (source.getBoolean(TASKS_DISABLED_KEY)) {
            event.getEntity().getPersistentData().putBoolean(TASKS_DISABLED_KEY, true);
        }
        if (source.contains(TASK_STATES_KEY, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            event.getEntity().getPersistentData().put(TASK_STATES_KEY,
                    source.getCompound(TASK_STATES_KEY).copy());
        }
    }

    private static ListTag writeRewardItems(List<QuestRewardTable.RewardItem> items) {
        ListTag result = new ListTag();
        if (items == null) {
            return result;
        }
        for (QuestRewardTable.RewardItem item : items) {
            if (item == null || item.catalogId() == null || item.catalogId().isBlank()) {
                continue;
            }
            CompoundTag entry = new CompoundTag();
            entry.putString(STATE_REWARD_ID_KEY, item.catalogId());
            entry.putInt(STATE_REWARD_COUNT_KEY, Math.max(1, item.count()));
            result.add(entry);
            if (result.size() >= OfferEconomy.MAX_REWARD_ITEMS) {
                break;
            }
        }
        return result;
    }

    private static List<QuestRewardTable.RewardItem> readRewardItems(CompoundTag data) {
        List<QuestRewardTable.RewardItem> result = new ArrayList<>();
        ListTag stored = data.getList(STATE_ITEMS_KEY, Tag.TAG_COMPOUND);
        for (int index = 0; index < stored.size()
                && result.size() < OfferEconomy.MAX_REWARD_ITEMS; index++) {
            CompoundTag entry = stored.getCompound(index);
            String rewardId = entry.getString(STATE_REWARD_ID_KEY);
            if (!rewardId.isBlank()) {
                result.add(new QuestRewardTable.RewardItem(rewardId,
                        Math.max(1, entry.getInt(STATE_REWARD_COUNT_KEY))));
            }
        }
        return List.copyOf(result);
    }

    private static ListTag writeEntityIds(List<UUID> ids) {
        ListTag result = new ListTag();
        for (UUID id : ids) {
            if (id != null) {
                result.add(StringTag.valueOf(id.toString()));
            }
        }
        return result;
    }

    private static List<UUID> readEntityIds(CompoundTag data) {
        List<UUID> result = new ArrayList<>();
        ListTag ids = data.getList(ENTITY_IDS_KEY, net.minecraft.nbt.Tag.TAG_STRING);
        for (int index = 0; index < ids.size(); index++) {
            try {
                result.add(UUID.fromString(ids.getString(index)));
            } catch (IllegalArgumentException ignored) {
                // Ignore one malformed objective entity id.
            }
        }
        return result;
    }

    /** Progress units a freshly accepted task starts with, before its field work is issued. */
    private static int initialRequiredCount(ProjectYPdaCatalog.Type type) {
        if (ContractRules.isContract(type)) return ContractRules.required(type);
        return switch (type) {
            case TERRITORY_CHECK -> TERRITORY_POINT_COUNT;
            case SQUAD_HUNT, MUTANT_HUNT -> 3;
            default -> 1;
        };
    }

    /** One field point of a territory-check quest, as seen by clients. */
    public record TaskPoint(int x, int y, int z) {
    }

    /** Pending map targets only; completed field work stays active until extraction. */
    static List<TaskPoint> snapshotPoints(CompoundTag data, ProjectYPdaCatalog.Type type) {
        if (ContractRules.isContract(type)) return List.of();
        int required = data.getInt(REQUIRED_KEY);
        if (required > 0 && data.getInt(PROGRESS_KEY) >= required) {
            return List.of();
        }
        BlockPos target = targetPosition(data);
        if (type != ProjectYPdaCatalog.Type.TERRITORY_CHECK) {
            return target == null ? List.of()
                    : List.of(new TaskPoint(target.getX(), target.getY(), target.getZ()));
        }
        ListTag points = data.getList(TERRITORY_POINTS_KEY, Tag.TAG_COMPOUND);
        if (points.isEmpty()) {
            return target == null ? List.of()
                    : List.of(new TaskPoint(target.getX(), target.getY(), target.getZ()));
        }
        List<TaskPoint> result = new ArrayList<>(points.size());
        for (int index = 0; index < points.size(); index++) {
            CompoundTag point = points.getCompound(index);
            if (point.getBoolean(TERRITORY_CHECKED_KEY)) {
                continue;
            }
            result.add(new TaskPoint(point.getInt("x"), point.getInt("y"), point.getInt("z")));
        }
        return List.copyOf(result);
    }

    public record Snapshot(String activeTaskId, int progress, int required, String targetId,
                           int targetX, int targetY, int targetZ, int targetRadius,
                           List<TaskPoint> points,
                           String type, int factionIndex, int tier, int baseMoney, int ratingReward,
                           List<QuestRewardTable.RewardItem> items,
                           String urgency, int raidsLeft, String contractTarget) {
        public static Snapshot empty() {
            return new Snapshot("", 0, 0, "", 0, 0, 0, 0, List.of(), "", -1, 0, 0, 0, List.of(),
                    "", 0, "");
        }
    }

    public record TaskResult(boolean ok, Component message) {
        public static TaskResult success() {
            return new TaskResult(true, Component.empty());
        }

        public static TaskResult failure(Component message) {
            return new TaskResult(false, message == null ? Component.empty() : message);
        }

        public static TaskResult failure(String message) {
            return failure(message == null ? Component.empty() : Component.literal(message));
        }
    }
}
