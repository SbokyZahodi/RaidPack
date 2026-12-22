package com.raidpack.ai.compat.tacznpcs;

import com.raidpack.ai.FactionTraits;
import com.raidpack.ai.SquadRank;
import com.raidpack.ai.awareness.CombatAwareness;
import com.raidpack.ai.awareness.CombatPerception;
import com.raidpack.ai.awareness.DetectionRules;
import com.raidpack.ai.awareness.ThreatMemory;
import com.raidpack.ai.awareness.ThreatPosition;
import com.raidpack.ai.awareness.ThreatSelectionRules;
import com.raidpack.ai.tactics.SquadCoordinator;
import com.raidpack.simulation.api.Faction;
import com.raidpack.simulation.api.FactionMembership;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import java.util.EnumSet;
import java.util.List;

/**
 * Target memory, gradual FOV/light/weather visual detection, and squad callouts
 * for human operators. Never locks instantaneously at 360 degrees over a ridge.
 */
final class NpcThreatGoal extends Goal {
    private final AutoGunOperator npc;
    private LivingEntity remembered;
    private final ThreatMemory memory = new ThreatMemory();
    private final ThreatPosition position = new ThreatPosition();
    private final DetectionRules.DetectionMeter detection = new DetectionRules.DetectionMeter();
    private long lastVisibleTick = Long.MIN_VALUE;
    private boolean surprised;

    ThreatPosition.Point knownPosition(LivingEntity target) {
        return position.known(target);
    }

