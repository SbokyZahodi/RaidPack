package com.example.examplemod.ai.compat.tacznpcs;

import mod.cdv.tnpc.entity.AutoGunOperator;
import mod.cdv.tnpc.entity.goal.FireAtNearestTargetGoal;
import com.example.examplemod.ai.tactics.NpcCombatTiming;
import com.example.examplemod.ai.tactics.CoverMoveGoal;
import com.example.examplemod.ai.awareness.CombatPerception;
import com.example.examplemod.ai.awareness.ThreatPosition;
import net.minecraft.world.entity.Mob;
import com.tacz.guns.api.entity.ReloadState;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.item.IGun;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import com.example.examplemod.ai.awareness.ThreatSelectionRules;
import net.minecraft.world.entity.ai.goal.Goal;
import java.util.EnumSet;

/** Responsive Project Y firing, independent of combat movement and actual gun cooldowns. */
public final class NpcCombatGoals {
    private NpcCombatGoals() { }

    public static void install(AutoGunOperator npc) {
        // TaCZ 2.1.0 installs this MOVE goal in targetSelector. Its start/tick
        // clear the target, stopping FireAtNearestTargetGoal before it can
        // advance gunState out of RELOADING. Subsequent searches are erased
        // again by the retreat. Let the fire goal complete its own reload.
        npc.targetSelector.getAvailableGoals().stream()
                .filter(goal -> goal.getGoal() instanceof AutoGunOperator.AvoidWhileReloadingGoal)
                .map(net.minecraft.world.entity.ai.goal.WrappedGoal::getGoal).toList()
                .forEach(npc.targetSelector::removeGoal);

        if (threatGoal(npc) == null) {
            npc.targetSelector.getAvailableGoals().stream()
                    .filter(goal -> goal.getGoal() instanceof NearestAttackableTargetGoal<?>
                            || goal.getGoal() instanceof HurtByTargetGoal)
                    .map(net.minecraft.world.entity.ai.goal.WrappedGoal::getGoal).toList()
                    .forEach(npc.targetSelector::removeGoal);
            npc.targetSelector.addGoal(0, new NpcThreatGoal(npc));
        }
        if (npc.fireAtNearestTargetGoal instanceof RetainingFireGoal) return;
        FireAtNearestTargetGoal<AutoGunOperator> previous = npc.fireAtNearestTargetGoal;
        RetainingFireGoal replacement = new RetainingFireGoal(npc, previous);
        npc.goalSelector.removeGoal(previous);
        npc.fireAtNearestTargetGoal = replacement;
        npc.goalSelector.addGoal(3, replacement);
        npc.goalSelector.addGoal(7, new ReadyWeaponGoal(npc));
    }

    private static NpcThreatGoal threatGoal(AutoGunOperator npc) {
        return npc.targetSelector.getAvailableGoals().stream().map(wrapped -> wrapped.getGoal())
                .filter(goal -> goal instanceof NpcThreatGoal).map(goal -> (NpcThreatGoal) goal)
                .findFirst().orElse(null);
    }

    public static ThreatPosition.Point knownPosition(Mob mob) {
        if (mob instanceof AutoGunOperator npc) {
            NpcThreatGoal goal = threatGoal(npc);
            return goal == null ? null : goal.knownPosition(npc.getTarget());
        }
        LivingEntity target = mob.getTarget();
        return target != null && CombatPerception.visible(mob, target)
                ? new ThreatPosition.Point(target.getX(), target.getY(), target.getZ()) : null;
    }

    public static void noticeThreat(AutoGunOperator npc, LivingEntity threat, ThreatSelectionRules.Signal signal) {
        NpcThreatGoal goal = threatGoal(npc);
        if (goal != null) goal.notice(threat, signal);
    }

    public static void noticeThreat(AutoGunOperator npc, LivingEntity threat, ThreatSelectionRules.Signal signal,
                                    net.minecraft.world.phys.Vec3 noise) {
        noticeThreat(npc, threat, signal);
        NpcThreatGoal goal = threatGoal(npc);
        if (goal != null) goal.hear(threat, noise);
    }

    /** TaCZ loadouts create empty guns: reload during patrol, before seeing an enemy. */
    private static final class ReadyWeaponGoal extends Goal {
        private final AutoGunOperator npc;
        private long retryAt;

        private ReadyWeaponGoal(AutoGunOperator npc) { this.npc = npc; }

        @Override
        public boolean canUse() {
            return npc.getTarget() == null && npc.tickCount >= 5 && npc.fireAtNearestTargetGoal.isHoldingGun();
        }

