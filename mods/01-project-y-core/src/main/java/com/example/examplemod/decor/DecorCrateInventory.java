package com.example.examplemod.decor;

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

    public DecorCrateInventory(ItemStackHandler handler)
    {
        this.handler = handler;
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
        return handler.extractItem(slot, amount, false);
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot)
    {
        ItemStack taken = handler.getStackInSlot(slot);
        handler.setStackInSlot(slot, ItemStack.EMPTY);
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
        // ItemStackHandler already marks the storage dirty in onContentsChanged.
    }

    @Override
    public boolean stillValid(Player player)
    {
        return true;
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
