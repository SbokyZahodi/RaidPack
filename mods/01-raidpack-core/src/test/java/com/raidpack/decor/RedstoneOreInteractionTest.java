package com.raidpack.decor;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedStoneOreBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Offline checks for disabling redstone ore right-click glow/particles:
 * denies block use on {@code minecraft:redstone_ore} and
 * {@code minecraft:deepslate_redstone_ore} regardless of prior block-use
 * result, leaves other blocks untouched, and keeps the Forge event handler
 * properly subscribed.
 */
public final class RedstoneOreInteractionTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        BuiltInRegistries.bootStrap();

        require(RedstoneOreInteractionEvents.isDisabledRedstoneOre(Blocks.REDSTONE_ORE),
                "redstone ore block must be disabled");
        require(RedstoneOreInteractionEvents.isDisabledRedstoneOre(Blocks.DEEPSLATE_REDSTONE_ORE),
                "deepslate redstone ore block must be disabled");
        require(RedstoneOreInteractionEvents.isDisabledRedstoneOre(Blocks.REDSTONE_ORE.defaultBlockState()),
                "unlit redstone ore state must be disabled");
        require(RedstoneOreInteractionEvents.isDisabledRedstoneOre(
                        Blocks.REDSTONE_ORE.defaultBlockState().setValue(RedStoneOreBlock.LIT, true)),
                "lit redstone ore state must be disabled");
        require(RedstoneOreInteractionEvents.isDisabledRedstoneOre(Blocks.DEEPSLATE_REDSTONE_ORE.defaultBlockState()),
                "deepslate redstone ore state must be disabled");
        require(!RedstoneOreInteractionEvents.isDisabledRedstoneOre((Block) null),
                "null block must not match");
        require(!RedstoneOreInteractionEvents.isDisabledRedstoneOre((BlockState) null),
                "null state must not match");
        require(!RedstoneOreInteractionEvents.isDisabledRedstoneOre(Blocks.REDSTONE_BLOCK),
                "redstone block must not be disabled");
        require(!RedstoneOreInteractionEvents.isDisabledRedstoneOre(Blocks.REDSTONE_LAMP),
                "redstone lamp must not be disabled");
        require(!RedstoneOreInteractionEvents.isDisabledRedstoneOre(Blocks.REDSTONE_TORCH),
                "redstone torch must not be disabled");
        require(!RedstoneOreInteractionEvents.isDisabledRedstoneOre(Blocks.REDSTONE_WIRE),
                "redstone wire must not be disabled");
        require(!RedstoneOreInteractionEvents.isDisabledRedstoneOre(Blocks.COAL_ORE),
                "other ore blocks must not be disabled");
        require(!RedstoneOreInteractionEvents.isDisabledRedstoneOre(Blocks.STONE),
                "ordinary blocks must not be disabled");

        for (Event.Result incoming : Event.Result.values()) {
            require(RedstoneOreInteractionEvents.blockUseResult(
                            Blocks.REDSTONE_ORE.defaultBlockState(), incoming) == Event.Result.DENY,
                    "redstone ore must always deny block use from " + incoming);
            require(RedstoneOreInteractionEvents.blockUseResult(
                            Blocks.DEEPSLATE_REDSTONE_ORE.defaultBlockState(), incoming) == Event.Result.DENY,
                    "deepslate redstone ore must always deny block use from " + incoming);
            require(RedstoneOreInteractionEvents.blockUseResult(
                            Blocks.REDSTONE_BLOCK.defaultBlockState(), incoming) == incoming,
                    "redstone block must preserve block use result " + incoming);
            require(RedstoneOreInteractionEvents.blockUseResult(
                            Blocks.STONE.defaultBlockState(), incoming) == incoming,
                    "ordinary blocks must preserve block use result " + incoming);
        }

        Method handler = RedstoneOreInteractionEvents.class.getMethod(
                "onRightClickBlock", PlayerInteractEvent.RightClickBlock.class);
        SubscribeEvent subscribe = handler.getAnnotation(SubscribeEvent.class);
        require(Modifier.isStatic(handler.getModifiers()) && subscribe != null
                        && subscribe.priority() == EventPriority.HIGH,
                "onRightClickBlock must be a static HIGH-priority SubscribeEvent handler");

        System.out.println("Redstone ore interaction checks passed (no game started).");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
