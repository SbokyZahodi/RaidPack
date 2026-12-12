package com.raidpack.builder;

import com.google.gson.*;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Captured on the server thread; workers only receive JSON and immutable maps. */
final class BuilderSnapshot {
    final ServerLevel level;
    final WorldEditSelectionCompat.Selection selection;
    final Map<BlockPos, BlockState> states = new LinkedHashMap<>();
    final Map<BlockPos, CompoundTag> entities = new HashMap<>();
    final Set<BlockPos> unknown = new HashSet<>();
    private final Map<BlockState, JsonObject> descriptions = new HashMap<>();
    private final Map<BlockState, JsonObject> isolatedDescriptions = new HashMap<>();
    private static final Map<String, JsonObject> MODEL_CACHE = new HashMap<>();
    private static final Map<String, JsonObject> ASSET_CACHE = new HashMap<>();

    static void clearCaches() { MODEL_CACHE.clear(); ASSET_CACHE.clear(); }
    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    BuilderSnapshot(ServerLevel level, WorldEditSelectionCompat.Selection selection) {
        this.level = level;
        this.selection = selection;
    }

    JsonObject capture() {
        int margin = 2;
        int dx = selection.max().getX() - selection.min().getX() + 1;
        int dy = selection.max().getY() - selection.min().getY() + 1;
        int dz = selection.max().getZ() - selection.min().getZ() + 1;
        while ((long) (dx + 2 * margin) * (dy + 2 * margin) * (dz + 2 * margin) > 131072) margin--;
        BlockPos min = selection.min().offset(-margin, -margin, -margin);
        BlockPos max = selection.max().offset(margin, margin, margin);
        JsonObject scene = new JsonObject();
        scene.add("origin", vector(-margin, -margin, -margin));
        scene.add("size", vector(dx + 2 * margin, dy + 2 * margin, dz + 2 * margin));
        scene.addProperty("order", "x fastest, then z, then y; -1 = unknown/unloaded; coordinates relative to selection min");
        JsonArray palette = new JsonArray(), runs = new JsonArray(), protectedCells = new JsonArray();
        Map<String, Integer> indices = new HashMap<>();
        int last = -2, count = 0;
        for (int y = min.getY(); y <= max.getY(); y++)
            for (int z = min.getZ(); z <= max.getZ(); z++)
                for (int x = min.getX(); x <= max.getX(); x++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    int index = -1;
                    if (y >= level.getMinBuildHeight() && y < level.getMaxBuildHeight() && level.hasChunkAt(pos)) {
                        BlockState state = level.getBlockState(pos);
                        states.put(pos, state);
                        String material = state.getBlock().getDescriptionId().startsWith("block.framedblocks.")
                                ? com.raidpack.builder.compat.FramedBlocksCompat.materialAt(level, pos) : "";
                        index = indices.computeIfAbsent(state.toString() + material, key -> {
                            JsonObject description = describe(state, pos);
                            if (!material.isEmpty()) description.addProperty("camo", material);
                            palette.add(description); return indices.size();
                        });
                        var entity = level.getBlockEntity(pos);
                        if (entity != null) {
                            entities.put(pos, entity.saveWithFullMetadata().copy());
                            if (inside(pos) && !com.raidpack.builder.compat.FramedBlocksCompat.editableExisting(level, pos))
                                protectedCells.add(vector(x - selection.min().getX(), y - selection.min().getY(), z - selection.min().getZ()));
                        }
                    } else {
                        if (inside(pos)) throw new IllegalArgumentException(tr("g3.builder.selection_unloaded_or_height"));
                        unknown.add(pos);
                    }
                    if (last == index) count++;
                    else { if (count > 0) runs.add(run(last, count)); last = index; count = 1; }
                }
        if (count > 0) runs.add(run(last, count));
        scene.add("palette", palette);
        scene.add("runs", runs);
        scene.add("protected", protectedCells);
        return scene;
    }

