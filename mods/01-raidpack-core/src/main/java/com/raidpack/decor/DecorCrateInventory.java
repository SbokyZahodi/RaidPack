package com.raidpack.decor;

import com.raidpack.content.discovery.DiscoveryStashLoot;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;

/**
 * {@link Container} view over the crate's {@link ItemStackHandler} so the
 * vanilla chest menu can be reused for the decorative crates.
 */
public class DecorCrateInventory implements Container
{
    private final ItemStackHandler handler;
    private final Runnable markDirty;
    private final java.util.function.BooleanSupplier valid;
    private final CrateFilter filter;

    public DecorCrateInventory(ItemStackHandler handler, Runnable markDirty)
    {
        this(handler, markDirty, () -> true, CrateFilter.NONE);
    }

    public DecorCrateInventory(ItemStackHandler handler, Runnable markDirty, java.util.function.BooleanSupplier valid)
    {
        this(handler, markDirty, valid, CrateFilter.NONE);
    }

    public DecorCrateInventory(ItemStackHandler handler, Runnable markDirty,
                               java.util.function.BooleanSupplier valid, CrateFilter filter)
    {
        this.handler = handler;
        this.markDirty = markDirty;
        this.valid = valid;
        this.filter = filter == null ? CrateFilter.NONE : filter;
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack)
    {
        return filter.allows(stack);
    }

    @Override
    public int getContainerSize()
    {
        return handler.getSlots();
    }

    @Override
    public boolean isEmpty()
    {
        for (int i = 0; i < handler.getSlots(); i++)
        {
            if (!handler.getStackInSlot(i).isEmpty())
                return false;
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot)
    {
        return handler.getStackInSlot(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount)
    {
        ItemStack taken = handler.extractItem(slot, amount, false);
        DiscoveryStashLoot.clearBonusTag(taken);
        return taken;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot)
    {
        ItemStack taken = handler.getStackInSlot(slot);
        handler.setStackInSlot(slot, ItemStack.EMPTY);
        DiscoveryStashLoot.clearBonusTag(taken);
        return taken;
    }

    @Override
    public void setItem(int slot, ItemStack stack)
    {
        handler.setStackInSlot(slot, stack);
    }

    @Override
    public void setChanged()
    {
        // Menu transfers can grow/shrink the existing ItemStack in place;
        // those mutations never call ItemStackHandler.onContentsChanged.
        markDirty.run();
    }

    @Override
    public boolean stillValid(Player player)
    {
        return valid.getAsBoolean();
    }

    @Override
    public void clearContent()
    {
        for (int i = 0; i < handler.getSlots(); i++)
        {
            handler.setStackInSlot(i, ItemStack.EMPTY);
        }
    }
}
