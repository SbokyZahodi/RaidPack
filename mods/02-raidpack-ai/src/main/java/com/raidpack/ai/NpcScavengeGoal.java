package com.raidpack.ai;

import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.ai.behavior.NpcBehaviorRules;
import com.raidpack.ai.behavior.NpcBrain;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.raidpack.ai.corpse.CorpseEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Continuous post-combat and opportunistic corpse scavenging.
 *
 * <p>Unlike a single-body goal that drops back to patrol between corpses, one scavenge
 * session claims its target body (preventing squadmate collisions), separates approach
 * and kneeling-search timers, skips unreachable bodies, and chains straight onto the
 * next available body before releasing control back to {@link NpcBrain}.</p>
 */
public final class NpcScavengeGoal extends Goal {
    private static final String BUSY = "project_y_looting";
    private static final double SEARCH_RANGE = 24.0D;
    private static final double VERTICAL_RANGE = 6.0D;
    private static final double APPROACH_SPEED = 0.92D;
    private static final double PROGRESS_STEP_SQR = 0.4D * 0.4D;

    /** Shared corpse reservation table (corpse UUID -> claiming NPC UUID). */
    private static final Map<UUID, UUID> CLAIMED = new HashMap<>();

    private final Mob npc;
    private final Map<UUID, Long> unreachableUntil = new HashMap<>();
    private CorpseEntity corpse;
    private int approachTicks;
    private int searchTicks;
    private int bodiesLooted;
    private boolean searching;
    private boolean immediateArmed;
    private Vec3 progressPos;
    private long progressTick;
    private long nextSearch;
    private long nextPathTick;

    public NpcScavengeGoal(Mob npc) {
        this.npc = npc;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public static boolean busy(Mob npc) {
        return npc != null && npc.getPersistentData().getBoolean(BUSY);
    }

    public static boolean isSearching(Mob npc) {
        NpcScavengeGoal goal = installed(npc);
        return goal != null && busy(npc) && goal.searching;
    }

    /** Arms a zero-delay corpse scan right after POST_COMBAT or INVESTIGATE finishes. */
    public static void armImmediate(Mob npc) {
        NpcScavengeGoal goal = installed(npc);
        if (goal != null) {
            goal.immediateArmed = true;
            goal.nextSearch = 0L;
        }
    }

    /** Fast probe used by NpcBrain right when POST_COMBAT/INVESTIGATE ends to prevent a 1-tick patrol leak. */
    public static boolean hasScavengeTarget(Mob npc) {
        NpcScavengeGoal goal = installed(npc);
        if (goal == null || !npc.getPersistentData().contains(NpcSupplies.KEY)) return false;
        return goal.findBestCorpse(npc.level().getGameTime()) != null;
    }

    public static void clearClaims() {
        CLAIMED.clear();
    }

    private static NpcScavengeGoal installed(Mob mob) {
        if (mob == null) return null;
        for (var wrapped : mob.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof NpcScavengeGoal goal) {
                return goal;
            }
        }
        return null;
    }

    @Override
    public boolean canUse() {
        if (!NpcBrain.allowsScavenge(npc) || !npc.getPersistentData().contains(NpcSupplies.KEY)) return false;
        long now = npc.level().getGameTime();
        if (!immediateArmed && now < nextSearch) return false;
        immediateArmed = false;
        corpse = findBestCorpse(now);
        if (corpse == null) {
            nextSearch = now + NpcBehaviorRules.SCAVENGE_NO_CORPSE_COOLDOWN;
            return false;
        }
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return NpcBrain.allowsScavenge(npc)
                && corpse != null
                && bodiesLooted < NpcBehaviorRules.SCAVENGE_MAX_BODIES_PER_SESSION;
    }

    @Override
    public void start() {
        bodiesLooted = 0;
        npc.getPersistentData().putBoolean(BUSY, true);
        beginCorpse(corpse, npc.level().getGameTime());
    }

    @Override
    public void tick() {
        long now = npc.level().getGameTime();
        if (!NpcBrain.allowsScavenge(npc)) {
            releaseClaim();
            corpse = null;
            return;
        }
        if (!isValidTarget(corpse)) {
            advanceToNextCorpse(now);
            return;
        }

        double distSqr = npc.distanceToSqr(corpse);
        boolean arrived = distSqr <= 2.25D || (distSqr <= 9.0D && approachTicks >= 80);

        if (!arrived) {
            searching = false;
            approachTicks++;
            if (progressPos == null || npc.position().distanceToSqr(progressPos) >= PROGRESS_STEP_SQR) {
                progressPos = npc.position();
                progressTick = now;
            }
            boolean stalled = (now - progressTick) >= NpcBehaviorRules.SCAVENGE_STALL_TICKS;
            if (approachTicks >= NpcBehaviorRules.SCAVENGE_APPROACH_TIMEOUT || stalled) {
                if (distSqr <= 9.0D) {
                    // Close enough over a small bump/ledge: kneel right here rather than giving up.
                    arrived = true;
                } else {
                    markUnreachableAndAdvance(now);
                    return;
                }
            }
            if (!arrived) {
                if (distSqr <= 16.0D) {
                    npc.getLookControl().setLookAt(corpse, 24, 24);
                } else {
                    TaczSimulationAdapter.lookAlongPath(npc, corpse.getX(), corpse.getY() + 0.5D, corpse.getZ(), 24, 24);
                }
                if (npc.getNavigation().isDone() && now >= nextPathTick) {
                    if (!planApproachPath(corpse)) {
                        if (distSqr <= 9.0D) {
                            arrived = true;
                        } else {
                            markUnreachableAndAdvance(now);
                            return;
                        }
                    } else {
                        nextPathTick = now + 10L;
                    }
                }
            }
        }

        if (arrived) {
            searching = true;
            npc.getNavigation().stop();
            npc.getLookControl().setLookAt(corpse, 30, 30);
            if (++searchTicks >= NpcBehaviorRules.SCAVENGE_SEARCH_TICKS) {
                NpcSupplies.take(npc, corpse);
                bodiesLooted++;
                advanceToNextCorpse(now);
            }
        }
    }

