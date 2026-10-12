package com.example.examplemod.builder;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.registries.ForgeRegistries;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Server-authoritative validator and applier for local Codex build plans. */
final class BuilderService {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_SELECTION_VOLUME = 32_768;
    private static final int MAX_BLOCKS = 8_192;
    private static final int MAX_PLACEMENTS = 8_192;
    private static final int MAX_ATTEMPTS = 2;
    private static final long PLAN_BUDGET_MS = 300_000;
    /** Долгие запросы к мосту (до десятков минут) не должны занимать общий ForkJoin-пул. */
    private static final java.util.concurrent.ExecutorService WORKER =
            java.util.concurrent.Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "project-y-ai-builder");
                thread.setDaemon(true);
                return thread;
            });
    /**
     * Denylist вместо allowlist (подход Build-For-Me): разрешён любой зарегистрированный блок,
     * включая мебель с block entity и блоки других модов. Запрещены только воздух, жидкости
     * и технически опасные блоки. Полный путь сравниваем по path, чтобы ловить все неймспейсы.
     */
    private static final java.util.Set<String> DENY = java.util.Set.of(
            "bedrock", "barrier",
            "command_block", "chain_command_block", "repeating_command_block",
            "structure_block", "structure_void", "jigsaw",
            "spawner", "trial_spawner",
            "end_portal", "nether_portal", "end_gateway",
            "moving_piston", "piston_head",
            "fire", "soul_fire");
    private static final BuilderQueue<Job> JOBS = new BuilderQueue<>();

    private static final class Job {
        final ServerLevel level;
        final WorldEditSelectionCompat.Selection selection;
        final String request;
        final JsonObject previous;
        BuilderSnapshot snapshot;
        PendingPlan plan;
        Undo undo;
        volatile Thread worker;
        Job(ServerPlayer player, WorldEditSelectionCompat.Selection selection, String request, JsonObject previous) {
            this.level = player.serverLevel(); this.selection = selection; this.request = request;
            this.previous = previous == null ? null : previous.deepCopy();
        }
    }

    private BuilderService() { }

    static boolean request(ServerPlayer player, WorldEditSelectionCompat.Selection selection, String request) {
        return request(player, selection, request, true, null);
    }

    static boolean request(ServerPlayer player, WorldEditSelectionCompat.Selection selection, String request, boolean preview, JsonObject previousPlan) {
        long volume = volume(selection);
        if (volume > MAX_SELECTION_VOLUME) throw new IllegalArgumentException("Выделение слишком большое: " + volume + ", максимум " + MAX_SELECTION_VOLUME);
        if (request.isBlank() || request.length() > 4000) throw new IllegalArgumentException("Описание должно содержать от 1 до 4000 символов");
        var entry = JOBS.offer(player.getUUID(), new Job(player, selection, request, previousPlan));
        player.sendSystemMessage(Component.literal("[AI Builder] Работа #" + entry.id + " добавлена в очередь. Планы ждут одобрения в менеджере [B]."));
        sync(player);
        startNext(player.getServer());
        return true;
    }

    private static void startNext(MinecraftServer server) {
        var entry = JOBS.startNext();
        if (entry == null || !server.isRunning()) return;
        ServerPlayer player = server.getPlayerList().getPlayer(entry.owner);
        Job job = entry.value;
        if (player == null || player.serverLevel() != job.level || !player.hasPermissions(2)) {
            JOBS.complete(entry, BuilderQueue.State.FAILED, "Вернитесь в измерение постройки с правами оператора");
            startNext(server);
            return;
        }
        long started = System.nanoTime();
        JsonObject payload;
        try {
            job.snapshot = new BuilderSnapshot(job.level, job.selection);
            payload = context(player, job.selection, job.request);
            payload.add("scene", job.snapshot.capture());
            payload.add("zcraft_geometry", job.snapshot.catalogGeometry());
            payload.add("framed_catalog", com.example.examplemod.builder.compat.FramedBlocksCompat.catalog());
            if (job.previous != null) payload.add("previous_plan", job.previous.deepCopy());
            entry.detail = "ИИ составляет план; затем проверка геометрии";
            LOGGER.info("[AI Builder] #{} context {} ms, {} chars", entry.id, elapsedMs(started), payload.toString().length());
        } catch (RuntimeException error) {
            job.snapshot = null;
            JOBS.complete(entry, BuilderQueue.State.FAILED, rootMessage(error));
            sync(player);
            startNext(server);
            return;
        }
        sync(player);
        CompletableFuture.supplyAsync(() -> {
            job.worker = Thread.currentThread();
            try {
                if (entry.state == BuilderQueue.State.CANCELLED) throw new IllegalStateException("Работа отменена");
                return attemptPlan(payload, job.selection, entry, server, started);
            } finally { job.worker = null; Thread.interrupted(); }
        }, WORKER).whenComplete((plan, error) -> server.execute(() -> {
            if (!server.isRunning()) return;
            boolean cancelled = entry.state == BuilderQueue.State.CANCELLED;
            if (!JOBS.complete(entry, error == null ? BuilderQueue.State.READY : BuilderQueue.State.FAILED,
                    error == null ? "План готов; одобрите установку" : rootMessage(error))) return;
            if (!cancelled && error == null) job.plan = plan;
            else { job.snapshot = null; job.plan = null; }
            ServerPlayer owner = server.getPlayerList().getPlayer(entry.owner);
            if (owner != null) {
                owner.sendSystemMessage(Component.literal("[AI Builder] #" + entry.id + ": " + entry.detail));
                sync(owner);
            }
            startNext(server);
        }));
    }

    private static long elapsedMs(long fromNanos) { return (System.nanoTime() - fromNanos) / 1_000_000; }

    private static PendingPlan attemptPlan(JsonObject base, WorldEditSelectionCompat.Selection selection,
                                          BuilderQueue.Entry<Job> entry, MinecraftServer server, long startedNanos) {
        List<String> errors = new ArrayList<>();
        String previous = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            if (entry.state == BuilderQueue.State.CANCELLED || Thread.currentThread().isInterrupted() || !server.isRunning())
                throw new IllegalStateException("Работа отменена");
            JsonObject payload = base.deepCopy();
            if (!errors.isEmpty()) {
                JsonObject feedback = new JsonObject(); JsonArray list = new JsonArray(); errors.forEach(list::add);
                feedback.add("errors", list);
                if (previous != null) feedback.addProperty("previous", previous);
                payload.add("feedback", feedback);
            }
            long remaining = PLAN_BUDGET_MS - elapsedMs(startedNanos);
            if (remaining <= 0) throw new IllegalStateException("Лимит времени AI Builder исчерпан (5 минут); уменьшите задачу или выделение");
            payload.addProperty("budget_ms", remaining);
            String raw = BuilderBridge.ask(payload.toString(), remaining);
            LOGGER.info("[AI Builder] #{} attempt {}/{} elapsed {} ms", entry.id, attempt, MAX_ATTEMPTS, elapsedMs(startedNanos));
            try {
                List<Placement> placements = parse(raw, selection);
                JsonObject response = JsonParser.parseString(extractJson(raw)).getAsJsonObject();
                return new PendingPlan(placements, response.has("source_plan") ? response.getAsJsonObject("source_plan") : response,
                        response.has("review") ? response.getAsJsonObject("review") : new JsonObject());
            } catch (ValidationException error) {
                errors.add(error.getMessage()); previous = error.excerpt();
                if (attempt == MAX_ATTEMPTS) throw error;
            }
        }
        throw new IllegalStateException("unreachable");
    }

    private static BuilderQueue.Entry<Job> latest(ServerPlayer player, BuilderQueue.State state) {
        var rows = JOBS.owned(player.getUUID());
        for (int i = rows.size() - 1; i >= 0; i--) if (rows.get(i).state == state) return rows.get(i);
        throw new IllegalArgumentException("Нет работы в нужном состоянии; откройте менеджер [B]");
    }

    static boolean apply(ServerPlayer player) { return apply(player, latest(player, BuilderQueue.State.READY).id); }
    static boolean apply(ServerPlayer player, int id) {
        var entry = JOBS.get(player.getUUID(), id); Job job = entry.value;
        if (entry.state != BuilderQueue.State.READY) throw new IllegalArgumentException("План ещё не готов к одобрению");
        if (job.level != player.serverLevel()) throw new IllegalArgumentException("Вернитесь в измерение плана");
        try {
            job.undo = place(player, job.snapshot, job.plan);
            JOBS.change(entry, BuilderQueue.State.APPLIED, "Установлено " + job.plan.placements().size() + " изменений");
            job.snapshot = null;
        } catch (RuntimeException error) { entry.detail = rootMessage(error); sync(player); throw error; }
        sync(player); return true;
    }

    static boolean undo(ServerPlayer player) { return undo(player, latest(player, BuilderQueue.State.APPLIED).id); }
    static boolean undo(ServerPlayer player, int id) {
        var entry = JOBS.get(player.getUUID(), id); Job job = entry.value;
        if (entry.state != BuilderQueue.State.APPLIED || job.undo == null) throw new IllegalArgumentException("Эту работу нельзя отменить");
        if (job.level != player.serverLevel()) throw new IllegalArgumentException("Вернитесь в измерение постройки");
        job.undo.after().verifyFresh();
        restore(job.undo.before()); job.undo = null; job.plan = null;
        JOBS.change(entry, BuilderQueue.State.UNDONE, "Изменения восстановлены");
        sync(player); return true;
    }

    static boolean revise(ServerPlayer player, String changes) {
        var rows = JOBS.owned(player.getUUID());
        for (int i = rows.size() - 1; i >= 0; i--) {
            var entry = rows.get(i);
            if (entry.state == BuilderQueue.State.READY || entry.state == BuilderQueue.State.APPLIED) return revise(player, entry.id, changes);
        }
        throw new IllegalArgumentException("Сначала добавьте постройку в очередь");
    }
    static boolean revise(ServerPlayer player, int id, String changes) {
        var entry = JOBS.get(player.getUUID(), id); Job job = entry.value;
        if (entry.state != BuilderQueue.State.READY && entry.state != BuilderQueue.State.APPLIED) throw new IllegalArgumentException("Нужен готовый или установленный план");
        if (job.level != player.serverLevel()) throw new IllegalArgumentException("Вернитесь в измерение плана");
        boolean applied = entry.state == BuilderQueue.State.APPLIED;
        String request = job.request + "\nREVISION: " + changes + (applied ? "\nPrevious build is already in the world. Return incremental edits; omit unchanged blocks." : "");
        boolean result = request(player, job.selection, request, true, applied ? null : job.plan.source());
        if (!applied) cancel(player, id);
        return result;
    }

    static boolean discard(ServerPlayer player) { return cancel(player, latest(player, BuilderQueue.State.READY).id); }
    static boolean cancel(ServerPlayer player, int id) {
        var entry = JOBS.get(player.getUUID(), id);
        if (!entry.unfinished()) throw new IllegalArgumentException("Работа уже завершена");
        JOBS.change(entry, BuilderQueue.State.CANCELLED, "Работа отменена");
        Thread worker = entry.value.worker;
        if (worker != null) worker.interrupt();
        entry.value.plan = null; entry.value.snapshot = null;
        sync(player); return true;
    }

    static String status(ServerPlayer player) {
        var rows = JOBS.owned(player.getUUID());
        return rows.isEmpty() ? "Нет работ. /ai <описание>; менеджер [B]" : rows.stream()
                .map(e -> "#" + e.id + " " + e.state + ": " + e.detail).collect(java.util.stream.Collectors.joining("; "));
    }
    static void sync(ServerPlayer player) {
        List<BuilderNetwork.Row> rows = JOBS.owned(player.getUUID()).stream().map(e -> {
            Job job = e.value;
            String location = job.level.dimension().location() + " " + job.selection.min().toShortString() + " → " + job.selection.max().toShortString();
            String detail = e.detail;
            if (job.plan != null && job.plan.review().has("preview_path")) detail += " | Превью: " + job.plan.review().get("preview_path").getAsString();
            return new BuilderNetwork.Row(e.id, job.request, e.state.name(), detail, location,
                    job.plan == null ? 0 : job.plan.placements().size(), e.createdAt, e.finishedAt);
        }).toList();
        BuilderNetwork.send(player, rows);
    }
    static void clearSession() { JOBS.clear(); BuilderSnapshot.clearCaches(); }

    private static Undo place(ServerPlayer player, BuilderSnapshot snapshot, PendingPlan plan) {
        snapshot.verifyFresh();
        ServerLevel level = snapshot.level;
        for (Placement placement : plan.placements()) {
            if (snapshot.entities.containsKey(placement.pos()) && !com.example.examplemod.builder.compat.FramedBlocksCompat.editableExisting(level, placement.pos()))
                throw new IllegalArgumentException("Существующий контейнер/блок с данными защищён: " + placement.pos());
            BlockState original = snapshot.states.get(placement.pos());
            ResourceLocation originalId = original == null ? null : ForgeRegistries.BLOCKS.getKey(original.getBlock());
            if (originalId != null && (denied(originalId) || !original.getFluidState().isEmpty()))
                throw new IllegalArgumentException("Нельзя заменять технический блок или жидкость у " + placement.pos());
        }
        java.util.Set<BlockPos> changedPositions = plan.placements().stream().map(Placement::pos).collect(java.util.stream.Collectors.toSet());
        try {
            // Stage all geometry before survival/neighbor updates, so fill order cannot destroy props.
            for (Placement placement : plan.placements()) {
                BlockState before = level.getBlockState(placement.pos());
                if (!before.equals(placement.state()) && !level.setBlock(placement.pos(), placement.state(), 18))
                    throw new IllegalArgumentException("Не удалось поставить блок у " + placement.pos());
            }
            Map<BlockPos, BlockState> expected = new HashMap<>();
            for (Placement placement : plan.placements()) {
                if (placement.camo() != null) {
                    com.example.examplemod.builder.compat.FramedBlocksCompat.apply(level, placement.pos(), placement.camo());
                    if (!com.example.examplemod.builder.compat.FramedBlocksCompat.matchesGeometry(placement.state(), level.getBlockState(placement.pos())))
                        throw new IllegalArgumentException("Материал изменил форму FramedBlocks у " + placement.pos());
                }
                expected.put(placement.pos(), level.getBlockState(placement.pos()));
            }
            for (Placement placement : plan.placements()) {
                if (!placement.state().isAir() && !placement.state().canSurvive(level, placement.pos()))
                    throw new IllegalArgumentException("Нет опоры/условий для блока у " + placement.pos());
            }
            for (Placement placement : plan.placements()) level.blockUpdated(placement.pos(), placement.state().getBlock());
            for (Placement placement : plan.placements()) {
                if (!level.getBlockState(placement.pos()).equals(expected.get(placement.pos())))
                    throw new IllegalArgumentException("Соседние обновления изменили результат у " + placement.pos());
            }
            for (Placement placement : plan.placements()) if (placement.camo() != null
                    && !placement.camo().equals(com.example.examplemod.builder.compat.FramedBlocksCompat.materialAt(level, placement.pos())))
                throw new IllegalArgumentException("Материал FramedBlocks изменился у " + placement.pos());
            // Existing data blocks must survive neighbor updates as well.
            for (var entry : snapshot.entities.entrySet()) {
                // Explicit FramedBlocks geometry/material edits have no inventory; all other data remains protected.
                if (changedPositions.contains(entry.getKey())) continue;
                var entity = level.getBlockEntity(entry.getKey());
                if (entity == null || !entry.getValue().equals(entity.saveWithFullMetadata()))
                    throw new IllegalArgumentException("Обновления затронули защищённый блок у " + entry.getKey());
            }
            BuilderSnapshot after = new BuilderSnapshot(level, snapshot.selection);
            after.capture();
            player.sendSystemMessage(Component.literal("[AI Builder] Установлено " + plan.placements().size()
                    + " изменений. /ai undo — отменить. Проверка проекта не заменяет осмотр в игре."));
            return new Undo(level, snapshot, after);
        } catch (RuntimeException failure) { restore(snapshot); throw failure; }
    }

    private static void restore(BuilderSnapshot snapshot) {
        for (var entry : snapshot.states.entrySet()) {
            if (!snapshot.level.hasChunkAt(entry.getKey())) throw new IllegalArgumentException("Чанк выгружен; невозможно восстановить участок");
            if (!snapshot.level.getBlockState(entry.getKey()).equals(entry.getValue())) snapshot.level.setBlock(entry.getKey(), entry.getValue(), 18);
        }
        for (var entry : snapshot.entities.entrySet()) {
            var entity = snapshot.level.getBlockEntity(entry.getKey());
            if (entity != null) {
                entity.load(entry.getValue().copy()); entity.setChanged();
                BlockState state = snapshot.level.getBlockState(entry.getKey());
                snapshot.level.sendBlockUpdated(entry.getKey(), state, state, 2);
            }
        }
    }

    private static JsonObject context(ServerPlayer player, WorldEditSelectionCompat.Selection selection, String request) {
        JsonObject root = new JsonObject();
        root.addProperty("request", request);
        root.addProperty("review_mode", "thorough".equalsIgnoreCase(System.getenv("PROJECT_Y_BUILDER_REVIEW")) ? "thorough" : "fast");
        root.addProperty("placement_mode", "strict".equalsIgnoreCase(System.getenv("PROJECT_Y_BUILDER_PLACEMENT")) ? "strict" : "fit");
        root.addProperty("player", player.getGameProfile().getName());
        root.addProperty("dimension", player.serverLevel().dimension().location().toString());
        root.add("min", position(selection.min()));
        root.add("max", position(selection.max()));
        root.add("size", position(new BlockPos(selection.max().getX() - selection.min().getX() + 1,
                selection.max().getY() - selection.min().getY() + 1, selection.max().getZ() - selection.min().getZ() + 1)));
        // Палитра вместо полного каталога: компактный список ставящихся блоков комнаты
        // с частотами. Модель дополняет его своими знаниями ванильных ID; выдуманные ID
        // отсечёт валидация, а retry-loop попросит исправление. Полный дамп реестра на сотни
        // КБ в промпт больше не уходит.
        Map<String, Integer> counts = new HashMap<>();
        BlockPos.betweenClosedStream(selection.min(), selection.max()).forEach(pos -> {
            if (!player.serverLevel().hasChunkAt(pos)) throw new IllegalArgumentException("Участок содержит незагруженные чанки");
            BlockState state = player.serverLevel().getBlockState(pos);
            if (state.isAir()) return;
            ResourceLocation key = ForgeRegistries.BLOCKS.getKey(state.getBlock());
            if (key != null && placeable(state)) counts.merge(key.toString(), 1, Integer::sum);
        });
        JsonArray palette = new JsonArray();
        counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(64)
                .forEach(entry -> {
                    JsonObject item = new JsonObject();
                    item.addProperty("block", entry.getKey());
                    item.addProperty("count", entry.getValue());
                    palette.add(item);
                });
        root.add("palette", palette);
        // Курированный каталог ZCraft (группы + русские названия + хинты) — главный
        // источник ID для модели. Сырой modded_ids урезан до zcraft_decorations:
        // остальные моды модель всё равно не знает, а шум из сотен чужих ID топил план.
        root.add("zcraft_catalog", ZcraftCatalog.toJson().getAsJsonArray("catalog"));
        java.util.Set<String> curated = new java.util.HashSet<>();
        for (var group : root.getAsJsonArray("zcraft_catalog")) {
            var entries = group.getAsJsonObject().getAsJsonArray("blocks");
            for (int index = entries.size() - 1; index >= 0; index--) {
                String text = entries.get(index).getAsJsonObject().get("id").getAsString();
                ResourceLocation key = ResourceLocation.tryParse(text);
                if (key == null || !ForgeRegistries.BLOCKS.containsKey(key)) entries.remove(index);
                else curated.add(text);
            }
        }
        curated.addAll(counts.keySet());
        java.util.TreeSet<String> moddedIds = new java.util.TreeSet<>();
        java.util.TreeMap<String, Block> byId = new java.util.TreeMap<>();
        for (Block block : ForgeRegistries.BLOCKS.getValues()) {
            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(block);
            if (id == null || id.getNamespace().equals("minecraft")) continue;
            if (!id.getNamespace().equals("zcraft_decorations")) continue;
            if (!curated.contains(id.toString())) continue;
            if (!placeable(block.defaultBlockState())) continue;
            moddedIds.add(id.toString());
            byId.put(id.toString(), block);
        }
        JsonArray modded = new JsonArray();
        moddedIds.forEach(modded::add);
        root.add("modded_ids", modded);
        JsonObject moddedProps = new JsonObject();
        java.util.TreeSet<String> namespaces = new java.util.TreeSet<>();
        for (var entry : byId.entrySet()) {
            ResourceLocation id = ResourceLocation.tryParse(entry.getKey());
            if (id != null) namespaces.add(id.getNamespace());
            JsonArray names = new JsonArray();
            for (var property : entry.getValue().getStateDefinition().getProperties())
                names.add(property.getName());
            if (!names.isEmpty()) moddedProps.add(entry.getKey(), names);
        }
        root.add("modded_props", moddedProps);
        JsonArray spaces = new JsonArray();
        namespaces.forEach(spaces::add);
        root.add("modded_namespaces", spaces);
        return root;
    }

    private static boolean denied(ResourceLocation id) {
        return DENY.contains(id.getPath());
    }

    /** Блок можно ставить: не воздух, не жидкость, не из denylist. Мебель с block entity разрешена. */
    private static boolean placeable(BlockState state) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        return id != null && !state.isAir() && state.getFluidState().isEmpty() && !denied(id);
    }

    private static JsonObject position(BlockPos pos) {
        JsonObject result = new JsonObject();
        result.addProperty("x", pos.getX()); result.addProperty("y", pos.getY()); result.addProperty("z", pos.getZ());
        return result;
    }

    /**
     * Двухпроходная валидация. Первый проход собирает ВСЕ плохие ID/свойства в одну ошибку,
     * чтобы retry-loop чинил всё за одну итерацию, а не по одному ID на попытку.
     * Второй проход раскрывает двойные блоки (двери, кровати, высокие растения — подход Build-For-Me).
     */
    private static List<Placement> parse(String raw, WorldEditSelectionCompat.Selection selection) {
        if (raw == null || raw.length() > 4_000_000) throw new ValidationException("Размер плана превышен", raw);
        JsonObject root;
        try {
            root = JsonParser.parseString(extractJson(raw)).getAsJsonObject();
        } catch (RuntimeException error) {
            throw new ValidationException("План не JSON (длина " + (raw == null ? 0 : raw.length())
                    + ", начало: " + snippet(raw == null ? "" : raw) + "): " + error.getMessage(), raw);
        }
        try {
            keys(root, java.util.Set.of("blocks", "source_plan", "review"));
        } catch (IllegalArgumentException error) {
            throw new ValidationException(error.getMessage(), raw);
        }
        JsonArray blocks = root.getAsJsonArray("blocks");
        if (blocks == null || blocks.isEmpty() || blocks.size() > MAX_BLOCKS)
            throw new ValidationException("нужно от 1 до " + MAX_BLOCKS + " блоков, получено "
                    + (blocks == null ? 0 : blocks.size()), raw);
        int dx = selection.max().getX() - selection.min().getX();
        int dy = selection.max().getY() - selection.min().getY();
        int dz = selection.max().getZ() - selection.min().getZ();
        List<Resolved> resolved = new ArrayList<>(blocks.size());
        java.util.Set<BlockPos> seen = new java.util.HashSet<>();
        java.util.LinkedHashSet<String> badIds = new java.util.LinkedHashSet<>();
        for (JsonElement item : blocks) {
            JsonObject value;
            try {
                value = item.getAsJsonObject();
                keys(value, java.util.Set.of("x", "y", "z", "block", "properties", "camo"));
            } catch (RuntimeException error) {
                throw new ValidationException("Неверная запись блока: " + error.getMessage(), raw);
            }
            int x;
            int y;
            int z;
            try {
                x = coordinate(value, "x", dx);
                y = coordinate(value, "y", dy);
                z = coordinate(value, "z", dz);
            } catch (IllegalArgumentException error) {
                throw new ValidationException(error.getMessage(), raw);
            }
            BlockPos pos = selection.min().offset(x, y, z);
            if (!inside(selection, pos)) throw new ValidationException("блок выходит за выделение: " + pos, raw);
            if (!seen.add(pos)) throw new ValidationException("Повтор координат " + pos, raw);
            String idText;
            try {
                idText = string(value.get("block"));
            } catch (IllegalArgumentException error) {
                throw new ValidationException("Поле block должно быть строкой вида modid:path", raw);
            }
            ResourceLocation id = ResourceLocation.tryParse(idText.trim());
            Block block = id == null ? null : ForgeRegistries.BLOCKS.getValue(id);
            if (id == null || !ForgeRegistries.BLOCKS.containsKey(id) || block == null
                    || (!placeable(block.defaultBlockState()) && !idText.equals("minecraft:air"))) {
                badIds.add(idText);
                if (badIds.size() > 40) break;
                continue;
            }
            BlockState state = block.defaultBlockState();
            try {
                if (value.has("properties")) {
                    JsonObject properties = value.getAsJsonObject("properties");
                    for (var entry : properties.entrySet()) {
                        var property = block.getStateDefinition().getProperty(entry.getKey());
                        if (property == null) throw new IllegalArgumentException("Неизвестное свойство " + entry.getKey()
                                + " у " + idText);
                        state = setProperty(state, property, string(entry.getValue()));
                    }
                }
                if (!placeable(state) && !idText.equals("minecraft:air")) throw new IllegalArgumentException("Недопустимое состояние " + idText
                        + " (воздух/жидкость/denylist после свойств)");
            } catch (RuntimeException error) {
                throw new ValidationException(error.getMessage(), raw);
            }
            String camo = value.has("camo") ? string(value.get("camo")) : null;
            try {
                if (camo != null) com.example.examplemod.builder.compat.FramedBlocksCompat.validate(idText, camo);
                else if (idText.startsWith("framedblocks:")) throw new IllegalArgumentException("FramedBlocks требует материал camo из каталога");
            } catch (RuntimeException error) { throw new ValidationException(error.getMessage(), raw); }
            resolved.add(new Resolved(pos, state, idText, camo));
        }
        if (!badIds.isEmpty()) {
            List<String> shown = badIds.stream().limit(10).toList();
            throw new ValidationException("Неизвестные или запрещённые блоки (" + badIds.size() + "): "
                    + String.join(", ", shown) + (badIds.size() > 10 ? ", ..." : "")
                    + ". Берите ID из zcraft-каталога в запросе (неймспейс zcraft_decorations), "
                    + "из palette или существующие ванильные minecraft:* для стройки; выдумывать ID запрещено.", raw);
        }
        List<Placement> result = new ArrayList<>(resolved.size());
        for (Resolved entry : resolved) {
            if (entry.camo() != null) result.add(new Placement(entry.pos(), entry.state(), entry.camo()));
            else expand(entry.pos(), entry.state(), entry.idText(), selection, seen, result, raw);
            if (result.size() > MAX_PLACEMENTS)
                throw new ValidationException("Слишком много блоков после раскрытия двойных: лимит " + MAX_PLACEMENTS, raw);
        }
        return result;
    }

    /** Двери, кровати и высокие растения: по одной координате нижней половины ставим обе (как Build-For-Me). */
    private static void expand(BlockPos pos, BlockState state, String idText,
                               WorldEditSelectionCompat.Selection selection, java.util.Set<BlockPos> seen,
                               List<Placement> result, String raw) {
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            if (state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER)
                throw new ValidationException("Укажите только нижнюю половину " + idText, raw);
            BlockPos above = pos.above();
            if (!inside(selection, above))
                throw new ValidationException("Нет места для верхней половины " + idText + " над " + pos, raw);
            if (!seen.add(above))
                throw new ValidationException("Пересечение верхних половин у " + pos, raw);
            result.add(new Placement(pos, state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF,
                    net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER)));
            result.add(new Placement(above, state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF,
                    net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER)));
            return;
        }
        if (state.getBlock() instanceof BedBlock) {
            if (state.getValue(BedBlock.PART) != BedPart.FOOT) throw new ValidationException("Укажите только ножную часть кровати " + idText, raw);
            Direction dir = state.getValue(BedBlock.FACING);
            BlockPos head = pos.relative(dir);
            if (!inside(selection, head))
                throw new ValidationException("Нет места для изголовья кровати " + idText + " у " + pos, raw);
            if (!seen.add(head))
                throw new ValidationException("Пересечение кроватей у " + pos, raw);
            result.add(new Placement(pos, state.setValue(BedBlock.PART, BedPart.FOOT)));
            result.add(new Placement(head, state.setValue(BedBlock.PART, BedPart.HEAD)));
            return;
        }
        result.add(new Placement(pos, state));
    }

    private static boolean inside(WorldEditSelectionCompat.Selection selection, BlockPos pos) {
        return pos.getX() >= selection.min().getX() && pos.getX() <= selection.max().getX()
                && pos.getY() >= selection.min().getY() && pos.getY() <= selection.max().getY()
                && pos.getZ() >= selection.min().getZ() && pos.getZ() <= selection.max().getZ();
    }

    private static void keys(JsonObject value, java.util.Set<String> allowed) {
        if (!allowed.containsAll(value.keySet())) throw new IllegalArgumentException("Неизвестные поля JSON");
    }

    /**
     * Мост отдаёт plain-text финального сообщения Codex, а не гарантированный JSON:
     * снимаем markdown-fences и преамбулы до первого '{'. Зеркалит extractJson() в codex-bridge.mjs.
     */
    private static String extractJson(String raw) {
        String candidate = raw.trim();
        java.util.regex.Matcher fence =
                java.util.regex.Pattern.compile("```(?:json)?\\s*([\\s\\S]*?)```", java.util.regex.Pattern.CASE_INSENSITIVE)
                        .matcher(candidate);
        if (fence.find()) candidate = fence.group(1);
        int start = candidate.indexOf('{');
        int end = candidate.lastIndexOf('}');
        if (start < 0 || end <= start) throw new IllegalArgumentException("В ответе Codex нет JSON-объекта, начало: " + snippet(raw));
        candidate = candidate.substring(start, end + 1);
        return candidate.replaceAll(",\\s*([}\\]])", "$1");
    }

    /** Первые 160 символов ответа для диагностики без дампа всего плана в чат. */
    private static String snippet(String raw) {
        String flat = raw.replaceAll("\\s+", " ");
        return flat.length() <= 160 ? flat : flat.substring(0, 160) + "…";
    }

    private static String string(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
            throw new IllegalArgumentException("Ожидалась строка JSON");
        return value.getAsString();
    }

    private static int coordinate(JsonObject object, String key, int max) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Координата " + key + " должна быть целым числом");
        int number;
        try { number = value.getAsBigDecimal().intValueExact(); }
        catch (ArithmeticException error) { throw new IllegalArgumentException("Координата " + key + " должна быть целым числом"); }
        if (number < 0 || number > max) throw new IllegalArgumentException("Координата вне выделения");
        return number;
    }

    private static <T extends Comparable<T>> BlockState setProperty(BlockState state,
            net.minecraft.world.level.block.state.properties.Property<T> property, String value) {
        return state.setValue(property, property.getValue(value).orElseThrow(() ->
                new IllegalArgumentException("Недопустимое значение " + property.getName() + "=" + value)));
    }

    private static long volume(WorldEditSelectionCompat.Selection selection) {
        return (long) (selection.max().getX() - selection.min().getX() + 1)
                * (selection.max().getY() - selection.min().getY() + 1)
                * (selection.max().getZ() - selection.min().getZ() + 1);
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null) current = current.getCause();
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }

    private record Placement(BlockPos pos, BlockState state, String camo) {
        Placement(BlockPos pos, BlockState state) { this(pos, state, null); }
    }
    private record Undo(ServerLevel level, BuilderSnapshot before, BuilderSnapshot after) { }
    private record Pending(BuilderSnapshot snapshot, PendingPlan plan) { }
    private record PendingPlan(List<Placement> placements, JsonObject source, JsonObject review) { }
    private record Resolved(BlockPos pos, BlockState state, String idText, String camo) { }

    /** Семантическая ошибка плана: retry-loop отправляет её текст Codex как feedback. */
    private static final class ValidationException extends RuntimeException {
        private final String excerpt;

        ValidationException(String message, String raw) {
            super(message);
            String compact = raw == null ? "" : raw;
            try { var json = JsonParser.parseString(compact).getAsJsonObject(); if (json.has("source_plan")) compact = json.get("source_plan").toString(); } catch (RuntimeException ignored) { }
            String flat = compact.replaceAll("\\s+", " ");
            this.excerpt = flat.length() <= 200_000 ? flat : flat.substring(0, 200_000) + "…";
        }

        String excerpt() {
            return excerpt;
        }
    }
}
