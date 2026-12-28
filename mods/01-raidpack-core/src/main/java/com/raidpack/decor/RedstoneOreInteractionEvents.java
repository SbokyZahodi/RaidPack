package com.raidpack.decor;

import com.raidpack.ExampleMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RedStoneOreBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Disables right-click interaction with redstone ore blocks so they act as
 * inert decorative metal panels without glowing or emitting redstone dust
 * particles when right-clicked.
 *
 * <p>Denies only block use ({@link Event.Result#DENY}) instead of cancelling
 * the whole event so held items (weapons, consumables, placing blocks against
 * its face) behave the same as against any ordinary solid block.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class RedstoneOreInteractionEvents {
    private RedstoneOreInteractionEvents() {
    }

    static boolean isDisabledRedstoneOre(BlockState state) {
        return state != null && isDisabledRedstoneOre(state.getBlock());
    }

    static boolean isDisabledRedstoneOre(Block block) {
        return block instanceof RedStoneOreBlock;
    }

    static Event.Result blockUseResult(BlockState state, Event.Result currentResult) {
        return isDisabledRedstoneOre(state) ? Event.Result.DENY : currentResult;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        if (!level.isLoaded(pos)) {
            return;
        }
        Event.Result next = blockUseResult(level.getBlockState(pos), event.getUseBlock());
        if (next != event.getUseBlock()) {
            event.setUseBlock(next);
        }
    }
}
