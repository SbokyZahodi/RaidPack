package com.example.examplemod.decor;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYArmorStorage;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.inventory.ProjectYInventoryLayout;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkHooks;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Makes Zcraft Decorations crates usable as loot storage: right-click opens
 * the Project Y inventory screen in loot container mode, contents persist per
 * block position and drop on the ground when the crate is broken or blown up.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class DecorCrateEvents
{
    private DecorCrateEvents() {}

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event)
    {
        if (event.getHand() != InteractionHand.MAIN_HAND)
            return;
        Level level = event.getLevel();
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel))
            return;
        if (!(event.getEntity() instanceof ServerPlayer player))
            return;

        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        if (!isLootCrate(state.getBlock()))
            return;

        // Ящики из выгруженных на старте рейда чанков догенерируются здесь:
        // только нетронутые пустые ящики внутри raid_boundary вне safe_zone.
        RaidCrateLoot.fillIfNeeded(serverLevel, pos);

        ItemStackHandler contents = DecorCrateStorage.get(serverLevel).getOrCreate(pos);
        boolean alreadySearched = DecorCrateStorage.get(serverLevel)
                .markSearched(pos, player.getUUID());
        Component title = crateTitle(state.getBlock());
        int roubles = ProjectYCurrency.getRoubles(player);
        var layout = ProjectYInventoryLayout.loadFor(player);
        var armor = ProjectYArmorStorage.loadFor(player);
        var weaponLoadout = ProjectYWeaponLoadout.loadFor(player);

        MenuProvider provider = new SimpleMenuProvider(
                (id, inventory, p) -> ProjectYInventoryMenu.serverLoot(
                        id, inventory, roubles, layout, armor, weaponLoadout,
                        new DecorCrateInventory(contents), pos, title, alreadySearched),
                title);
        NetworkHooks.openScreen(player, provider, buffer -> {
            buffer.writeVarInt(roubles);
            ProjectYInventoryLayout.write(layout, buffer);
            ProjectYArmorStorage.write(armor, buffer);
            ProjectYWeaponLoadout.write(weaponLoadout, buffer);
            buffer.writeBoolean(true);
            buffer.writeVarInt(contents.getSlots());
            buffer.writeBlockPos(pos);
            buffer.writeComponent(title);
            buffer.writeBoolean(alreadySearched);
        });
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event)
    {
        Level level = (Level) event.getLevel();
        if (level.isClientSide())
            return;
        if (!isLootCrate(event.getState().getBlock()))
            return;
        dropContents(level, event.getPos());
    }

    @SubscribeEvent
    public static void onExplosionDetonate(ExplosionEvent.Detonate event)
    {
        Level level = event.getLevel();
        if (level.isClientSide())
            return;
        for (BlockPos pos : event.getAffectedBlocks())
        {
            if (isLootCrate(level.getBlockState(pos).getBlock()))
                dropContents(level, pos);
        }
    }

    private static void dropContents(Level level, BlockPos pos)
    {
        if (!(level instanceof ServerLevel serverLevel))
            return;
        DecorCrateStorage storage = DecorCrateStorage.get(serverLevel);
        ItemStackHandler contents = storage.getIfExists(pos);
        if (contents == null)
            return;
        for (int slot = 0; slot < contents.getSlots(); slot++)
        {
            ItemStack stack = contents.getStackInSlot(slot);
            if (!stack.isEmpty())
                Containers.dropItemStack(serverLevel, pos.getX(), pos.getY(), pos.getZ(), stack);
        }
        storage.remove(pos);
    }

    private static boolean isLootCrate(Block block)
    {
        return RaidCrateLoot.isLootCrate(block);
    }

    /** Публичный доступ для скана рейдового лута без дублирования конфига. */
    public static boolean isLootCrateBlock(Block block)
    {
        return RaidCrateLoot.isLootCrate(block);
    }

    /**
     * Decor crate blocks have no translation key, so turn the registry path
     * "yi_lao_xiang_1" into a readable "Yi Lao Xiang 1" for the screen title.
     */
    private static Component crateTitle(Block block)
    {
        ResourceLocation name = ForgeRegistries.BLOCKS.getKey(block);
        String path = name == null ? block.getDescriptionId() : name.getPath();
        StringBuilder title = new StringBuilder(path.length());
        for (String part : path.split("_"))
        {
            if (part.isEmpty())
                continue;
            if (title.length() > 0)
                title.append(' ');
            title.append(Character.toUpperCase(part.charAt(0)))
                    .append(part.substring(1));
        }
        return Component.literal(title.toString());
    }
}
