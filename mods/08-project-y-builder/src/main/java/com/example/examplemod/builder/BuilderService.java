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
    /**
     * Снимок комнаты (RLE) не отправляется модели, если рун больше этого предела:
     * промпт на десятки тысяч токенов замедляет Codex и повышает шанс сбоя.
     * Вместо снимка уходит palette + флаг geometry_omitted.
     */
    private static final int MAX_SNAPSHOT_RUNS = 4_000;
    private static final int MAX_ATTEMPTS = 3;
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
    private static final Map<UUID, List<Change>> UNDO = new HashMap<>();
    private static final Map<UUID, String> STATES = new HashMap<>();

    private BuilderService() {
    }

    static boolean request(ServerPlayer player, WorldEditSelectionCompat.Selection selection, String request) {
        long volume = volume(selection);
        if (volume > MAX_SELECTION_VOLUME) {
            player.sendSystemMessage(Component.literal("[AI Builder] Выделение слишком большое: " + volume
                    + " блоков, максимум " + MAX_SELECTION_VOLUME + "."));
            return false;
        }
        UUID id = player.getUUID();
        if (STATES.containsKey(id)) {
            player.sendSystemMessage(Component.literal("[AI Builder] Уже выполняется запрос: " + STATES.get(id)));
            return false;
        }
        JsonObject payload;
        long startedNanos = System.nanoTime();
        long contextStart = System.nanoTime();
        try { payload = context(player, selection, request); }
        catch (RuntimeException error) {
            player.sendSystemMessage(Component.literal("[AI Builder] Не удалось прочитать участок: " + error.getMessage()));
            return false;
        }
        LOGGER.info("[AI Builder] timing: подготовка контекста {} мс, промпт {} символов, выделение {} блоков",
                elapsedMs(contextStart), payload.toString().length(), volume);
        STATES.put(id, "ИИ готовит план");
        player.sendSystemMessage(Component.literal("[AI Builder] ИИ готовит план для " + volume + " блоков..."));
        MinecraftServer server = player.getServer();
        CompletableFuture.supplyAsync(() -> attemptPlan(payload, selection, player, startedNanos), WORKER)
                .whenComplete((placements, error) -> server.execute(() -> finish(player, selection, placements, error, startedNanos)));
        return true;
    }

    private static long elapsedMs(long fromNanos) {
        return (System.nanoTime() - fromNanos) / 1_000_000;
    }

    /**
     * Цикл самопочинки (replan/retry, как у SteveAI и mineflayer-свормов): семантические ошибки
     * валидации скармливаются Codex обратно, максимум MAX_ATTEMPTS попыток. Транспортные ошибки
     * моста (таймаут, 502) не повторяются — это не галлюцинация модели, а недоступность Codex.
     */
    private static List<Placement> attemptPlan(JsonObject base, WorldEditSelectionCompat.Selection selection,
                                               ServerPlayer player, long startedNanos) {
        List<String> errors = new ArrayList<>();
        String previous = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            JsonObject payload = base.deepCopy();
            if (!errors.isEmpty()) {
                JsonObject feedback = new JsonObject();
                JsonArray list = new JsonArray();
                errors.forEach(list::add);
                feedback.add("errors", list);
                if (previous != null) feedback.addProperty("previous", previous);
                payload.add("feedback", feedback);
                String last = errors.get(errors.size() - 1);
                int next = attempt;
                player.getServer().execute(() -> player.sendSystemMessage(Component.literal(
                        "[AI Builder] План отклонён валидацией, прошу ИИ исправить (попытка "
                                + next + "/" + MAX_ATTEMPTS + "): " + last)));
            }
            long bridgeStart = System.nanoTime();
            String raw = askBridge(payload);
            LOGGER.info("[AI Builder] timing: попытка {}/{} — Codex {} мс, ответ {} символов, прошло с запроса {} мс",
                    attempt, MAX_ATTEMPTS, elapsedMs(bridgeStart), raw == null ? 0 : raw.length(), elapsedMs(startedNanos));
            long parseStart = System.nanoTime();
            try {
                List<Placement> placements = parse(raw, selection);
                LOGGER.info("[AI Builder] timing: валидация и разбор {} мс, блоков к установке {}",
                        elapsedMs(parseStart), placements.size());
                return placements;
            } catch (ValidationException error) {
                errors.add(error.getMessage());
                previous = error.excerpt();
                if (attempt == MAX_ATTEMPTS) throw error;
            }
        }
        throw new IllegalStateException("unreachable");
    }

    static boolean undo(ServerPlayer player) {
        List<Change> changes = UNDO.remove(player.getUUID());
        if (changes == null || changes.isEmpty()) {
            player.sendSystemMessage(Component.literal("[AI Builder] Нет постройки для отмены в этой сессии."));
            return false;
        }
        for (Change change : changes) player.serverLevel().setBlock(change.pos(), change.previous(), 3);
        player.sendSystemMessage(Component.literal("[AI Builder] Отменено: " + changes.size() + " блоков."));
        return true;
    }

    static String status(ServerPlayer player) {
        return STATES.getOrDefault(player.getUUID(), "мост ожидает команду");
    }

    private static void finish(ServerPlayer player, WorldEditSelectionCompat.Selection selection,
                               List<Placement> placements, Throwable error, long startedNanos) {
        STATES.remove(player.getUUID());
        if (error != null) {
            LOGGER.info("[AI Builder] timing: запрос упал после {} мс: {}", elapsedMs(startedNanos), rootMessage(error));
            player.sendSystemMessage(Component.literal("[AI Builder] Не удалось построить: " + rootMessage(error)
                    + " (сырой ответ: config/project-y-builder/last-plan-raw.txt)"));
            return;
        }
        try {
            ServerLevel level = player.serverLevel();
            List<Change> undo = new ArrayList<>(placements.size());
            long placeStart = System.nanoTime();
            for (Placement placement : placements) {
                BlockState before = level.getBlockState(placement.pos());
                undo.add(new Change(placement.pos(), before));
                level.setBlock(placement.pos(), placement.state(), 3);
            }
            LOGGER.info("[AI Builder] timing: установка {} блоков {} мс, всего от запроса {} мс",
                    placements.size(), elapsedMs(placeStart), elapsedMs(startedNanos));
            UNDO.put(player.getUUID(), undo);
            player.sendSystemMessage(Component.literal("[AI Builder] Готово: установлено " + placements.size()
                    + " блоков. /ai undo — отменить."));
        } catch (RuntimeException exception) {
            player.sendSystemMessage(Component.literal("[AI Builder] Не удалось поставить блоки: " + exception.getMessage()));
        }
    }

    private static JsonObject context(ServerPlayer player, WorldEditSelectionCompat.Selection selection, String request) {
        JsonObject root = new JsonObject();
        root.addProperty("request", request);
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
        java.util.TreeSet<String> moddedIds = new java.util.TreeSet<>();
        java.util.TreeMap<String, Block> byId = new java.util.TreeMap<>();
        for (Block block : ForgeRegistries.BLOCKS.getValues()) {
            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(block);
            if (id == null || id.getNamespace().equals("minecraft")) continue;
            if (!id.getNamespace().equals("zcraft_decorations")) continue;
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
        // Exact snapshot, RLE along x, then z, then y. Air is encoded too.
        // Если рун слишком много, снимок не уходит в промпт совсем (geometry_omitted):
        // гигантский JSON замедляет Codex сильнее, чем помогает модели.
        JsonArray statePalette = new JsonArray();
        Map<BlockState, Integer> indices = new java.util.LinkedHashMap<>();
        List<int[]> runs = new ArrayList<>();
        int last = -1, count = 0;
        for (int y = selection.min().getY(); y <= selection.max().getY(); y++)
            for (int z = selection.min().getZ(); z <= selection.max().getZ(); z++)
                for (int x = selection.min().getX(); x <= selection.max().getX(); x++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!player.serverLevel().hasChunkAt(pos)) throw new IllegalArgumentException("Участок содержит незагруженные чанки");
                    BlockState state = player.serverLevel().getBlockState(pos);
                    int index = indices.computeIfAbsent(state, key -> {
                        statePalette.add(describeState(key)); return indices.size();
                    });
                    if (index != last && count > 0) { runs.add(new int[]{last, count}); count = 0; }
                    last = index; count++;
                }
        if (count > 0) runs.add(new int[]{last, count});
        if (runs.size() <= MAX_SNAPSHOT_RUNS) {
            JsonArray stateRuns = new JsonArray();
            for (int[] entry : runs) stateRuns.add(run(entry[0], entry[1]));
            root.add("state_palette", statePalette);
            root.add("geometry_runs", stateRuns);
            root.addProperty("geometry_order", "x fastest, then z, then y; runs are [state_palette_index,count]; includes air");
        } else {
            root.addProperty("geometry_omitted", true);
        }
        return root;
    }

    private static JsonArray run(int index, int count) {
        JsonArray run = new JsonArray(); run.add(index); run.add(count); return run;
    }

    private static JsonObject describeState(BlockState state) {
        JsonObject result = new JsonObject();
        result.addProperty("block", ForgeRegistries.BLOCKS.getKey(state.getBlock()).toString());
        if (!state.getProperties().isEmpty()) {
            JsonObject properties = new JsonObject();
            for (var property : state.getProperties()) describeProperty(state, property, properties);
            result.add("properties", properties);
        }
        return result;
    }

    private static <T extends Comparable<T>> void describeProperty(BlockState state,
            net.minecraft.world.level.block.state.properties.Property<T> property, JsonObject target) {
        target.addProperty(property.getName(), property.getName(state.getValue(property)));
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

    private static String askBridge(JsonObject payload) {
        return BuilderBridge.ask(payload.toString());
    }

    /**
     * Двухпроходная валидация. Первый проход собирает ВСЕ плохие ID/свойства в одну ошибку,
     * чтобы retry-loop чинил всё за одну итерацию, а не по одному ID на попытку.
     * Второй проход раскрывает двойные блоки (двери, кровати, высокие растения — подход Build-For-Me).
     */
    private static List<Placement> parse(String raw, WorldEditSelectionCompat.Selection selection) {
        if (raw == null || raw.length() > 2_000_000) throw new ValidationException("Размер плана превышен", raw);
        JsonObject root;
        try {
            root = JsonParser.parseString(extractJson(raw)).getAsJsonObject();
        } catch (com.google.gson.JsonParseException | IllegalStateException error) {
            throw new ValidationException("План не JSON (длина " + (raw == null ? 0 : raw.length())
                    + ", начало: " + snippet(raw == null ? "" : raw) + "): " + error.getMessage(), raw);
        }
        try {
            keys(root, java.util.Set.of("blocks"));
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
                keys(value, java.util.Set.of("x", "y", "z", "block", "properties"));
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
            // Ловушка неймспейса: модель упорно пишет zcraft_ (с T) вместо
            // zcraft_decorations. Такого неймспейса не существует, поэтому правим
            // детерминированно, а не валим весь план.
            if (id != null && id.getNamespace().equals("zcraft_decorations")) {
                id = ResourceLocation.tryParse("zcraft_decorations:" + id.getPath());
                idText = id == null ? idText : id.toString();
            }
            Block block = id == null ? null : ForgeRegistries.BLOCKS.getValue(id);
            // Опечатки в пути (medicinecabinet_1 вместо medicinecabinet_1):
            // модель игнорирует feedback, поэтому подбираем ближайший реальный
            // путь того же неймспейса при дистанции <= 2.
            if ((id == null || !ForgeRegistries.BLOCKS.containsKey(id) || block == null) && id != null) {
                ResourceLocation fixed = closestPath(id);
                if (fixed != null) {
                    LOGGER.info("[AI Builder] опечатка {} -> {}", id, fixed);
                    id = fixed;
                    idText = fixed.toString();
                    block = ForgeRegistries.BLOCKS.getValue(id);
                }
            }
            if (id == null || !ForgeRegistries.BLOCKS.containsKey(id) || block == null || !placeable(block.defaultBlockState())) {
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
                if (!placeable(state)) throw new IllegalArgumentException("Недопустимое состояние " + idText
                        + " (воздух/жидкость/denylist после свойств)");
            } catch (IllegalArgumentException error) {
                throw new ValidationException(error.getMessage(), raw);
            }
            resolved.add(new Resolved(pos, state, idText));
        }
        if (!badIds.isEmpty()) {
            List<String> shown = badIds.stream().limit(10).toList();
            throw new ValidationException("Неизвестные или запрещённые блоки (" + badIds.size() + "): "
                    + String.join(", ", shown) + (badIds.size() > 10 ? ", ..." : "")
                    + ". Берите ID из zcraft-каталога в запросе (неймспейс zcraft_decorations БЕЗ буквы T), "
                    + "из palette или существующие ванильные minecraft:* для стройки; выдумывать ID запрещено.", raw);
        }
        List<Placement> result = new ArrayList<>(resolved.size());
        for (Resolved entry : resolved) {
            expand(entry.pos(), entry.state(), entry.idText(), selection, seen, result, raw);
            if (result.size() > MAX_PLACEMENTS)
                throw new ValidationException("Слишком много блоков после раскрытия двойных: лимит " + MAX_PLACEMENTS, raw);
        }
        return result;
    }

    /**
     * Ближайший реально зарегистрированный путь того же неймспейса
     * (дистанция Левенштейна &lt;= 2). Только для zcraft_decorations:
     * там модель ошибается чаще всего, а ваниль она знает наизусть.
     */
    private static ResourceLocation closestPath(ResourceLocation wanted) {
        if (!wanted.getNamespace().equals("zcraft_decorations")) return null;
        String path = wanted.getPath();
        if (path.length() < 4) return null;
        ResourceLocation best = null;
        int bestDistance = 3;
        for (ResourceLocation candidate : ForgeRegistries.BLOCKS.getKeys()) {
            if (!candidate.getNamespace().equals("zcraft_decorations")) continue;
            int distance = levenshtein(path, candidate.getPath(), bestDistance);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = candidate;
                if (distance == 0) break;
            }
        }
        return bestDistance <= 2 ? best : null;
    }

    /** Дистанция Левенштейна с ранним выходом при превышении лимита. */
    private static int levenshtein(String left, String right, int limit) {
        int rows = left.length();
        int cols = right.length();
        if (Math.abs(rows - cols) > limit) return limit + 1;
        int[] previous = new int[cols + 1];
        int[] current = new int[cols + 1];
        for (int j = 0; j <= cols; j++) previous[j] = j;
        for (int i = 1; i <= rows; i++) {
            current[0] = i;
            int rowMin = current[0];
            for (int j = 1; j <= cols; j++) {
                int cost = left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(previous[j] + 1, current[j - 1] + 1), previous[j - 1] + cost);
                rowMin = Math.min(rowMin, current[j]);
            }
            if (rowMin > limit) return limit + 1;
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[cols];
    }

    /** Двери, кровати и высокие растения: по одной координате нижней половины ставим обе (как Build-For-Me). */
    private static void expand(BlockPos pos, BlockState state, String idText,
                               WorldEditSelectionCompat.Selection selection, java.util.Set<BlockPos> seen,
                               List<Placement> result, String raw) {
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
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

    private record Placement(BlockPos pos, BlockState state) { }
    private record Change(BlockPos pos, BlockState previous) { }
    private record Resolved(BlockPos pos, BlockState state, String idText) { }

    /** Семантическая ошибка плана: retry-loop отправляет её текст Codex как feedback. */
    private static final class ValidationException extends RuntimeException {
        private final String excerpt;

        ValidationException(String message, String raw) {
            super(message);
            String flat = raw == null ? "" : raw.replaceAll("\\s+", " ");
            this.excerpt = flat.length() <= 2000 ? flat : flat.substring(0, 2000) + "…";
        }

        String excerpt() {
            return excerpt;
        }
    }
}