    long lastVisibleTick() { return lastVisibleTick; }
    boolean isSurprised() { return surprised; }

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
        boolean same = remembered == threat;
        if (!same) {
            surprised = !CombatAwareness.isAlert(npc) && signal != ThreatSelectionRules.Signal.ALLY_HIT;
        }
        memory.notice(signal, same);
        remembered = threat;
        position.select(threat);
        if (CombatPerception.visible(npc, threat)) {
            position.observe(threat, threat.getX(), threat.getY(), threat.getZ());
            lastVisibleTick = npc.level().getGameTime();
        }
        npc.setTarget(threat);
    }

    void hear(LivingEntity threat, Vec3 noise) {
        if (remembered == threat && !CombatPerception.visible(npc, threat)) {
            position.observe(threat, noise.x, noise.y, noise.z);
            memory.notice(ThreatSelectionRules.Signal.GUNSHOT, true);
        }
    }

    /** Squadmate spotted a threat: share snapshot position and raise alertness without wallhacking. */
    void receiveCallout(LivingEntity threat, Vec3 spottedPoint) {
        if (!valid(threat) || spottedPoint == null) return;
        long now = npc.level().getGameTime();
        detection.boost(threat, 0.72, now);
        if (remembered == null) {
            surprised = false;
            remembered = threat;
            memory.notice(ThreatSelectionRules.Signal.ALLY_HIT, false);
            position.observe(threat, spottedPoint.x, spottedPoint.y, spottedPoint.z);
            npc.setTarget(threat);
            npc.getLookControl().setLookAt(spottedPoint.x, spottedPoint.y + 1.4, spottedPoint.z, 26, 26);
        } else if (remembered == threat && !CombatPerception.visible(npc, threat)) {
            position.observe(threat, spottedPoint.x, spottedPoint.y, spottedPoint.z);
            memory.notice(ThreatSelectionRules.Signal.ALLY_HIT, true);
        }
    }

    @Override public void tick() {
        long now = npc.level().getGameTime();
        LivingEntity current = npc.getTarget();
        if (current != remembered && valid(current)) {
            remembered = current; // Simulation combat and weapon goals may supply a target.
            surprised = !CombatAwareness.isAlert(npc);
            memory.notice(ThreatSelectionRules.Signal.SIGHT, false);
            position.select(current);
        }
        if (!valid(remembered)) {
            remembered = null;
            memory.clear();
            surprised = false;
        }
        boolean visible = remembered != null && CombatPerception.visible(npc, remembered);
        if (visible) {
            position.observe(remembered, remembered.getX(), remembered.getY(), remembered.getZ());
            lastVisibleTick = now;
        }
        if (remembered != null) {
            memory.tick(visible);
            if (!memory.active()) {
                remembered = null;
                surprised = false;
            }
        }
        Faction faction = FactionMembership.of(npc);
        int interval = FactionTraits.threatScanInterval(faction);
        if (Math.floorMod(npc.tickCount + npc.getId(), interval) == 0) {
            scanVisualContacts(faction, interval, now, visible);
        }
        if (npc.getTarget() != remembered) npc.setTarget(remembered);
        position.select(remembered);
    }

    private void scanVisualContacts(Faction faction, int interval, long now, boolean currentVisible) {
        if (!(npc.level() instanceof ServerLevel level)) return;
        double range = remembered != null && currentVisible ? ThreatSelectionRules.CLOSE_RANGE
                : Math.min(128.0, npc.getAttributeValue(Attributes.FOLLOW_RANGE));
        boolean zombified = FactionTraits.shambles(faction);
        boolean alert = remembered != null || CombatAwareness.isAlert(npc) || CombatAwareness.isInvestigating(npc);
        SquadRank rank = RankedNpcCombat.rankOf(npc);
        List<LivingEntity> nearby = level.getEntitiesOfClass(LivingEntity.class,
                npc.getBoundingBox().inflate(range, 18.0, range),
                other -> npc.distanceToSqr(other) <= range * range && valid(other));

        LivingEntity bestDetected = null;
        double bestDetectedDistSqr = Double.POSITIVE_INFINITY;
        LivingEntity bestSuspicious = null;
        double bestSuspiciousLevel = DetectionRules.SUSPICION_THRESHOLD;

        for (LivingEntity candidate : nearby) {
            double distSqr = npc.distanceToSqr(candidate);
            double dist = Math.sqrt(distSqr);
            double cloakScale = CombatPerception.cloakVisibilityScale(candidate, dist);
            if (cloakScale <= 0.0) continue;
            CombatPerception.Visibility vis = CombatPerception.visibilityParts(npc, candidate);
            if (!vis.any()) continue;
            double angle = DetectionRules.horizontalAngleDegrees(npc.getYHeadRot(),
                    candidate.getX() - npc.getX(), candidate.getZ() - npc.getZ());
            Vec3 vel = candidate.getDeltaMovement();
            boolean moving = vel.x * vel.x + vel.z * vel.z > 0.0025;
            DetectionRules.Sample sample = new DetectionRules.Sample(
                    dist,
                    angle,
                    vis.full(),
                    CombatPerception.postureOf(candidate),
                    candidate.isSprinting(),
                    moving,
                    SquadCoordinator.firedRecently(candidate, now),
                    alert,
                    rank,
                    zombified,
                    range,
                    CombatPerception.environmentAt(level, candidate));
            double levelNow = detection.observe(candidate, sample, interval, now, cloakScale);
            if (levelNow >= DetectionRules.DETECTED_THRESHOLD) {
                if (distSqr < bestDetectedDistSqr) {
                    bestDetectedDistSqr = distSqr;
                    bestDetected = candidate;
                }
            } else if (levelNow >= bestSuspiciousLevel) {
                bestSuspiciousLevel = levelNow;
                bestSuspicious = candidate;
            }
        }

        detection.decayUnseen(now, interval);

        if (bestDetected != null) {
            boolean fresh = remembered != bestDetected;
            notice(bestDetected, ThreatSelectionRules.Signal.SIGHT);
            if (fresh && remembered == bestDetected) {
                SquadCoordinator.shareContact(npc, bestDetected, bestDetected.position());
            }
        } else if (remembered == null && bestSuspicious != null) {
            // Curious glance toward a partially noticed silhouette before full recognition.
            npc.getLookControl().setLookAt(bestSuspicious.getX(), bestSuspicious.getEyeY(),
                    bestSuspicious.getZ(), 18.0F, 18.0F);
        }
    }

    @Override public void stop() {
        remembered = null;
        memory.clear();
        position.clear();
        detection.clear();
        surprised = false;
        npc.setTarget(null);
    }
}
