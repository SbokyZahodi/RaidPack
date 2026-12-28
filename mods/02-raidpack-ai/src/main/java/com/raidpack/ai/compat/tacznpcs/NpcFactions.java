package com.raidpack.ai.compat.tacznpcs;

import com.raidpack.ExampleMod;
import com.raidpack.ai.corpse.CorpseEntity;
import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.ai.mutant.MutantContent;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.NpcFactionPacket;
import com.raidpack.simulation.api.*;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class NpcFactions {
    private NpcFactions() {}
    public static String template(String loadout, Faction faction) { return loadout + "__" + faction.id(); }
    public static boolean managed(LivingEntity entity) { return entity.getPersistentData().contains(FactionMembership.KEY); }
    private static String kind(LivingEntity entity) {
        return entity instanceof MutantEntity ? "mutant_" + MutantContent.kind(entity.getType()).id() : "human";
    }
    /**
     * Granit underground garrison mobs (zombified & subterranean mutants under shared psi control)
     * never fight one another — preventing off-screen floor-wide infighting before the player arrives.
     */
    public static boolean sameDungeonGarrison(LivingEntity first, LivingEntity second) {
        return first != null && second != null
                && sameDungeonGarrisonTags(first.getTags(), second.getTags());
    }

    public static boolean sameDungeonGarrisonTags(java.util.Set<String> firstTags, java.util.Set<String> secondTags) {
        if (firstTags == null || secondTags == null) return false;
        String tag = com.raidpack.extraction.granit.GranitDungeonDirector.ENTITY_TAG;
        return firstTags.contains(tag) && secondTags.contains(tag);
    }

    public static boolean attacks(LivingEntity first, LivingEntity second) {
        if (first == second || second instanceof CorpseEntity || !second.isAlive()) return false;
        if (first instanceof com.raidpack.ai.trade.BaseNpcState
                || second instanceof com.raidpack.ai.trade.BaseNpcState) return false;
        if (sameDungeonGarrison(first, second)) return false;
        if (second instanceof AutoGunOperator && !managed(second)) return false;
        if (!(second instanceof MutantEntity) && FactionMembership.of(second) == Faction.NONE) return false;
        if (EncounterRules.attacks(kind(first), FactionMembership.of(first), kind(second), FactionMembership.of(second),
                second.getHealth() / second.getMaxHealth())) return true;
        // A squadmate who watched the player kill one of their own may fight
        // back even though both sides belong to the stalker faction. The mark
        // only ever names the actual killer and expires on its own.
        return !(first instanceof ServerPlayer)
                && first.level() != null && !first.level().isClientSide
                && com.raidpack.ai.awareness.StalkerKillRules.isMarkedKiller(first.getPersistentData(),
                        second.getUUID(), first.level().getGameTime());
    }
    @SubscribeEvent public static void target(LivingChangeTargetEvent event) {
        if (event.getEntity().level().isClientSide || event.getNewTarget() == null) return;
        LivingEntity npc = event.getEntity(), target = event.getNewTarget();
        if (sameDungeonGarrison(npc, target)) {
            event.setNewTarget(null);
            return;
        }
        if (npc instanceof AutoGunOperator && managed(npc) && !attacks(npc, target)) event.setNewTarget(null);
        // Prey may defend itself; related mutants must never retaliate against their own kind.
        if (npc instanceof MutantEntity && target instanceof MutantEntity
                && com.raidpack.ai.mutant.MutantCombatRules.related(
                        MutantContent.kind(npc.getType()).id(), MutantContent.kind(target.getType()).id())) event.setNewTarget(null);
    }
    @SubscribeEvent public static void tracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getTarget() instanceof AutoGunOperator npc) || !managed(npc)) return;
        ModNetworking.sendToPlayer(player, new NpcFactionPacket(npc.getUUID(), FactionMembership.of(npc).id()));
    }
    @SubscribeEvent public static void untracking(PlayerEvent.StopTracking event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof AutoGunOperator npc)
            ModNetworking.sendToPlayer(player, new NpcFactionPacket(npc.getUUID(), Faction.NONE.id()));
    }
}
