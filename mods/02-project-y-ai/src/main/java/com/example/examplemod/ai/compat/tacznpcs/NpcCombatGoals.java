package com.example.examplemod.ai.compat.tacznpcs;

import mod.cdv.tnpc.entity.AutoGunOperator;
import mod.cdv.tnpc.entity.goal.FireAtNearestTargetGoal;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** Keeps movement interruptions from erasing Project Y operators' combat targets. */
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

        if (npc.fireAtNearestTargetGoal instanceof RetainingFireGoal) return;
        FireAtNearestTargetGoal<AutoGunOperator> previous = npc.fireAtNearestTargetGoal;
        RetainingFireGoal replacement = new RetainingFireGoal(npc, previous);
        npc.goalSelector.removeGoal(previous);
        npc.fireAtNearestTargetGoal = replacement;
        npc.goalSelector.addGoal(3, replacement);
    }

    private static final class RetainingFireGoal extends FireAtNearestTargetGoal<AutoGunOperator> {
        private final AutoGunOperator npc;

        private RetainingFireGoal(AutoGunOperator npc, FireAtNearestTargetGoal<AutoGunOperator> previous) {
            super(npc, previous.speedModifier, (float) Math.sqrt(previous.attackRadiusSqr));
            this.npc = npc;
        }

        @Override
        public void stop() {
            LivingEntity target = npc.getTarget();
            super.stop();
            // CoverMoveGoal has higher MOVE/LOOK priority than firing. TaCZ's
            // stop() clears the target even when it merely yields to cover.
            // Target selection still owns death, range and hostility checks.
            if (target != null && target.level() == npc.level() && npc.canAttack(target)
                    && npc.distanceToSqr(target) <= Math.pow(npc.getAttributeValue(Attributes.FOLLOW_RANGE), 2)) {
                npc.setTarget(target);
            }
        }
    }
}