        @Override
        public void tick() {
            var stack = npc.getMainHandItem();
            IGun gun = IGun.getIGunOrNull(stack);
            if (gun == null) return;
            if (npc.getDataHolder().reloadStateType != ReloadState.StateType.NOT_RELOADING) {
                npc.fireAtNearestTargetGoal.gunState = FireAtNearestTargetGoal.GunState.RELOADING;
            } else if (gun.getCurrentAmmoCount(stack) > 0 || gun.hasBulletInBarrel(stack)) {
                npc.fireAtNearestTargetGoal.gunState = FireAtNearestTargetGoal.GunState.LOADED;
            } else if (npc.level().getGameTime() >= retryAt) {
                retryAt = npc.level().getGameTime() + 20;
                npc.reload();
                npc.fireAtNearestTargetGoal.gunState = FireAtNearestTargetGoal.GunState.RELOADING;
            }
        }
    }

    private static final class RetainingFireGoal extends FireAtNearestTargetGoal<AutoGunOperator> {
        private final AutoGunOperator npc;
        private LivingEntity engagedTarget;

        private RetainingFireGoal(AutoGunOperator npc, FireAtNearestTargetGoal<AutoGunOperator> previous) {
            super(npc, previous.speedModifier, (float) Math.sqrt(previous.attackRadiusSqr));
            this.npc = npc;
            // CoverMoveGoal owns MOVE; both goals must tick during relocation/reload.
            setFlags(EnumSet.of(Flag.LOOK));
            gunState = previous.gunState;
            attackDelay = previous.attackDelay;
            attackBurst = previous.attackBurst;
        }

        @Override
        public void attackDelay() {
            attackDelay = NpcCombatTiming.burstPauseTicks(npc.getStateRangedCooldown(), npc.getRandom().nextInt(3));
        }

        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override
        public void tick() {
            LivingEntity target = npc.getTarget();
            if (target == null || !target.isAlive()) return;
            boolean visible = CombatPerception.visible(npc, target);
            var known = knownPosition(npc);
            if (visible) npc.getLookControl().setLookAt(target, 30.0F, 30.0F);
            else if (known != null) npc.getLookControl().setLookAt(known.x(), known.y() + 1.4, known.z(), 30, 30);
            var stack = npc.getMainHandItem();
            IGun gun = IGun.getIGunOrNull(stack);
            if (gun == null) return;
            var reload = npc.getDataHolder().reloadStateType;
            boolean reloading = reload != ReloadState.StateType.NOT_RELOADING;
            if (engagedTarget != target) {
                engagedTarget = target;
                // A loaded patrol weapon must not start combat with a tactical reload.
                if (!reloading && (gun.getCurrentAmmoCount(stack) > 0 || gun.hasBulletInBarrel(stack))) {
                    gunState = GunState.LOADED;
                    attackDelay = NpcCombatTiming.reactionTicks(npc.getRandom().nextInt(3));
                }
            }
            if (gunState == GunState.EMPTY) {
                npc.reload();
                gunState = GunState.RELOADING;
                return;
            }
            if (gunState == GunState.RELOADING) {
                if (reload == ReloadState.StateType.NOT_RELOADING
                        || reload == ReloadState.StateType.TACTICAL_RELOAD_FINISHING
                        || reload == ReloadState.StateType.EMPTY_RELOAD_FINISHING) {
                    gunState = GunState.LOADED;
                    attackDelay();
                }
                return;
            }
            npc.aim(known != null && npc.distanceToSqr(known.x(), known.y(), known.z()) > 10);
            if (gunState == GunState.LOADED) {
                if (--attackDelay > 0) return;
                gunState = GunState.READY_TO_ATTACK;
                attackBurst = Math.max(1, npc.getStateBurst());
            }
            if (!visible || !CoverMoveGoal.canFire(npc)) return;
            lastResult = npc.shoot(() -> npc.getViewXRot(1.0F), () -> npc.getViewYRot(1.0F));
            if (lastResult == ShootResult.NOT_DRAW) npc.draw(npc::getMainHandItem);
            else if (lastResult == ShootResult.NO_AMMO) gunState = GunState.EMPTY;
            else if (lastResult == ShootResult.NEED_BOLT) npc.bolt();
            else if (lastResult == ShootResult.SUCCESS && --attackBurst <= 0) {
                CoverMoveGoal.burstFinished(npc);
                attackDelay();
                gunState = GunState.LOADED;
            }
        }

        @Override
        public void stop() {
            LivingEntity target = npc.getTarget();
            super.stop();
            engagedTarget = null;
            // TaCZ's stop() clears the target even for a temporary interruption.
            // Target selection still owns death, range and hostility checks.
            if (target != null && target.level() == npc.level() && npc.canAttack(target)
                    && npc.distanceToSqr(target) <= Math.pow(npc.getAttributeValue(Attributes.FOLLOW_RANGE), 2)) {
                npc.setTarget(target);
            }
        }
    }
}
