package com.raidpack.ai.tactics;

import com.raidpack.ai.FactionTraits;
import com.raidpack.ai.NpcSupplies;
import com.raidpack.ai.SquadRank;
import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.ai.awareness.CombatPerception;
import com.raidpack.ai.awareness.ThreatPosition;
import com.raidpack.ai.compat.tacznpcs.NpcCombatGoals;
import com.raidpack.ai.compat.tacznpcs.RankedNpcCombat;
import com.raidpack.medical.MedicalSounds;
import com.raidpack.simulation.api.FactionMembership;
import com.raidpack.world.StandingSurface;
import com.tacz.guns.api.entity.ReloadState;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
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
 * Tactical combat movement: squad fire-and-maneuver, expanded cover search with
 * ally reservation avoidance, suppression pinning, field healing behind cover,
 * weapon-class spacing and immediate reaction to sudden visual contact.
 */
public final class CoverMoveGoal extends Goal {
    private static final double COMBAT_SPEED = 1.1;
    private static final double URGENT_BOUND_SPEED = 1.24;
    private static final int TACTICAL_COVER_RADIUS = 9;
    private static final long COVER_RESERVATION_TICKS = 110L;
    private static final long COMPROMISED_COVER_TICKS = 200L;

    private final Mob mob;
    private final NpcCombatMovement.Route route = new NpcCombatMovement.Route();
    private final NpcCombatCycle cycle = new NpcCombatCycle();
    private final NpcFieldHealing healing = new NpcFieldHealing();

    private LivingEntity engagedTarget;
    private int searchCooldown;
    private int side;
    private CoverSearch.Shelter shelter;
    private boolean movingToShelter;
    private boolean wasReloading;
    private boolean wasVisible;
    private Vec3 destination;
    private int searchStep;
    private long lastManeuverEndTick;
    private Vec3 compromisedCover;
    private long compromisedUntilTick;
    private int burstsInLane;
    private long healCoverRetryTick;

    private static CoverMoveGoal installed(Mob mob) {
        return mob.goalSelector.getAvailableGoals().stream().map(w -> w.getGoal())
                .filter(g -> g instanceof CoverMoveGoal).map(g -> (CoverMoveGoal) g).findFirst().orElse(null);
    }

    public static boolean canFire(Mob mob) {
        CoverMoveGoal goal = installed(mob);
        return goal == null || (goal.cycle.canFire() && !goal.healing.active());
    }

    /** Allows inaccurate moving fire while exposed on open ground, never while reloading, healing or pinned. */
    public static boolean canMovingFire(Mob mob) {
        CoverMoveGoal goal = installed(mob);
        if (goal == null) return false;
        if (goal.cycle.phase() != NpcCombatCycle.Phase.RELOCATING) return false;
        if (goal.healing.active() || SquadCoordinator.isPinned(mob)) return false;
        return !(mob instanceof AutoGunOperator npc
                && npc.getDataHolder().reloadStateType != ReloadState.StateType.NOT_RELOADING);
    }

    public static boolean canSuppress(Mob mob) {
        CoverMoveGoal goal = installed(mob);
        if (goal == null) return false;
        if (goal.healing.active() || SquadCoordinator.isPinned(mob)) return false;
        if (mob instanceof AutoGunOperator npc
                && npc.getDataHolder().reloadStateType != ReloadState.StateType.NOT_RELOADING) return false;
        return goal.cycle.phase() != NpcCombatCycle.Phase.HIDDEN;
    }

    public static boolean isInCover(Mob mob) {
        CoverMoveGoal goal = installed(mob);
        return goal != null && goal.cycle.phase() == NpcCombatCycle.Phase.HIDDEN;
    }

    public static boolean isHealing(Mob mob) {
        CoverMoveGoal goal = installed(mob);
        return goal != null && goal.healing.active();
    }

    public static long lastManeuverEndTick(Mob mob) {
        CoverMoveGoal goal = installed(mob);
        return goal == null ? 0L : goal.lastManeuverEndTick;
    }

    public static void burstFinished(Mob mob) {
        CoverMoveGoal goal = installed(mob);
        if (goal != null) {
            goal.burstsInLane++;
            goal.cycle.burst(mob.level().getGameTime());
        }
    }

