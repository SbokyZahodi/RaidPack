package com.raidpack.ai.compat.tacznpcs;

import mod.cdv.tnpc.entity.AutoGunOperator;
import mod.cdv.tnpc.entity.goal.FireAtNearestTargetGoal;
import com.raidpack.ai.FactionTraits;
import com.raidpack.ai.SquadRank;
import com.raidpack.ai.tactics.CombatAccuracy;
import com.raidpack.ai.tactics.CoverMoveGoal;
import com.raidpack.ai.tactics.NpcCombatStyle;
import com.raidpack.ai.tactics.NpcCombatTiming;
import com.raidpack.ai.tactics.SquadCoordinator;
import com.raidpack.ai.tactics.WeaponClass;
import com.raidpack.ai.awareness.CombatPerception;
import com.raidpack.ai.awareness.ThreatPosition;
import com.raidpack.compat.tacz.UniqueWeapons;
import com.raidpack.simulation.api.FactionMembership;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.ReloadState;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import com.raidpack.ai.awareness.ThreatSelectionRules;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;
import java.util.EnumSet;

/**
 * Responsive Project Y firing with human reaction curves, aim alignment,
 * snap-fire on sudden close contact, suppressive fire on cover edges and
 * friendly-fire safety.
 */
public final class NpcCombatGoals {
    private static final long SUPPRESSION_MEMORY_TICKS = 150L;
    private static final long HEAVY_SUPPRESSION_MEMORY_TICKS = 360L;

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

    public static long lastVisibleTick(AutoGunOperator npc) {
        NpcThreatGoal goal = threatGoal(npc);
        return goal == null ? Long.MIN_VALUE : goal.lastVisibleTick();
    }

    public static boolean wasSurprised(AutoGunOperator npc) {
        NpcThreatGoal goal = threatGoal(npc);
        return goal != null && goal.isSurprised();
    }

    public static void noticeThreat(AutoGunOperator npc, LivingEntity threat, ThreatSelectionRules.Signal signal) {
        NpcThreatGoal goal = threatGoal(npc);
        if (goal != null) goal.notice(threat, signal);
    }

    public static void noticeThreat(AutoGunOperator npc, LivingEntity threat, ThreatSelectionRules.Signal signal,
                                    Vec3 noise) {
        noticeThreat(npc, threat, signal);
        NpcThreatGoal goal = threatGoal(npc);
        if (goal != null) goal.hear(threat, noise);
    }