    @Override
    public void stop() {
        releaseClaim();
        searching = false;
        corpse = null;
        npc.getPersistentData().remove(BUSY);
        npc.getNavigation().stop();
        nextSearch = npc.level().getGameTime() + NpcBehaviorRules.SCAVENGE_IDLE_SCAN_TICKS;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private void beginCorpse(CorpseEntity target, long now) {
        releaseClaim();
        corpse = target;
        if (target == null) return;
        CLAIMED.put(target.getUUID(), npc.getUUID());
        approachTicks = 0;
        searchTicks = 0;
        searching = false;
        progressPos = npc.position();
        progressTick = now;
        nextPathTick = now;
        planApproachPath(target);
    }

    private void markUnreachableAndAdvance(long now) {
        if (corpse != null) {
            unreachableUntil.put(corpse.getUUID(), now + NpcBehaviorRules.SCAVENGE_UNREACHABLE_COOLDOWN);
        }
        advanceToNextCorpse(now);
    }

    private void advanceToNextCorpse(long now) {
        releaseClaim();
        searching = false;
        if (bodiesLooted >= NpcBehaviorRules.SCAVENGE_MAX_BODIES_PER_SESSION
                || !NpcBrain.allowsScavenge(npc)
                || !npc.getPersistentData().contains(NpcSupplies.KEY)) {
            corpse = null;
            return;
        }
        CorpseEntity next = findBestCorpse(now);
        if (next != null) {
            beginCorpse(next, now);
        } else {
            corpse = null;
        }
    }

    private boolean planApproachPath(CorpseEntity target) {
        if (target == null) return false;
        Path path = npc.getNavigation().createPath(target, 1);
        if (path == null || path.isDone() || path.getEndNode() == null) return false;
        if (npc.position().distanceToSqr(path.getEndNode().asVec3()) < 0.25D && npc.distanceToSqr(target) > 9.0D) {
            return false;
        }
        for (int i = 0; i < path.getNodeCount(); i++) {
            if (CombatAwareness.isRestricted(path.getNode(i).asBlockPos())) {
                return false;
            }
        }
        return npc.getNavigation().moveTo(path, APPROACH_SPEED);
    }

    private CorpseEntity findBestCorpse(long now) {
        if (!unreachableUntil.isEmpty()) {
            unreachableUntil.entrySet().removeIf(entry -> now >= entry.getValue());
        }
        List<CorpseEntity> candidates = npc.level().getEntitiesOfClass(
                CorpseEntity.class,
                npc.getBoundingBox().inflate(SEARCH_RANGE, VERTICAL_RANGE, SEARCH_RANGE),
                body -> isValidTarget(body)
                        && !isClaimedByOther(body)
                        && now >= unreachableUntil.getOrDefault(body.getUUID(), 0L)
                        && canSeeCorpse(body));
        return candidates.stream()
                .min(Comparator.comparingDouble(npc::distanceToSqr))
                .orElse(null);
    }

    private boolean isValidTarget(CorpseEntity body) {
        return body != null
                && body.isAlive()
                && !body.hasReservedLoot()
                && !body.isEmpty()
                && !CombatAwareness.isRestricted(body.blockPosition())
                && NpcSupplies.canTake(npc, body);
    }

    /**
     * Lying corpses have a ~0.35m hitbox, so vanilla eye-to-eye LOS often breaks on
     * gentle slopes or dirt mounds. Also allow chest-height collider sight above the body.
     */
    private boolean canSeeCorpse(CorpseEntity body) {
        if (npc.getSensing().hasLineOfSight(body)) return true;
        Vec3 eye = npc.getEyePosition();
        Vec3 aboveBody = body.position().add(0.0D, 1.0D, 0.0D);
        return npc.level().clip(new ClipContext(
                eye, aboveBody, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc))
                .getType() == HitResult.Type.MISS;
    }

    private boolean isClaimedByOther(CorpseEntity body) {
        UUID ownerId = CLAIMED.get(body.getUUID());
        if (ownerId == null || ownerId.equals(npc.getUUID())) return false;
        if (npc.level() instanceof ServerLevel level) {
            Entity owner = level.getEntity(ownerId);
            if (owner instanceof Mob other && other.isAlive() && busy(other)) {
                return true;
            }
        }
        CLAIMED.remove(body.getUUID(), ownerId);
        return false;
    }

    private void releaseClaim() {
        if (corpse != null) {
            CLAIMED.remove(corpse.getUUID(), npc.getUUID());
        }
    }
}