    private void resetPlan() {
        route.clear();
        shelter = null;
        destination = null;
        movingToShelter = wasReloading = wasVisible = false;
        searchStep = 0;
        burstsInLane = 0;
        healing.reset();
        SquadCoordinator.releaseCover(mob);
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
        return target != null && target.isAlive() && mob.level() instanceof ServerLevel;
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
        SquadCoordinator.registerActiveFighter(mob);

        if (engagedTarget != target) {
            engagedTarget = target;
            resetPlan();
            searchCooldown = 0;
        }
        ThreatPosition.Point known = NpcCombatGoals.knownPosition(mob);
        if (known == null) {
            route.clear();
            mob.getNavigation().stop();
            return;
        }

        long now = mob.level().getGameTime();
        cycle.tick(now);

        boolean visible = CombatPerception.visible(mob, target);
        boolean suddenContact = visible && !wasVisible;
        wasVisible = visible;

        boolean reloading = mob instanceof AutoGunOperator npc
                && npc.getDataHolder().reloadStateType != ReloadState.StateType.NOT_RELOADING;
        boolean reloadStarted = reloading && !wasReloading;
        wasReloading = reloading;

        SquadRank rank = mob instanceof AutoGunOperator npc ? RankedNpcCombat.rankOf(npc) : SquadRank.SKILLED;
        WeaponClass weapon = SquadCoordinator.weaponClassOf(mob);
        boolean heavySuppressor = SquadCoordinator.combatStyleOf(mob).suppressive();
        boolean zombified = FactionTraits.shambles(FactionMembership.of(mob));
        boolean pinned = SquadCoordinator.isPinned(mob);
        boolean underFire = SquadCoordinator.isUnderFire(mob);
        SquadTactics.Directive directive = SquadCoordinator.directive(mob);

        double healthRatio = mob.getMaxHealth() <= 0 ? 1.0 : mob.getHealth() / mob.getMaxHealth();
        NpcFieldHealing.HealKind medkit = healing.active() ? healing.activeKind()
                : (!zombified && healthRatio <= 0.52 ? NpcSupplies.availableMedkit(mob) : NpcFieldHealing.HealKind.NONE);
        boolean wantsHeal = healing.wantsToHeal(healthRatio, rank, zombified, medkit != NpcFieldHealing.HealKind.NONE, now);

        // Advance active cover healing; cancel safely if rushed or hit.
        if (healing.active()) {
            double enemyDist = mob.distanceTo(target);
            var healResult = healing.tick(now, visible, mob.hurtTime > 0, enemyDist);
            if (healResult == NpcFieldHealing.TickResult.IN_PROGRESS) {
                route.clear();
                mob.getNavigation().stop();
                return;
            }
            if (healResult == NpcFieldHealing.TickResult.COMPLETED) {
                NpcFieldHealing.HealKind used = NpcSupplies.consumeMedkit(mob);
                if (used != NpcFieldHealing.HealKind.NONE) {
                    mob.heal((float) (mob.getMaxHealth() * used.healFraction()));
                    mob.level().playSound(null, mob.getX(), mob.getY() + 1.0, mob.getZ(),
                            MedicalSounds.MEDKIT_CLOSE.get(), SoundSource.NEUTRAL, 0.85F, 1.0F);
                }
                cycle.arrive(now, false, mob.getId(), 4);
                searchCooldown = 0;
            } else if (healResult == NpcFieldHealing.TickResult.CANCELLED) {
                // Interrupted: switch straight to combat response.
                cycle.interruptToFire(now, 3);
                searchCooldown = 0;
            }
        }

        // Start cover healing once safely tucked behind cover.
        if (wantsHeal && cycle.phase() == NpcCombatCycle.Phase.HIDDEN && !visible && !reloading) {
            if (healing.begin(now, medkit)) {
                mob.level().playSound(null, mob.getX(), mob.getY() + 1.0, mob.getZ(),
                        MedicalSounds.MEDKIT_OPEN.get(), SoundSource.NEUTRAL, 0.85F, 1.0F);
                return;
            }
        }

        // Fix "walks straight at player without shooting": abort blind approach on sudden visual contact.
        if (suddenContact && route.active() && !movingToShelter && !reloading && !pinned) {
            double dist = mob.distanceTo(target);
            if (dist <= weapon.maxComfortRange() + 8.0) {
                route.clear();
                mob.getNavigation().stop();
                burstsInLane = 0;
                cycle.interruptToFire(now, 2);
                lastManeuverEndTick = now;
                SquadCoordinator.completeManeuver(mob);
                return;
            }
        }

        // Interrupt an exposed route once when a reload or heavy pinning suppression begins.
        if ((reloadStarted || (pinned && !movingToShelter)) && visible && route.active()) {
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
                if (!movingToShelter) {
                    burstsInLane = 0;
                    lastManeuverEndTick = now;
                    SquadCoordinator.completeManeuver(mob);
                }
                return;
            }
            shelter = null;
            side = -side;
            searchCooldown = 0;
        }

