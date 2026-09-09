package com.example.examplemod.pda;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.LootBackpackEntity;
import com.example.examplemod.ai.RaidSquadDirector;
import com.example.examplemod.ai.trade.InformantEntity;
import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.inventory.ProjectYPickupRelay;
import com.example.examplemod.network.ProjectYNotifications;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server-authoritative first playable PDA quests.
 *
 * <p>A quest is accepted at the safe zone, its random target is selected
 * immediately, and its world objective is created when the player enters a
 * raid. Progress is earned in the field, but completion and rewards are
 * committed only after a successful extraction.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYQuestDirector {
    public static final String INFORMANT_TAG = "project_y_quest_informant";
    public static final String QUEST_ENTITY_TASK_KEY = "project_y_quest_entity_task";
    public static final String QUEST_ENTITY_OWNER_KEY = "project_y_quest_entity_owner";

    private static final String ACTIVE_KEY = "project_y_quest_active";
    private static final String TASK_STATES_KEY = "project_y_quest_states";
    private static final String TASKS_DISABLED_KEY = "project_y_quest_tasks_disabled";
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
    private static final long TERRITORY_CHECK_TICKS = 10L * 20L;
    private static final int TERRITORY_TARGET_RADIUS = 6;
    private static final int RANDOM_POSITION_ATTEMPTS = 256;
    private static final int SPAWN_FLATNESS_TOLERANCE = 2;
    private static final long INFORMANT_SWEEP_TICKS = 100L;
    private static long informantSweepCounter;

    private ProjectYQuestDirector() {
    }

    /** Accepts one repeatable task while the player is standing in the configured base. */
    public static TaskResult start(ServerPlayer player, String taskId) {
        if (tasksDisabled(player)) {
            return TaskResult.failure("Задания отключены командой сброса. Выполните /projecty pda task enable.");
        }
        ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(taskId);
        if (task == null) {
            return TaskResult.failure("Неизвестное задание: " + taskId);
        }
        if (hasActiveTask(player, task.id())) {
            return TaskResult.failure("Задание уже взято: " + task.id());
        }

        ServerLevel level = player.serverLevel();
        String dimensionId = dimensionId(level);
        ZoneRegion safeZone = ZoneRegionStore.get(level).find(AgropromRaid.SAFE_ZONE_ID).orElse(null);
        if (safeZone == null) {
            return TaskResult.failure("Не найдена сейв-зона. Выполните /projecty zones import.");
        }
        if (!safeZone.contains(dimensionId, player.blockPosition())) {
            return TaskResult.failure("Задание можно принять только в сейв-зоне Агропрома.");
        }
        if (AgropromRaid.isActive(player)) {
            return TaskResult.failure("Примите задание до начала рейда.");
        }
        if (ZoneRegionStore.get(level).find(AgropromRaid.RAID_BOUNDARY_ID).isEmpty()) {
            return TaskResult.failure("Не найдена граница рейда. Выполните /projecty zones import.");
        }

        CompoundTag data = new CompoundTag();
        // The exact objective point is issued when the raid starts; before
        // that the PDA only shows the accepted task without a map marker.
        data.putString(TARGET_KEY, "будет выдана при выходе в рейд");
        data.putInt(PROGRESS_KEY, 0);
        data.putInt(REQUIRED_KEY, requiredTicks(task.type()));
        data.putInt(REMAINING_KEY, task.type() == ProjectYPdaCatalog.Type.SQUAD_HUNT ? 3 : 0);
        data.putBoolean(FIELD_VISITED_KEY, false);
        data.put(ENTITY_IDS_KEY, new ListTag());
        putTaskState(player, task.id(), data);

        ProjectYNotifications.notify(player, "Задание принято: " + task.id()
                + ". Точка выполнения будет выдана при выходе в рейд.");
        ProjectYReputation.sync(player);
        return TaskResult.success();
    }

    /** Creates every accepted world objective immediately after a raid starts. */
    public static void onRaidStarted(ServerPlayer player) {
        if (tasksDisabled(player)) {
            return;
        }

        ServerLevel level = player.serverLevel();
        for (ProjectYPdaCatalog.Task task : ProjectYPdaCatalog.TASKS) {
            if (!hasActiveTask(player, task.id())) {
                continue;
            }

            CompoundTag data = taskState(player, task.id());
            // A task may survive a successful extraction unfinished. Remove
            // the previous raid's world objective before creating its next
            // instance, while keeping the accepted task and its map target.
            cleanupEntities(player, data);
            data.put(ENTITY_IDS_KEY, new ListTag());
            data.putBoolean(FIELD_VISITED_KEY, true);
            if (task.type() == ProjectYPdaCatalog.Type.TERRITORY_CHECK) {
                data.putInt(PROGRESS_KEY, 0);
            }
            switch (task.type()) {
                case TERRITORY_CHECK -> {
                    // Each raid issues a fresh validated objective point, so
                    // the map marker always matches the field objective.
                    BlockPos target = randomPositionInRaid(level);
                    if (target == null) {
                        failToStart(player, task.id(), "Не удалось выбрать зону проверки.");
                        continue;
                    }
                    saveTargetPosition(data, target);
                    ProjectYNotifications.notify(player, "Цель: проверить точку " + formatTarget(target)
                            + ". Оставайтесь рядом 10 секунд.");
                }
                case SQUAD_HUNT -> {
                    BlockPos target = randomPositionInRaid(level);
                    if (target == null) {
                        failToStart(player, task.id(), "Не удалось выбрать зону охоты.");
                        continue;
                    }
                    saveTargetPosition(data, target);
                    RaidSquadDirector.SpawnResult result =
                            RaidSquadDirector.spawnQuestSquad(player, task.id(), target);
                    if (!result.ok()) {
                        failToStart(player, task.id(), result.message());
                        continue;
                    }
                    data.putInt(REQUIRED_KEY, result.memberIds().size());
                    data.putInt(REMAINING_KEY, result.memberIds().size());
                    data.put(ENTITY_IDS_KEY, writeEntityIds(result.memberIds()));
                    data.putString(TARGET_KEY, result.targetId());
                    ProjectYNotifications.notify(player, "На карте замечен отряд. Уничтожьте всех: "
                            + result.memberIds().size() + " бойца.");
                }
                case SUPPLY_DELIVERY -> {
                    BlockPos spawn = randomPositionInRaid(level);
                    if (spawn == null) {
                        failToStart(player, task.id(), "Не удалось выбрать точку груза.");
                        continue;
                    }
                    LootBackpackEntity backpack = spawnQuestBackpack(level, player, task.id(), spawn);
                    if (backpack == null) {
                        failToStart(player, task.id(), "Не удалось создать рюкзак с заданием.");
                        continue;
                    }
                    saveTargetPosition(data, spawn);
                    data.put(ENTITY_IDS_KEY, writeEntityIds(List.of(backpack.getUUID())));
                    ProjectYNotifications.notify(player, "Полевой рюкзак с грузом отмечен: " + formatTarget(spawn)
                            + ". Заберите его и вынесите в убежище.");
                }
                case INFORMANT_EXTRACTION -> {
                    BlockPos spawn = randomPositionInRaid(level);
                    if (spawn == null) {
                        failToStart(player, task.id(), "Не удалось выбрать точку информатора.");
                        continue;
                    }
                    InformantEntity informant = spawnInformant(level, player, task.id(), spawn);
                    if (informant == null) {
                        failToStart(player, task.id(), "Не удалось создать информатора.");
                        continue;
                    }
                    saveTargetPosition(data, spawn);
                    data.put(ENTITY_IDS_KEY, writeEntityIds(List.of(informant.getUUID())));
                    ProjectYNotifications.notify(player, "Информатор замечен в точке " + formatTarget(spawn)
                            + ". Подойдите и взаимодействуйте с ним.");
                }
            }
            putTaskState(player, task.id(), data);
        }
        ProjectYReputation.sync(player);
    }

    public static TaskResult abandon(ServerPlayer player) {
        List<String> taskIds = activeTaskIds(player);
        if (taskIds.isEmpty()) {
            return TaskResult.failure("Активных заданий нет.");
        }
        for (String taskId : taskIds) {
            cleanupEntities(player, taskState(player, taskId));
        }
        clearAllTaskStates(player);
        ProjectYNotifications.notify(player, "Активные задания отменены.");
        ProjectYReputation.sync(player);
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
        CompoundTag data = player.getPersistentData();
        ProjectYPdaTasks.reset(player);
        data.putBoolean(TASKS_DISABLED_KEY, true);
        ProjectYNotifications.notify(player,
                "Задания сброшены и отключены. ПДА больше не обновляет их состояние.");
        // Send one empty task snapshot so an already open PDA immediately clears
        // its active/progress/completed state; subsequent quest syncs are empty.
        ProjectYReputation.sync(player);
        return TaskResult.success();
    }

    /** Re-enables the prototype task flow after a test reset. */
    public static TaskResult enable(ServerPlayer player) {
        player.getPersistentData().remove(TASKS_DISABLED_KEY);
        ProjectYNotifications.notify(player, "Задания снова включены.");
        ProjectYReputation.sync(player);
        return TaskResult.success();
    }

    /**
     * Commits objectives completed during the raid after a successful extraction.
     * The player is already back at the safe zone when this method is called.
     */
    public static void onRaidCompleted(ServerPlayer player) {
        if (player == null || tasksDisabled(player)) {
            return;
        }

        List<String> completed = new ArrayList<>();
        for (String taskId : activeTaskIds(player)) {
            ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(taskId);
            if (task == null) {
                continue;
            }

            CompoundTag data = taskState(player, taskId);
            cleanupEntities(player, data);
            if (isReadyForCompletion(player, task, data)) {
                completed.add(taskId);
            } else {
                putTaskState(player, taskId, data);
            }
        }

        for (String taskId : completed) {
            finish(player, taskId);
        }
        ProjectYReputation.sync(player);
    }

    /** Failed raids reset all active quests and remove their world objectives. */
    public static void onRaidFailed(ServerPlayer player) {
        List<String> taskIds = activeTaskIds(player);
        if (taskIds.isEmpty()) {
            return;
        }
        for (String taskId : taskIds) {
            cleanupEntities(player, taskState(player, taskId));
        }
        cleanupEntities(player, player.getPersistentData());
        clearLegacyActive(player.getPersistentData());
        clearAllTaskStates(player);
        ProjectYNotifications.notify(player, "Активные задания провалены ("
                + taskIds.size() + "): " + String.join(", ", taskIds)
                + ". Рейд не завершён эвакуацией.");
        ProjectYReputation.sync(player);
    }

    /** Called by the AI module when one member of a quest squad dies. */
    public static void onQuestSquadMemberDeath(ServerPlayer player, String taskId) {
        if (player == null || taskId == null || !hasActiveTask(player, taskId)) {
            return;
        }
        ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(taskId);
        if (task == null || task.type() != ProjectYPdaCatalog.Type.SQUAD_HUNT) {
            return;
        }

        CompoundTag data = taskState(player, taskId);
        int remaining = Math.max(0, data.getInt(REMAINING_KEY) - 1);
        data.putInt(REMAINING_KEY, remaining);
        data.putInt(PROGRESS_KEY, Math.max(0, data.getInt(REQUIRED_KEY) - remaining));
        ProjectYNotifications.notify(player, "Отряд: осталось бойцов — " + remaining + ".");
        putTaskState(player, taskId, data);
        ProjectYReputation.sync(player);
    }

    /** Hands over the informant's PDA. The informant stays until the raid ends. */
    public static void onInformantInteract(ServerPlayer player, Entity entity) {
        if (!entity.getTags().contains(INFORMANT_TAG)) {
            return;
        }
        String taskId = entity.getPersistentData().getString(QUEST_ENTITY_TASK_KEY);
        ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(taskId);
        if (task == null || task.type() != ProjectYPdaCatalog.Type.INFORMANT_EXTRACTION
                || !hasActiveTask(player, taskId)) {
            ProjectYNotifications.notify(player, "Информатор не связан с вашим текущим заданием.");
            return;
        }
        if (!AgropromRaid.isActive(player)) {
            ProjectYNotifications.notify(player, "Найти информатора можно только во время рейда.");
            return;
        }
        if (hasQuestPda(player, taskId)) {
            ProjectYNotifications.notify(player, "Информатор уже передал ПДА. Вынесите его в убежище.");
            return;
        }

        ItemStack pda = new ItemStack(ExampleMod.QUEST_PDA.get());
        pda.getOrCreateTag().putString(ITEM_TASK_KEY, taskId);
        ItemStack pdaRemainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), pda);
        if (!pdaRemainder.isEmpty()) {
            player.drop(pdaRemainder, false);
        }
        // The informant stays in the world until the raid ends: raid-end
        // cleanup (onRaidCompleted/onRaidFailed) owns its lifetime, so the
        // player can come back and re-read the handover state if needed.
        CompoundTag data = taskState(player, taskId);
        data.putInt(PROGRESS_KEY, 1);
        putTaskState(player, taskId, data);
        ProjectYNotifications.notify(player, "Информатор передал ПДА. Вынесите его в убежище.");
        ProjectYReputation.sync(player);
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

    public static Snapshot snapshot(net.minecraft.world.entity.player.Player player) {
        List<Snapshot> snapshots = snapshots(player);
        return snapshots.isEmpty() ? Snapshot.empty() : snapshots.get(0);
    }

    public static List<Snapshot> snapshots(net.minecraft.world.entity.player.Player player) {
        if (tasksDisabled(player)) {
            return List.of();
        }
        List<Snapshot> result = new ArrayList<>();
        for (String taskId : activeTaskIds(player)) {
            ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(taskId);
            if (task == null) {
                continue;
            }
            CompoundTag data = taskState(player, taskId);
            BlockPos target = targetPosition(data);
            result.add(new Snapshot(taskId,
                    Math.max(0, data.getInt(PROGRESS_KEY)),
                    Math.max(0, data.getInt(REQUIRED_KEY)),
                    data.getString(TARGET_KEY),
                    target == null ? 0 : target.getX(),
                    target == null ? 0 : target.getY(),
                    target == null ? 0 : target.getZ(),
                    target == null ? 0 : targetRadius(task.type())));
        }
        return List.copyOf(result);
    }

    private static void tickPlayer(ServerPlayer player) {
        if (tasksDisabled(player) || !AgropromRaid.isActive(player)) {
            return;
        }

        boolean changed = false;
        for (String taskId : activeTaskIds(player)) {
            ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(taskId);
            if (task != null && tickTask(player, task)) {
                changed = true;
            }
        }
        if (changed || player.serverLevel().getGameTime() % 20L == 0L) {
            ProjectYReputation.sync(player);
        }
    }

    private static boolean tickTask(ServerPlayer player, ProjectYPdaCatalog.Task task) {
        String taskId = task.id();
        CompoundTag data = taskState(player, taskId);
        data.putBoolean(FIELD_VISITED_KEY, true);

        boolean changed = false;
        switch (task.type()) {
            case TERRITORY_CHECK -> {
                boolean horizontal = isNearTargetHorizontal(player, data, TERRITORY_TARGET_RADIUS);
                boolean inside = horizontal && isNearTargetVertical(player, data, TERRITORY_TARGET_RADIUS);
                int current = Math.min((int) TERRITORY_CHECK_TICKS,
                        Math.max(0, data.getInt(PROGRESS_KEY)));
                int next = current >= TERRITORY_CHECK_TICKS
                        ? current : (inside ? current + 1 : 0);
                if (next != current) {
                    data.putInt(PROGRESS_KEY, next);
                    changed = true;
                }
                // Check progress is reported by the field HUD progress panel
                // (StalkerHud), not by per-second chat notifications.
                if (horizontal && !inside && next == 0
                        && player.serverLevel().getGameTime() % 100L == 0L) {
                    // The point may sit on a roof or a mound: without this hint
                    // standing "in the marker" silently does nothing.
                    ProjectYNotifications.notify(player,
                            "Вы у точки проверки, но не на её высоте. Поднимитесь или спуститесь к метке.");
                }
            }
            case SQUAD_HUNT -> {
                // The hunt is complete in the field, but its reward is
                // committed only by onRaidCompleted after extraction.
            }
            case SUPPLY_DELIVERY -> {
                if (hasQuestItem(player, taskId)) {
                    if (data.getInt(PROGRESS_KEY) != 1) {
                        data.putInt(PROGRESS_KEY, 1);
                        ProjectYNotifications.notify(player, "Груз у вас. Теперь вынесите его в убежище.");
                        changed = true;
                    }
                    discardStoredEntities(player, data);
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
        }
        putTaskState(player, taskId, data);
        return changed;
    }

    private static boolean isReadyForCompletion(ServerPlayer player,
                                                 ProjectYPdaCatalog.Task task,
                                                 CompoundTag data) {
        return switch (task.type()) {
            case TERRITORY_CHECK -> data.getInt(PROGRESS_KEY) >= TERRITORY_CHECK_TICKS;
            case SQUAD_HUNT -> data.getInt(REMAINING_KEY) <= 0;
            case SUPPLY_DELIVERY -> hasQuestItem(player, task.id());
            case INFORMANT_EXTRACTION -> hasQuestPda(player, task.id());
        };
    }

    private static void finish(ServerPlayer player, String taskId) {
        CompoundTag data = taskState(player, taskId);
        cleanupEntities(player, data);
        ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(taskId);
        if (task != null && task.type() == ProjectYPdaCatalog.Type.SUPPLY_DELIVERY) {
            consumeQuestItem(player, taskId);
        } else if (task != null
                && task.type() == ProjectYPdaCatalog.Type.INFORMANT_EXTRACTION) {
            consumeQuestPda(player, taskId);
        }
        removeTaskState(player, taskId);
        // Reward feedback is delivered by the core task notification sent
        // inside ProjectYPdaTasks.complete; no extra chat line is needed.
        ProjectYPdaTasks.complete(player, taskId);
    }

    private static void failToStart(ServerPlayer player, String taskId, String reason) {
        CompoundTag data = taskState(player, taskId);
        cleanupEntities(player, data);
        removeTaskState(player, taskId);
        ProjectYNotifications.notify(player, "Задание не запустилось: " + reason);
    }

    private static LootBackpackEntity spawnQuestBackpack(ServerLevel level, ServerPlayer owner,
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
        backpack.setCustomName(Component.literal("РЮКЗАК // ПОЛЕВОЙ ГРУЗ"));
        backpack.setItem(0, questItem(taskId));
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
        informant.applyInformantName("ИНФОРМАТОР");
        return level.addFreshEntity(informant) ? informant : null;
    }

    /**
     * Picks a random surface column from the whole raid boundary. No quest
     * point annotation is required; the boundary is the only map contract.
     * Candidates are rejected unless they offer dry, standable ground with
     * free body space: heightmap-only selection used to drop objectives into
     * water or onto building roofs where field entities became unreachable.
     */
    public static BlockPos randomPositionInRaid(ServerLevel level) {
        String dimensionId = dimensionId(level);
        ZoneRegion boundary = ZoneRegionStore.get(level).find(AgropromRaid.RAID_BOUNDARY_ID).orElse(null);
        if (boundary == null) {
            return null;
        }

        int width = boundary.sizeX();
        int depth = boundary.sizeZ();
        if (width <= 0 || depth <= 0) {
            return null;
        }
        ZoneRegion safeZone = ZoneRegionStore.get(level).find(AgropromRaid.SAFE_ZONE_ID).orElse(null);
        for (int attempt = 0; attempt < RANDOM_POSITION_ATTEMPTS; attempt++) {
            int x = boundary.min().getX() + level.random.nextInt(width);
            int z = boundary.min().getZ() + level.random.nextInt(depth);
            BlockPos column = new BlockPos(x, boundary.min().getY(), z);
            if (!boundary.containsHorizontal(dimensionId, column)
                    || (safeZone != null && safeZone.containsHorizontal(dimensionId, column))) {
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos position = new BlockPos(x, y, z);
            if (level.getWorldBorder().isWithinBounds(position) && isStandableSpawn(level, position)) {
                return position;
            }
        }
        return null;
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

    public static String formatTarget(BlockPos position) {
        return "X=" + position.getX() + " Y=" + position.getY() + " Z=" + position.getZ();
    }

    private static ItemStack questItem(String taskId) {
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.getOrCreateTag().putString(ITEM_TASK_KEY, taskId);
        stack.setHoverName(Component.literal("Полевой груз // " + taskId));
        return stack;
    }

    private static boolean hasQuestItem(ServerPlayer player, String taskId) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (isQuestItem(player.getInventory().getItem(slot), taskId)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasQuestPda(ServerPlayer player, String taskId) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            CompoundTag tag = stack.getTag();
            if (stack.is(ExampleMod.QUEST_PDA.get()) && tag != null
                    && taskId.equals(tag.getString(ITEM_TASK_KEY))) {
                return true;
            }
        }
        return false;
    }

    private static void consumeQuestItem(ServerPlayer player, String taskId) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (isQuestItem(player.getInventory().getItem(slot), taskId)) {
                player.getInventory().getItem(slot).shrink(1);
                player.getInventory().setChanged();
                return;
            }
        }
    }

    private static void consumeQuestPda(ServerPlayer player, String taskId) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            CompoundTag tag = stack.getTag();
            if (stack.is(ExampleMod.QUEST_PDA.get()) && tag != null
                    && taskId.equals(tag.getString(ITEM_TASK_KEY))) {
                stack.shrink(1);
                player.getInventory().setChanged();
                return;
            }
        }
    }

    private static boolean isQuestItem(ItemStack stack, String taskId) {
        CompoundTag tag = stack.getTag();
        return stack.is(Items.PAPER) && tag != null && taskId.equals(tag.getString(ITEM_TASK_KEY));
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

    private static int targetRadius(ProjectYPdaCatalog.Type type) {
        return switch (type) {
            case TERRITORY_CHECK -> TERRITORY_TARGET_RADIUS;
            case SQUAD_HUNT -> 18;
            case SUPPLY_DELIVERY, INFORMANT_EXTRACTION -> 10;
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
        CompoundTag states = taskStates(player);
        List<String> result = new ArrayList<>();
        for (ProjectYPdaCatalog.Task task : ProjectYPdaCatalog.TASKS) {
            if (states.contains(task.id(), net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                result.add(task.id());
            }
        }
        return result;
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

    private static int requiredTicks(ProjectYPdaCatalog.Type type) {
        return type == ProjectYPdaCatalog.Type.TERRITORY_CHECK
                ? (int) TERRITORY_CHECK_TICKS : 1;
    }

    public record Snapshot(String activeTaskId, int progress, int required, String targetId,
                           int targetX, int targetY, int targetZ, int targetRadius) {
        public static Snapshot empty() {
            return new Snapshot("", 0, 0, "", 0, 0, 0, 0);
        }
    }

    public record TaskResult(boolean ok, String message) {
        public static TaskResult success() {
            return new TaskResult(true, "");
        }

        public static TaskResult failure(String message) {
            return new TaskResult(false, message);
        }
    }
}
