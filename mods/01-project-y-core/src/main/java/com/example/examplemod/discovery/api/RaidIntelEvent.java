package com.example.examplemod.discovery.api;

import com.example.examplemod.ExampleMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.items.ItemStackHandler;
import java.util.UUID;

/** Small domain boundary: loot producers and inventory UI do not own raid discoveries. */
public abstract class RaidIntelEvent extends Event {
    public static final class LootGenerated extends RaidIntelEvent {
        public final ServerLevel level;
        public final ItemStack stack;
        public final BlockPos npcOrigin;
        public final UUID npcId;

        private LootGenerated(ServerLevel level, ItemStack stack, BlockPos npcOrigin, UUID npcId) {
            this.level = level;
            this.stack = stack;
            this.npcOrigin = npcOrigin;
            this.npcId = npcId;
        }
    }

    public static final class ReadRequested extends RaidIntelEvent {
        public final ServerPlayer player;
        public final ItemStack stack;

        public ReadRequested(ServerPlayer player, ItemStack stack) {
            this.player = player;
            this.stack = stack;
        }
    }

    public static ItemStack createPda(ServerLevel level) {
        ItemStack stack = new ItemStack(ExampleMod.LOOT_PDA.get());
        annotate(level, stack);
        return stack;
    }

    public static void annotate(ServerLevel level, ItemStack stack) {
        if (stack.is(ExampleMod.LOOT_PDA.get())) {
            MinecraftForge.EVENT_BUS.post(new LootGenerated(level, stack, null, null));
        }
    }

    /** NPC supplies are annotated only when they become a corpse's finite loot. */
    public static void annotateNpc(ServerLevel level, ItemStack stack, BlockPos origin, UUID npcId) {
        if (stack.is(ExampleMod.LOOT_PDA.get())) {
            MinecraftForge.EVENT_BUS.post(new LootGenerated(level, stack, origin.immutable(), npcId));
        }
    }

    /** Called only after fresh loot rolls, never on player-owned inventories. */
    public static void annotateContents(ServerLevel level, ItemStackHandler contents) {
        if (contents == null) return;
        for (int slot = 0; slot < contents.getSlots(); slot++) {
            ItemStack stack = contents.getStackInSlot(slot);
            if (stack.is(ExampleMod.LOOT_PDA.get())) {
                annotate(level, stack);
                contents.setStackInSlot(slot, stack);
            }
        }
    }
}
