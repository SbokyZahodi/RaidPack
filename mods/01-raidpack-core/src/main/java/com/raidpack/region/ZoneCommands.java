package com.raidpack.region;

import com.raidpack.ExampleMod;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.OpenZoneEditorPacket;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;
import java.util.Locale;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.Set;
import java.util.regex.Pattern;
import java.nio.file.Files;
import java.nio.file.Path;

/** Commands for authoring and inspecting named Project Y regions. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ZoneCommands {
    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final List<String> COMMON_TYPES = List.of(
            "safe", "spawn", "extraction", "loot", "anomaly", "quest", "raid");
    private static final SuggestionProvider<CommandSourceStack> TYPE_SUGGESTIONS =
            (context, builder) -> SharedSuggestionProvider.suggest(COMMON_TYPES, builder);

    private ZoneCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("raidpack")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("zones")
                        .then(Commands.literal("wand").executes(ZoneCommands::giveWand))
                        .then(Commands.literal("editor").executes(ZoneCommands::openEditor))
                        .then(Commands.literal("import").executes(ZoneCommands::importSidecar))
                        .then(Commands.literal("sync").executes(ZoneCommands::syncSidecar))
                        .then(Commands.literal("create")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .then(Commands.argument("type", StringArgumentType.word())
                                                .suggests(TYPE_SUGGESTIONS)
                                                .executes(ZoneCommands::create))))
                        .then(Commands.literal("list").executes(ZoneCommands::list))
                        .then(Commands.literal("types").executes(ZoneCommands::types))
                        .then(Commands.literal("here").executes(ZoneCommands::here))
                        .then(Commands.literal("info")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .executes(ZoneCommands::info)))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .executes(ZoneCommands::remove)))
                        .then(Commands.literal("clear").executes(ZoneCommands::clear))));
    }

    private static int giveWand(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ItemStack wand = new ItemStack(ExampleMod.ZONE_WAND.get());
        if (!player.getInventory().add(wand)) {
            player.drop(wand, false);
        }
        context.getSource().sendSuccess(() -> Component.translatable("g5.zone.wand_given")
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int openEditor(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ModNetworking.sendToPlayer(player, new OpenZoneEditorPacket());
        return 1;
    }

    /**
     * Locates the zone sidecar in a world folder: the new name wins, older
     * characters keep working from the legacy file they were created with.
     */
    public static Path resolveSidecar(Path worldRoot) {
        Path current = worldRoot.resolve("raidpack_zones.json");
        return Files.isRegularFile(current) ? current : worldRoot.resolve("project_y_zones.json");
    }

    private static int importSidecar(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return applySidecar(context, false);
    }

    /**
     * Mirrors the world's zone store to raidpack_zones.json: imports and
     * updates every object from the file and deletes regions, points and
     * markers that are no longer present in the file.
     */
    private static int syncSidecar(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return applySidecar(context, true);
    }

    /** Parsed snapshot of the world-sidecar zone file. */
    private static final class SidecarData {
        final List<ZoneRegion> regions = new ArrayList<>();
        final List<ZonePoint> points = new ArrayList<>();
        final List<ZoneMarker> markers = new ArrayList<>();
        /** Raw ids of every well-formed object, used as the keep-set for sync. */
        final Set<String> regionIds = new HashSet<>();
        final Set<String> pointIds = new HashSet<>();
        final Set<String> markerIds = new HashSet<>();
        int skipped;
    }

    private static SidecarData parseSidecar(Path source) throws java.io.IOException {
        SidecarData data = new SidecarData();
        JsonObject root = JsonParser.parseString(Files.readString(source)).getAsJsonObject();
        JsonArray objects = root.has("objects") && root.get("objects").isJsonArray()
                ? root.getAsJsonArray("objects") : new JsonArray();
        for (JsonElement element : objects) {
            try {
                JsonObject object = element.getAsJsonObject();
                String kind = object.get("kind").getAsString().toLowerCase(Locale.ROOT);
                String id = normalize(String.valueOf(object.get("id").getAsString()));
                String type = normalize(String.valueOf(object.get("type").getAsString()));
                String dimension = object.has("dimensionId")
                        ? object.get("dimensionId").getAsString() : "minecraft:overworld";
                if (!ID_PATTERN.matcher(id).matches() || !ZoneRegion.isValidType(type)) {
                    throw new IllegalArgumentException("invalid id or type");
                }
                switch (kind) {
                    case "region" -> {
                        data.regionIds.add(id);
                        String shape = object.has("shape")
                        ? object.get("shape").getAsString().toLowerCase(Locale.ROOT) : "box";
                        if ("polygon".equals(shape)) {
                            List<BlockPos> polygon = readJsonPolygon(object.getAsJsonArray("points"));
                            if (object.has("min") && object.has("max")) {
                                data.regions.add(ZoneRegion.polygon(id, type, dimension,
                                        readJsonPosition(object.getAsJsonObject("min")),
                                        readJsonPosition(object.getAsJsonObject("max")), polygon));
                            } else {
                                data.regions.add(ZoneRegion.polygon(id, type, dimension, polygon));
                            }
                        } else if ("chunks".equals(shape)) {
                            BlockPos min = readJsonPosition(object.getAsJsonObject("min"));
                            BlockPos max = readJsonPosition(object.getAsJsonObject("max"));
                            Set<Long> chunks = new HashSet<>();
                            if (object.has("chunks") && object.get("chunks").isJsonArray()) {
                                for (JsonElement chunk : object.getAsJsonArray("chunks")) {
                                    chunks.add(Long.parseLong(chunk.getAsString()));
                                }
                            }
                            if (chunks.isEmpty()) throw new IllegalArgumentException("empty chunk region");
                            data.regions.add(ZoneRegion.chunks(id, type, dimension, min, max, chunks));
                        } else {
                            BlockPos min = readJsonPosition(object.getAsJsonObject("min"));
                            BlockPos max = readJsonPosition(object.getAsJsonObject("max"));
                            data.regions.add(new ZoneRegion(id, type, dimension, min, max));
                        }
                    }
                    case "point" -> {
                        data.pointIds.add(id);
                        BlockPos position = readJsonPosition(object.getAsJsonObject("position"));
                        int radius = object.has("radius") ? Math.max(0, object.get("radius").getAsInt()) : 0;
                        data.points.add(new ZonePoint(id, type, dimension, position, radius));
                    }
                    case "marker" -> {
                        data.markerIds.add(id);
                        BlockPos position = readJsonPosition(object.getAsJsonObject("position"));
                        String label = object.has("label") ? object.get("label").getAsString() : id;
                        data.markers.add(new ZoneMarker(id, type, label, dimension, position));
                    }
                    default -> throw new IllegalArgumentException("unknown kind");
                }
            } catch (RuntimeException exception) {
                data.skipped++;
            }
        }
        return data;
    }

    /**
     * Imports the bundled world sidecar during character-save bootstrap.
     * This is deliberately server-side and does not require a command source,
     * so a freshly created character is playable before the first operator
     * command is entered.
     */
    public static int importFromWorld(ServerLevel level, boolean removeStale)
            throws java.io.IOException {
        Path source = resolveSidecar(level.getServer().getWorldPath(LevelResource.ROOT));
        if (!Files.isRegularFile(source)) {
            throw new java.io.IOException(Component.translatable("g5.zone.sidecar_missing").getString());
        }

        SidecarData data = parseSidecar(source);
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        ZoneAnnotationStore annotations = ZoneAnnotationStore.get(level);
        for (ZoneRegion region : data.regions) {
            regions.put(region);
        }
        for (ZonePoint point : data.points) {
            annotations.put(point);
        }
        for (ZoneMarker marker : data.markers) {
            annotations.put(marker);
        }
        if (removeStale) {
            regions.removeExcept(data.regionIds);
            annotations.removePointsExcept(data.pointIds);
            annotations.removeMarkersExcept(data.markerIds);
        }
        ZoneRegionSync.broadcast(level.getServer());
        return data.regions.size() + data.points.size() + data.markers.size();
    }

    /**
     * Applies the sidecar file to the world stores. With {@code removeStale}
     * it also deletes regions, points and markers whose ids are missing from
     * the file, making the world an exact mirror of the JSON.
     */
    private static int applySidecar(CommandContext<CommandSourceStack> context, boolean removeStale)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        Path source = resolveSidecar(player.getServer().getWorldPath(LevelResource.ROOT));
        if (!Files.isRegularFile(source)) {
            context.getSource().sendFailure(Component.translatable("g5.zone.sidecar_missing"));
            return 0;
        }

        SidecarData data;
        try {
            data = parseSidecar(source);
        } catch (Exception exception) {
            context.getSource().sendFailure(Component.translatable("g5.zone.read_failed", source.getFileName(), exception.getMessage()));
            return 0;
        }

        ZoneRegionStore regions = ZoneRegionStore.get(player.serverLevel());
        ZoneAnnotationStore annotations = ZoneAnnotationStore.get(player.serverLevel());
        for (ZoneRegion region : data.regions) {
            regions.put(region);
        }
        for (ZonePoint point : data.points) {
            annotations.put(point);
        }
        for (ZoneMarker marker : data.markers) {
            annotations.put(marker);
        }

        List<String> removedRegions = List.of();
        List<String> removedPoints = List.of();
        List<String> removedMarkers = List.of();
        if (removeStale) {
            removedRegions = regions.removeExcept(data.regionIds);
            removedPoints = annotations.removePointsExcept(data.pointIds);
            removedMarkers = annotations.removeMarkersExcept(data.markerIds);
        }
        ZoneRegionSync.broadcast(player.getServer());

        int regionCount = data.regions.size();
        int pointCount = data.points.size();
        int markerCount = data.markers.size();
        int skippedCount = data.skipped;
        if (removeStale) {
            final List<String> staleRegions = removedRegions;
            final List<String> stalePoints = removedPoints;
            final List<String> staleMarkers = removedMarkers;
            final int staleRegionCount = removedRegions.size();
            final int stalePointCount = removedPoints.size();
            final int staleMarkerCount = removedMarkers.size();
            context.getSource().sendSuccess(() -> Component.translatable("g5.zone.sync_done", source.getFileName(), regionCount, staleRegionCount, pointCount, stalePointCount, markerCount, staleMarkerCount, skippedCount)
                    .withStyle(ChatFormatting.GREEN), true);
            reportRemoved(context, "g5.zone.removed_regions", staleRegions);
            reportRemoved(context, "g5.zone.removed_points", stalePoints);
            reportRemoved(context, "g5.zone.removed_markers", staleMarkers);
        } else {
            int imported = regionCount + pointCount + markerCount;
            context.getSource().sendSuccess(() -> Component.translatable("g5.zone.imported", imported, skippedCount), true);
        }
        return regionCount + pointCount + markerCount;
    }

    private static void reportRemoved(CommandContext<CommandSourceStack> context,
                                      String whatKey, List<String> removed) {
        if (removed.isEmpty()) {
            return;
        }
        int shown = Math.min(removed.size(), 12);
        String preview = String.join(", ", removed.subList(0, shown));
        int extra = removed.size() - shown;
        context.getSource().sendSuccess(() -> extra > 0
                ? Component.translatable("g5.zone.removed_more", Component.translatable(whatKey), preview, extra)
                : Component.translatable("g5.zone.removed", Component.translatable(whatKey), preview), false);
    }

    private static BlockPos readJsonPosition(JsonObject object) {
        if (object == null || !object.has("x") || !object.has("y") || !object.has("z")) {
            throw new IllegalArgumentException("invalid position");
        }
        return new BlockPos(object.get("x").getAsInt(), object.get("y").getAsInt(), object.get("z").getAsInt());
    }

    private static List<BlockPos> readJsonPolygon(JsonArray values) {
        if (values == null || values.size() < 3 || values.size() > 256) {
            throw new IllegalArgumentException("invalid polygon");
        }
        List<BlockPos> result = new ArrayList<>(values.size());
        for (JsonElement value : values) {
            result.add(readJsonPosition(value.isJsonObject() ? value.getAsJsonObject() : null));
        }
        return result;
    }

    private static int create(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        String id = normalize(StringArgumentType.getString(context, "id"));
        String type = normalize(StringArgumentType.getString(context, "type"));

        if (!ID_PATTERN.matcher(id).matches() || !ZoneRegion.isValidType(type)) {
            context.getSource().sendFailure(Component.translatable("g5.zone.invalid_id_type"));
            return 0;
        }

        ZoneSelectionManager.Selection selection = ZoneSelectionManager.get(player.getUUID()).orElse(null);
        if (selection == null || !selection.isComplete()) {
            context.getSource().sendFailure(Component.translatable("g5.zone.select_two_points"));
            return 0;
        }

        String dimensionId = player.serverLevel().dimension().location().toString();
        if (!selection.dimensionId().equals(dimensionId)) {
            context.getSource().sendFailure(Component.translatable("g5.zone.different_dimensions"));
            return 0;
        }

        ZoneRegionStore store = ZoneRegionStore.get(player.serverLevel());
        if (store.find(id).isPresent()) {
            context.getSource().sendFailure(Component.translatable("g5.zone.already_exists", id));
            return 0;
        }

        ZoneRegion region = new ZoneRegion(id, type, dimensionId, selection.min(), selection.max());
        store.put(region);
        ZoneRegionSync.broadcast(player.getServer());
        context.getSource().sendSuccess(() -> formatRegion("g5.zone.created", region), true);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        ServerLevel level = source.getLevel();
        List<ZoneRegion> regions = List.copyOf(ZoneRegionStore.get(level).all());
        if (regions.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("g5.zone.list_empty"), false);
            return 0;
        }

        source.sendSuccess(() -> Component.translatable("g5.zone.list_header", regions.size())
                .withStyle(ChatFormatting.YELLOW), false);
        for (ZoneRegion region : regions) {
            source.sendSuccess(() -> Component.literal("- " + region.id() + " [" + region.type() + "] "
                    + region.dimensionId() + " " + region.shape().id() + " "
                    + region.sizeX() + "x" + region.sizeY() + "x" + region.sizeZ()), false);
        }
        return regions.size();
    }

    private static int types(CommandContext<CommandSourceStack> context) {
        context.getSource().sendSuccess(() -> Component.translatable("g5.zone.types_hint", String.join(", ", COMMON_TYPES)), false);
        return COMMON_TYPES.size();
    }

    private static int here(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        List<ZoneRegion> regions = ZoneRegionStore.get(player.serverLevel())
                .findContaining(player.serverLevel(), player.blockPosition());
        if (regions.isEmpty()) {
            context.getSource().sendSuccess(() -> Component.translatable("g5.zone.here_empty"), false);
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable("g5.zone.here_list", regions.stream().map(region -> region.id() + " [" + region.type() + "]").collect(java.util.stream.Collectors.joining(", "))), false);
        return regions.size();
    }

    private static int info(CommandContext<CommandSourceStack> context) {
        String id = normalize(StringArgumentType.getString(context, "id"));
        ZoneRegion region = ZoneRegionStore.get(context.getSource().getLevel()).find(id).orElse(null);
        if (region == null) {
            context.getSource().sendFailure(Component.translatable("g5.zone.not_found", id));
            return 0;
        }
        context.getSource().sendSuccess(() -> formatRegion("g5.zone.info", region), false);
        return 1;
    }

    private static int remove(CommandContext<CommandSourceStack> context) {
        String id = normalize(StringArgumentType.getString(context, "id"));
        ZoneRegionStore store = ZoneRegionStore.get(context.getSource().getLevel());
        if (!store.remove(id)) {
            context.getSource().sendFailure(Component.translatable("g5.zone.not_found", id));
            return 0;
        }
        ZoneRegionSync.broadcast(context.getSource().getServer());
        context.getSource().sendSuccess(() -> Component.translatable("g5.zone.removed_single", id), true);
        return 1;
    }

    private static int clear(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ZoneSelectionManager.clear(player.getUUID());
        context.getSource().sendSuccess(() -> Component.translatable("g5.zone.selection_cleared"), false);
        return 1;
    }

    private static Component formatRegion(String key, ZoneRegion region) {
        Component detail = region.shape() == ZoneRegion.Shape.POLYGON
                ? Component.translatable("g5.zone.polygon_points", region.polygon().size())
                : Component.translatable("g5.zone.shape", region.shape().id());
        return Component.translatable(key, region.id(), region.type(), region.dimensionId(),
                coordinates(region.min()), coordinates(region.max()), detail,
                region.sizeX(), region.sizeY(), region.sizeZ());
    }

    private static String coordinates(BlockPos position) {
        return position.getX() + " " + position.getY() + " " + position.getZ();
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT);
    }
}
