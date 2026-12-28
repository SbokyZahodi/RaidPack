package com.raidpack.hideout.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.Collections;
import com.raidpack.hideout.HideoutFootprint;
import com.raidpack.hideout.HideoutContent;
import com.raidpack.hideout.HideoutLayout;
import com.raidpack.ExampleMod;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.raidpack.geometry.StaticBlockModelGeometry;

/** Optional ZCraft model footprint API. No client classes or hard dependency. */
public final class ZcraftHideoutCompat {
    private static Method boundsMethod;
    private static Method localShapeMethod;
    private static final Map<BlockState, List<AABB>> VISUAL = new java.util.concurrent.ConcurrentHashMap<>();
    private ZcraftHideoutCompat() { }
    private static synchronized void resolveMethods() throws ReflectiveOperationException {
        if (boundsMethod != null && localShapeMethod != null) return;
        Class<?> cache = Class.forName("com.zcraft.decorations.model.ModelShapeCache");
        boundsMethod = cache.getMethod("getOrCreateIntBounds", String.class, Direction.class);
        localShapeMethod = cache.getMethod("getOrCreateLocalShape", String.class, Direction.class, int.class, int.class, int.class);
    }
    public static boolean available() {
        return net.minecraftforge.fml.ModList.get().isLoaded("zcraft_decorations");
    }

    public static Block workshopBlock(BlockBehaviour.Properties properties) {
        return modelBlock(HideoutContent.WORKSHOP_BLOCK, properties);
    }

    public static Block modelBlock(String modelId, BlockBehaviour.Properties properties) {
        try {
            Class<?> type = Class.forName("com.zcraft.decorations.block.ModelBasedFacingBlock");
            return (Block) type.getConstructor(String.class, BlockBehaviour.Properties.class, boolean.class, boolean.class)
                    .newInstance(modelId, properties, false, true);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot create shelter furniture block " + modelId, error);
        }
    }

    public static ResourceLocation equipmentId(String block) {
        return new ResourceLocation(HideoutLayout.isCustomZcraftBlock(block) ? ExampleMod.MODID : "zcraft_decorations", block);
    }

    private static boolean usesZcraftGeometry(ResourceLocation id) {
        return id != null && (id.getNamespace().equals("zcraft_decorations")
                || (id.getNamespace().equals(ExampleMod.MODID) && HideoutLayout.isCustomZcraftBlock(id.getPath())));
    }

