package com.raidpack.anomalies.roaming;

import com.raidpack.anomalies.AnomalyGround;
import com.raidpack.anomalies.AnomalyImpactDamage;
import com.raidpack.region.ZoneRegion;
import com.raidpack.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Locale;

/**
 * Shared physics, terrain-following, horizontal wall/tree collision with reflection normals,
 * line-of-sight cover checks, surface conductivity classification (soft earth vs hard stone/wood/roof),
 * safe-zone exclusion, and authoritative damage/motion helpers for roaming predator anomalies.
 */
public final class RoamingAnomalyPhysics {
    private RoamingAnomalyPhysics() {
    }

    /** Surface conductivity class for ground-sensing predators (Mole / Крот). */
    public enum SurfaceKind {
        /** Grass, dirt, mud, podzol, sand, gravel, snow, clay, moss — conducts footsteps. */
        SOFT_EARTH,
        /** Stone, concrete, brick, asphalt, wood planks, roofs, metal, glass — blocks footsteps. */
        HARD_COVER,
        /** Water or lava. */
        LIQUID,
        /** Airborne / no support below. */
        AIR
    }

    /** Result of a horizontal movement step with obstacle collision detection. */
    public record CollisionResult(
            Vec3 pos,
            Vec3 vel,
            boolean hitWall,
            Vec3 wallNormal,
            BlockPos hitBlock
    ) {
    }

    private static final int MAX_GROUND_DROP_SEARCH = 64;

