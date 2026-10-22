package com.example.examplemod.ai.tactics;

import com.example.examplemod.ai.awareness.CombatAwareness;
import com.example.examplemod.ai.awareness.CombatPerception;
import com.example.examplemod.world.StandingSurface;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Combat movement owns a committed route while the independent fire goal keeps shooting.
 */
public final class CoverMoveGoal extends Goal {
    private final Mob mob;
    private final NpcCombatMovement.Route route = new NpcCombatMovement.Route();
    private LivingEntity engagedTarget;
    private int searchCooldown;
    private int side;

    public CoverMoveGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive() || !(mob.level() instanceof ServerLevel)) {
            return false;
        }
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity target = mob.getTarget();
        return target != null && target.isAlive() && mob.level() instanceof ServerLevel;
    }

    @Override
    public void start() {
        searchCooldown = 0;
        side = mob.getRandom().nextBoolean() ? 1 : -1;
        engagedTarget = mob.getTarget();
        route.clear();
        mob.getNavigation().stop();
    }

    @Override
    public void stop() {
        engagedTarget = null;
        route.clear();
        mob.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive()) return;
        if (engagedTarget != target) {
            engagedTarget = target;
            route.clear();
            mob.getNavigation().stop();
            searchCooldown = 0;
        }
        boolean wasMoving = route.active();
        if (route.follow(mob.getX(), mob.getZ(), !mob.getNavigation().isDone())) return;
        if (wasMoving) {
            // Do not cancel a detour every time the enemy becomes visible again.
            // Only arrival, an expired manoeuvre or actual lack of progress ends it.
            mob.getNavigation().stop();
            if (route.stalled() || mob.getRandom().nextInt(3) == 0) side = -side;
            searchCooldown = 0;
        }
        if (--searchCooldown > 0) return;
        searchCooldown = 8;
        boolean visible = CombatPerception.visible(mob, target);
        if (!visible) {
            CoverSearch.Candidate cover = CoverSearch.find(query(target), world());
            if (cover != null && walkTo(cover.x(), cover.y(), cover.z(), true)) return;
        }
        int salt = Long.hashCode(mob.getUUID().getLeastSignificantBits());
        double preferred = NpcCombatTiming.preferredRange(mob.getHealth() / mob.getMaxHealth(), salt);
        for (NpcCombatMovement.Point point : NpcCombatMovement.candidates(mob.getX(), mob.getZ(),
                target.getX(), target.getZ(), preferred, visible, side, salt)) {
            if (walkTo(point.x(), mob.getY(), point.z(), true)) return;
        }
        // Narrow passages or distant enemies may only have a partial pursuit path.
        // Follow a useful segment instead of leaving the NPC waiting for a perfect route.
        walkTo(target.getX(), target.getY(), target.getZ(), false);
    }

    private boolean walkTo(double x, double y, double z, boolean requireArrival) {
        ServerLevel level = (ServerLevel) mob.level();
        if (!requireArrival) {
            double dx = x - mob.getX(), dz = z - mob.getZ();
            double distance = Math.hypot(dx, dz);
            if (distance > 16) {
                x = mob.getX() + dx * 16 / distance;
                z = mob.getZ() + dz * 16 / distance;
                y = mob.getY();
            }
        }
        if (!level.hasChunkAt(BlockPos.containing(x, y, z))) return false;
        var ground = StandingSurface.find(level, x, y, z, mob.getBbWidth(), mob.getBbHeight()).position();
        if (ground == null || Math.abs(ground.y() - y) > 2) return false;
        BlockPos feet = BlockPos.containing(ground.x(), ground.y(), ground.z());
        if (CombatAwareness.isRestricted(feet)) return false;
        Path path = mob.getNavigation().createPath(feet, 0);
        if (path == null || path.isDone() || path.getEndNode() == null
                || (requireArrival && !path.canReach())
                || mob.position().distanceToSqr(path.getEndNode().asVec3()) < 1) return false;
        for (int i = 0; i < path.getNodeCount(); i++) {
            BlockPos step = path.getNode(i).asBlockPos();
            if (!level.hasChunkAt(step) || CombatAwareness.isRestricted(step)
                    || !level.getWorldBorder().isWithinBounds(step)) return false;
        }
        if (!mob.getNavigation().moveTo(path, 1.2)) return false;
        route.start(mob.getX(), mob.getZ());
        return true;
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
        return new LevelWorld(mob);
    }

    static final class LevelWorld implements CoverSearch.World {
        private final ServerLevel level;
        private final Mob mob;

        LevelWorld(Mob mob) {
            this.mob = mob;
            this.level = (ServerLevel) mob.level();
        }

        @Override
        public int groundY(int x, int z) {
            if (!level.hasChunk(x >> 4, z >> 4)) {
                return Integer.MIN_VALUE;
            }
            // A heightmap points at the roof, not the floor on which the NPC is fighting.
            var ground = StandingSurface.find(level, x + .5, mob.getY(), z + .5,
                    mob.getBbWidth(), mob.getBbHeight()).position();
            return ground == null || Math.abs(ground.y() - mob.getY()) > 2
                    ? Integer.MIN_VALUE : (int) Math.floor(ground.y());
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
