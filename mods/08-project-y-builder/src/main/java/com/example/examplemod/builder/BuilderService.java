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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.registries.ForgeRegistries;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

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
    /**
     * Курируемый каталог ZCraft ({@code resources/zcraft-catalog.json}): ID, русское имя,
     * категория применения и хинт. Именно его видит модель, а не сырой дамп реестра
     * с нечитаемыми pinyin-именами. Фильтруется по реально зарегистрированным блокам.
     */
    private static final List<ZcraftEntry> ZCRAFT_CATALOG = loadZcraftCatalog();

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
        BuildContext buildContext;
        long startedNanos = System.nanoTime();
        long contextStart = System.nanoTime();
        try { buildContext = context(player, selection, request); }
        catch (RuntimeException error) {
            player.sendSystemMessage(Component.literal("[AI Builder] Не удалось прочитать участок: " + error.getMessage()));
            return false;
        }
        LOGGER.info("[AI Builder] timing: подготовка контекста {} мс, промпт {} символов, выделение {} блоков",
                elapsedMs(contextStart), buildContext.payload().toString().length(), volume);
        STATES.put(id, "Codex готовит план");
        player.sendSystemMessage(Component.literal("[AI Builder] Codex готовит план для " + volume + " блоков..."));
        MinecraftServer server = player.getServer();
        CompletableFuture.supplyAsync(() -> attemptPlan(buildContext, selection, player, startedNanos), WORKER)
                .whenComplete((plan, error) -> server.execute(() -> finish(player, selection, buildContext, plan, error, startedNanos)));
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
    private static BuildPlan attemptPlan(BuildContext buildContext, WorldEditSelectionCompat.Selection selection,
                                               ServerPlayer player, long startedNanos) {
        List<String> errors = new ArrayList<>();
        String previous = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            JsonObject payload = buildContext.payload().deepCopy();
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
                        "[AI Builder] План отклонён валидацией, прошу Codex исправить (попытка "
                                + next + "/" + MAX_ATTEMPTS + "): " + last)));
            }
            long bridgeStart = System.nanoTime();
            String raw = askBridge(payload);
            LOGGER.info("[AI Builder] timing: попытка {}/{} — Codex {} мс, ответ {} символов, прошло с запроса {} мс",
                    attempt, MAX_ATTEMPTS, elapsedMs(bridgeStart), raw == null ? 0 : raw.length(), elapsedMs(startedNanos));
            long parseStart = System.nanoTime();
            try {
                BuildPlan plan = parse(raw, selection);
                List<String> semanticErrors = semanticErrorsOnServer(player, selection, buildContext, plan);
                if (!semanticErrors.isEmpty())
                    throw new ValidationException("Семантическая проверка: " + String.join("; ", semanticErrors), plan.source());
                LOGGER.info("[AI Builder] timing: валидация и разбор {} мс, блоков к установке {}",
                        elapsedMs(parseStart), plan.placements().size());
                return plan;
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
        restore(player.serverLevel(), changes);
        player.sendSystemMessage(Component.literal("[AI Builder] Отменено: " + changes.size() + " блоков."));
        return true;
    }

    private static void restore(ServerLevel level, List<Change> changes) {
        for (int index = changes.size() - 1; index >= 0; index--)
            level.setBlock(changes.get(index).pos(), changes.get(index).previous(), 2);
        for (Change change : changes) level.updateNeighborsAt(change.pos(), change.previous().getBlock());
    }

    private static int placementStage(ServerLevel level, Placement placement) {
        BlockState state = placement.state();
        if (state.isCollisionShapeFullBlock(level, placement.pos())) return 0;
        return state.hasBlockEntity() ? 1 : 2;
    }

    static String status(ServerPlayer player) {
        return STATES.getOrDefault(player.getUUID(), "мост ожидает команду");
    }

    private static void finish(ServerPlayer player, WorldEditSelectionCompat.Selection selection, BuildContext buildContext,
                               BuildPlan plan, Throwable error, long startedNanos) {
        STATES.remove(player.getUUID());
        if (error != null) {
            LOGGER.info("[AI Builder] timing: запрос упал после {} мс: {}", elapsedMs(startedNanos), rootMessage(error));
            player.sendSystemMessage(Component.literal("[AI Builder] Не удалось построить: " + rootMessage(error)
                    + " (сырой ответ: config/project-y-builder/last-plan-raw.txt)"));
            return;
        }
        try {
            ServerLevel level = player.serverLevel();
            if (!level.dimension().location().toString().equals(buildContext.dimension()))
                throw new IllegalStateException("игрок сменил измерение за время генерации; повторите /ai");
            if (fingerprint(level, selection) != buildContext.fingerprint())
                throw new IllegalStateException("выделение изменилось за время генерации; повторите /ai");
            List<Placement> placements = plan.placements().stream()
                    .filter(placement -> !level.getBlockState(placement.pos()).equals(placement.state())).toList();
            List<BlockPos> clears = plan.clears().stream().filter(pos -> !level.getBlockState(pos).isAir()).toList();
            LinkedHashMap<BlockPos, Change> undoByPos = new LinkedHashMap<>();
            for (BlockPos pos : clears) undoByPos.put(pos, new Change(pos, level.getBlockState(pos)));
            for (Placement placement : placements)
                undoByPos.putIfAbsent(placement.pos(), new Change(placement.pos(), level.getBlockState(placement.pos())));
            List<Change> undo = new ArrayList<>(undoByPos.values());
            long placeStart = System.nanoTime();
            try {
                clears.stream().sorted(Comparator.comparingInt((BlockPos pos) -> pos.getY()).reversed()).forEach(pos -> {
                    if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2))
                        throw new IllegalStateException("не удалось очистить " + pos);
                });
                List<Placement> ordered = new ArrayList<>(placements);
                ordered.sort(Comparator.comparingInt((Placement placement) -> placementStage(level, placement))
                        .thenComparingInt(placement -> placement.pos().getY()));
                for (Placement placement : ordered)
                    if (!level.setBlock(placement.pos(), placement.state(), 2))
                        throw new IllegalStateException("не удалось поставить блок в " + placement.pos());
                List<String> unstable = ordered.stream().filter(placement -> !placement.state().canSurvive(level, placement.pos()))
                        .limit(8).map(placement -> placement.pos().toShortString()).toList();
                if (!unstable.isEmpty()) throw new IllegalStateException("блоки без опоры: " + String.join(", ", unstable));
                for (Change change : undo) level.updateNeighborsAt(change.pos(), level.getBlockState(change.pos()).getBlock());
                List<String> broken = ordered.stream().filter(placement -> {
                    BlockState actual = level.getBlockState(placement.pos());
                    return actual.getBlock() != placement.state().getBlock() || !actual.canSurvive(level, placement.pos());
                }).limit(8).map(placement -> placement.pos().toShortString()).toList();
                if (!broken.isEmpty()) throw new IllegalStateException("блоки разрушились после обновления соседей: "
                        + String.join(", ", broken));
            } catch (RuntimeException exception) {
                restore(level, undo);
                throw exception;
            }
            LOGGER.info("[AI Builder] timing: установка {} изменений {} мс, всего от запроса {} мс",
                    undo.size(), elapsedMs(placeStart), elapsedMs(startedNanos));
            UNDO.put(player.getUUID(), undo);
            player.sendSystemMessage(Component.literal("[AI Builder] Готово: выполнено " + undo.size()
                    + " изменений. /ai undo — отменить."));
        } catch (RuntimeException exception) {
            player.sendSystemMessage(Component.literal("[AI Builder] Не удалось поставить блоки: " + exception.getMessage()));
        }
    }

    private static BuildContext context(ServerPlayer player, WorldEditSelectionCompat.Selection selection, String request) {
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
        root.add("modded_catalog", relevantModdedCatalog(request, counts.keySet()));
        java.util.Set<String> requestWords = new HashSet<>(List.of(request.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}_-]+")));
        root.add("decay", decayInfo(detectDecay(requestWords), wantsGore(requestWords)));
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
        List<BlockPos> anchors = boundaryEntrances(player.serverLevel(), selection);
        List<BlockPos> protectedPositions = protectedPositions(player.serverLevel(), selection);
        root.add("scene", scene(player.serverLevel(), selection, anchors, protectedPositions));
        root.add("halo", halo(player.serverLevel(), selection));
        JsonObject playerContext = new JsonObject();
        playerContext.addProperty("facing", player.getDirection().getName());
        playerContext.add("world_position", position(player.blockPosition()));
        playerContext.add("relative_position", position(player.blockPosition().subtract(selection.min())));
        root.add("player_context", playerContext);
        return new BuildContext(root, fingerprint(player.serverLevel(), selection), anchors, protectedPositions,
                player.serverLevel().dimension().location().toString());
    }

    /** Уровень запустения из текста запроса. Дефолт — умеренная заброшенность. */
    private enum Decay { PRISTINE, LIVED_IN, RUIN, ABANDONED }

    private static boolean startsAny(String word, String... prefixes) {
        for (String prefix : prefixes) if (word.startsWith(prefix)) return true;
        return false;
    }

    private static Decay detectDecay(java.util.Set<String> words) {
        if (words.stream().anyMatch(word -> startsAny(word, "нов", "чист", "свеж", "ухожен", "отрем", "pristine")
                || word.equals("new") || word.equals("clean") || word.equals("fresh"))) return Decay.PRISTINE;
        if (words.stream().anyMatch(word -> startsAny(word, "руин", "разруш", "развалин", "обруш", "сгоревш",
                "ruin", "destroy", "collaps", "rubbl", "burnt", "burned"))) return Decay.RUIN;
        if (words.stream().anyMatch(word -> startsAny(word, "жил", "обжит", "действующ", "inhabited")
                || word.equals("lived"))) return Decay.LIVED_IN;
        return Decay.ABANDONED;
    }

    /**
     * Кровь и трупы — только по прямому запросу. Проверяем по целым словам, чтобы
     * «кровля» не включала gore, а «телевизор» не считался «телом».
     */
    private static boolean wantsGore(java.util.Set<String> words) {
        return words.stream().anyMatch(word ->
                (word.startsWith("кров") && !word.startsWith("кровл") && !word.startsWith("кровель"))
                        || word.startsWith("труп") || word.startsWith("мертв")
                        || word.startsWith("кровав") || word.startsWith("окровав")
                        || word.equals("blood") || word.equals("bloody")
                        || word.equals("corpse") || word.equals("corpses")
                        || word.equals("body") || word.equals("bodies") || word.equals("dead")
                        || (word.startsWith("тел") && word.length() <= 6));
    }

    private static JsonObject decayInfo(Decay decay, boolean gore) {
        String hint = switch (decay) {
            case PRISTINE -> "Явно новая или чистая постройка: строить ровно и аккуратно, без разрухи и мусора.";
            case LIVED_IN -> "Обжитая сталкерская точка: конструкция цела, кровля без дыр, проходы свободны; "
                    + "допустимы потертости, легкий беспорядок и 1-2 обжитые детали.";
            case RUIN -> "Сильная разруха: дыры в стенах и кровле через clears, обрушения и завалы; "
                    + "проходимость от входа к зонам сохранить.";
            case ABANDONED -> "Умеренная заброшенность: местами битые и треснувшие стены, немного мусора "
                    + "и сломанной мебели на полу, потертые поверхности; все проходимо.";
        };
        JsonObject result = new JsonObject();
        result.addProperty("level", decay.name().toLowerCase(Locale.ROOT));
        result.addProperty("hint", hint);
        result.addProperty("gore", gore);
        return result;
    }

    private static List<ZcraftEntry> loadZcraftCatalog() {
        try (InputStream in = BuilderService.class.getResourceAsStream("/zcraft-catalog.json")) {
            if (in == null) {
                LOGGER.warn("[AI Builder] zcraft-catalog.json не найден в ресурсах, ZCraft без категорий");
                return List.of();
            }
            JsonArray array = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
            List<ZcraftEntry> result = new ArrayList<>(array.size());
            for (JsonElement item : array) {
                JsonObject value = item.getAsJsonObject();
                String cat = string(value.get("cat"));
                result.add(new ZcraftEntry(string(value.get("id")), string(value.get("ru")),
                        cat, string(value.get("use")), "restricted".equals(cat)));
            }
            return result;
        } catch (RuntimeException | java.io.IOException error) {
            LOGGER.warn("[AI Builder] не удалось прочитать zcraft-catalog.json: {}", error.toString());
            return List.of();
        }
    }

    /**
     * Курируемый ZCraft-каталог уходит в промпт всегда (не только по ключевым словам):
     * иначе модель о нём не знает и строит стерильную ваниллу. Категории разрухи
     * приоритетны при decay-запросах, кровь/трупы — только при явном запросе.
     * Прочие моды — как раньше, по ключевым словам, поверх.
     */
    private static JsonArray relevantModdedCatalog(String request, Set<String> roomIds) {
        String query = request.toLowerCase(Locale.ROOT);
        Set<String> words = new HashSet<>(List.of(query.split("[^\\p{L}\\p{N}_-]+")));
        Decay decay = detectDecay(words);
        boolean gore = wantsGore(words);
        boolean curated = !ZCRAFT_CATALOG.isEmpty();
        boolean wantsMods = query.contains("zcraft") || query.contains("зкрафт") || query.contains("мод") || query.contains("decor") || query.contains("декор")
                || query.contains("мебел") || query.contains("furniture") || query.contains("ящ")
                || query.contains("шкаф") || query.contains("стол") || query.contains("стул")
                || query.contains("полк") || query.contains("ламп") || query.contains("склад");
        List<CatalogEntry> zcraft = new ArrayList<>();
        if (curated) {
            for (ZcraftEntry entry : ZCRAFT_CATALOG) {
                if (entry.restricted() && !gore) continue;
                if (decay == Decay.PRISTINE && (entry.cat().equals("wall_decay") || entry.cat().equals("floor_debris")
                        || entry.cat().equals("broken_furn") || entry.cat().equals("outdoor"))) continue;
                ResourceLocation parsed = ResourceLocation.tryParse(entry.id());
                Block block = parsed == null ? null : ForgeRegistries.BLOCKS.getValue(parsed);
                if (parsed == null || block == null || !ForgeRegistries.BLOCKS.containsKey(parsed)
                        || !placeable(block.defaultBlockState())) continue;
                String haystack = (entry.id() + " " + entry.ru() + " " + entry.cat()).toLowerCase(Locale.ROOT);
                int score = roomIds.contains(entry.id()) ? 1000 : 0;
                score += switch (entry.cat()) {
                    case "wall_decay", "floor_debris", "broken_furn" ->
                            decay == Decay.RUIN ? 500 : decay == Decay.ABANDONED ? 300 : 100;
                    case "barrier", "military", "medical", "lived_furn" ->
                            decay == Decay.LIVED_IN ? 400 : 200;
                    default -> 150;
                };
                for (String word : words) if (word.length() >= 3 && haystack.contains(word)) score += 50;
                zcraft.add(new CatalogEntry(block, entry.id(), entry.ru(), score, entry.cat(), entry.use()));
            }
            zcraft.sort(Comparator.comparingInt(CatalogEntry::score).reversed().thenComparing(CatalogEntry::id));
            if (zcraft.size() > 150) zcraft = new ArrayList<>(zcraft.subList(0, 150));
        }
        List<CatalogEntry> other = new ArrayList<>();
        for (Block block : ForgeRegistries.BLOCKS.getValues()) {
            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(block);
            if (id == null || id.getNamespace().equals("minecraft") || !placeable(block.defaultBlockState())) continue;
            if (curated && id.getNamespace().equals("zcraft_decorations")) continue;
            String idText = id.toString();
            String name = block.getName().getString();
            String haystack = (idText + " " + name).toLowerCase(Locale.ROOT);
            int score = roomIds.contains(idText) ? 1000 : 0;
            for (String word : words) if (word.length() >= 3 && haystack.contains(word)) score += 50;
            if (score > 0 || wantsMods) other.add(new CatalogEntry(block, idText, name, score, null, null));
        }
        other.sort(Comparator.comparingInt(CatalogEntry::score).reversed().thenComparing(CatalogEntry::id));
        int rest = Math.max(0, 160 - zcraft.size());
        if (other.size() > rest) other = new ArrayList<>(other.subList(0, rest));
        JsonArray result = new JsonArray();
        for (CatalogEntry entry : zcraft) result.add(describeCatalogEntry(entry));
        for (CatalogEntry entry : other) result.add(describeCatalogEntry(entry));
        return result;
    }

    private static JsonObject describeCatalogEntry(CatalogEntry entry) {
        JsonObject item = new JsonObject();
        item.addProperty("id", entry.id());
        item.addProperty("name", entry.name());
        if (entry.cat() != null) item.addProperty("cat", entry.cat());
        if (entry.use() != null) item.addProperty("use", entry.use());
        JsonObject properties = new JsonObject();
        for (var property : entry.block().getStateDefinition().getProperties())
            describeAllowedProperty(property, properties);
        if (properties.size() > 0) item.add("properties", properties);
        return item;
    }

    private static <T extends Comparable<T>> void describeAllowedProperty(
            net.minecraft.world.level.block.state.properties.Property<T> property, JsonObject target) {
        JsonArray values = new JsonArray();
        property.getPossibleValues().forEach(value -> values.add(property.getName(value)));
        target.add(property.getName(), values);
    }

    private static List<BlockPos> boundaryEntrances(ServerLevel level, WorldEditSelectionCompat.Selection selection) {
        List<BlockPos> result = new ArrayList<>();
        for (int y = selection.min().getY() + 1; y < selection.max().getY(); y++)
            for (int z = selection.min().getZ(); z <= selection.max().getZ(); z++)
                for (int x = selection.min().getX(); x <= selection.max().getX(); x++) {
                    if (x != selection.min().getX() && x != selection.max().getX()
                            && z != selection.min().getZ() && z != selection.max().getZ()) continue;
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!existingWalkable(level, pos) || !openOutside(level, selection, pos)) continue;
                    if (result.stream().noneMatch(previous -> previous.distManhattan(pos) <= 2)) result.add(pos);
                    if (result.size() == 16) return result;
                }
        return result;
    }

    private static boolean existingWalkable(ServerLevel level, BlockPos feet) {
        return level.hasChunkAt(feet) && level.hasChunkAt(feet.above()) && level.hasChunkAt(feet.below())
                && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
                && !level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty();
    }

    private static boolean openOutside(ServerLevel level, WorldEditSelectionCompat.Selection selection, BlockPos pos) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            boolean face = direction == Direction.WEST && pos.getX() == selection.min().getX()
                    || direction == Direction.EAST && pos.getX() == selection.max().getX()
                    || direction == Direction.NORTH && pos.getZ() == selection.min().getZ()
                    || direction == Direction.SOUTH && pos.getZ() == selection.max().getZ();
            if (face && existingWalkable(level, pos.relative(direction))) return true;
        }
        return false;
    }

    private static List<BlockPos> protectedPositions(ServerLevel level, WorldEditSelectionCompat.Selection selection) {
        List<BlockPos> result = new ArrayList<>();
        BlockPos.betweenClosedStream(selection.min(), selection.max()).forEach(pos -> {
            if (level.getBlockState(pos).hasBlockEntity()) result.add(pos.immutable());
        });
        return result;
    }

    private static JsonObject scene(ServerLevel level, WorldEditSelectionCompat.Selection selection,
                                    List<BlockPos> anchors, List<BlockPos> protectedPositions) {
        JsonObject scene = new JsonObject();
        JsonArray entrances = new JsonArray();
        anchors.forEach(pos -> entrances.add(position(pos.subtract(selection.min()))));
        scene.add("preserve_entrances", entrances);
        JsonArray protectedArray = new JsonArray();
        protectedPositions.stream().limit(256).forEach(pos -> protectedArray.add(position(pos.subtract(selection.min()))));
        scene.add("protected_block_entities", protectedArray);
        scene.addProperty("protected_block_entities_total", protectedPositions.size());
        JsonArray floors = new JsonArray();
        for (int y = selection.min().getY() + 1; y < selection.max().getY(); y++) {
            int walkable = 0;
            for (int z = selection.min().getZ(); z <= selection.max().getZ(); z++)
                for (int x = selection.min().getX(); x <= selection.max().getX(); x++)
                    if (existingWalkable(level, new BlockPos(x, y, z))) walkable++;
            if (walkable > 0) {
                JsonObject floor = new JsonObject();
                floor.addProperty("y", y - selection.min().getY());
                floor.addProperty("walkable_cells", walkable);
                floors.add(floor);
            }
        }
        scene.add("floor_levels", floors);
        JsonObject faces = new JsonObject();
        faces.add("west", faceStats(level, selection, Direction.WEST));
        faces.add("east", faceStats(level, selection, Direction.EAST));
        faces.add("north", faceStats(level, selection, Direction.NORTH));
        faces.add("south", faceStats(level, selection, Direction.SOUTH));
        faces.add("bottom", faceStats(level, selection, Direction.DOWN));
        faces.add("top", faceStats(level, selection, Direction.UP));
        scene.add("boundary_faces", faces);
        return scene;
    }

    private static JsonObject faceStats(ServerLevel level, WorldEditSelectionCompat.Selection selection, Direction face) {
        int nonAir = 0;
        int total = 0;
        for (int y = selection.min().getY(); y <= selection.max().getY(); y++)
            for (int z = selection.min().getZ(); z <= selection.max().getZ(); z++)
                for (int x = selection.min().getX(); x <= selection.max().getX(); x++) {
                    if (face == Direction.WEST && x != selection.min().getX()
                            || face == Direction.EAST && x != selection.max().getX()
                            || face == Direction.NORTH && z != selection.min().getZ()
                            || face == Direction.SOUTH && z != selection.max().getZ()
                            || face == Direction.DOWN && y != selection.min().getY()
                            || face == Direction.UP && y != selection.max().getY()) continue;
                    total++;
                    if (!level.getBlockState(new BlockPos(x, y, z)).isAir()) nonAir++;
                }
        JsonObject result = new JsonObject();
        result.addProperty("non_air", nonAir);
        result.addProperty("total", total);
        return result;
    }

    private static JsonObject halo(ServerLevel level, WorldEditSelectionCompat.Selection selection) {
        JsonObject result = new JsonObject();
        JsonArray blocks = new JsonArray();
        int found = 0;
        BlockPos min = selection.min().offset(-2, -2, -2);
        BlockPos max = selection.max().offset(2, 2, 2);
        for (int y = Math.max(level.getMinBuildHeight(), min.getY()); y <= Math.min(level.getMaxBuildHeight() - 1, max.getY()); y++)
            for (int z = min.getZ(); z <= max.getZ(); z++)
                for (int x = min.getX(); x <= max.getX(); x++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (inside(selection, pos) || !level.hasChunkAt(pos)) continue;
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) continue;
                    found++;
                    if (blocks.size() < 2048) {
                        JsonObject item = position(pos.subtract(selection.min()));
                        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
                        if (id != null) item.addProperty("block", id.toString());
                        blocks.add(item);
                    }
                }
        result.add("blocks", blocks);
        result.addProperty("total_non_air", found);
        result.addProperty("truncated", found > blocks.size());
        return result;
    }

    private static long fingerprint(ServerLevel level, WorldEditSelectionCompat.Selection selection) {
        long hash = 0xcbf29ce484222325L;
        for (BlockPos pos : BlockPos.betweenClosed(selection.min(), selection.max())) {
            hash ^= Block.getId(level.getBlockState(pos));
            hash *= 0x100000001b3L;
        }
        return hash;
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

    private static List<String> semanticErrorsOnServer(ServerPlayer player,
            WorldEditSelectionCompat.Selection selection, BuildContext context, BuildPlan plan) {
        CompletableFuture<List<String>> result = new CompletableFuture<>();
        player.getServer().execute(() -> {
            try { result.complete(semanticErrors(player.serverLevel(), selection, context, plan)); }
            catch (RuntimeException error) { result.completeExceptionally(error); }
        });
        return result.join();
    }

    private static List<String> semanticErrors(ServerLevel level, WorldEditSelectionCompat.Selection selection,
                                                BuildContext context, BuildPlan plan) {
        List<String> errors = new ArrayList<>();
        if (!level.dimension().location().toString().equals(context.dimension()))
            throw new IllegalStateException("игрок сменил измерение за время генерации");
        if (fingerprint(level, selection) != context.fingerprint())
            throw new IllegalStateException("выделение изменилось за время генерации; повторите /ai");
        Map<BlockPos, BlockState> sets = new HashMap<>();
        plan.placements().forEach(placement -> sets.put(placement.pos(), placement.state()));
        Set<BlockPos> clears = new HashSet<>(plan.clears());
        long effective = plan.placements().stream()
                .filter(placement -> !placement.state().equals(level.getBlockState(placement.pos()))).count()
                + plan.clears().stream().filter(pos -> !level.getBlockState(pos).isAir()).count();
        if (effective == 0) errors.add("план не изменяет ни одного блока");
        for (BlockPos pos : context.protectedPositions()) {
            BlockState replacement = sets.get(pos);
            if (clears.contains(pos) || replacement != null && !replacement.equals(level.getBlockState(pos)))
                errors.add("нельзя изменять block entity в " + relativeText(pos, selection));
        }
        for (BlockPos entrance : context.anchors())
            if (!projectedWalkable(level, entrance, sets, clears))
                errors.add("перекрыт существующий вход " + relativeText(entrance, selection));
        for (Placement placement : plan.placements()) {
            BlockState state = placement.state();
            boolean pairedUpper = state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER;
            boolean bedHead = state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.HEAD;
            if (pairedUpper || bedHead || state.canSurvive(level, placement.pos())) continue;
            boolean plannedSupport = false;
            for (Direction direction : Direction.values()) {
                BlockPos neighbor = placement.pos().relative(direction);
                BlockState support = sets.get(neighbor);
                if (support != null && (support.isCollisionShapeFullBlock(level, neighbor)
                        || support.isFaceSturdy(level, neighbor, direction.getOpposite()))) {
                    plannedSupport = true;
                    break;
                }
            }
            if (!plannedSupport) errors.add("нет запланированной опоры у " + relativeText(placement.pos(), selection));
        }
        List<BlockPos> starts = context.anchors().isEmpty() ? plan.entrances() : context.anchors();
        starts = starts.stream().filter(pos -> projectedWalkable(level, pos, sets, clears)).toList();
        if (!plan.zones().isEmpty() && starts.isEmpty()) {
            errors.add("нет проходимого входа для проверки функциональных зон");
            return errors.stream().limit(12).toList();
        }
        Set<BlockPos> reachable = reachable(level, selection, starts, sets, clears);
        for (DesignZone zone : plan.zones()) {
            boolean reached = false;
            for (int y = zone.from().getY(); y <= zone.to().getY() && !reached; y++)
                for (int z = zone.from().getZ(); z <= zone.to().getZ() && !reached; z++)
                    for (int x = zone.from().getX(); x <= zone.to().getX(); x++)
                        if (reachable.contains(new BlockPos(x, y, z))) { reached = true; break; }
            if (!reached) errors.add("зона '" + zone.name() + "' недоступна от входа");
        }
        return errors.stream().distinct().limit(12).toList();
    }

    private static Set<BlockPos> reachable(ServerLevel level, WorldEditSelectionCompat.Selection selection,
                                           List<BlockPos> starts, Map<BlockPos, BlockState> sets, Set<BlockPos> clears) {
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        for (BlockPos start : starts) if (inside(selection, start) && visited.add(start)) queue.add(start);
        while (!queue.isEmpty()) {
            BlockPos pos = queue.removeFirst();
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos horizontal = pos.relative(direction);
                for (int step : new int[]{0, 1, -1}) {
                    BlockPos next = horizontal.offset(0, step, 0);
                    if (inside(selection, next) && !visited.contains(next)
                            && projectedWalkable(level, next, sets, clears)) {
                        visited.add(next);
                        queue.addLast(next);
                        break;
                    }
                }
            }
        }
        return visited;
    }

    private static boolean projectedWalkable(ServerLevel level, BlockPos feet,
                                               Map<BlockPos, BlockState> sets, Set<BlockPos> clears) {
        BlockState feetState = projectedState(level, feet, sets, clears);
        BlockState headState = projectedState(level, feet.above(), sets, clears);
        BlockState floorState = projectedState(level, feet.below(), sets, clears);
        return feetState.getCollisionShape(level, feet).isEmpty()
                && headState.getCollisionShape(level, feet.above()).isEmpty()
                && !floorState.getCollisionShape(level, feet.below()).isEmpty();
    }

    private static BlockState projectedState(ServerLevel level, BlockPos pos,
                                              Map<BlockPos, BlockState> sets, Set<BlockPos> clears) {
        if (clears.contains(pos)) return Blocks.AIR.defaultBlockState();
        return sets.getOrDefault(pos, level.getBlockState(pos));
    }

    private static String relativeText(BlockPos pos, WorldEditSelectionCompat.Selection selection) {
        BlockPos relative = pos.subtract(selection.min());
        return "[" + relative.getX() + "," + relative.getY() + "," + relative.getZ() + "]";
    }

    /**
     * Двухпроходная валидация. Первый проход собирает ВСЕ плохие ID/свойства в одну ошибку,
     * чтобы retry-loop чинил всё за одну итерацию, а не по одному ID на попытку.
     * Второй проход раскрывает двойные блоки (двери, кровати, высокие растения — подход Build-For-Me).
     */
    private static BuildPlan parse(String raw, WorldEditSelectionCompat.Selection selection) {
        if (raw == null || raw.length() > 2_000_000) throw new ValidationException("Размер плана превышен", raw);
        JsonObject root;
        try {
            root = JsonParser.parseString(extractJson(raw)).getAsJsonObject();
        } catch (com.google.gson.JsonParseException | IllegalStateException error) {
            throw new ValidationException("План не JSON (длина " + (raw == null ? 0 : raw.length())
                    + ", начало: " + snippet(raw == null ? "" : raw) + "): " + error.getMessage(), raw);
        }
        String source = root.has("source") ? root.get("source").toString() : raw;
        try {
            keys(root, java.util.Set.of("source", "design", "blocks", "clears"));
        } catch (IllegalArgumentException error) {
            throw new ValidationException(error.getMessage(), source);
        }
        JsonArray blocks = root.getAsJsonArray("blocks");
        JsonArray clears = root.getAsJsonArray("clears");
        if (blocks == null || clears == null || blocks.size() + clears.size() < 1 || blocks.size() + clears.size() > MAX_BLOCKS)
            throw new ValidationException("нужно от 1 до " + MAX_BLOCKS + " изменений", source);
        int dx = selection.max().getX() - selection.min().getX();
        int dy = selection.max().getY() - selection.min().getY();
        int dz = selection.max().getZ() - selection.min().getZ();
        List<Resolved> resolved = new ArrayList<>(blocks.size());
        java.util.Set<BlockPos> seen = new java.util.HashSet<>();
        List<BlockPos> clearPositions = new ArrayList<>(clears.size());
        for (JsonElement item : clears) {
            try {
                JsonObject value = item.getAsJsonObject();
                keys(value, java.util.Set.of("x", "y", "z"));
                BlockPos pos = selection.min().offset(coordinate(value, "x", dx), coordinate(value, "y", dy),
                        coordinate(value, "z", dz));
                if (!seen.add(pos)) throw new IllegalArgumentException("Повтор координат очистки " + pos);
                clearPositions.add(pos);
            } catch (RuntimeException error) {
                throw new ValidationException("Неверная очистка: " + error.getMessage(), source);
            }
        }
        java.util.LinkedHashSet<String> badIds = new java.util.LinkedHashSet<>();
        for (JsonElement item : blocks) {
            JsonObject value;
            try {
                value = item.getAsJsonObject();
                keys(value, java.util.Set.of("x", "y", "z", "block", "properties"));
            } catch (RuntimeException error) {
                throw new ValidationException("Неверная запись блока: " + error.getMessage(), source);
            }
            int x;
            int y;
            int z;
            try {
                x = coordinate(value, "x", dx);
                y = coordinate(value, "y", dy);
                z = coordinate(value, "z", dz);
            } catch (IllegalArgumentException error) {
                throw new ValidationException(error.getMessage(), source);
            }
            BlockPos pos = selection.min().offset(x, y, z);
            if (!inside(selection, pos)) throw new ValidationException("блок выходит за выделение: " + pos, source);
            if (!seen.add(pos)) throw new ValidationException("Повтор координат " + pos, source);
            String idText;
            try {
                idText = string(value.get("block"));
            } catch (IllegalArgumentException error) {
                throw new ValidationException("Поле block должно быть строкой вида modid:path", source);
            }
            ResourceLocation id = ResourceLocation.tryParse(idText);
            Block block = id == null ? null : ForgeRegistries.BLOCKS.getValue(id);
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
                throw new ValidationException(error.getMessage(), source);
            }
            resolved.add(new Resolved(pos, state, idText));
        }
        if (!badIds.isEmpty()) {
            List<String> shown = badIds.stream().limit(10).toList();
            throw new ValidationException("Неизвестные или запрещённые блоки (" + badIds.size() + "): "
                    + String.join(", ", shown) + (badIds.size() > 10 ? ", ..." : "")
                    + ". Используйте блоки из palette/каталога или существующие ванильные ID.", source);
        }
        List<Placement> result = new ArrayList<>(resolved.size());
        for (Resolved entry : resolved) {
            expand(entry.pos(), entry.state(), entry.idText(), selection, seen, result, source);
            if (result.size() > MAX_PLACEMENTS)
                throw new ValidationException("Слишком много блоков после раскрытия двойных: лимит " + MAX_PLACEMENTS, source);
        }
        JsonObject design = root.getAsJsonObject("design");
        if (design == null) throw new ValidationException("Нет смыслового раздела design", source);
        String summary;
        List<BlockPos> entrances = new ArrayList<>();
        List<DesignZone> zones = new ArrayList<>();
        try {
            keys(design, Set.of("summary", "entrances", "zones"));
            summary = string(design.get("summary"));
            for (JsonElement entry : design.getAsJsonArray("entrances"))
                entrances.add(relativeArrayPosition(entry, selection));
            for (JsonElement entry : design.getAsJsonArray("zones")) {
                JsonObject zone = entry.getAsJsonObject();
                keys(zone, Set.of("name", "purpose", "from", "to"));
                BlockPos from = relativeArrayPosition(zone.get("from"), selection);
                BlockPos to = relativeArrayPosition(zone.get("to"), selection);
                if (from.getX() > to.getX() || from.getY() > to.getY() || from.getZ() > to.getZ())
                    throw new IllegalArgumentException("from > to в зоне " + string(zone.get("name")));
                zones.add(new DesignZone(string(zone.get("name")), string(zone.get("purpose")), from, to));
            }
        } catch (RuntimeException error) {
            throw new ValidationException("Неверный design: " + error.getMessage(), source);
        }
        return new BuildPlan(result, clearPositions, summary, entrances, zones, source);
    }

    private static BlockPos relativeArrayPosition(JsonElement element, WorldEditSelectionCompat.Selection selection) {
        JsonArray values = element.getAsJsonArray();
        if (values.size() != 3) throw new IllegalArgumentException("координата должна содержать x,y,z");
        int dx = selection.max().getX() - selection.min().getX();
        int dy = selection.max().getY() - selection.min().getY();
        int dz = selection.max().getZ() - selection.min().getZ();
        return selection.min().offset(arrayCoordinate(values, 0, dx), arrayCoordinate(values, 1, dy),
                arrayCoordinate(values, 2, dz));
    }

    private static int arrayCoordinate(JsonArray values, int index, int max) {
        JsonObject wrapper = new JsonObject();
        wrapper.add("value", values.get(index));
        return coordinate(wrapper, "value", max);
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
    private record CatalogEntry(Block block, String id, String name, int score, String cat, String use) { }
    private record ZcraftEntry(String id, String ru, String cat, String use, boolean restricted) { }
    private record DesignZone(String name, String purpose, BlockPos from, BlockPos to) { }
    private record BuildPlan(List<Placement> placements, List<BlockPos> clears, String summary,
                             List<BlockPos> entrances, List<DesignZone> zones, String source) { }
    private record BuildContext(JsonObject payload, long fingerprint, List<BlockPos> anchors,
                                List<BlockPos> protectedPositions, String dimension) { }

    /** Семантическая ошибка плана: retry-loop отправляет её текст Codex как feedback. */
    private static final class ValidationException extends RuntimeException {
        private final String excerpt;

        ValidationException(String message, String raw) {
            super(message);
            String flat = raw == null ? "" : raw.replaceAll("\\s+", " ");
            this.excerpt = flat.length() <= 20000 ? flat : flat.substring(0, 20000) + "…";
        }

        String excerpt() {
            return excerpt;
        }
    }
}
