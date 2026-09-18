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
     * Human-readable loot container name.
     *
     * <p>Zcraft registry paths are pinyin without translations
     * ({@code sfz_yiliaoxiangzi}), so showing them raw gives titles like
     * "Sfz Yiliaoxiangzi". Known crates resolve to our
     * {@code loot.examplemod.crate.<path>} keys (see {@code ru_ru.json} /
     * {@code en_us.json}); custom blocks added via config fall back to the
     * real block name instead of the raw path.</p>
     */
    private static final java.util.Set<String> NAMED_CRATE_PATHS = java.util.Set.of(
            "sfz_baoxiangui", "sfz_baoxianxiang", "sfz_wuqibaoxianxiang",
            "sfz_cangkuxiangzi", "sfz_csdanyaoxiang", "sfz_csfanbuxiang", "sfz_csmuxiang",
            "sfz_mutouxiangzi", "sfz_muxiang", "sfz_wuqimuxiang",
            "sfz_daxinggongjuxiang", "sfz_gongjuxiang",
            "sfz_duidiepeijianxiang", "sfz_duidiewuqimuxiang", "sfz_peijianxiang",
            "sfz_daxingwuqixiang", "sfz_lvsewuqixiang", "sfz_wqx_11",
            "sfz_dengshanbao", "sfz_dengshanbao_2",
            "sfz_heisebeibao", "sfz_heisebeibao_2", "sfz_lvsebeibao",
            "sfz_zhixiang", "sfz_zhixiangdui", "sfz_yiliaoxiangzi",
            "sfz_xlx_1", "sfz_xlx_2", "sfz_xlx_3", "sfz_xlx_4", "sfz_xlx_5",
            "sfz_qiangguizi", "sfz_zm_xiang_zi_1", "sfz_zmxiangzi_2", "sfz_zmxiangzi_3",
            "sfz_zmxiangzi_4", "sfz_zmxiangzi_5", "sfz_zmxiangzi_6", "sfz_zmguizi", "sfz_zmdaguizi",
            "zhi_xiang_1", "zhi_xiang_2", "yi_yao_xiang", "yi_lao_xiang_1",
            "zi_liao_xiang_1", "xing_li_xiang_1", "xin_li_xiang_2",
            "wu_zi_xiang_1", "wu_zi_xiang_2", "wu_zi_xiang_3", "wu_zi_xiang_4", "wu_zi_xiang_5",
            "wu_zi_xiang_6", "wu_zi_xiang_7", "wu_zi_xiang_8", "wu_zi_xiang_9", "wu_zi_xiang_10",
            "wu_zi_xiang_11",
            "wu_liao_he_1", "wu_liao_he_2",
            "yao_xiang_1", "yao_xiang_2", "yao_xiang_3", "yao_xiang_4", "yao_xiang_6");

    private static Component crateTitle(Block block)
    {
        ResourceLocation name = ForgeRegistries.BLOCKS.getKey(block);
        String path = name == null ? "" : name.getPath();
        if (NAMED_CRATE_PATHS.contains(path))
            return Component.translatable("loot.examplemod.crate." + path);
        // Custom config blocks without our key: real block name, never the raw path.
        return block.getName();
    }
}
