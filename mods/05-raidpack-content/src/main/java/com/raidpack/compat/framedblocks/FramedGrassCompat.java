package com.raidpack.compat.framedblocks;

import com.raidpack.client.vegetation.GrassSurface;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.model.data.ModelData;
import xfacthd.framedblocks.api.block.FramedBlockEntity;
import xfacthd.framedblocks.api.block.IFramedBlock;
import xfacthd.framedblocks.api.block.IFramedDoubleBlockEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Optional FramedBlocks API calls stay here; the renderer guards them with ModList. */
public final class FramedGrassCompat {
    private record Key(BlockState state, ModelData data) { }
    private static final Map<Key, GrassSurface> CACHE = new ConcurrentHashMap<>();
    private static final Map<Key, GrassSurface> ANY_SURFACE_CACHE = new ConcurrentHashMap<>();
    private FramedGrassCompat() { }
    public static boolean candidate(BlockState state) { return state.getBlock() instanceof IFramedBlock; }
    public static void clear() { CACHE.clear(); ANY_SURFACE_CACHE.clear(); }

    /**
     * Vertical Y shift (in [-1, 0]) needed to seat a ground plant flush on a sloped FramedBlock below it.
     * Supports both single-block plants (fern, grass, dead_bush) and double-tall plants (tall_grass, large_fern).
     */
    public static float plantGroundOffset(BlockAndTintGetter level, BlockPos plantPos, BlockState plantState) {
        if (level == null || plantPos == null || plantState == null) return 0f;
        boolean upper = plantState.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && plantState.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER;
        BlockPos supportPos = upper ? plantPos.below(2) : plantPos.below();
        BlockState supportState = level.getBlockState(supportPos);
        if (!candidate(supportState)) return 0f;
        float topY = anySurfaceHeight(level, supportPos, supportState);
        if (!Float.isFinite(topY)) return 0f;
        float dy = topY - 1f;
        return dy >= -1e-4f ? 0f : Math.max(-1f, dy);
    }

    /** Exact top height (0..1) at block center (0.5, 0.5) for any FramedBlock regardless of camo, or NaN. */
    public static float anySurfaceHeight(BlockAndTintGetter level, BlockPos pos, BlockState state) {
        GrassSurface surface = anySurface(level, pos, state);
        return surface == null ? Float.NaN : surface.anyHeight(0.5f, 0.5f);
    }

    /** Full upward-facing triangle surface for any FramedBlock regardless of camo (e.g. sloped dirt/gravel/podzol). */
    public static synchronized GrassSurface anySurface(BlockAndTintGetter level, BlockPos pos, BlockState state) {
        if (!(level.getBlockEntity(pos) instanceof FramedBlockEntity entity)) return null;
        ModelData entityData = entity.getModelData();
        Key key = new Key(state, entityData);
        GrassSurface cached = ANY_SURFACE_CACHE.get(key);
        if (cached != null) return cached.hasGrass() ? cached : null;
        var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        ModelData data = model.getModelData(level, pos, state, entityData);
        RandomSource random = RandomSource.create(42);
        var triangles = new ArrayList<GrassSurface.Triangle>();
        for (var layer : model.getRenderTypes(state, random, data)) {
            for (int face = 0; face < 7; face++) {
                random.setSeed(42);
                Direction side = face == 6 ? null : Direction.values()[face];
                for (BakedQuad quad : model.getQuads(state, side, random, data, layer)) {
                    int[] vertices = quad.getVertices();
                    int stride = vertices.length / 4;
                    GrassSurface.Point[] points = new GrassSurface.Point[4];
                    for (int i = 0; i < 4; i++) {
                        int offset = i * stride;
                        points[i] = new GrassSurface.Point(Float.intBitsToFloat(vertices[offset]),
                                Float.intBitsToFloat(vertices[offset + 1]), Float.intBitsToFloat(vertices[offset + 2]));
                    }
                    addAnyUpwardTriangle(triangles, points[0], points[1], points[2]);
                    addAnyUpwardTriangle(triangles, points[0], points[2], points[3]);
                }
            }
        }
        GrassSurface surface = new GrassSurface(triangles);
        if (ANY_SURFACE_CACHE.size() >= 8192) ANY_SURFACE_CACHE.clear();
        ANY_SURFACE_CACHE.put(key, surface);
        return surface.hasGrass() ? surface : null;
    }