    JsonObject catalogGeometry() {
        JsonObject models = new JsonObject();
        Set<String> ids = new TreeSet<>();
        for (ZcraftCatalog.Group group : ZcraftCatalog.groups()) for (ZcraftCatalog.Entry entry : group.entries()) ids.add(entry.id());
        ids.addAll(com.raidpack.builder.compat.FramedBlocksCompat.ids());
        // Registry defaults are essential: an existing door's current state is not its default facing/half.
        for (BlockState state : states.values()) if (!state.isAir()) ids.add(Objects.requireNonNull(ForgeRegistries.BLOCKS.getKey(state.getBlock())).toString());
        for (String text : ids) {
            var id = net.minecraft.resources.ResourceLocation.tryParse(text);
            if (id == null || !ForgeRegistries.BLOCKS.containsKey(id)) continue;
            Block block = ForgeRegistries.BLOCKS.getValue(id);
            JsonObject item = new JsonObject(), allowed = new JsonObject();
            for (Property<?> property : block.getStateDefinition().getProperties()) allowed.add(property.getName(), allowed(property));
            item.add("allowed_properties", allowed);
            item.add("default", describe(block.defaultBlockState(), selection.min(), true));
            JsonObject facings = new JsonObject();
            Property<?> facing = block.getStateDefinition().getProperty("facing");
            if (facing != null) for (String direction : List.of("north", "east", "south", "west", "up", "down"))
                if (facing.getValue(direction).isPresent()) facings.add(direction, describe(with(block.defaultBlockState(), facing, direction), selection.min(), true));
            item.add("facings", facings);
            JsonArray partners = new JsonArray();
            List<BlockState> bases = new ArrayList<>();
            bases.add(block.defaultBlockState());
            if (facing != null) for (String direction : List.of("north", "east", "south", "west"))
                if (facing.getValue(direction).isPresent()) bases.add(with(block.defaultBlockState(), facing, direction));
            for (BlockState base : bases) {
                var half = net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF;
                if (base.hasProperty(half)) partners.add(describe(base.setValue(half,
                        net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), selection.min(), true));
                if (base.getBlock() instanceof net.minecraft.world.level.block.BedBlock)
                    partners.add(describe(base.setValue(net.minecraft.world.level.block.BedBlock.PART,
                            net.minecraft.world.level.block.state.properties.BedPart.HEAD), selection.min(), true));
            }
            if (!partners.isEmpty()) item.add("partners", partners);
            if (text.startsWith("framedblocks:")) {
                List<BlockState> variants = new ArrayList<>(List.of(block.defaultBlockState()));
                JsonObject editable = new JsonObject();
                for (Property<?> property : block.getStateDefinition().getProperties()) {
                    if (com.raidpack.builder.compat.FramedBlocksCompat.derived(property) || property.getName().equals("waterlogged")) continue;
                    editable.add(property.getName(), allowed(property));
                    List<BlockState> next = new ArrayList<>();
                    for (BlockState base : variants) for (JsonElement value : allowed(property)) next.add(with(base, property, value.getAsString()));
                    if (next.size() > 256) throw new IllegalArgumentException(tr("g3.builder.too_many_framed_variants", text));
                    variants = next;
                }
                item.add("editable_properties", editable);
                JsonArray encoded = new JsonArray();
                for (BlockState variant : variants) encoded.add(describe(variant, selection.min(), true));
                item.add("variants", encoded);
            }
            models.add(text, item);
        }
        return models;
    }

    JsonObject describe(BlockState state, BlockPos pos) {
        return describe(state, pos, false);
    }

