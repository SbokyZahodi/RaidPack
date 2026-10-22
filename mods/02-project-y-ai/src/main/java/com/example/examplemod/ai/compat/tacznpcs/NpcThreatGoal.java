package com.example.examplemod.ai.compat.tacznpcs;

import com.example.examplemod.ai.awareness.CombatPerception;
import com.example.examplemod.ai.awareness.ThreatSelectionRules;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import java.util.EnumSet;

/** One owner for operator target memory, point-blank perception and shared alarms. */
final class NpcThreatGoal extends Goal {
    private static final int MEMORY_TICKS = 200;
    private final AutoGunOperator npc;
    private LivingEntity remembered;
    private int memory;

    NpcThreatGoal(AutoGunOperator npc) {
        this.npc = npc;
        setFlags(EnumSet.of(Flag.TARGET));
    }

    @Override public boolean canUse() { return npc.isAlive() && !npc.isNoAi() && npc.getTemplate() != null; }
    @Override public boolean canContinueToUse() { return canUse(); }
    @Override public boolean requiresUpdateEveryTick() { return true; }

    private boolean valid(LivingEntity target) {
        return target != null && target.isAlive() && target.level() == npc.level() && !target.isSpectator()
                && !(target instanceof Player player && player.getAbilities().invulnerable)
                && npc.canAttack(target) && NpcFactions.attacks(npc, target)
                && npc.distanceToSqr(target) <= 192 * 192;
    }

    void notice(LivingEntity threat, ThreatSelectionRules.Signal signal) {
        LivingEntity current = valid(npc.getTarget()) ? npc.getTarget() : remembered;
        if (!ThreatSelectionRules.replace(CombatPerception.contact(npc, current, valid(current)),
                CombatPerception.contact(npc, threat, valid(threat)), current == threat, signal)) return;
        remembered = threat;
        memory = MEMORY_TICKS;
        npc.setTarget(threat);
    }

    @Override public void tick() {
        LivingEntity current = npc.getTarget();
        if (current != remembered && valid(current)) {
            remembered = current; // Simulation combat and weapon goals may supply a target.
            memory = MEMORY_TICKS;
        }
        if (!valid(remembered)) { remembered = null; memory = 0; }
        boolean visible = remembered != null && CombatPerception.visible(npc, remembered);
        if (remembered != null) {
            memory = visible ? MEMORY_TICKS : Math.max(0, memory - 1);
            if (memory == 0) remembered = null;
        }
        if (Math.floorMod(npc.tickCount + npc.getId(), 4) == 0) {
            double range = remembered != null && visible ? ThreatSelectionRules.CLOSE_RANGE
                    : Math.min(128, npc.getAttributeValue(Attributes.FOLLOW_RANGE));
            LivingEntity nearest = CombatPerception.nearby(npc, range, this::valid);
            if (nearest != null) notice(nearest, ThreatSelectionRules.Signal.SIGHT);
        }
        if (npc.getTarget() != remembered) npc.setTarget(remembered);
    }

    @Override public void stop() { remembered = null; memory = 0; npc.setTarget(null); }
}