    public static BlockState state(String block, Direction facing) {
        ResourceLocation id = equipmentId(block);
        if (HideoutLayout.isCustomZcraftBlock(block) && !available())
            throw new IllegalStateException("g2.hideout.equipment_missing\u0001" + block);
        if (!ForgeRegistries.BLOCKS.containsKey(id)) throw new IllegalStateException("g2.hideout.equipment_missing\u0001" + block);
        BlockState state = ForgeRegistries.BLOCKS.getValue(id).defaultBlockState();
        return state.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ? state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing) : state;
    }
    public static boolean isProxy(ServerLevel level, BlockPos pos) {
        var entity = level.getBlockEntity(pos);
        return entity != null && entity.getClass().getName().equals("com.zcraft.decorations.block.entity.CollisionProxyBlockEntity");
    }
    public static boolean proxyOf(ServerLevel level, BlockPos pos, BlockPos origin) {
        BlockPos owner = proxyOrigin(level, pos);
        return origin.equals(owner);
    }
    public static BlockPos proxyOrigin(ServerLevel level, BlockPos pos) {
        if (!isProxy(level, pos)) return null;
        try {
            Object origin = level.getBlockEntity(pos).getClass().getMethod("getOrigin").invoke(level.getBlockEntity(pos));
            return origin instanceof BlockPos bp ? bp : null;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot verify furniture proxy owner", error);
        }
    }
    public static List<BlockPos> cells(BlockState state, BlockPos origin) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        if (!usesZcraftGeometry(id)) return List.of(origin);
        try {
            resolveMethods();
            if (boundsMethod == null) throw new IllegalStateException("ZCraft footprint API unavailable");
            Direction facing = state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                    ? state.getValue(BlockStateProperties.HORIZONTAL_FACING) : Direction.NORTH;
            Object bounds = boundsMethod.invoke(null, id.getPath(), facing);
            Class<?> type = bounds.getClass();
            int x1 = (int) type.getMethod("minX").invoke(bounds), x2 = (int) type.getMethod("maxX").invoke(bounds);
            int y1 = (int) type.getMethod("minY").invoke(bounds), y2 = (int) type.getMethod("maxY").invoke(bounds);
            int z1 = (int) type.getMethod("minZ").invoke(bounds), z2 = (int) type.getMethod("maxZ").invoke(bounds);
            if ((long) (x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1) > 4096)
                throw new IllegalStateException("Oversized ZCraft footprint");
            List<BlockPos> result = new ArrayList<>();
            result.add(origin);
            for (BlockPos offset : BlockPos.betweenClosed(x1, y1, z1, x2, y2, z2)) {
                BlockPos pos = origin.offset(offset);
                if (!pos.equals(origin)) {
                    var shape = (net.minecraft.world.phys.shapes.VoxelShape)localShapeMethod.invoke(null,
                            id.getPath(), facing, offset.getX(), offset.getY(), offset.getZ());
                    if (!shape.isEmpty()) result.add(pos.immutable());
                }
            }
            if (HideoutLayout.isCustomZcraftBlock(id.getPath()) && result.size() == 1)
                throw new IllegalStateException("ZCraft did not load the custom shelter geometry: " + id.getPath());
            return result;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot verify ZCraft furniture footprint", failure);
        }
    }
    public static Set<BlockPos> occupiedCells(BlockState state, BlockPos origin) {
        Set<BlockPos> result = new LinkedHashSet<>(cells(state, origin));
        var id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        if (usesZcraftGeometry(id))
            result.addAll(HideoutFootprint.cells(VISUAL.computeIfAbsent(state, s -> visualParts(s, id))
                    .stream().map(box -> box.move(origin)).toList()));
        return Collections.unmodifiableSet(result);
    }
    public static AABB bounds(BlockState state, BlockPos origin) {
        AABB result = new AABB(origin);
        for (BlockPos cell : cells(state, origin)) result = result.minmax(new AABB(cell));
        var id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        if (usesZcraftGeometry(id)) {
            for (AABB visual : VISUAL.computeIfAbsent(state, s -> visualParts(s, id))) result = result.minmax(visual.move(origin));
        }
        return result;
    }
    public static List<AABB> modelBoxes(BlockState state, BlockPos origin) {
        var id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        if (!usesZcraftGeometry(id)) return List.of(new AABB(origin));
        return VISUAL.computeIfAbsent(state, s -> visualParts(s, id)).stream().map(b -> b.move(origin)).toList();
    }
    private static List<AABB> visualParts(BlockState state, ResourceLocation id) {
        Map<String,String> properties = new HashMap<>();
        state.getValues().forEach((key,value) -> properties.put(key.getName(), value.toString().toLowerCase(java.util.Locale.ROOT)));
        JsonObject model = StaticBlockModelGeometry.describe(id.toString(), properties, ZcraftHideoutCompat::asset, 2048);
        if (!model.has("known") || !model.get("known").getAsBoolean() || !model.has("bounds"))
            throw new IllegalStateException("Cannot verify furniture visual bounds");
        List<AABB> parts = new ArrayList<>();
        for (var element : model.getAsJsonArray("boxes")) {
            var b = element.getAsJsonArray();
            parts.add(new AABB(b.get(0).getAsDouble(),b.get(1).getAsDouble(),b.get(2).getAsDouble(),
                    b.get(3).getAsDouble(),b.get(4).getAsDouble(),b.get(5).getAsDouble()));
        }
        return List.copyOf(parts);
    }
    private static JsonObject asset(String path) {
        try {
            String namespace = path.split("/",3)[1];
            var info = net.minecraftforge.fml.ModList.get().getModFileById(namespace);
            if (info == null) return null;
            var asset = info.getFile().findResource(path);
            if (!java.nio.file.Files.isRegularFile(asset)) return null;
            try (var stream = java.nio.file.Files.newBufferedReader(asset, java.nio.charset.StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(stream).getAsJsonObject();
            }
        } catch (Exception unavailable) { return null; }
    }
}