        // Compromised cover: player flanked us while we thought we were hidden.
        if (cycle.phase() == NpcCombatCycle.Phase.HIDDEN && visible) {
            compromisedCover = mob.position();
            compromisedUntilTick = now + COMPROMISED_COVER_TICKS;
            shelter = null;
            searchCooldown = 0;
        }

        // Stay hidden while reloading or pinned down by heavy player fire.
        if (cycle.phase() == NpcCombatCycle.Phase.HIDDEN) {
            if (reloading) return;
            if (pinned) {
                cycle.extendHide(now, SquadCoordinator.extraHideTicks(mob));
                return;
            }
        }

        // Heavy suppressive machine gunners anchor their firing lane and pour nonstop fire until reload or heal.
        if (heavySuppressor && !reloading && !pinned && !wantsHeal) {
            boolean canHoldSuppression = !visible && mob instanceof AutoGunOperator operator
                    && ((directive.shouldSuppress()
                    || (NpcCombatGoals.lastVisibleTick(operator) != Long.MIN_VALUE
                    && now >= NpcCombatGoals.lastVisibleTick(operator)
                    && (now - NpcCombatGoals.lastVisibleTick(operator)) <= 360L))
                    && CombatPerception.findSuppressionPoint(mob, known) != null);
            if (cycle.phase() == NpcCombatCycle.Phase.FIRING && (visible || canHoldSuppression)) {
                cycle.holdOverwatch(now, 30);
                return;
            }
            if (cycle.phase() == NpcCombatCycle.Phase.HIDDEN && shelter != null) {
                CoverSearch.Candidate firing = shelter.firing();
                movingToShelter = false;
                if (walkTo(firing.x(), firing.y(), firing.z(), true, COMBAT_SPEED)) return;
                shelter = null;
            }
        }

        // Overwatch squadmate holds firing lane to suppress while an ally bounds or recovers.
        if (directive.role() == SquadTactics.Role.OVERWATCH && directive.shouldSuppress()
                && !reloading && !pinned) {
            if (cycle.phase() == NpcCombatCycle.Phase.FIRING) {
                cycle.holdOverwatch(now, 24);
                return;
            }
            if (cycle.phase() == NpcCombatCycle.Phase.HIDDEN && shelter != null && !underFire && !wantsHeal) {
                CoverSearch.Candidate firing = shelter.firing();
                movingToShelter = false;
                if (walkTo(firing.x(), firing.y(), firing.z(), true, COMBAT_SPEED)) return;
                shelter = null;
            }
        }

        // When the target just ducked behind cover, hold position to lay suppressive bursts first before marching!
        if (!visible && !zombified && !reloading && !pinned && cycle.phase() == NpcCombatCycle.Phase.FIRING
                && mob instanceof AutoGunOperator operator) {
            long lastVis = NpcCombatGoals.lastVisibleTick(operator);
            boolean freshHide = lastVis != Long.MIN_VALUE && now >= lastVis && (now - lastVis) <= 110L;
            if (freshHide && burstsInLane < 3 && CombatPerception.findSuppressionPoint(mob, known) != null) {
                cycle.holdOverwatch(now, 20);
                return;
            }
        }

        boolean seekHealCover = wantsHeal && now >= healCoverRetryTick;
        // Never bounce back into cover before firing at least once unless reloading, pinned or directly hit.
        // Heavy suppressors stay on the trigger through grazes, retreating only for reload, pin or healing.
        boolean hurtRetreat = !heavySuppressor && mob.hurtTime > 0 && burstsInLane > 0;
        boolean urgent = cycle.phase() != NpcCombatCycle.Phase.HIDDEN
                && (reloadStarted || pinned || seekHealCover || hurtRetreat);
        boolean squadBound = directive.role() == SquadTactics.Role.MANEUVER
                && !(heavySuppressor && visible)
                && cycle.phase() == NpcCombatCycle.Phase.FIRING
                && burstsInLane >= 1
                && !reloading && !wantsHeal
                && now - lastManeuverEndTick > 65;

        if (!urgent && !squadBound && !cycle.decide(now) && cycle.phase() != NpcCombatCycle.Phase.RELOCATING) return;
        if (--searchCooldown > 0) return;
        searchCooldown = 10;

