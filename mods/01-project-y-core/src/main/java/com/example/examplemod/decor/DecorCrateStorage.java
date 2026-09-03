package com.example.examplemod.decor;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.items.ItemStackHandler;

import java.util.HashMap;
import java.util.Map;

/**
 * Persistent loot storage for decorative crates from Zcraft Decorations.
 * Contents are keyed by block position inside the dimension that owns the
 * crate, so crates keep their loot across save/load without adding block
 * entities to the third-party decor blocks.
 */
public class DecorCrateStorage extends SavedData
{
    public static final String DATA_NAME = "project_y_decor_crates";
    public static final int CRATE_SLOTS = 27;

    private final Map<Long, ItemStackHandler> crates = new HashMap<>();

    public static DecorCrateStorage get(ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(
                DecorCrateStorage::load, DecorCrateStorage::new, DATA_NAME);
    }

    public ItemStackHandler getOrCreate(BlockPos pos)
    {
        return crates.computeIfAbsent(pos.asLong(), key -> createHandler());
    }

    public ItemStackHandler getIfExists(BlockPos pos)
    {
        return crates.get(pos.asLong());
    }

    public void remove(BlockPos pos)
    {
        if (crates.remove(pos.asLong()) != null)
            setDirty();
    }

    private ItemStackHandler createHandler()
    {
        return new ItemStackHandler(CRATE_SLOTS)
        {
            @Override
            protected void onContentsChanged(int slot)
            {
                setDirty();
            }
        };
    }

    public static DecorCrateStorage load(CompoundTag tag)
    {
        DecorCrateStorage storage = new DecorCrateStorage();
        ListTag entries = tag.getList("Crates", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++)
        {
            CompoundTag entry = entries.getCompound(i);
            ItemStackHandler handler = storage.createHandler();
            handler.deserializeNBT(entry.getCompound("Items"));
            storage.crates.put(entry.getLong("Pos"), handler);
        }
        return storage;
    }

    @Override
    public CompoundTag save(CompoundTag tag)
    {
        ListTag entries = new ListTag();
        for (Map.Entry<Long, ItemStackHandler> item : crates.entrySet())
        {
            CompoundTag entry = new CompoundTag();
            entry.putLong("Pos", item.getKey());
            entry.put("Items", item.getValue().serializeNBT());
            entries.add(entry);
        }
        tag.put("Crates", entries);
        return tag;
    }
}