    private static void addAnyUpwardTriangle(ArrayList<GrassSurface.Triangle> result, GrassSurface.Point a,
                                             GrassSurface.Point b, GrassSurface.Point c) {
        Vec3 ab = new Vec3(b.x() - a.x(), b.y() - a.y(), b.z() - a.z());
        Vec3 ac = new Vec3(c.x() - a.x(), c.y() - a.y(), c.z() - a.z());
        if (ab.cross(ac).y < 1e-7) return;
        result.add(new GrassSurface.Triangle(a, b, c, true));
    }

    /** Guarded for grass builder threads: block entities and baked models are queried off-thread. */
    public static synchronized GrassSurface surface(ClientLevel level, BlockPos pos, BlockState state) {
        if (!(level.getBlockEntity(pos) instanceof FramedBlockEntity entity)) return null;
        // Most frames in buildings have stone camo. Avoid fetching their baked geometry.
        if (!grassy(entity.getCamo().getState()) && !(entity instanceof IFramedDoubleBlockEntity doubled
                && grassy(doubled.getCamoTwo().getState()))) return null;
        ModelData entityData = entity.getModelData();
        Key key = new Key(state, entityData);
        GrassSurface cached = CACHE.get(key);
        if (cached != null) return cached.hasGrass() ? cached : null;
        var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        ModelData data = model.getModelData(level, pos, state, entityData);
        RandomSource random = RandomSource.create(42);
        var triangles = new ArrayList<GrassSurface.Triangle>();
        for (var layer : model.getRenderTypes(state, random, data)) {
            for (int face = 0; face < 7; face++) {
                random.setSeed(42);
                Direction side = face == 6 ? null : Direction.values()[face];
                for (BakedQuad quad : model.getQuads(state, side, random, data, layer)) {
                    int[] vertices = quad.getVertices();
                    int stride = vertices.length / 4;
                    GrassSurface.Point[] points = new GrassSurface.Point[4];
                    for (int i = 0; i < 4; i++) {
                        int offset = i * stride;
                        points[i] = new GrassSurface.Point(Float.intBitsToFloat(vertices[offset]),
                                Float.intBitsToFloat(vertices[offset + 1]), Float.intBitsToFloat(vertices[offset + 2]));
                    }
                    addTriangle(triangles, points[0], points[1], points[2], quad.getDirection(), entity, pos);
                    addTriangle(triangles, points[0], points[2], points[3], quad.getDirection(), entity, pos);
                }
            }
        }
        GrassSurface result = new GrassSurface(triangles);
        if (CACHE.size() >= 8192) CACHE.clear();
        CACHE.put(key, result);
        return result.hasGrass() ? result : null;
    }

    private static void addTriangle(ArrayList<GrassSurface.Triangle> result, GrassSurface.Point a,
                                    GrassSurface.Point b, GrassSurface.Point c, Direction face,
                                    FramedBlockEntity entity, BlockPos pos) {
        Vec3 ab = new Vec3(b.x() - a.x(), b.y() - a.y(), b.z() - a.z());
        Vec3 ac = new Vec3(c.x() - a.x(), c.y() - a.y(), c.z() - a.z());
        Vec3 normal = ab.cross(ac);
        // Use the actual face winding. Slopes can retain a horizontal nominal
        // Direction even though the rendered normal points up or down.
        if (normal.y < 1e-7) return; // Vertical sides and undersides cannot grow grass.
        Vec3 center = new Vec3(pos.getX() + (a.x() + b.x() + c.x()) / 3,
                pos.getY() + (a.y() + b.y() + c.y()) / 3, pos.getZ() + (a.z() + b.z() + c.z()) / 3);
        BlockState camo = entity.getCamo(new BlockHitResult(center, face, pos, false)).getState();
        boolean grass = grassy(camo);
        // Keep stone triangles too: a grassy lower component must not grow through a stone upper one.
        result.add(new GrassSurface.Triangle(a, b, c, grass));
    }

    private static boolean grassy(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) && !state.getValue(BlockStateProperties.SNOWY);
    }
}
