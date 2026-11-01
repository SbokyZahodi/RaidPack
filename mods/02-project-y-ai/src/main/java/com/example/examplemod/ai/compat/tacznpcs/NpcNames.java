package com.example.examplemod.ai.compat.tacznpcs;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.NpcSupplies;
import com.example.examplemod.ai.SquadRank;
import com.example.examplemod.simulation.api.Faction;
import com.example.examplemod.simulation.api.FactionMembership;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class NpcNames {
    /** NBT key carrying the rolled {@link SquadRank} of a simulation NPC. */
    public static final String RANK_KEY = "project_y_rank";
    private NpcNames() {}

    @SubscribeEvent
    public static void join(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof AutoGunOperator npc)) return;
        Component name = npc.getCustomName();
        if (name != null) {
            // Lossless recovery of names saved before the UTF-8 template reader fix.
            String repaired = NpcNameEncoding.repair(name.getString());
            if (!repaired.equals(name.getString())) {
                npc.setCustomName(Component.literal(repaired).withStyle(name.getStyle()));
                name = npc.getCustomName();
            }
        }
        // Identity is rank + faction, nothing else: loadout templates carry no
        // display names any more. Sim raiders show "Бандит (Ветеран рейда)"
        // where the faction wording and the rank both come from their own
        // saved state, never from a reroll at template load.
        Faction faction = FactionMembership.of(npc);
        if (!npc.getTags().contains(TaczSimulationAdapter.TAG) || faction == Faction.NONE) return;
        String title = faction.memberTitle() + " (" + rank(npc).title() + ")";
        if (!title.equals(npc.getCustomName() == null ? "" : npc.getCustomName().getString())) {
            npc.setCustomName(Component.literal(title));
            npc.setCustomNameVisible(false);
        }
    }

    /** Shared rank lookup for labels and rewards, including quest/legacy supplies. */
    public static SquadRank rank(AutoGunOperator npc) {
        CompoundTag data = npc.getPersistentData();
        // First choice: the rank persisted at spawn by the staging adapter.
        SquadRank rank = SquadRank.parse(data.getString(RANK_KEY));
        if (rank != null) return rank;
        // Fallback for staged entities from older saves: the supplies payload
        // remembers the resolved loadout template, whose id encodes the rank.
        CompoundTag state = data.getCompound(NpcSupplies.KEY);
        return state.isEmpty() ? SquadRank.NOVICE : SquadRank.forTemplate(state.getString("Template"));
    }
}
