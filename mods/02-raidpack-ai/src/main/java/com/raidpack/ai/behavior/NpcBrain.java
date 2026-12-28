package com.raidpack.ai.behavior;

import com.raidpack.ExampleMod;
import com.raidpack.ai.FactionTraits;
import com.raidpack.ai.NpcScavengeGoal;
import com.raidpack.ai.ambient.NpcAmbientGoal;
import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.ai.events.FieldContactWaitGoal;
import com.raidpack.simulation.api.FactionMembership;
import com.tacz.guns.api.entity.ReloadState;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Single authoritative behavior arbiter for server-side human raid NPCs.
 *
 * <p>Runs at {@link EventPriority#HIGH} on {@link LivingEvent.LivingTickEvent} — before
 * {@code GoalSelector}, {@code NpcAmbient}, and end-of-tick {@code SimulationRuntime} —
 * so every subsystem reads the exact same {@link NpcBehaviorMode} within a tick.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class NpcBrain {
    private static final Map<UUID, Entry> ENTRIES = new HashMap<>();

    private static final class Entry {
        final NpcBehaviorRules.State state = new NpcBehaviorRules.State();
        Vec3 lastContactPos;
        int scanSign;

        Entry(long seed) {
            this.scanSign = (seed & 1L) == 0L ? 1 : -1;
        }
    }

    private NpcBrain() {}

    public static NpcBehaviorMode mode(Mob mob) {
        if (!(mob instanceof AutoGunOperator)) return NpcBehaviorMode.PATROL;
        Entry entry = ENTRIES.get(mob.getUUID());
        return entry == null ? NpcBehaviorMode.PATROL : entry.state.mode();
    }

    public static boolean allowsPatrol(Mob mob) {
        return mode(mob).allowsPatrol();
    }

    public static boolean allowsScavenge(Mob mob) {
        return mode(mob).allowsScavenge();
    }

    public static boolean allowsRest(Mob mob) {
        return mode(mob).allowsRest();
    }

    public static boolean canVirtualize(Mob mob) {
        return !mode(mob).blocksVirtualization();
    }

    public static boolean isPostCombat(Mob mob) {
        return mode(mob) == NpcBehaviorMode.POST_COMBAT;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof AutoGunOperator npc) || npc.level().isClientSide) return;
        if (!npc.isAlive() || npc.isNoAi()) {
            ENTRIES.remove(npc.getUUID());
            return;
        }
        long now = npc.level().getGameTime();
        Entry entry = ENTRIES.computeIfAbsent(npc.getUUID(), id -> new Entry(id.getLeastSignificantBits()));

        LivingEntity target = npc.getTarget();
        boolean hasTarget = target != null && target.isAlive();
        if (hasTarget) {
            entry.lastContactPos = target.position();
        }

        boolean blowoutHold = CombatAwareness.holding()
                && !npc.getTags().contains(com.raidpack.extraction.granit.GranitDungeonDirector.ENTITY_TAG);
        boolean contactWaiting = FieldContactWaitGoal.busy(npc);
        boolean investigating = CombatAwareness.isInvestigating(npc);
        LivingEntity hurter = npc.getLastHurtByMob();
        boolean hurtByLiving = hurter != null && hurter.isAlive();
        int ticksSinceHurt = hurtByLiving
                ? Math.max(0, npc.tickCount - npc.getLastHurtByMobTimestamp())
                : Integer.MAX_VALUE;
        boolean reloading = npc.getDataHolder().reloadStateType != ReloadState.StateType.NOT_RELOADING;
        boolean shambles = FactionTraits.shambles(FactionMembership.of(npc));
        boolean scavenging = NpcScavengeGoal.busy(npc);
        boolean resting = NpcAmbientGoal.busy(npc);

        boolean scavengeAvailableNow = !shambles
                && entry.state.wantsImmediateScavengeProbe(
                        now, hasTarget, blowoutHold, contactWaiting, investigating, reloading, scavenging)
                && NpcScavengeGoal.hasScavengeTarget(npc);

        NpcBehaviorMode prev = entry.state.mode();
        NpcBehaviorMode next = entry.state.step(now, new NpcBehaviorRules.Inputs(
                hasTarget,
                blowoutHold,
                contactWaiting,
                investigating,
                hurtByLiving,
                ticksSinceHurt,
                reloading,
                shambles,
                scavenging,
                resting,
                scavengeAvailableNow));

        if (next != prev) {
            onTransition(npc, entry, prev, next);
        }

        if (next == NpcBehaviorMode.POST_COMBAT) {
            tickPostCombat(npc, entry, now);
        }
    }

    private static void onTransition(AutoGunOperator npc, Entry entry, NpcBehaviorMode prev, NpcBehaviorMode next) {
        if (prev == NpcBehaviorMode.REST && !next.allowsRest()) {
            NpcAmbientGoal.interrupt(npc);
        }
        if (next == NpcBehaviorMode.POST_COMBAT) {
            npc.getNavigation().stop();
            CombatAwareness.markAlert(npc, NpcBehaviorRules.POST_COMBAT_ALERT_TICKS);
        } else if (next == NpcBehaviorMode.SCAVENGE && prev != NpcBehaviorMode.SCAVENGE) {
            NpcScavengeGoal.armImmediate(npc);
        } else if (next == NpcBehaviorMode.BLOWOUT_HOLD) {
            npc.getNavigation().stop();
        }
    }

    /**
     * Holds position after a firefight while the weapon reloads and the fighter checks
     * the last enemy position and flanks before looting or resuming patrol.
     */
    private static void tickPostCombat(AutoGunOperator npc, Entry entry, long now) {
        if (!npc.getNavigation().isDone()) {
            npc.getNavigation().stop();
        }
        long elapsed = Math.max(0L, now - entry.state.postCombatStarted());
        Vec3 focus = entry.lastContactPos;
        double baseAngle;
        if (focus != null && npc.position().distanceToSqr(focus) > 0.25D) {
            baseAngle = Math.atan2(focus.z - npc.getZ(), focus.x - npc.getX());
        } else {
            baseAngle = Math.toRadians(npc.getYRot() + 90.0F);
        }
        // First ~1.25 s: watch where the threat fell; then check one flank, then the other.
        double offset = elapsed < 25L ? 0.0D
                : elapsed < 45L ? entry.scanSign * 0.78D
                : -entry.scanSign * 0.65D;
        double lookX = npc.getX() + Math.cos(baseAngle + offset) * 8.0D;
        double lookZ = npc.getZ() + Math.sin(baseAngle + offset) * 8.0D;
        double lookY = (offset == 0.0D && focus != null) ? focus.y + 1.2D : npc.getEyeY();
        npc.getLookControl().setLookAt(lookX, lookY, lookZ, 18.0F, 18.0F);
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!event.getEntity().level().isClientSide) {
            ENTRIES.remove(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide) {
            ENTRIES.remove(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ENTRIES.clear();
        NpcScavengeGoal.clearClaims();
    }
}
