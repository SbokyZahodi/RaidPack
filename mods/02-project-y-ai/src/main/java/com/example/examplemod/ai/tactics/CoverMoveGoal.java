package com.example.examplemod.ai.tactics;

import com.example.examplemod.ai.awareness.CombatAwareness;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Relocates a fighting operator to peek-cover or a spread flank, then yields
 * so TACZ can shoot. MOVE+LOOK while relocating; idle once the candidate is
 * close enough that {@link CoverSearch} returns null.
 */
public final class CoverMoveGoal extends Goal {
    private final Mob mob;
    private CoverSearch.Candidate dest;
    private int searchCooldown;
    private int repath;

    public CoverMoveGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive() || !(mob.level() instanceof ServerLevel)) {
            dest = null;
            return false;
        }
        // Yield to TACZ's own fire goal while the target is visible: cover is
        // only for repositioning when the enemy cannot be engaged from here.
        if (mob.getSensing().hasLineOfSight(target)) {
            dest = null;
            return false;
        }
        if (searchCooldown > 0) {
            searchCooldown--;
            return dest != null && farEnough(dest);
        }
        searchCooldown = 20;
        dest = CoverSearch.find(query(target), world());
        return dest != null && farEnough(dest);
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive() || dest == null
                || mob.getSensing().hasLineOfSight(target)) {
            return false;
        }
        double dx = dest.x() - mob.getX();
        double dz = dest.z() - mob.getZ();
        return dx * dx + dz * dz > 1.8 * 1.8;
    }

    @Override
    public void start() {
        repath = 0;
        if (dest != null) {
            mob.getNavigation().moveTo(dest.x(), dest.y(), dest.z(), 1.15);
        }
    }

    @Override
    public void stop() {
        dest = null;
        mob.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        LivingEntity target = mob.getTarget();
        if (target != null) {
            mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
        }
        if (dest == null) {
            return;
        }
        if (repath++ % 10 == 0) {
            mob.getNavigation().moveTo(dest.x(), dest.y(), dest.z(), 1.15);
        }
    }

    private boolean farEnough(CoverSearch.Candidate candidate) {
        double dx = candidate.x() - mob.getX();
        double dz = candidate.z() - mob.getZ();
        return dx * dx + dz * dz > CoverSearch.START_DISTANCE * CoverSearch.START_DISTANCE;
    }

    private CoverSearch.Query query(LivingEntity target) {
        float max = mob.getMaxHealth();
        double ratio = max <= 0 ? 1 : Math.max(0, Math.min(1, mob.getHealth() / max));
        return new CoverSearch.Query(
                mob.getX(), mob.getY(), mob.getZ(),
                target.getX(), target.getY(), target.getZ(),
                ratio, Long.hashCode(mob.getUUID().getLeastSignificantBits()));
    }

    private CoverSearch.World world() {
        return new LevelWorld((ServerLevel) mob.level());
    }

    static final class LevelWorld implements CoverSearch.World {
        private final ServerLevel level;

        LevelWorld(ServerLevel level) {
            this.level = level;
        }

        @Override
        public int groundY(int x, int z) {
            if (!level.hasChunk(x >> 4, z >> 4)) {
                return Integer.MIN_VALUE;
            }
            return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        }

        @Override
        public boolean standable(int x, int y, int z) {
            BlockPos feet = new BlockPos(x, y, z);
            if (!level.getWorldBorder().isWithinBounds(feet) || !level.getFluidState(feet).isEmpty()) {
                return false;
            }
            BlockPos below = feet.below();
            if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                return false;
            }
            return level.noCollision(new AABB(x + 0.1, y, z + 0.1, x + 0.9, y + 1.8, z + 0.9));
        }

        @Override
        public boolean restricted(int x, int y, int z) {
            return CombatAwareness.isRestricted(new BlockPos(x, y, z));
        }

        @Override
        public boolean los(double x, double y, double z, double tx, double ty, double tz) {
            BlockPos from = BlockPos.containing(x, y, z);
            BlockPos to = BlockPos.containing(tx, ty, tz);
            if (!level.hasChunk(from.getX() >> 4, from.getZ() >> 4)
                    || !level.hasChunk(to.getX() >> 4, to.getZ() >> 4)) {
                return false;
            }
            return level.clip(new ClipContext(
                    new Vec3(x, y, z), new Vec3(tx, ty, tz),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null)).getType() == HitResult.Type.MISS;
        }

        @Override
        public boolean solid(int x, int y, int z) {
            if (!level.hasChunk(x >> 4, z >> 4)) {
                return false;
            }
            BlockPos pos = new BlockPos(x, y, z);
            return level.getBlockState(pos).isCollisionShapeFullBlock(level, pos);
        }
    }
}
