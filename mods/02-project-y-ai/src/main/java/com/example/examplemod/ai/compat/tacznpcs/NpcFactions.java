package com.example.examplemod.ai.compat.tacznpcs;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.corpse.CorpseEntity;
import com.example.examplemod.ai.mutant.MutantEntity;
import com.example.examplemod.ai.mutant.MutantContent;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.NpcFactionPacket;
import com.example.examplemod.simulation.api.*;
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
    public static boolean attacks(LivingEntity first, LivingEntity second) {
        if (first == second || second instanceof CorpseEntity || !second.isAlive()) return false;
        if (second instanceof AutoGunOperator && !managed(second)) return false;
        if (!(second instanceof MutantEntity) && FactionMembership.of(second) == Faction.NONE) return false;
        return EncounterRules.attacks(kind(first), FactionMembership.of(first), kind(second), FactionMembership.of(second),
                second.getHealth() / second.getMaxHealth());
    }
    @SubscribeEvent public static void target(LivingChangeTargetEvent event) {
        if (event.getEntity().level().isClientSide || event.getNewTarget() == null) return;
        LivingEntity npc = event.getEntity(), target = event.getNewTarget();
        if (npc instanceof AutoGunOperator && managed(npc) && !attacks(npc, target)) event.setNewTarget(null);
        // Prey may defend itself; related mutants must never retaliate against their own kind.
        if (npc instanceof MutantEntity && target instanceof MutantEntity
                && com.example.examplemod.ai.mutant.MutantCombatRules.related(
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