    private JsonObject describe(BlockState state, BlockPos pos, boolean isolated) {
        return (isolated ? isolatedDescriptions : descriptions).computeIfAbsent(state, ignored -> {
            JsonObject value = new JsonObject(), properties = new JsonObject();
            String id = Objects.requireNonNull(ForgeRegistries.BLOCKS.getKey(state.getBlock())).toString();
            value.addProperty("block", id);
            Map<String, String> propertyMap = new HashMap<>();
            for (Property<?> property : state.getProperties()) property(state, property, properties, propertyMap);
            if (properties.size() > 0) value.add("properties", properties);
            value.addProperty("air", state.isAir());
            value.addProperty("fluid", !state.getFluidState().isEmpty());
            value.addProperty("block_entity", state.hasBlockEntity());
            value.addProperty("double_block", state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF));
            value.addProperty("bed", state.getBlock() instanceof net.minecraft.world.level.block.BedBlock);
            try {
                net.minecraft.world.level.BlockGetter shapes = isolated ? net.minecraft.world.level.EmptyBlockGetter.INSTANCE : level;
                value.add("collision", boxes(state.getCollisionShape(shapes, pos).toAabbs()));
                value.add("outline", boxes(state.getShape(shapes, pos).toAabbs()));
                value.addProperty("solid_top", state.isFaceSturdy(shapes, pos, Direction.UP));
                value.addProperty("shape_source", isolated ? "isolated_state_sample" : "world_position_sample");
                if (id.startsWith("framedblocks:") && isolated)
                    value.addProperty("solid_top", Block.isFaceFull(state.getCollisionShape(shapes, pos), Direction.UP));
            } catch (RuntimeException error) { value.addProperty("shape_unknown", true); }
            // Static asset geometry is distinct from collision. Custom/dynamic loaders stay unknown.
            value.add("model", MODEL_CACHE.computeIfAbsent(id + new TreeMap<>(propertyMap), ignoredKey ->
                    BuilderModelGeometry.describe(id, propertyMap, path -> cachedAsset(state.getBlock(), path))).deepCopy());
            if (id.startsWith("framedblocks:") && value.has("outline") && !value.getAsJsonArray("outline").isEmpty()) {
                JsonObject proxy = new JsonObject();
                proxy.addProperty("known", true); proxy.addProperty("approximate", true);
                proxy.addProperty("source", "server_outline_voxels; dynamic sloped render is approximate");
                proxy.add("boxes", value.get("outline").deepCopy());
                double[] bounds = {Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,
                        Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY};
                for (JsonElement box : value.getAsJsonArray("outline")) for (int axis = 0; axis < 3; axis++) {
                    bounds[axis] = Math.min(bounds[axis], box.getAsJsonArray().get(axis).getAsDouble());
                    bounds[axis + 3] = Math.max(bounds[axis + 3], box.getAsJsonArray().get(axis + 3).getAsDouble());
                }
                proxy.add("bounds", BuilderModelGeometry.array(bounds)); value.add("model", proxy);
            }
            return value;
        }).deepCopy();
    }

    void verifyFresh() {
        for (var entry : states.entrySet()) {
            BlockPos pos = entry.getKey();
            if (!level.hasChunkAt(pos) || !level.getBlockState(pos).equals(entry.getValue()))
                throw new IllegalArgumentException(tr("g3.builder.area_changed_after_snapshot", pos));
            var entity = level.getBlockEntity(pos);
            CompoundTag before = entities.get(pos);
            if (before == null ? entity != null : entity == null || !before.equals(entity.saveWithFullMetadata()))
                throw new IllegalArgumentException(tr("g3.builder.block_content_changed", pos));
        }
        for (BlockPos pos : unknown) if (level.hasChunkAt(pos) && pos.getY() >= level.getMinBuildHeight() && pos.getY() < level.getMaxBuildHeight())
            throw new IllegalArgumentException(tr("g3.builder.surroundings_loaded_after_snapshot"));
    }

    boolean inside(BlockPos pos) {
        return pos.getX() >= selection.min().getX() && pos.getX() <= selection.max().getX()
                && pos.getY() >= selection.min().getY() && pos.getY() <= selection.max().getY()
                && pos.getZ() >= selection.min().getZ() && pos.getZ() <= selection.max().getZ();
    }
    private static JsonObject readAsset(Block block, String path) {
        // Forge mod resources can live in separate Java modules; use their owning mod file first.
        try {
            String namespace = path.split("/", 3)[1];
            var info = net.minecraftforge.fml.ModList.get().getModFileById(namespace);
            if (info != null) {
                var asset = info.getFile().findResource(path);
                if (java.nio.file.Files.isRegularFile(asset)) try (var stream = java.nio.file.Files.newInputStream(asset)) {
                    return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                }
            }
        } catch (Exception ignored) { /* Minecraft resources and development classpaths may need class lookup. */ }
        var input = block.getClass().getResourceAsStream("/" + path);
        if (input == null) input = Block.class.getResourceAsStream("/" + path);
        try (var stream = input) {
            if (stream == null) return null;
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception error) { return null; }
    }
    private static JsonObject cachedAsset(Block block, String path) {
        if (!ASSET_CACHE.containsKey(path)) ASSET_CACHE.put(path, readAsset(block, path));
        return ASSET_CACHE.get(path);
    }
    private static JsonArray boxes(List<AABB> shapes) {
        JsonArray result = new JsonArray();
        for (AABB box : shapes) result.add(BuilderModelGeometry.array(new double[]{box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ}));
        return result;
    }
    private static <T extends Comparable<T>> JsonArray allowed(Property<T> property) {
        JsonArray values = new JsonArray(); for (T value : property.getPossibleValues()) values.add(property.getName(value)); return values;
    }
    private static <T extends Comparable<T>> BlockState with(BlockState state, Property<T> property, String value) { return state.setValue(property, property.getValue(value).orElseThrow()); }
    private static <T extends Comparable<T>> void property(BlockState state, Property<T> property, JsonObject json, Map<String, String> map) {
        String name = property.getName(state.getValue(property)); json.addProperty(property.getName(), name); map.put(property.getName(), name);
    }
    static JsonArray vector(int x, int y, int z) { JsonArray a = new JsonArray(); a.add(x); a.add(y); a.add(z); return a; }
    private static JsonArray run(int state, int count) { JsonArray a = new JsonArray(); a.add(state); a.add(count); return a; }
}