        // Leaving cover to shoot from the paired firing lane.
        if (cycle.phase() == NpcCombatCycle.Phase.HIDDEN && shelter != null && !wantsHeal) {
            CoverSearch.Candidate firing = shelter.firing();
            movingToShelter = false;
            if (walkTo(firing.x(), firing.y(), firing.z(), true, COMBAT_SPEED)) return;
            shelter = null;
        }

        int salt = Long.hashCode(mob.getUUID().getLeastSignificantBits());
        double preferred = NpcCombatTiming.preferredRange(healthRatio, weapon, salt);
        int flankSign = directive.sector().sign() != 0 ? directive.sector().sign() : side;
        double moveSpeed = (urgent || directive.role() == SquadTactics.Role.MANEUVER)
                ? URGENT_BOUND_SPEED : COMBAT_SPEED;

        // Tactical cover search (expanded radius, respects squad reservations & compromised spots).
        if (visible || urgent || seekHealCover || directive.role() == SquadTactics.Role.MANEUVER) {
            CoverSearch.PositionFilter reserved = (x, z) -> SquadCoordinator.isCoverReservedByOther(mob, x, z, now);
            CoverSearch.PositionFilter compromised = (x, z) -> isCompromised(x, z, now);
            shelter = CoverSearch.findTacticalShelter(query(known), world(),
                    TACTICAL_COVER_RADIUS, preferred, flankSign, reserved, compromised);
            if (shelter != null) {
                CoverSearch.Candidate hidden = shelter.hidden();
                movingToShelter = true;
                SquadCoordinator.reserveCover(mob, hidden.x(), hidden.z(), now + COVER_RESERVATION_TICKS);
                if (mob.distanceToSqr(hidden.x(), hidden.y(), hidden.z()) < 2.25
                        && CoverSearch.protectedAt(world(), mob.getX(), mob.getY(), mob.getZ(), query(known))) {
                    cycle.arrive(now, true, mob.getId());
                    lastManeuverEndTick = now;
                    SquadCoordinator.completeManeuver(mob);
                    return;
                }
                if (walkTo(hidden.x(), hidden.y(), hidden.z(), true, moveSpeed)) return;
                SquadCoordinator.releaseCover(mob);
                shelter = null;
            } else if (seekHealCover) {
                // No shelter nearby on open ground: do not loop endlessly looking for cover to heal — keep fighting!
                healCoverRetryTick = now + 70L;
            }
        }

        movingToShelter = false;
        if (!visible) {
            // Overwatch stays watching the angle rather than blindly marching when an ally is moving;
            // heavy suppressors keep hammering cover whenever a valid suppression line exists.
            if (directive.role() == SquadTactics.Role.OVERWATCH && directive.shouldSuppress()
                    && (!heavySuppressor || CombatPerception.findSuppressionPoint(mob, known) != null)) {
                cycle.arrive(now, false, salt, heavySuppressor ? 2 : 4);
                return;
            }
            // Inspect the last contact and its surroundings, never live hidden coordinates.
            double distance = mob.distanceToSqr(known.x(), known.y(), known.z());
            double angle = (++searchStep + Math.floorMod(salt, 6)) * Math.PI / 3;
            double x = distance > 9 ? known.x() : known.x() + Math.cos(angle) * 4;
            double z = distance > 9 ? known.z() : known.z() + Math.sin(angle) * 4;
            if (walkTo(x, known.y(), z, false, COMBAT_SPEED)) return;
        } else {
            for (NpcCombatMovement.Point point : NpcCombatMovement.candidates(mob.getX(), mob.getZ(),
                    known.x(), known.z(), preferred, weapon, true, flankSign, salt)) {
                if (SquadCoordinator.isCoverReservedByOther(mob, point.x(), point.z(), now)) continue;
                if (walkTo(point.x(), mob.getY(), point.z(), false, moveSpeed)) {
                    SquadCoordinator.reserveCover(mob, point.x(), point.z(), now + COVER_RESERVATION_TICKS);
                    return;
                }
            }
        }
        // No safe route: keep the current firing position, then retry.
        cycle.arrive(now, false, salt);
    }

    private boolean isCompromised(double x, double z, long now) {
        if (compromisedCover == null || now >= compromisedUntilTick) return false;
        double dx = compromisedCover.x - x;
        double dz = compromisedCover.z - z;
        return dx * dx + dz * dz <= 3.0 * 3.0;
    }

    private boolean walkTo(double x, double y, double z, boolean requireArrival, double speed) {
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
        if (ground == null || Math.abs(ground.y() - y) > 3) return false;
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
        if (!mob.getNavigation().moveTo(path, speed)) return false;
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
            return ground == null || Math.abs(ground.y() - mob.getY()) > 3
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
