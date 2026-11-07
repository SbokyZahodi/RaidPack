package com.example.examplemod.ai.ambient;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.FactionTraits;
import com.example.examplemod.ai.NpcScavengeGoal;
import com.example.examplemod.ai.awareness.CombatAwareness;
import com.example.examplemod.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.example.examplemod.ai.compat.tacznpcs.NpcFactions;
import com.example.examplemod.simulation.api.FactionMembership;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.function.Predicate;

/** Short, interruptible activities at an actual route stop, never in the middle of a march. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class NpcAmbientGoal extends Goal {
    private static final String BUSY = "project_y_resting";
    private static final String TEMP_FIRE = "project_y_temporary_fire";
    private final Mob npc;
    private long nextRest, offeredUntil;
    private Predicate<BlockPos> allowedCamp = pos -> false;
    private Vec3 anchor;
    private BlockPos fire;
    private Vec3 seat;
    private Mob companion;
    private NpcActivity action;
    private int elapsed, duration, lighting;
    private boolean createFire;

    public NpcAmbientGoal(Mob npc) {
        this.npc = npc;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        nextRest = npc.level().getGameTime() + 100 + npc.getRandom().nextInt(300);
        npc.getPersistentData().remove(BUSY);
        cleanupFire(npc); // Interrupted/reloaded entities cannot leave an owned camp behind.
    }

    public static boolean busy(Mob mob) { return mob.getPersistentData().getBoolean(BUSY); }

    private static NpcAmbientGoal goal(Mob mob) {
        return mob.goalSelector.getAvailableGoals().stream().map(g -> g.getGoal())
                .filter(g -> g instanceof NpcAmbientGoal).map(g -> (NpcAmbientGoal) g).findFirst().orElse(null);
    }

    public static void offerRest(Mob mob, Vec3 point, Predicate<BlockPos> allowed) {
        NpcAmbientGoal goal = goal(mob);
        if (goal == null) return;
        goal.anchor = point;
        goal.allowedCamp = allowed;
        goal.offeredUntil = mob.level().getGameTime() + 60;
    }

    public static void routeChanged(Mob mob, Vec3 destination) {
        NpcAmbientGoal goal = goal(mob);
        if (goal != null && goal.anchor != null && goal.anchor.distanceToSqr(destination) > 144) {
            goal.offeredUntil = 0;
            if (busy(mob)) goal.stop();
        }
    }

    public static void interrupt(Mob mob) {
        NpcAmbientGoal goal = goal(mob);
        if (goal != null && busy(mob)) goal.stop();
    }

    private boolean calm() {
        return npc.isAlive() && !npc.isNoAi() && npc.onGround() && !npc.isInWaterOrBubble()
                && !NpcAmbient.threatened(npc) && !NpcScavengeGoal.busy(npc);
    }

    @Override public boolean canUse() {
        long now = npc.level().getGameTime();
        if (!calm() || now < nextRest) return false;
        // The infected never rest by a fire, talk or check gear; they keep shambling.
        if (FactionTraits.shambles(FactionMembership.of(npc))) return false;
        nextRest = now + 80 + npc.getRandom().nextInt(120);
        boolean simulation = npc.getTags().contains(TaczSimulationAdapter.TAG);
        if (simulation ? now > offeredUntil : !npc.getNavigation().isDone()) return false;
        companion = npc.level().getEntitiesOfClass(AutoGunOperator.class, npc.getBoundingBox().inflate(6),
                other -> other != npc && other.isAlive() && !NpcAmbient.threatened(other)
                        && NpcFactions.managed(other) && !NpcFactions.attacks(npc, other)
                        && npc.getSensing().hasLineOfSight(other)).stream()
                .min(Comparator.comparingDouble(npc::distanceToSqr)).orElse(null);
        action = NpcAmbientRules.rest(npc.getRandom().nextInt(5), companion != null);
        duration = 100 + npc.getRandom().nextInt(200);
        fire = findFire();
        createFire = false;
        seat = null;
        if (fire == null && simulation && npc.getRandom().nextInt(4) == 0
                && net.minecraftforge.event.ForgeEventFactory.getMobGriefingEvent(npc.level(), npc)) {
            fire = findCampGround();
            createFire = fire != null;
        }
        if (fire != null) {
            seat = findSeat(fire);
            if (seat == null) { fire = null; createFire = false; }
            else { action = NpcActivity.WARM_HANDS; duration = 360 + npc.getRandom().nextInt(240); }
        }
        return true;
    }

    @Override public boolean canContinueToUse() { return busy(npc) && calm() && elapsed < duration; }
    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public void start() {
        elapsed = lighting = 0;
        npc.getPersistentData().putBoolean(BUSY, true);
        npc.getNavigation().stop();
        NpcAmbient.set(npc, seat == null ? action : NpcActivity.RELAXED);
    }

    @Override public void tick() {
        if (!busy(npc)) return; // External route/threat interruption may precede GoalSelector's next update.
        if (!calm()) { stop(); return; }
        elapsed++;
        if (fire != null) {
            if (!npc.level().hasChunkAt(fire) || (createFire ? !npc.level().getBlockState(fire).isAir()
                    : !(npc.level().getBlockState(fire).getBlock() instanceof CampfireBlock))) {
                stop(); return;
            }
            if (npc.position().distanceToSqr(seat) > .5) {
                if (elapsed % 20 == 1 && !npc.getNavigation().moveTo(seat.x, seat.y, seat.z, .65)) stop();
                NpcAmbient.set(npc, NpcActivity.RELAXED);
                return;
            }
            npc.getNavigation().stop();
            npc.getLookControl().setLookAt(fire.getX() + .5, fire.getY() + .2, fire.getZ() + .5, 25, 20);
            BlockState state = npc.level().getBlockState(fire);
            boolean lightable = createFire || !state.getValue(CampfireBlock.LIT);
            if (lightable) {
                if (!net.minecraftforge.event.ForgeEventFactory.getMobGriefingEvent(npc.level(), npc)
                        || (!createFire && state.getValue(CampfireBlock.WATERLOGGED))) { stop(); return; }
                NpcAmbient.set(npc, NpcActivity.LIGHT_FIRE);
                if (++lighting >= 60) {
                    // Revalidate the full site immediately before mutating the world.
                    if (createFire && !safeCampGround(fire)) { stop(); return; }
                    BlockState lit = createFire ? Blocks.CAMPFIRE.defaultBlockState()
                            : state.setValue(CampfireBlock.LIT, true);
                    if (npc.level().setBlock(fire, lit, 3)) {
                        if (createFire) {
                            npc.getPersistentData().putLong(TEMP_FIRE, fire.asLong());
                            NpcCampfires.own((ServerLevel) npc.level(), fire, npc);
                        }
                        createFire = false;
                        npc.level().playSound(null, fire, SoundEvents.FLINTANDSTEEL_USE, SoundSource.NEUTRAL, .7F, 1);
                    } else { stop(); return; }
                }
            } else NpcAmbient.set(npc, NpcActivity.WARM_HANDS);
            return;
        }
        npc.getNavigation().stop();
        NpcAmbient.set(npc, action);
        if (action == NpcActivity.TALK && companion != null && companion.isAlive())
            npc.getLookControl().setLookAt(companion, 25, 20);
        else {
            // Hold a direction for a few seconds, then glance elsewhere instead of spinning continuously.
            double angle = Math.floorDiv(npc.level().getGameTime(), 70) * 1.15
                    + Math.floorMod(npc.getUUID().getLeastSignificantBits(), 100) * .1;
            npc.getLookControl().setLookAt(npc.getX() + Math.cos(angle) * 4, npc.getEyeY(),
                    npc.getZ() + Math.sin(angle) * 4, 12, 12);
        }
    }

    @Override public void stop() {
        boolean wasBusy = busy(npc);
        npc.getPersistentData().remove(BUSY);
        cleanupFire(npc);
        if (wasBusy) npc.getNavigation().stop();
        fire = null; seat = null; companion = null;
        nextRest = npc.level().getGameTime() + 600 + npc.getRandom().nextInt(900);
        NpcAmbient.set(npc, NpcAmbient.threatened(npc) ? NpcActivity.READY : NpcActivity.RELAXED);
    }

    private BlockPos findFire() {
        BlockPos origin = npc.blockPosition(), best = null;
        double distance = 81;
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-8, -2, -8), origin.offset(8, 2, 8))) {
            if (!npc.level().hasChunkAt(pos) || CombatAwareness.isRestricted(pos)) continue;
            BlockState state = npc.level().getBlockState(pos);
            if (!(state.getBlock() instanceof CampfireBlock) || state.getValue(CampfireBlock.WATERLOGGED)) continue;
            double candidate = npc.position().distanceToSqr(Vec3.atCenterOf(pos));
            if (candidate < distance) { best = pos.immutable(); distance = candidate; }
        }
        return best;
    }

    private BlockPos findCampGround() {
        // Small loaded search, at the route stop only; no terrain replacement and no chunk generation.
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos pos = npc.blockPosition().relative(direction, 3);
            if (safeCampGround(pos) && findSeat(pos) != null) return pos;
        }
        return null;
    }

    private boolean safeCampGround(BlockPos pos) {
        if (!npc.level().hasChunkAt(pos) || !npc.level().getWorldBorder().isWithinBounds(pos)
                || !npc.level().canSeeSky(pos)) return false;
        for (BlockPos space : BlockPos.betweenClosed(pos.offset(-2, 0, -2), pos.offset(2, 2, 2))) {
            if (!npc.level().hasChunkAt(space) || !allowedCamp.test(space)
                    || !npc.level().getBlockState(space).isAir() || !npc.level().getFluidState(space).isEmpty()) return false;
        }
        BlockPos below = pos.below();
        BlockState ground = npc.level().getBlockState(below);
        return ground.isFaceSturdy(npc.level(), below, Direction.UP)
                && !ground.is(net.minecraft.tags.BlockTags.LOGS) && !ground.is(net.minecraft.tags.BlockTags.LEAVES)
                && npc.level().getEntitiesOfClass(Mob.class,
                        new net.minecraft.world.phys.AABB(pos).inflate(1.2), other -> other != npc && other.isAlive()).isEmpty();
    }

    private Vec3 findSeat(BlockPos camp) {
        int offset = Math.floorMod(npc.getUUID().hashCode(), 4);
        for (int i = 0; i < 4; i++) {
            Direction direction = Direction.from2DDataValue((i + offset) % 4);
            BlockPos feet = camp.relative(direction, 2);
            if (!npc.level().hasChunkAt(feet) || CombatAwareness.isRestricted(feet)
                    || !npc.level().getWorldBorder().isWithinBounds(feet)
                    || !npc.level().getFluidState(feet).isEmpty()
                    || !npc.level().getBlockState(feet.below()).isFaceSturdy(npc.level(), feet.below(), Direction.UP)) continue;
            Vec3 point = Vec3.atBottomCenterOf(feet);
            var body = npc.getBoundingBox().move(point.subtract(npc.position()));
            if (!npc.level().noCollision(npc, body) || !npc.level().getEntitiesOfClass(Mob.class,
                    body.inflate(.35), other -> other != npc && other.isAlive()).isEmpty()) continue;
            var path = npc.getNavigation().createPath(feet, 0);
            if (path != null && path.canReach()) return point;
        }
        return null;
    }

    private static void cleanupFire(Mob npc) {
        if (!(npc.level() instanceof ServerLevel level) || !npc.getPersistentData().contains(TEMP_FIRE)) return;
        BlockPos pos = BlockPos.of(npc.getPersistentData().getLong(TEMP_FIRE));
        // Keep the marker if the chunk is unavailable; joining/reloading retries the cleanup.
        if (!level.hasChunkAt(pos)) return;
        if (level.getBlockState(pos).is(Blocks.CAMPFIRE)) level.removeBlock(pos, false);
        npc.getPersistentData().remove(TEMP_FIRE);
        NpcCampfires.forget(level, pos);
    }
    public static void forgetFire(Mob npc, BlockPos pos) {
        if (npc.getPersistentData().contains(TEMP_FIRE)
                && npc.getPersistentData().getLong(TEMP_FIRE) == pos.asLong()) npc.getPersistentData().remove(TEMP_FIRE);
    }
    @SubscribeEvent public static void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof Mob mob) cleanupFire(mob);
    }
    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof Mob mob) cleanupFire(mob);
    }
}
