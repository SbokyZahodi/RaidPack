package com.example.examplemod.ai.tactics;

import com.example.examplemod.ai.awareness.CombatAwareness;
import com.example.examplemod.ai.awareness.CombatPerception;
import com.example.examplemod.ai.awareness.ThreatPosition;
import com.example.examplemod.ai.compat.tacznpcs.NpcCombatGoals;
import com.tacz.guns.api.entity.ReloadState;
import mod.cdv.tnpc.entity.AutoGunOperator;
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
 * Combat movement owns routes and firing windows; the weapon goal independently completes reloads.
 */
public final class CoverMoveGoal extends Goal {
    private static final double COMBAT_SPEED = 1.1;
    private final Mob mob;
    private final NpcCombatMovement.Route route = new NpcCombatMovement.Route();
    private LivingEntity engagedTarget;
    private int searchCooldown;
    private int side;
    private final NpcCombatCycle cycle = new NpcCombatCycle();
    private CoverSearch.Shelter shelter;
    private boolean movingToShelter;
    private boolean wasReloading;
    private Vec3 destination;
    private int searchStep;

    private static CoverMoveGoal installed(Mob mob) {
        return mob.goalSelector.getAvailableGoals().stream().map(w -> w.getGoal())
                .filter(g -> g instanceof CoverMoveGoal).map(g -> (CoverMoveGoal) g).findFirst().orElse(null);
    }

    public static boolean canFire(Mob mob) {
        CoverMoveGoal goal = installed(mob);
        return goal == null || goal.cycle.canFire();
    }

    public static void burstFinished(Mob mob) {
        CoverMoveGoal goal = installed(mob);
        if (goal != null) goal.cycle.burst(mob.level().getGameTime());
    }

    private void resetPlan() {
        route.clear();
        shelter = null;
        destination = null;
        movingToShelter = wasReloading = false;
        searchStep = 0;
        cycle.arrive(mob.level().getGameTime(), false, mob.getId());
        mob.getNavigation().stop();
    }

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
        resetPlan();
    }

    @Override
    public void stop() {
        engagedTarget = null;
        resetPlan();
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
            resetPlan();
            searchCooldown = 0;
        }
        ThreatPosition.Point known = NpcCombatGoals.knownPosition(mob);
        if (known == null) { route.clear(); mob.getNavigation().stop(); return; }
        long now = mob.level().getGameTime();
        cycle.tick(now);
        boolean visible = CombatPerception.visible(mob, target);
        boolean reloading = mob instanceof AutoGunOperator npc
                && npc.getDataHolder().reloadStateType != ReloadState.StateType.NOT_RELOADING;
        boolean reloadStarted = reloading && !wasReloading;
        wasReloading = reloading;
        // Interrupt an exposed route only once when a reload begins.
        if (reloadStarted && visible) {
            route.clear();
            mob.getNavigation().stop();
            searchCooldown = 0;
        }
        boolean wasMoving = route.active();
        if (route.follow(mob.getX(), mob.getZ(), !mob.getNavigation().isDone())) return;
        if (wasMoving) {
            mob.getNavigation().stop();
            boolean arrived = destination != null && mob.position().distanceToSqr(destination) < 2.25
                    && (!movingToShelter || CoverSearch.protectedAt(world(), mob.getX(), mob.getY(), mob.getZ(), query(known)));
            if (arrived) {
                cycle.arrive(now, movingToShelter, mob.getId());
                return;
            }
            shelter = null;
            side = -side;
            searchCooldown = 0;
        }
        if (cycle.phase() == NpcCombatCycle.Phase.HIDDEN && reloading) return;
        boolean urgent = cycle.phase() != NpcCombatCycle.Phase.HIDDEN
                && (reloadStarted || mob.hurtTime > 0);
        if (!urgent && !cycle.decide(now) && cycle.phase() != NpcCombatCycle.Phase.RELOCATING) return;
        if (--searchCooldown > 0) return;
        searchCooldown = 10;
        if (cycle.phase() == NpcCombatCycle.Phase.HIDDEN && shelter != null) {
            CoverSearch.Candidate firing = shelter.firing();
            movingToShelter = false;
            if (walkTo(firing.x(), firing.y(), firing.z(), true)) return;
            shelter = null;
        }
        if (visible) {
            shelter = CoverSearch.findShelter(query(known), world());
            if (shelter != null) {
                CoverSearch.Candidate hidden = shelter.hidden();
                movingToShelter = true;
                if (mob.distanceToSqr(hidden.x(), hidden.y(), hidden.z()) < 2.25
                        && CoverSearch.protectedAt(world(), mob.getX(), mob.getY(), mob.getZ(), query(known))) {
                    cycle.arrive(now, true, mob.getId());
                    return;
                }
                if (walkTo(hidden.x(), hidden.y(), hidden.z(), true)) return;
                shelter = null;
            }
        }
        movingToShelter = false;
        int salt = Long.hashCode(mob.getUUID().getLeastSignificantBits());
        double preferred = NpcCombatTiming.preferredRange(mob.getHealth() / mob.getMaxHealth(), salt);
        if (!visible) {
            // Inspect the last contact and its surroundings, never live hidden coordinates.
            double distance = mob.distanceToSqr(known.x(), known.y(), known.z());
            double angle = (++searchStep + Math.floorMod(salt, 6)) * Math.PI / 3;
            double x = distance > 9 ? known.x() : known.x() + Math.cos(angle) * 4;
            double z = distance > 9 ? known.z() : known.z() + Math.sin(angle) * 4;
            if (walkTo(x, known.y(), z, false)) return;
        } else {
            for (NpcCombatMovement.Point point : NpcCombatMovement.candidates(mob.getX(), mob.getZ(),
                    known.x(), known.z(), preferred, true, side, salt)) {
                if (walkTo(point.x(), mob.getY(), point.z(), false)) return;
            }
        }
        // No safe route: keep the current firing position, then retry.
        cycle.arrive(now, false, salt);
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
        // Shelter/peek endpoints must be reached; pursuit can use a safe partial path.
        if (path == null || (requireArrival && !path.canReach()) || path.isDone() || path.getEndNode() == null
                || mob.position().distanceToSqr(path.getEndNode().asVec3()) < 1) return false;
        for (int i = 0; i < path.getNodeCount(); i++) {
            BlockPos step = path.getNode(i).asBlockPos();
            if (!level.hasChunkAt(step) || CombatAwareness.isRestricted(step)
                    || !level.getWorldBorder().isWithinBounds(step)) return false;
        }
        if (!mob.getNavigation().moveTo(path, COMBAT_SPEED)) return false;
        destination = path.getEndNode().asVec3().add(.5, 0, .5);
        cycle.move();
        route.start(mob.getX(), mob.getZ());
        return true;
    }

    private CoverSearch.Query query(ThreatPosition.Point target) {
        float max = mob.getMaxHealth();
        double ratio = max <= 0 ? 1 : Math.max(0, Math.min(1, mob.getHealth() / max));
        return new CoverSearch.Query(
                mob.getX(), mob.getY(), mob.getZ(),
                target.x(), target.y(), target.z(),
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
