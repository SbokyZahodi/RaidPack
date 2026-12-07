package com.example.examplemod.ai;

import com.example.examplemod.ai.corpse.CorpseEntity;
import com.example.examplemod.ai.awareness.CombatAwareness;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import java.util.Comparator;
import java.util.EnumSet;

/** A visible, interruptible search after combat, followed by the ordinary squad route. */
public final class NpcScavengeGoal extends Goal {
    private static final String BUSY = "project_y_looting";
    private final Mob npc;
    private CorpseEntity corpse;
    private int searched, elapsed;
    private long nextSearch;
    public NpcScavengeGoal(Mob npc) { this.npc = npc; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
    public static boolean busy(Mob npc) { return npc.getPersistentData().getBoolean(BUSY); }
    private boolean calm() {
        return npc.getTarget() == null && !CombatAwareness.holding() && !CombatAwareness.isInvestigating(npc)
                && (npc.getLastHurtByMob() == null || npc.tickCount - npc.getLastHurtByMobTimestamp() >= 200);
    }
    @Override public boolean canUse() {
        if (!calm() || npc.level().getGameTime() < nextSearch || !npc.getPersistentData().contains(NpcSupplies.KEY)) return false;
        nextSearch = npc.level().getGameTime() + 40;
        corpse = npc.level().getEntitiesOfClass(CorpseEntity.class, npc.getBoundingBox().inflate(24),
                body -> body.isAlive() && !body.hasReservedLoot() && !body.isEmpty() && NpcSupplies.canTake(npc, body)
                        && !CombatAwareness.isRestricted(body.blockPosition()) && npc.getSensing().hasLineOfSight(body))
                .stream().min(Comparator.comparingDouble(npc::distanceToSqr)).orElse(null);
        return corpse != null;
    }
    @Override public boolean canContinueToUse() {
        return calm() && corpse != null && corpse.isAlive() && elapsed < 300 && searched < 80
                && !corpse.isEmpty() && NpcSupplies.canTake(npc, corpse);
    }
    @Override public void start() { searched = elapsed = 0; npc.getPersistentData().putBoolean(BUSY, true); }
    @Override public void tick() {
        elapsed++;
        npc.getLookControl().setLookAt(corpse, 30, 30);
        if (npc.distanceToSqr(corpse) > 9) {
            if (elapsed % 20 == 1) npc.getNavigation().moveTo(corpse, .9);
            return;
        }
        npc.getNavigation().stop();
        if (++searched >= 80) NpcSupplies.take(npc, corpse);
    }
    @Override public void stop() {
        npc.getPersistentData().remove(BUSY); npc.getNavigation().stop(); corpse = null;
        nextSearch = npc.level().getGameTime() + 60;
    }
    @Override public boolean requiresUpdateEveryTick() { return true; }
}
