package com.raidpack.ai;

import com.raidpack.ExampleMod;
import com.raidpack.ai.boss.BossDirector;
import com.raidpack.ai.compat.tacznpcs.NpcNames;
import com.raidpack.ai.mutant.MutantContent;
import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.pda.RaidRatingRewards;
import com.raidpack.simulation.api.FactionMembership;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Only player-attributed hostile kills in a live raid count; NPC-vs-NPC combat
 * never pays. Grants direct rating (with a dedicated boss reward instead of the
 * ordinary rank payout) and advances matching kill contracts.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class RaidRatingEvents {
    private RaidRatingEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)
                || !RaidRatingRewards.eligible(player) || !AgropromRaid.isActive(player)
                || event.getEntity().level() != player.level()) return;
        var victim = event.getEntity();
        if (AgropromRaid.location(player).equals(com.raidpack.world.RaidLocations.SVALKA)
                && !com.raidpack.pda.ContractLoot.insideSvalka(player.serverLevel(), victim.blockPosition())) return;
        boolean mutant = victim instanceof MutantEntity;
        boolean hostileNpc = victim instanceof AutoGunOperator
                && FactionMembership.of(victim).hostileTo(FactionMembership.of(player));
        if (!mutant && !hostileNpc) return;
        if (!RaidRatingRewards.claim(victim.getPersistentData())) return;
        long halfPoints;
        if (victim.getPersistentData().getBoolean(BossDirector.LEADER_KEY)) {
            halfPoints = RaidRatingRewards.BOSS * 2L;
        } else if (mutant) {
            halfPoints = RaidRatingRewards.mutant(MutantContent.kind(victim.getType()).id()) * 2L;
        } else {
            halfPoints = RaidRatingRewards.npcHalfPoints(NpcNames.rank((AutoGunOperator) victim).name());
        }
        if (halfPoints > 0) {
            RaidRatingRewards.awardHalfPoints(player, halfPoints);
        }
        if (hostileNpc) {
            com.raidpack.pda.ProjectYQuestDirector.onContractKill(player,
                    FactionMembership.of(victim).id(), victim.blockPosition());
        } else {
            com.raidpack.pda.ProjectYQuestDirector.onContractMutantKill(player,
                    MutantContent.kind(victim.getType()).id(), victim.blockPosition());
        }
    }
}
