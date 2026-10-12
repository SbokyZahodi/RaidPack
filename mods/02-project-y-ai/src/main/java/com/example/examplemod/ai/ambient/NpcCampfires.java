package com.example.examplemod.ai.ambient;

import com.example.examplemod.ExampleMod;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Persistent ownership lets loaded chunks clean up camps whose raid/NPC was discarded after a restart. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class NpcCampfires extends SavedData {
    private record Owner(UUID npc, long until) {}
    private final Map<BlockPos, Owner> fires = new HashMap<>();

    private static NpcCampfires get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(NpcCampfires::load, NpcCampfires::new, "project_y_npc_campfires");
    }
    private static NpcCampfires load(CompoundTag tag) {
        NpcCampfires data = new NpcCampfires();
        ListTag entries = tag.getList("Fires", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            if (entry.hasUUID("Owner")) data.fires.put(BlockPos.of(entry.getLong("Position")),
                    new Owner(entry.getUUID("Owner"), entry.getLong("Until")));
        }
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag) {
        ListTag entries = new ListTag();
        fires.forEach((pos, owner) -> {
            CompoundTag entry = new CompoundTag();
            entry.putLong("Position", pos.asLong()); entry.putUUID("Owner", owner.npc);
            entry.putLong("Until", owner.until); entries.add(entry);
        });
        tag.put("Fires", entries); return tag;
    }

    public static void own(ServerLevel level, BlockPos pos, Mob npc) {
        NpcCampfires data = get(level);
        data.fires.put(pos.immutable(), new Owner(npc.getUUID(), level.getGameTime() + 1200));
        data.setDirty();
    }
    public static void forget(ServerLevel level, BlockPos pos) {
        NpcCampfires data = get(level);
        if (data.fires.remove(pos) != null) data.setDirty();
    }

    private void tick(ServerLevel level) {
        Iterator<Map.Entry<BlockPos, Owner>> iterator = fires.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            BlockPos pos = entry.getKey();
            if (!level.hasChunkAt(pos)) continue; // Cleanup must never generate/load terrain.
            var entity = level.getEntity(entry.getValue().npc);
            boolean active = entity instanceof Mob mob && mob.isAlive() && NpcAmbientGoal.busy(mob)
                    && level.getGameTime() < entry.getValue().until;
            if (active && level.getBlockState(pos).is(Blocks.CAMPFIRE)) continue;
            if (level.getBlockState(pos).is(Blocks.CAMPFIRE)) level.removeBlock(pos, false);
            iterator.remove(); setDirty();
        }
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (ServerLevel level : event.getServer().getAllLevels())
            if (level.getGameTime() % 20 == 0) get(level).tick(level);
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void broken(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        NpcCampfires data = get(level);
        Owner owner = data.fires.remove(event.getPos());
        if (owner == null) return;
        data.setDirty();
        // A subsequent player-built campfire at this position is no longer owned by the NPC.
        if (level.getEntity(owner.npc) instanceof Mob mob) NpcAmbientGoal.forgetFire(mob, event.getPos());
    }
}
