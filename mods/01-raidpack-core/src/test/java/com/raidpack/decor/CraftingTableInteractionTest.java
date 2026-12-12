package com.raidpack.decor;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Offline checks for disabling vanilla crafting table right-click interaction:
 * denies block use on {@code minecraft:crafting_table} regardless of prior
 * block-use result, leaves other blocks untouched, and keeps the Forge event
 * handler properly subscribed.
 */
public final class CraftingTableInteractionTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        BuiltInRegistries.bootStrap();

        require(CraftingTableInteractionEvents.isDisabledCraftingTable(Blocks.CRAFTING_TABLE),
                "vanilla crafting table block must be disabled");
        require(CraftingTableInteractionEvents.isDisabledCraftingTable(Blocks.CRAFTING_TABLE.defaultBlockState()),
                "vanilla crafting table state must be disabled");
        require(!CraftingTableInteractionEvents.isDisabledCraftingTable((Block) null),
                "null block must not match");
        require(!CraftingTableInteractionEvents.isDisabledCraftingTable((BlockState) null),
                "null state must not match");
        require(!CraftingTableInteractionEvents.isDisabledCraftingTable(Blocks.SMITHING_TABLE),
                "smithing table subclass must not be disabled");
        require(!CraftingTableInteractionEvents.isDisabledCraftingTable(Blocks.FLETCHING_TABLE),
                "fletching table subclass must not be disabled");
        require(!CraftingTableInteractionEvents.isDisabledCraftingTable(Blocks.FURNACE),
                "furnace must not be disabled");
        require(!CraftingTableInteractionEvents.isDisabledCraftingTable(Blocks.OAK_PLANKS),
                "ordinary blocks must not be disabled");

        for (Event.Result incoming : Event.Result.values()) {
            require(CraftingTableInteractionEvents.blockUseResult(
                            Blocks.CRAFTING_TABLE.defaultBlockState(), incoming) == Event.Result.DENY,
                    "crafting table must always deny block use from " + incoming);
            require(CraftingTableInteractionEvents.blockUseResult(
                            Blocks.OAK_PLANKS.defaultBlockState(), incoming) == incoming,
                    "ordinary blocks must preserve block use result " + incoming);
            require(CraftingTableInteractionEvents.blockUseResult(
                            Blocks.SMITHING_TABLE.defaultBlockState(), incoming) == incoming,
                    "smithing table must preserve block use result " + incoming);
        }

        Method handler = CraftingTableInteractionEvents.class.getMethod(
                "onRightClickBlock", PlayerInteractEvent.RightClickBlock.class);
        SubscribeEvent subscribe = handler.getAnnotation(SubscribeEvent.class);
        require(Modifier.isStatic(handler.getModifiers()) && subscribe != null
                        && subscribe.priority() == EventPriority.HIGH,
                "onRightClickBlock must be a static HIGH-priority SubscribeEvent handler");

        System.out.println("Crafting table interaction checks passed (no game started).");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
