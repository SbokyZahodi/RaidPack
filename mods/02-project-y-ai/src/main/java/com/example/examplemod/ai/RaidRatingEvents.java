package com.example.examplemod.ai;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.compat.tacznpcs.NpcNames;
import com.example.examplemod.ai.mutant.MutantContent;
import com.example.examplemod.ai.mutant.MutantEntity;
import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.pda.RaidRatingRewards;
import com.example.examplemod.simulation.api.FactionMembership;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Only player-attributed kills in a live raid count; NPC-vs-NPC combat never pays. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class RaidRatingEvents {
    private RaidRatingEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)
                || !RaidRatingRewards.eligible(player) || !AgropromRaid.isActive(player)
                || event.getEntity().level() != player.level()) return;
        var victim = event.getEntity();
        int points;
        String reason;
        if (victim instanceof MutantEntity) {
            points = RaidRatingRewards.mutant(MutantContent.kind(victim.getType()).id());
            reason = "Убийство мутанта";
        } else if (victim instanceof AutoGunOperator npc
                && FactionMembership.of(victim).hostileTo(FactionMembership.of(player))) {
            points = RaidRatingRewards.npc(NpcNames.rank(npc).name());
            reason = "Убийство противника";
        } else return;
        if (points > 0 && RaidRatingRewards.claim(victim.getPersistentData()))
            RaidRatingRewards.award(player, points, reason);
    }
}