    /** Samples local terrain surface near {@code refY}, staying chunk-safe and descending to ground if airborne. */
    public static double sampleGround(Level level, double x, double z, double refY) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        if (!level.hasChunk(bx >> 4, bz >> 4)) {
            return refY;
        }
        double localX = x - bx;
        double localZ = z - bz;
        double local = AnomalyGround.surface(level, x, z, refY);
        if (hasSupportNear(level, bx, bz, localX, localZ, local)) {
            return local;
        }
        // AnomalyGround.surface only searches +-4 blocks; when a roaming anomaly drifts off a roof,
        // ledge, or cliff (or spawns above one), descend further so it never freezes in the sky.
        return findGroundBelow(level, bx, bz, localX, localZ, refY, MAX_GROUND_DROP_SEARCH);
    }

    private static boolean hasSupportNear(Level level, int bx, int bz, double localX, double localZ, double surfaceY) {
        int baseBlockY = (int) Math.floor(surfaceY - 0.02D);
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        for (int y = baseBlockY + 1; y >= baseBlockY - 1; y--) {
            if (y < minY || y >= maxY) {
                continue;
            }
            double top = collisionTopAt(level, bx, y, bz, localX, localZ);
            if (Double.isFinite(top) && Math.abs((y + top) - surfaceY) <= 0.18D) {
                return true;
            }
        }
        return false;
    }

    private static double findGroundBelow(Level level, int bx, int bz, double localX, double localZ,
                                          double refY, int maxDrop) {
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        return descendToSupport(refY, minY, maxDrop, y -> {
            if (y < minY || y >= maxY) {
                return Double.NEGATIVE_INFINITY;
            }
            return collisionTopAt(level, bx, y, bz, localX, localZ);
        });
    }

    private static double collisionTopAt(Level level, int bx, int by, int bz, double localX, double localZ) {
        BlockPos pos = new BlockPos(bx, by, bz);
        BlockState state = level.getBlockState(pos);
        if (isPassThroughObstacle(state)) {
            return Double.NEGATIVE_INFINITY;
        }
        VoxelShape shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            return Double.NEGATIVE_INFINITY;
        }
        if (shape == net.minecraft.world.phys.shapes.Shapes.block()) {
            return 1.0D;
        }
        return shape.max(Direction.Axis.Y, localZ, localX);
    }

    /**
     * Pure descending probe used when {@link AnomalyGround#surface} falls back in open air
     * (drops deeper than 4 blocks). Returns {@code refY} if no solid surface exists within {@code maxDrop}.
     */
    static double descendToSupport(double refY, int minY, int maxDrop,
                                   java.util.function.IntToDoubleFunction topAt) {
        int startY = (int) Math.floor(refY) - 1;
        int floorY = Math.max(minY, startY - Math.max(1, maxDrop));
        for (int y = startY; y >= floorY; y--) {
            double top = topAt.applyAsDouble(y);
            if (Double.isFinite(top)) {
                return y + top;
            }
        }
        return refY;
    }

    /**
     * Advances a roaming anomaly horizontally by {@code step} while checking solid walls,
     * tree trunks, vehicles, and tall obstacles at body height. If blocked, computes an
     * accurate horizontal wall normal so behaviors like Katun can ricochet cleanly like a
     * billiard ball, while others can slide or stop.
     */
    public static CollisionResult moveHorizontalWithCollision(Level level, Vec3 currentPos, Vec3 velocity,
                                                              double radius, double stepUpHeight,
                                                              double hoverHeight, boolean reflectOnHit,
                                                              double restitution) {
        double hDist = Math.hypot(velocity.x, velocity.z);
        if (hDist < 1.0E-5D) {
            double ground = sampleGround(level, currentPos.x, currentPos.z, currentPos.y - hoverHeight);
            Vec3 settled = new Vec3(currentPos.x, lerp(currentPos.y, ground + hoverHeight, 0.35D), currentPos.z);
            return new CollisionResult(settled, velocity, false, Vec3.ZERO, null);
        }

        double curGround = sampleGround(level, currentPos.x, currentPos.z, currentPos.y - hoverHeight);
        Vec3 probeDir = new Vec3(velocity.x / hDist, 0.0D, velocity.z / hDist);
        double checkRadius = Math.max(0.35D, radius * 0.72D);
        int subSteps = Math.max(1, (int) Math.ceil(hDist / 0.35D));
        Vec3 step = new Vec3(velocity.x / subSteps, 0.0D, velocity.z / subSteps);

        Vec3 pos = currentPos;
        double groundY = curGround;

        for (int s = 0; s < subSteps; s++) {
            double nx = pos.x + step.x;
            double nz = pos.z + step.z;
            int bx = (int) Math.floor(nx);
            int bz = (int) Math.floor(nz);
            if (!level.hasChunk(bx >> 4, bz >> 4)) {
                Vec3 normal = new Vec3(-probeDir.x, 0.0D, -probeDir.z);
                Vec3 nextVel = reflectOnHit ? reflectHorizontal(velocity, normal, restitution) : Vec3.ZERO;
                return new CollisionResult(pos, nextVel, true, normal, BlockPos.containing(nx, pos.y, nz));
            }

            // Probe solid obstacles ahead at two heights (waist + chest above ground) and left/right shoulders.
            ObstacleHit hit = probeObstacle(level, pos, nx, nz, groundY, checkRadius, stepUpHeight);
            if (hit != null) {
                Vec3 normal = hit.normal();
                Vec3 nextVel = reflectOnHit
                        ? reflectHorizontal(velocity, normal, restitution)
                        : slideHorizontal(velocity, normal);
                // Push slightly clear of the hit face so the next tick does not re-collide immediately.
                Vec3 nudged = pos.add(normal.x * 0.08D, 0.0D, normal.z * 0.08D);
                return new CollisionResult(nudged, nextVel, true, normal, hit.blockPos());
            }

            double nextGround = sampleGround(level, nx, nz, groundY);
            double rise = nextGround - groundY;
            if (rise > stepUpHeight) {
                // Steep cliff / wall face: compute normal from axis separation.
                Vec3 normal = computeCliffNormal(level, pos.x, pos.z, nx, nz, groundY, stepUpHeight);
                Vec3 nextVel = reflectOnHit
                        ? reflectHorizontal(velocity, normal, restitution)
                        : slideHorizontal(velocity, normal);
                Vec3 nudged = pos.add(normal.x * 0.08D, 0.0D, normal.z * 0.08D);
                return new CollisionResult(nudged, nextVel, true, normal, BlockPos.containing(nx, nextGround, nz));
            }
            // Prevent dropping off extreme cliffs into voids (> 4.5 blocks shear drop) only for ground crawlers;
            // hover anomalies smoothly follow down.
            groundY = Math.abs(rise) <= 3.5D ? nextGround : lerp(groundY, nextGround, 0.35D);
            pos = new Vec3(nx, lerp(pos.y, groundY + hoverHeight, 0.45D), nz);
        }

        return new CollisionResult(pos, velocity, false, Vec3.ZERO, null);
    }

    private record ObstacleHit(Vec3 normal, BlockPos blockPos) {
    }

    private static ObstacleHit probeObstacle(Level level, Vec3 from, double nx, double nz,
                                             double groundY, double checkRadius, double stepUpHeight) {
        double dx = nx - from.x;
        double dz = nz - from.z;
        double len = Math.hypot(dx, dz);
        if (len < 1.0E-5D) {
            return null;
        }
        double dirX = dx / len;
        double dirZ = dz / len;
        double perpX = -dirZ;
        double perpZ = dirX;

        // Cast 3 parallel rays (center + left/right shoulders) at two heights above stepUpHeight.
        double[] heights = { groundY + stepUpHeight + 0.22D, groundY + stepUpHeight + 0.95D };
        double[] offsets = { 0.0D, checkRadius * 0.65D, -checkRadius * 0.65D };
        double reach = len + checkRadius;

        for (double y : heights) {
            for (double side : offsets) {
                Vec3 start = new Vec3(from.x + perpX * side, y, from.z + perpZ * side);
                Vec3 end = new Vec3(from.x + perpX * side + dirX * reach, y, from.z + perpZ * side + dirZ * reach);
                BlockHitResult result = level.clip(new ClipContext(
                        start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null));
                if (result.getType() == HitResult.Type.BLOCK) {
                    BlockPos hitPos = result.getBlockPos();
                    BlockState state = level.getBlockState(hitPos);
                    if (isPassThroughObstacle(state)) {
                        continue;
                    }
                    Direction face = result.getDirection();
                    Vec3 normal;
                    if (face.getAxis().isHorizontal()) {
                        normal = new Vec3(face.getStepX(), 0.0D, face.getStepZ());
                    } else {
                        normal = new Vec3(-dirX, 0.0D, -dirZ);
                    }
                    return new ObstacleHit(normal, hitPos);
                }
            }
        }
        return null;
    }

    private static Vec3 computeCliffNormal(Level level, double ox, double oz, double nx, double nz,
                                           double groundY, double stepUpHeight) {
        double groundX = sampleGround(level, nx, oz, groundY);
        double groundZ = sampleGround(level, ox, nz, groundY);
        boolean blockX = (groundX - groundY) > stepUpHeight;
        boolean blockZ = (groundZ - groundY) > stepUpHeight;
        double vx = blockX ? -Math.signum(nx - ox) : 0.0D;
        double vz = blockZ ? -Math.signum(nz - oz) : 0.0D;
        double len = Math.hypot(vx, vz);
        if (len < 1.0E-4D) {
            double dx = ox - nx;
            double dz = oz - nz;
            double d = Math.hypot(dx, dz);
            return d > 1.0E-4D ? new Vec3(dx / d, 0.0D, dz / d) : new Vec3(1.0D, 0.0D, 0.0D);
        }
        return new Vec3(vx / len, 0.0D, vz / len);
    }

    private static boolean isPassThroughObstacle(BlockState state) {
        return state.isAir()
                || state.is(BlockTags.LEAVES)
                || state.getBlock() instanceof LeavesBlock
                || state.is(BlockTags.REPLACEABLE_BY_TREES)
                || state.is(BlockTags.FLOWERS);
    }

    /** Pure billiard-ball reflection across a horizontal surface normal. */
    public static Vec3 reflectHorizontal(Vec3 vel, Vec3 normal, double restitution) {
        double nLen = Math.hypot(normal.x, normal.z);
        if (nLen < 1.0E-5D) {
            return new Vec3(-vel.x * restitution, 0.0D, -vel.z * restitution);
        }
        double nx = normal.x / nLen;
        double nz = normal.z / nLen;
        double dot = vel.x * nx + vel.z * nz;
        if (dot >= 0.0D) {
            // Already pointing away from wall; flip gently to ensure escape.
            return new Vec3(vel.x * restitution, 0.0D, vel.z * restitution);
        }
        double rx = (vel.x - 2.0D * dot * nx) * restitution;
        double rz = (vel.z - 2.0D * dot * nz) * restitution;
        return new Vec3(rx, 0.0D, rz);
    }

    /** Pure horizontal wall-slide projection removing velocity into the wall. */
    public static Vec3 slideHorizontal(Vec3 vel, Vec3 normal) {
        double nLen = Math.hypot(normal.x, normal.z);
        if (nLen < 1.0E-5D) {
            return Vec3.ZERO;
        }
        double nx = normal.x / nLen;
        double nz = normal.z / nLen;
        double dot = vel.x * nx + vel.z * nz;
        if (dot >= 0.0D) {
            return new Vec3(vel.x, 0.0D, vel.z);
        }
        return new Vec3(vel.x - dot * nx, 0.0D, vel.z - dot * nz);
    }

    /**
     * Checks unobstructed line-of-sight between a roaming anomaly and a target entity.
     * Tests both torso and eye heights; solid trees, concrete slabs, building corners,
     * and vehicles block sight cleanly so cover counterplay feels reliable.
     */
    public static boolean hasLineOfSight(Level level, Vec3 anomalyPos, LivingEntity target) {
        if (level == null || target == null) {
            return false;
        }
        Vec3 fromLow = new Vec3(anomalyPos.x, anomalyPos.y + 0.85D, anomalyPos.z);
        Vec3 fromHigh = new Vec3(anomalyPos.x, anomalyPos.y + 1.55D, anomalyPos.z);
        Vec3 targetChest = new Vec3(target.getX(), target.getY() + target.getBbHeight() * 0.55D, target.getZ());
        Vec3 targetEye = target.getEyePosition();
        return rayClear(level, fromLow, targetChest) || rayClear(level, fromHigh, targetEye);
    }

    private static boolean rayClear(Level level, Vec3 from, Vec3 to) {
        BlockHitResult hit = level.clip(new ClipContext(
                from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null));
        if (hit.getType() == HitResult.Type.MISS) {
            return true;
        }
        BlockState state = level.getBlockState(hit.getBlockPos());
        return isPassThroughObstacle(state);
    }

    /**
     * Classifies the surface directly beneath an entity's feet for footstep-sensing
     * anomalies (Mole / Крот). Soft soil/grass/sand/gravel/mud conducts steps; stone,
     * concrete, bricks, asphalt, wood planks, metal, roofs, and FramedBlocks do not.
     */
    public static SurfaceKind classifyUnderEntity(Level level, LivingEntity entity) {
        if (entity == null || level == null) {
            return SurfaceKind.AIR;
        }
        if (entity.isInWater() || entity.isInLava()) {
            return SurfaceKind.LIQUID;
        }
        if (!entity.onGround()) {
            return SurfaceKind.AIR;
        }
        BlockPos feetPos = BlockPos.containing(entity.getX(), entity.getY() - 0.08D, entity.getZ());
        if (!level.hasChunkAt(feetPos)) {
            return SurfaceKind.HARD_COVER;
        }
        BlockState below = level.getBlockState(feetPos);
        if (below.isAir() || below.getCollisionShape(level, feetPos).isEmpty()) {
            feetPos = feetPos.below();
            below = level.getBlockState(feetPos);
        }
        if (!level.getFluidState(feetPos).isEmpty()) {
            return SurfaceKind.LIQUID;
        }
        if (below.isAir()) {
            return SurfaceKind.AIR;
        }
        return classifyBlockState(below);
    }

    /** Classifies a Minecraft {@link BlockState} into soft earth vs hard cover. */
    public static SurfaceKind classifyBlockState(BlockState state) {
        if (state == null || state.isAir()) {
            return SurfaceKind.AIR;
        }
        if (!state.getFluidState().isEmpty()) {
            return SurfaceKind.LIQUID;
        }
        // In Project Y's STALKER_X256_PACK, snow/snow_block are retextured as asphalt roads
        // and clay is damp concrete — treat them strictly as HARD_COVER.
        if (state.is(BlockTags.SNOW)
                || state.is(Blocks.CLAY)) {
            return SurfaceKind.HARD_COVER;
        }
        // Explicitly soft natural ground tags.
        if (state.is(BlockTags.DIRT)
                || state.is(BlockTags.SAND)
                || state.is(Blocks.GRAVEL)
                || state.is(Blocks.FARMLAND)
                || state.is(Blocks.DIRT_PATH)
                || state.is(Blocks.SOUL_SAND)
                || state.is(Blocks.SOUL_SOIL)
                || state.is(Blocks.MOSS_BLOCK)
                || state.is(Blocks.MUD)
                || state.is(Blocks.MUDDY_MANGROVE_ROOTS)
                || state.is(Blocks.MYCELIUM)) {
            return SurfaceKind.SOFT_EARTH;
        }
        // Explicitly hard architectural/man-made/rock surfaces.
        if (state.is(BlockTags.PLANKS)
                || state.is(BlockTags.LOGS)
                || state.is(BlockTags.WOODEN_SLABS)
                || state.is(BlockTags.WOODEN_STAIRS)
                || state.is(BlockTags.SLABS)
                || state.is(BlockTags.STAIRS)
                || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.STONE_BRICKS)
                || state.is(BlockTags.TERRACOTTA)) {
            return SurfaceKind.HARD_COVER;
        }
        Block block = state.getBlock();
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(block);
        SurfaceKind byId = classifyBlockId(key == null ? "" : key.toString());
        if (byId != null) {
            return byId;
        }
        SoundType sound = state.getSoundType();
        if (sound == SoundType.GRASS || sound == SoundType.GRAVEL || sound == SoundType.SAND
                || sound == SoundType.MUD || sound == SoundType.ROOTED_DIRT
                || sound == SoundType.MOSS) {
            return SurfaceKind.SOFT_EARTH;
        }
        return SurfaceKind.HARD_COVER;
    }

    /**
     * Pure ID-based classifier for modded/vanilla block IDs (unit-testable without Minecraft bootstrap).
     * Returns {@code null} when indeterminate so callers can inspect SoundType.
     */
    public static SurfaceKind classifyBlockId(String blockId) {
        if (blockId == null || blockId.isEmpty()) {
            return null;
        }
        String id = blockId.toLowerCase(Locale.ROOT);
        // Hard architectural/man-made/rock keywords always win first (e.g. framedblocks, asphalt, concrete, roof, wood, stone).
        if (id.contains("framed") || id.contains("plank") || id.contains("wood") || id.contains("log")
                || id.contains("stone") || id.contains("cobble") || id.contains("brick")
                || id.contains("concrete") || id.contains("asphalt") || id.contains("metal")
                || id.contains("iron") || id.contains("steel") || id.contains("roof")
                || id.contains("tile") || id.contains("slab") || id.contains("stair")
                || id.contains("glass") || id.contains("slate") || id.contains("granite")
                || id.contains("diorite") || id.contains("andesite") || id.contains("basalt")
                || id.contains("road") || id.contains("pavement") || id.contains("floor")
                || id.contains("crate") || id.contains("barrel") || id.contains("car")
                || id.contains("truck") || id.contains("vehicle") || id.contains("bunker")
                || id.contains("sheet") || id.contains("plate") || id.contains("grate")
                || id.contains("snow") || id.contains("clay") || id.contains("obsidian")) {
            return SurfaceKind.HARD_COVER;
        }
        if (id.contains("grass") || id.contains("dirt") || id.contains("soil") || id.contains("mud")
                || id.contains("sand") || id.contains("gravel") || id.contains("podzol")
                || id.contains("mycelium") || id.contains("moss")
                || id.contains("turf") || id.contains("loam")
                || id.contains("peat") || id.contains("farmland")) {
            return SurfaceKind.SOFT_EARTH;
        }
        return null;
    }

    /** Whether a ground column at (x, z) is soft earth (used by Mole to avoid tunneling through concrete buildings). */
    public static boolean isSoftGroundAt(Level level, double x, double z, double refY) {
        double ground = sampleGround(level, x, z, refY);
        BlockPos pos = BlockPos.containing(x, ground - 0.12D, z);
        if (!level.hasChunkAt(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            state = level.getBlockState(pos.below());
        }
        return classifyBlockState(state) == SurfaceKind.SOFT_EARTH;
    }

    /** True if the player can be targeted by roaming predators (alive, non-creative, non-spectator, outside safe zones). */
    public static boolean isValidTarget(ServerLevel level, ServerPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator() || player.isCreative()) {
            return false;
        }
        return !isInProtectedZone(level, player.getX(), player.getZ());
    }

    /** True if (x, z) is inside a safe or extraction zone. */
    public static boolean isInProtectedZone(ServerLevel level, double x, double z) {
        String dim = level.dimension().location().toString();
        BlockPos col = BlockPos.containing(x, 64, z);
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (!region.dimensionId().equals(dim)) {
                continue;
            }
            String type = region.type();
            if ("safe".equalsIgnoreCase(type) || "extraction".equalsIgnoreCase(type)) {
                if (region.containsHorizontal(dim, col)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** True if (x, z) is inside a named boundary region (or true if boundaryId is empty). */
    public static boolean insideBoundary(ServerLevel level, String boundaryId, double x, double z) {
        if (boundaryId == null || boundaryId.isEmpty()) {
            return true;
        }
        String dim = level.dimension().location().toString();
        BlockPos col = BlockPos.containing(x, 64, z);
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (region.dimensionId().equals(dim) && region.id().equals(boundaryId)) {
                return region.containsHorizontal(dim, col);
            }
        }
        return true;
    }

    /** Authoritative velocity write synced immediately to player clients. */
    public static void setEntityMotion(LivingEntity entity, Vec3 motion) {
        entity.setDeltaMovement(motion);
        entity.hasImpulse = true;
        if (entity instanceof ServerPlayer player) {
            player.connection.send(new ClientboundSetEntityMotionPacket(player));
        }
    }

    /** Authoritative velocity impulse synced immediately to player clients. */
    public static void addEntityMotion(LivingEntity entity, Vec3 delta) {
        setEntityMotion(entity, entity.getDeltaMovement().add(delta));
    }

    /** Deals predator anomaly impact damage using RaidPack's armor-aware anomaly damage source. */
    public static boolean dealAnomalyDamage(ServerLevel level, LivingEntity victim,
                                            RoamingAnomalyType type, float amount) {
        if (victim == null || !victim.isAlive() || amount <= 0.0F) {
            return false;
        }
        return victim.hurt(new AnomalyImpactDamage(level, type), amount);
    }

    /** Checks if a position has open air volume for an anomaly to exist. */
    public static boolean hasClearSpace(Level level, double x, double groundY, double z) {
        BlockPos p1 = BlockPos.containing(x, groundY + 0.35D, z);
        BlockPos p2 = p1.above();
        if (!level.hasChunkAt(p1)) {
            return false;
        }
        VoxelShape s1 = level.getBlockState(p1).getCollisionShape(level, p1);
        VoxelShape s2 = level.getBlockState(p2).getCollisionShape(level, p2);
        return s1.isEmpty() && s2.isEmpty() && level.getFluidState(p1).isEmpty();
    }

    public static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }
}
