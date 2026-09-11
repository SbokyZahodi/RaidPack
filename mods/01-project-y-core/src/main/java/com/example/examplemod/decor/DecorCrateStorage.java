package com.example.examplemod.decor;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Persistent loot storage for decorative crates from Zcraft Decorations.
 * Contents are keyed by block position inside the dimension that owns the
 * crate, so crates keep their loot across save/load without adding block
 * entities to the third-party decor blocks. Per-player search history is
 * stored alongside so the search animation only runs on the first look.
 */
public class DecorCrateStorage extends SavedData
{
    public static final String DATA_NAME = "project_y_decor_crates";
    public static final int CRATE_SLOTS = 27;

    private final Map<Long, ItemStackHandler> crates = new HashMap<>();
    private final Map<Long, Set<UUID>> searchedBy = new HashMap<>();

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

    /**
     * Returns {@code true} when this player already searched the crate,
     * otherwise flags it and returns {@code false}.
     */
    public boolean markSearched(BlockPos pos, UUID playerId)
    {
        Set<UUID> players = searchedBy.computeIfAbsent(pos.asLong(), key -> new HashSet<>());
        boolean alreadySearched = players.contains(playerId);
        if (!alreadySearched)
        {
            players.add(playerId);
            setDirty();
        }
        return alreadySearched;
    }

    public void remove(BlockPos pos)
    {
        long key = pos.asLong();
        boolean hadCrate = crates.remove(key) != null;
        boolean hadHistory = searchedBy.remove(key) != null;
        if (hadCrate || hadHistory)
            setDirty();
    }

    /** Есть ли история обыска ящика (его уже открывал хоть один игрок). */
    public boolean hasHistory(BlockPos pos)
    {
        Set<UUID> players = searchedBy.get(pos.asLong());
        return players != null && !players.isEmpty();
    }

    /** Пуст ли ящик (нет записи или все слоты пустые). */
    public boolean isEmptyAt(BlockPos pos)
    {
        ItemStackHandler handler = crates.get(pos.asLong());
        if (handler == null)
            return true;
        for (int slot = 0; slot < handler.getSlots(); slot++)
        {
            if (!handler.getStackInSlot(slot).isEmpty())
                return false;
        }
        return true;
    }

    /** Сбрасывает историю обыска перед перезаполнением на новый рейд. */
    public void clearSearchHistory(BlockPos pos)
    {
        if (searchedBy.remove(pos.asLong()) != null)
            setDirty();
    }

    /** Позиции всех сохранённых ящиков (снимок для перезаполнения рейда). */
    public List<BlockPos> storedPositions()
    {
        List<BlockPos> result = new ArrayList<>(crates.size());
        for (long key : crates.keySet())
            result.add(BlockPos.of(key));
        return result;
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
            long pos = entry.getLong("Pos");
            storage.crates.put(pos, handler);
            ListTag searched = entry.getList("SearchedBy", Tag.TAG_COMPOUND);
            if (!searched.isEmpty())
            {
                Set<UUID> players = new HashSet<>();
                for (int j = 0; j < searched.size(); j++)
                {
                    CompoundTag playerTag = searched.getCompound(j);
                    if (playerTag.hasUUID("Id"))
                        players.add(playerTag.getUUID("Id"));
                }
                storage.searchedBy.put(pos, players);
            }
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
            Set<UUID> players = searchedBy.get(item.getKey());
            if (players != null && !players.isEmpty())
            {
                ListTag searched = new ListTag();
                for (UUID playerId : players)
                {
                    CompoundTag playerTag = new CompoundTag();
                    playerTag.putUUID("Id", playerId);
                    searched.add(playerTag);
                }
                entry.put("SearchedBy", searched);
            }
            entries.add(entry);
        }
        tag.put("Crates", entries);
        return tag;
    }
}
