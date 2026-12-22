package com.raidpack.ai.events;

import com.raidpack.trade.FieldTrade;
import com.raidpack.trade.TraderTrade;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import java.util.EnumSet;

/** A nearby customer interrupts quiet movement and corpse searches immediately. Combat still wins. */
public final class FieldContactWaitGoal extends Goal {
    private final Mob contact;
    private Player customer;
    private boolean waiting;

    private FieldContactWaitGoal(Mob contact) {
        this.contact = contact;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    static void install(Mob mob) {
        if (!FieldTrade.isFieldTrader(mob.getPersistentData().getString(TraderTrade.KEY_TRADER_ID))) return;
        if (mob.goalSelector.getAvailableGoals().stream().noneMatch(goal -> goal.getGoal() instanceof FieldContactWaitGoal))
            mob.goalSelector.addGoal(1, new FieldContactWaitGoal(mob));
    }

    public static boolean busy(Mob mob) {
        if (mob == null) return false;
        for (var wrapped : mob.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof FieldContactWaitGoal goal) {
                return goal.waiting;
            }
        }
        return false;
    }

    @Override public boolean canUse() {
        if (contact.getTarget() != null || !contact.isAlive()) return false;
        customer = contact.level().getNearestPlayer(contact, 14);
        return customer != null && customer.isAlive() && !customer.isSpectator();
    }

    @Override public boolean canContinueToUse() {
        return contact.getTarget() == null && customer != null && customer.isAlive() && !customer.isSpectator()
                && customer.distanceToSqr(contact) <= 14 * 14;
    }

    @Override public void start() {
        waiting = true;
        contact.getNavigation().stop();
    }

    @Override public void tick() {
        contact.getNavigation().stop();
        contact.getLookControl().setLookAt(customer, 20, 20);
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public void stop() {
        waiting = false;
        customer = null;
    }
}
