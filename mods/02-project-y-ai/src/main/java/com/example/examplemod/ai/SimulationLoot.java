package com.example.examplemod.ai;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.example.examplemod.ai.mutant.MutantEntity;
import com.example.examplemod.extraction.AgropromRaid;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Keeps Project Y loot separate from Ragdollified's presentation-only body.
 * Equipped gear never drops; the generated backpack contains only the
 * project loot-table roll.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SimulationLoot {
    private SimulationLoot() {
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Mob member)
                || member instanceof MutantEntity
                || !member.getTags().contains(TaczSimulationAdapter.TAG)
                || !(member.level() instanceof ServerLevel level)) return;

        LootBackpackEntity backpack = ExampleMod.LOOT_BACKPACK.get().create(level);
        if (backpack == null) return;
        backpack.setPos(member.getX(), member.getY() + 0.1D, member.getZ());
        backpack.setCustomName(Component.literal("РЮКЗАК // ЗОНА"));
        backpack.setRaidId(AgropromRaid.RAID_ID);
        NpcLootTable.fill(backpack, member, level);
        level.addFreshEntity(backpack);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Mob member)
                || member instanceof MutantEntity
                || (!member.getTags().contains(TaczSimulationAdapter.TAG)
                && !RaidSquadDirector.usesBackpackLoot(member))) return;
        event.getDrops().clear();
        event.setCanceled(true);
    }
}
