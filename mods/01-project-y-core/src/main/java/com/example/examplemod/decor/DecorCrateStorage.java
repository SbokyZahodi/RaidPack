package com.example.examplemod.decor;

import com.example.examplemod.inventory.LootGridLayout;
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
 * stored alongside so only a completed search skips the animation next time.
 */
public class DecorCrateStorage extends SavedData
{
    public static final String DATA_NAME = "project_y_decor_crates";
    public static final int CRATE_SLOTS = LootGridLayout.DEFAULT_CAPACITY;

    private final Map<Long, ItemStackHandler> crates = new HashMap<>();
    private final Map<Long, Set<UUID>> searchedBy = new HashMap<>();
    private final Set<Long> resolvedCapacity = new HashSet<>();
    private final Set<Long> playerPlaced = new HashSet<>();

    public static DecorCrateStorage get(ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(
                DecorCrateStorage::load, DecorCrateStorage::new, DATA_NAME);
    }

    public ItemStackHandler getOrCreate(BlockPos pos, int capacity)
    {
        long key = pos.asLong();
        ItemStackHandler handler = crates.computeIfAbsent(key, k -> createHandler(capacity));
        if (resolvedCapacity.add(key) && handler.getSlots() != capacity
                && resolvedSize(handler.getSlots(), capacity, isEmptyAt(pos)) == capacity) {
            CompoundTag items = handler.serializeNBT();
            items.putInt("Size", capacity);
            handler.deserializeNBT(items);
            setDirty();
        }
        return handler;
    }

    static int resolvedSize(int oldSize, int targetSize, boolean empty) {
        return oldSize < targetSize || empty ? targetSize : oldSize;
    }

    public ItemStackHandler getIfExists(BlockPos pos)
    {
        return crates.get(pos.asLong());
    }

    /**
     * Reads completion history without marking a newly opened crate.
     */
    public boolean isSearched(BlockPos pos, UUID playerId)
    {
        Set<UUID> players = searchedBy.get(pos.asLong());
        return players != null && players.contains(playerId);
    }

    /** Opening prevents loot regeneration, but does not complete anyone's search. */
    public void markOpened(BlockPos pos)
    {
        if (!searchedBy.containsKey(pos.asLong())) {
            searchedBy.put(pos.asLong(), new HashSet<>());
            setDirty();
        }
    }

    /** Records a fully completed search. */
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
        resolvedCapacity.remove(key);
        boolean hadHistory = searchedBy.remove(key) != null;
        boolean hadPlacement = playerPlaced.remove(key);
        if (hadCrate || hadHistory || hadPlacement)
            setDirty();
    }

    /** Помечает мебель, поставленную игроком: без обыска, как личное хранилище. */
    public void markPlayerPlaced(BlockPos pos)
    {
        if (playerPlaced.add(pos.asLong()))
            setDirty();
    }

    /** Поставлена ли мебель игроком (а не размещена картой). */
    public boolean isPlayerPlaced(BlockPos pos)
    {
        return playerPlaced.contains(pos.asLong());
    }

    /** Ящик уже открывали; даже прерванный обыск не должен перебрасывать добычу. */
    public boolean hasHistory(BlockPos pos)
    {
        return searchedBy.containsKey(pos.asLong());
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
        return createHandler(CRATE_SLOTS);
    }

    private ItemStackHandler createHandler(int capacity)
    {
        return new ItemStackHandler(capacity)
        {
            @Override
            protected void onContentsChanged(int slot)
            {
                setDirty();
            }
        };
    }

    /** Normalizes invalid saved sizes without changing item indices or payloads. */
    static CompoundTag migrateItems(CompoundTag original) {
        CompoundTag items = original.copy();
        int size = items.contains("Size", Tag.TAG_ANY_NUMERIC) ? items.getInt("Size") : 0;
        if (size <= 0) size = CRATE_SLOTS;
        ListTag entries = items.getList("Items", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            if (!entry.contains("Slot", Tag.TAG_INT)) continue;
            int slot = entry.getInt("Slot");
            if (slot >= 0 && slot < LootGridLayout.MAX_CAPACITY) size = Math.max(size, slot + 1);
        }
        items.putInt("Size", size);
        return items;
    }

    public static DecorCrateStorage load(CompoundTag tag)
    {
        DecorCrateStorage storage = new DecorCrateStorage();
        ListTag entries = tag.getList("Crates", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++)
        {
            CompoundTag entry = entries.getCompound(i);
            ItemStackHandler handler = storage.createHandler();
            CompoundTag originalItems = entry.getCompound("Items");
            CompoundTag items = migrateItems(originalItems);
            // Keep the saved size and indices until the crate type is resolved.
            if (items.getInt("Size") != originalItems.getInt("Size")) {
                storage.setDirty();
            }
            handler.deserializeNBT(items);
            long pos = entry.getLong("Pos");
            storage.crates.put(pos, handler);
            if (entry.getBoolean("Opened")) storage.searchedBy.put(pos, new HashSet<>());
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
        long[] placed = tag.getLongArray("PlayerPlaced");
        for (long pos : placed)
            storage.playerPlaced.add(pos);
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
            entry.putBoolean("Opened", searchedBy.containsKey(item.getKey()));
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
        tag.putLongArray("PlayerPlaced", playerPlaced.stream().mapToLong(Long::longValue).toArray());
        return tag;
    }
}
