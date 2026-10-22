package com.example.examplemod.inventory;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.ItemStack;

/**
 * Detached single-slot armor storage for the Project Y equipment card.
 * Unlike the previous implementation, this container is NOT backed by the
 * vanilla player inventory: the chest slot (36-39) stays empty and the armor
 * cannot leak into vanilla shift-click, death drops or hotbar logic.
 * Knockback is re-applied via attribute modifiers by ProjectYArmorSync;
 * damage protection lives in ArmorProtectionEvents.
 */
public final class ProjectYArmorStorage implements Container {
    public static final int SLOT = 0;

    private static final String DATA_KEY = "project_y_armor";
    private static final String ITEM_KEY = "item";

    private final Player player;
    private final boolean persistent;
    private ItemStack armor = ItemStack.EMPTY;

    private ProjectYArmorStorage(Player player, boolean persistent) {
        this.player = player;
        this.persistent = persistent;
        if (persistent) {
            load();
        }
    }

    public static ProjectYArmorStorage loadFor(Player player) {
        return new ProjectYArmorStorage(player, true);
    }

    public static ProjectYArmorStorage clientCopy(ItemStack stack) {
        ProjectYArmorStorage storage = new ProjectYArmorStorage(null, false);
        storage.armor = sanitize(stack);
        return storage;
    }

    public static void write(ProjectYArmorStorage storage, FriendlyByteBuf buffer) {
        buffer.writeItem(storage.getArmor());
    }

    public static ProjectYArmorStorage read(Player player, FriendlyByteBuf buffer) {
        return clientCopy(buffer.readItem());
    }

    public static boolean isChestArmor(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        Equipable equipable = Equipable.get(stack);
        return equipable != null && equipable.getEquipmentSlot() == EquipmentSlot.CHEST;
    }

    public ItemStack getArmor() {
        return armor;
    }

    @Override
    public int getContainerSize() {
        return 1;
    }

    @Override
    public boolean isEmpty() {
        return armor.isEmpty();
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot == SLOT ? armor : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (slot != SLOT || amount <= 0 || armor.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = armor.split(amount);
        if (armor.isEmpty()) {
            armor = ItemStack.EMPTY;
        }
        setChanged();
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (slot != SLOT) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = armor;
        armor = ItemStack.EMPTY;
        setChanged();
        return removed;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot != SLOT) {
            return;
        }
        armor = sanitize(stack);
        setChanged();
    }

    @Override
    public void setChanged() {
        if (persistent && player != null && !player.level().isClientSide) {
            save();
        }
    }

    @Override
    public boolean stillValid(Player other) {
        return player == null || player == other;
    }

    @Override
    public void clearContent() {
        armor = ItemStack.EMPTY;
        setChanged();
    }

    private void load() {
        CompoundTag stored = player.getPersistentData().getCompound(DATA_KEY);
        if (stored.contains(ITEM_KEY, Tag.TAG_COMPOUND)) {
            armor = sanitize(ItemStack.of(stored.getCompound(ITEM_KEY)));
        }
    }

    private void save() {
        CompoundTag stored = new CompoundTag();
        if (!armor.isEmpty()) {
            stored.put(ITEM_KEY, armor.save(new CompoundTag()));
        }
        player.getPersistentData().put(DATA_KEY, stored);
    }

    private static ItemStack sanitize(ItemStack stack) {
        return isChestArmor(stack) ? stack.copy() : ItemStack.EMPTY;
    }
}
