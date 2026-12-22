package com.raidpack.inventory;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Detached single-slot storage for the Project Y NVG equipment card.
 *
 * <p>Mirrors {@link ProjectYArmorStorage}: never backed by the vanilla head
 * armor slot so night-vision goggles cannot leak into vanilla armor guards,
 * death drops or hotbar logic.</p>
 */
public final class ProjectYNvgStorage implements Container {
    public static final int SLOT = 0;

    private static final String DATA_KEY = "project_y_nvg";
    private static final String ITEM_KEY = "item";
    private static final String ENABLED_KEY = "enabled";

    private final Player player;
    private final boolean persistent;
    private ItemStack nvg = ItemStack.EMPTY;
    private boolean enabled;

    private ProjectYNvgStorage(Player player, boolean persistent) {
        this.player = player;
        this.persistent = persistent;
        if (persistent) {
            load();
        }
    }

    public static ProjectYNvgStorage loadFor(Player player) {
        return new ProjectYNvgStorage(player, true);
    }

    public static ProjectYNvgStorage clientCopy(ItemStack stack, boolean enabled) {
        ProjectYNvgStorage storage = new ProjectYNvgStorage(null, false);
        storage.nvg = sanitize(stack);
        storage.enabled = !storage.nvg.isEmpty() && enabled;
        return storage;
    }

    public static void write(ProjectYNvgStorage storage, FriendlyByteBuf buffer) {
        buffer.writeItem(storage.getNvg());
        buffer.writeBoolean(storage.isActive());
    }

    public static ProjectYNvgStorage read(Player player, FriendlyByteBuf buffer) {
        return clientCopy(buffer.readItem(), buffer.readBoolean());
    }

    public static boolean isNvg(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof NvgItem;
    }

    public static boolean isHeadlamp(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof HeadlampItem;
    }

    public static boolean isHeadDevice(ItemStack stack) {
        return isNvg(stack) || isHeadlamp(stack);
    }

    public static NvgProfile profileOf(ItemStack stack) {
        return isNvg(stack) ? ((NvgItem) stack.getItem()).nvgProfile(stack) : null;
    }

    public static HeadlampProfile headlampProfileOf(ItemStack stack) {
        return isHeadlamp(stack) ? ((HeadlampItem) stack.getItem()).headlampProfile(stack) : null;
    }

    public ItemStack getNvg() {
        return nvg;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isActive() {
        return !nvg.isEmpty() && enabled;
    }

    public void setEnabled(boolean next) {
        boolean resolved = !nvg.isEmpty() && next;
        if (enabled != resolved) {
            enabled = resolved;
            setChanged();
        }
    }

    @Override
    public int getContainerSize() {
        return 1;
    }

    @Override
    public boolean isEmpty() {
        return nvg.isEmpty();
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot == SLOT ? nvg : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (slot != SLOT || amount <= 0 || nvg.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = nvg.split(amount);
        if (nvg.isEmpty()) {
            nvg = ItemStack.EMPTY;
            enabled = false;
        }
        setChanged();
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (slot != SLOT) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = nvg;
        nvg = ItemStack.EMPTY;
        enabled = false;
        setChanged();
        return removed;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot != SLOT) {
            return;
        }
        ItemStack next = sanitize(stack);
        if (next.isEmpty() || !ItemStack.isSameItemSameTags(nvg, next)) {
            enabled = false;
        }
        nvg = next;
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
        nvg = ItemStack.EMPTY;
        enabled = false;
        setChanged();
    }

    private void load() {
        CompoundTag stored = player.getPersistentData().getCompound(DATA_KEY);
        if (stored.contains(ITEM_KEY, Tag.TAG_COMPOUND)) {
            nvg = sanitize(ItemStack.of(stored.getCompound(ITEM_KEY)));
        }
        enabled = !nvg.isEmpty() && stored.getBoolean(ENABLED_KEY);
    }

    private void save() {
        CompoundTag stored = new CompoundTag();
        if (!nvg.isEmpty()) {
            stored.put(ITEM_KEY, nvg.save(new CompoundTag()));
            stored.putBoolean(ENABLED_KEY, enabled);
        }
        player.getPersistentData().put(DATA_KEY, stored);
    }

    private static ItemStack sanitize(ItemStack stack) {
        return isHeadDevice(stack) ? stack.copyWithCount(1) : ItemStack.EMPTY;
    }
}
