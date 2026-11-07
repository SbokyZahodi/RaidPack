package com.example.examplemod.ai.compat.tacznpcs;

import com.example.examplemod.ai.FactionTraits;
import com.example.examplemod.ai.awareness.CombatPerception;
import com.example.examplemod.ai.awareness.ThreatSelectionRules;
import com.example.examplemod.ai.awareness.ThreatMemory;
import com.example.examplemod.ai.awareness.ThreatPosition;
import com.example.examplemod.simulation.api.Faction;
import com.example.examplemod.simulation.api.FactionMembership;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import java.util.EnumSet;

/** One owner for operator target memory, point-blank perception and shared alarms. */
final class NpcThreatGoal extends Goal {
    private final AutoGunOperator npc;
    private LivingEntity remembered;
    private final ThreatMemory memory = new ThreatMemory();
    private final ThreatPosition position = new ThreatPosition();

    ThreatPosition.Point knownPosition(LivingEntity target) {
        return position.known(target);
    }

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
        memory.notice(signal, remembered == threat);
        remembered = threat;
        position.select(threat);
        if (CombatPerception.visible(npc, threat)) {
            position.observe(threat, threat.getX(), threat.getY(), threat.getZ());
        }
        npc.setTarget(threat);
    }

    void hear(LivingEntity threat, net.minecraft.world.phys.Vec3 noise) {
        if (remembered == threat && !CombatPerception.visible(npc, threat)) {
            position.observe(threat, noise.x, noise.y, noise.z);
            memory.notice(ThreatSelectionRules.Signal.GUNSHOT, true);
        }
    }

    @Override public void tick() {
        LivingEntity current = npc.getTarget();
        if (current != remembered && valid(current)) {
            remembered = current; // Simulation combat and weapon goals may supply a target.
            memory.notice(ThreatSelectionRules.Signal.SIGHT, false);
            position.select(current);
        }
        if (!valid(remembered)) { remembered = null; memory.clear(); }
        boolean visible = remembered != null && CombatPerception.visible(npc, remembered);
        if (visible) position.observe(remembered, remembered.getX(), remembered.getY(), remembered.getZ());
        if (remembered != null) {
            memory.tick(visible);
            if (!memory.active()) remembered = null;
        }
        if (Math.floorMod(npc.tickCount + npc.getId(),
                FactionTraits.threatScanInterval(FactionMembership.of(npc))) == 0) {
            double range = remembered != null && visible ? ThreatSelectionRules.CLOSE_RANGE
                    : Math.min(128, npc.getAttributeValue(Attributes.FOLLOW_RANGE));
            LivingEntity nearest = CombatPerception.nearby(npc, range, this::valid);
            if (nearest != null) notice(nearest, ThreatSelectionRules.Signal.SIGHT);
        }
        if (npc.getTarget() != remembered) npc.setTarget(remembered);
        position.select(remembered);
    }

    @Override public void stop() { remembered = null; memory.clear(); position.clear(); npc.setTarget(null); }
}