    public static void receiveSquadCallout(AutoGunOperator npc, LivingEntity threat, Vec3 spottedPoint) {
        NpcThreatGoal goal = threatGoal(npc);
        if (goal != null) goal.receiveCallout(threat, spottedPoint);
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
        private int lockedTicks;
        private boolean lastSuppressing;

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
            SquadRank rank = RankedNpcCombat.rankOf(npc);
            WeaponClass weapon = SquadCoordinator.weaponClassOf(npc);
            NpcCombatStyle style = SquadCoordinator.combatStyleOf(npc);
            attackDelay = NpcCombatTiming.burstPauseTicks(npc.getStateRangedCooldown(), weapon, rank,
                    lastSuppressing, style, npc.getRandom().nextInt(6));
        }

        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override
        public void tick() {
            LivingEntity target = npc.getTarget();
            if (target == null || !target.isAlive()) return;
            SquadCoordinator.registerActiveFighter(npc);

            long now = npc.level().getGameTime();
            boolean visible = CombatPerception.visible(npc, target);
            var known = knownPosition(npc);
            SquadRank rank = RankedNpcCombat.rankOf(npc);
            WeaponClass weapon = SquadCoordinator.weaponClassOf(npc);
            NpcCombatStyle style = SquadCoordinator.combatStyleOf(npc);
            boolean zombified = FactionTraits.shambles(FactionMembership.of(npc));
            boolean healing = CoverMoveGoal.isHealing(npc);

            if (visible) {
                lockedTicks = Math.min(80, lockedTicks + 1);
            } else {
                lockedTicks = Math.max(0, lockedTicks - 2);
            }

            var stack = npc.getMainHandItem();
            IGun gun = IGun.getIGunOrNull(stack);
            if (gun == null) return;
            var reload = npc.getDataHolder().reloadStateType;
            boolean reloading = reload != ReloadState.StateType.NOT_RELOADING;

            if (engagedTarget != target) {
                engagedTarget = target;
                lockedTicks = 0;
                // A loaded patrol weapon must not start combat with a tactical reload.
                if (!reloading && (gun.getCurrentAmmoCount(stack) > 0 || gun.hasBulletInBarrel(stack))) {
                    gunState = GunState.LOADED;
                    double dist = npc.distanceTo(target);
                    attackDelay = NpcCombatTiming.initialReactionTicks(rank, wasSurprised(npc), dist,
                            npc.getRandom().nextInt(16));
                }
            }

            boolean aimedFire = visible && CoverMoveGoal.canFire(npc);
            boolean movingFire = visible && !aimedFire && CoverMoveGoal.canMovingFire(npc);
            Vec3 suppressionPoint = null;
            boolean suppressiveFire = false;
            if (!visible && !zombified && known != null && CoverMoveGoal.canSuppress(npc)
                    && hasSuppressionAmmo(gun, stack, style)) {
                boolean squadWantsCover = SquadCoordinator.directive(npc).shouldSuppress();
                long lastVis = lastVisibleTick(npc);
                long memoryTicks = style.suppressive() ? HEAVY_SUPPRESSION_MEMORY_TICKS : SUPPRESSION_MEMORY_TICKS;
                boolean recentHide = lastVis != Long.MIN_VALUE && now >= lastVis
                        && (now - lastVis) <= memoryTicks;
                if (squadWantsCover || recentHide) {
                    suppressionPoint = CombatPerception.findSuppressionPoint(npc, known);
                    suppressiveFire = suppressionPoint != null;
                }
            }
            lastSuppressing = suppressiveFire;

            // Smooth look and torso alignment toward visible target, suppression corner, or last known spot.
            Vec3 lookPos = null;
            if (visible) {
                lookPos = target.position().add(0, target.getBbHeight() * 0.65, 0);
                npc.getLookControl().setLookAt(target, 32.0F, 32.0F);
            } else if (suppressionPoint != null) {
                lookPos = suppressionPoint;
                npc.getLookControl().setLookAt(suppressionPoint.x, suppressionPoint.y, suppressionPoint.z, 30.0F, 30.0F);
            } else if (known != null) {
                lookPos = new Vec3(known.x(), known.y() + 1.4, known.z());
                npc.getLookControl().setLookAt(known.x(), known.y() + 1.4, known.z(), 26.0F, 26.0F);
            }
            // Rotate torso smoothly when stationary so vanilla's 75-degree head clamp never stalls firing.
            if (lookPos != null && npc.getNavigation().isDone()) {
                float wantYaw = (float) (Mth.atan2(lookPos.z - npc.getZ(), lookPos.x - npc.getX())
                        * (180.0F / Math.PI)) - 90.0F;
                float nextYaw = Mth.approachDegrees(npc.getYRot(), wantYaw, 26.0F);
                npc.setYRot(nextYaw);
                npc.yBodyRot = Mth.approachDegrees(npc.yBodyRot, wantYaw, 22.0F);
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

            npc.aim(!healing && known != null && (aimedFire || suppressiveFire
                    || npc.distanceToSqr(known.x(), known.y(), known.z()) > 10));

            if (healing) return;

            if (gunState == GunState.LOADED) {
                if (--attackDelay > 0) return;
                gunState = GunState.READY_TO_ATTACK;
                int baseBurst = npc.getStateBurst();
                if (!style.suppressive() && gun.getFireMode(stack) == FireMode.AUTO) {
                    UniqueWeapons.Blueprint unique = UniqueWeapons.of(stack);
                    if (unique != null && unique.fireModes().contains(FireMode.AUTO)) {
                        baseBurst = Math.max(baseBurst, 3 + npc.getRandom().nextInt(3));
                    }
                }
                attackBurst = NpcCombatTiming.burstShots(baseBurst, movingFire, suppressiveFire,
                        style, npc.getRandom().nextInt(16));
            }

            if (!(aimedFire || movingFire || suppressiveFire)) return;

            Vec3 aimPoint = visible
                    ? target.position().add(0, target.getBbHeight() * 0.65, 0)
                    : suppressionPoint;
            Vec3 eye = npc.getEyePosition();
            double maxAimError = movingFire ? 34.0 : suppressiveFire ? 32.0 : 25.0;
            if (!CombatAccuracy.aimAligned(npc.getViewYRot(1.0F), npc.getViewXRot(1.0F),
                    aimPoint.x - eye.x, aimPoint.y - eye.y, aimPoint.z - eye.z, maxAimError)) {
                return;
            }
            if (CombatPerception.hasFriendlyOnLine(npc, aimPoint)) {
                return;
            }

            double lateralSpeed = visible ? lateralSpeed(npc, target) : 0.0;
            SquadCoordinator.setFireContext(npc, lockedTicks, wasSurprised(npc), movingFire,
                    suppressiveFire, lateralSpeed, now);

            lastResult = npc.shoot(() -> npc.getViewXRot(1.0F), () -> npc.getViewYRot(1.0F));
            if (lastResult == ShootResult.NOT_DRAW) npc.draw(npc::getMainHandItem);
            else if (lastResult == ShootResult.NO_AMMO) gunState = GunState.EMPTY;
            else if (lastResult == ShootResult.NEED_BOLT) npc.bolt();
            else if (lastResult == ShootResult.SUCCESS && --attackBurst <= 0) {
                if (aimedFire || suppressiveFire) {
                    CoverMoveGoal.burstFinished(npc);
                }
                attackDelay();
                gunState = GunState.LOADED;
            }
        }

        private static boolean hasSuppressionAmmo(IGun gun, net.minecraft.world.item.ItemStack stack,
                                                  NpcCombatStyle style) {
            int current = gun.getCurrentAmmoCount(stack);
            if (style.suppressive()) {
                return current >= 1;
            }
            if (current <= 2) return false;
            var gunId = gun.getGunId(stack);
            int maxAmmo = 30;
            if (gunId != null) {
                try {
                    maxAmmo = TimelessAPI.getCommonGunIndex(gunId)
                            .map(index -> index.getGunData().getAmmoAmount()).orElse(30);
                } catch (LinkageError | RuntimeException ignored) {
                    maxAmmo = 30;
                }
            }
            return current >= Math.max(3, maxAmmo / 4);
        }

        private static double lateralSpeed(AutoGunOperator shooter, LivingEntity target) {
            Vec3 toTarget = target.position().subtract(shooter.position());
            double horiz = Math.hypot(toTarget.x, toTarget.z);
            if (horiz < 0.1) return 0.0;
            double rx = -toTarget.z / horiz;
            double rz = toTarget.x / horiz;
            Vec3 vel = target.getDeltaMovement();
            return Math.abs(vel.x * rx + vel.z * rz);
        }

        @Override
        public void stop() {
            LivingEntity target = npc.getTarget();
            super.stop();
            engagedTarget = null;
            lockedTicks = 0;
            // TaCZ's stop() clears the target even for a temporary interruption.
            // Target selection still owns death, range and hostility checks.
            if (target != null && target.level() == npc.level() && npc.canAttack(target)
                    && npc.distanceToSqr(target) <= Math.pow(npc.getAttributeValue(Attributes.FOLLOW_RANGE), 2)) {
                npc.setTarget(target);
            }
        }
    }
}
