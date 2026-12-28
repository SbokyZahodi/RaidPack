package com.raidpack.decor;

import com.raidpack.ExampleMod;
import com.raidpack.content.discovery.DiscoveryStashLoot;
import com.raidpack.inventory.LootContainerKind;
import com.raidpack.inventory.ProjectYArmorStorage;
import com.raidpack.inventory.ProjectYCurrency;
import com.raidpack.inventory.ProjectYInventoryLayout;
import com.raidpack.inventory.ProjectYInventoryMenu;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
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
import net.minecraft.world.level.block.entity.BlockEntity;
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
    private static final ThreadLocal<BlockPos> PICKUP_PERMISSION = new ThreadLocal<>();
    private DecorCrateEvents() {}

    /**
     * Технический блок ZCraft, который расставляется вокруг якоря крупных
     * моделей (холодильник, шкафы, большие ящики) как невидимая часть их
     * коллизии. Не глобальный класс: резолв идёт через общий NBT block entity,
     * поэтому ZCraft остаётся опциональным.
     */
    private static final ResourceLocation COLLISION_PROXY_ID =
            new ResourceLocation("zcraft_decorations", "collision_proxy");

    /**
     * NBT-ключи BlockEntity {@code collision_proxy}: имя якоря и его позиция.
     * Это реальные ключи сериализации ZCraft ({@code saveAdditional}):
     * {@code BlockName} (bare path), {@code Origin} (TAG_LONG от
     * {@link BlockPos#asLong}) и byte {@code Facing}.
     */
    static final String PROXY_BLOCK_NAME_KEY = "BlockName";
    static final String PROXY_ORIGIN_KEY = "Origin";

    /**
     * Чистая проверка якоря прокси: сегмент принадлежит композиции ZCraft
     * только когда заявленное имя {@code blockName} совпадает с реальным
     * блоком на позиции {@code origin} (полный id или bare path) и этот
     * блок — кликабельный контейнер. Прокси-ячейки, чей якорь пуст или
     * заменён другим блоком, не должны открывать случайный контейнер.
     */
    static boolean proxyAnchorsCrate(String claimedName, boolean originIsLootCrate, String originBlockId)
    {
        if (!originIsLootCrate || originBlockId == null || originBlockId.isEmpty())
            return false;
        if (claimedName == null || claimedName.isEmpty())
            return false;
        int colon = originBlockId.indexOf(':');
        String path = colon < 0 ? originBlockId : originBlockId.substring(colon + 1);
        return originBlockId.equals(claimedName) || path.equals(claimedName);
    }

    /** Описатель якоря внутри {@code collision_proxy}: имя якоря и его позиция. */
    record ProxyClaim(String blockName, long packedOrigin) {}

    /**
     * Чистый разбор NBT block entity прокси: полный дескриптор якоря или
     * null, когда значений нет или они другого типа. Чистая функция для
     * офлайн-теста; сетевые/уровневые проверки делает storageAnchor.
     */
    static ProxyClaim proxyClaim(CompoundTag nbt)
    {
        if (!nbt.contains(PROXY_BLOCK_NAME_KEY, Tag.TAG_STRING))
            return null;
        String claimed = nbt.getString(PROXY_BLOCK_NAME_KEY);
        if (claimed.isEmpty() || !nbt.contains(PROXY_ORIGIN_KEY, Tag.TAG_LONG))
            return null;
        return new ProxyClaim(claimed, nbt.getLong(PROXY_ORIGIN_KEY));
    }

    /**
     * Позиция контейнера, которую открывает клик по этому блоку.
     *
     * <p>Обычные ящики возвращают исходную позицию. Составной ZCraft-объект
     * состоит из якорного блока и невидимых сегментов {@code collision_proxy};
     * клик по сегменту резолвится в якорь через NBT block entity прокси
     * ({@code "BlockName"} + {@code "Origin"}), чтобы весь объект открывал
     * одно и то же хранилище. Прокси без корректного якоря возвращает null —
     * такой клик не открывает ничего, как и раньше.</p>
     */
    private static BlockPos storageAnchor(ServerLevel level, BlockPos pos, BlockState state)
    {
        if (isLootCrate(state.getBlock()))
            return pos;
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        if (id == null || !COLLISION_PROXY_ID.equals(id))
            return null;
        BlockEntity proxy = level.getBlockEntity(pos);
        if (proxy == null)
            return null;
        ProxyClaim claim = proxyClaim(proxy.saveWithoutMetadata());        if (claim == null)
            return null;
        BlockPos origin = BlockPos.of(claim.packedOrigin());
        if (origin.equals(pos) || !level.isLoaded(origin))
            return null;
        BlockState anchor = level.getBlockState(origin);
        ResourceLocation anchorId = ForgeRegistries.BLOCKS.getKey(anchor.getBlock());
        String anchorName = anchorId == null ? "" : anchorId.toString();
        return proxyAnchorsCrate(claim.blockName(), isLootCrate(anchor.getBlock()), anchorName) ? origin : null;
    }

    /** Post ordinary protection hooks without spilling loot during a pickup permission query. */
    public static boolean permitsPickup(ServerPlayer player, BlockPos pos) {
        PICKUP_PERMISSION.set(pos);
        try {
            return !net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(
                    player.serverLevel(), pos, player.serverLevel().getBlockState(pos), player));
        } finally {
            PICKUP_PERMISSION.remove();
        }
    }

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

        BlockPos clickedPos = event.getPos();
        BlockState clickedState = level.getBlockState(clickedPos);
        // Клик по любому сегменту составного ZCraft-объекта открывает хранилище его якоря.
        BlockPos pos = storageAnchor(serverLevel, clickedPos, clickedState);
        if (pos == null)
            return;
        BlockState state = serverLevel.getBlockState(pos);

        DecorCrateStorage storage = DecorCrateStorage.get(serverLevel);
        boolean playerPlaced = storage.isPlayerPlaced(pos);

        // Ящики из выгруженных на старте рейда чанков догенерируются здесь:
        // только нетронутые пустые ящики внутри raid_boundary вне safe_zone.
        if (!playerPlaced && !com.raidpack.extraction.granit.GranitDungeonLayout.isInsideDungeon(pos))
            RaidCrateLoot.fillIfNeeded(serverLevel, pos);

        ItemStackHandler contents = storage.getOrCreate(pos, CrateCapacity.forBlock(state.getBlock()));
        if ((playerPlaced || (!RaidCrateLoot.isRaidLootPos(serverLevel, pos)
                && !com.raidpack.extraction.granit.GranitDungeonLayout.isInsideDungeon(pos)))
                && sanitizeStoredCrateTags(contents)) {
            storage.setDirty();
        }
        boolean alreadySearched = playerPlaced || storage.isSearched(pos, player.getUUID());
        storage.markOpened(pos);
        CrateFilter filter = CrateFilter.forBlock(state.getBlock());
        Component title = crateTitle(state.getBlock(), filter);
        int roubles = ProjectYCurrency.getRoubles(player);
        var layout = ProjectYInventoryLayout.loadFor(player);
        var armor = ProjectYArmorStorage.loadFor(player);
        var nvg = com.raidpack.inventory.ProjectYNvgStorage.loadFor(player);
        var weaponLoadout = ProjectYWeaponLoadout.loadFor(player);

        MenuProvider provider = new SimpleMenuProvider(
                (id, inventory, p) -> ProjectYInventoryMenu.serverLoot(
                        id, inventory, roubles, layout, armor, weaponLoadout,
                        new DecorCrateInventory(contents, storage::setDirty,
                                () -> level.getBlockState(pos).is(state.getBlock()) && storage.getIfExists(pos) == contents,
                                filter),
                        pos, title, alreadySearched).whenLootSearchCompleted(
                                () -> storage.markSearched(pos, player.getUUID())),
                title);
        NetworkHooks.openScreen(player, provider, buffer -> {
            buffer.writeVarInt(roubles);
            ProjectYInventoryLayout.write(layout, buffer);
            ProjectYArmorStorage.write(armor, buffer);
            com.raidpack.inventory.ProjectYNvgStorage.write(nvg, buffer);
            ProjectYWeaponLoadout.write(weaponLoadout, buffer);
            buffer.writeBoolean(true);
            buffer.writeVarInt(contents.getSlots());
            buffer.writeBlockPos(pos);
            buffer.writeComponent(title);
            ProjectYInventoryMenu.writeLootData(buffer, alreadySearched, false, null,
                    RaidCrateLoot.isVaultSafe(state.getBlock()) || filter == CrateFilter.SAFE
                            ? LootContainerKind.SAFE : LootContainerKind.CRATE,
                    filter);
        });
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    @SubscribeEvent
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event)
    {
        if (event.getLevel().isClientSide())
            return;
        if (!(event.getLevel() instanceof ServerLevel serverLevel))
            return;
        if (!(event.getEntity() instanceof net.minecraft.world.entity.player.Player))
            return;
        if (!isLootCrate(event.getPlacedBlock().getBlock()))
            return;
        DecorCrateStorage.get(serverLevel).markPlayerPlaced(event.getPos());
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event)
    {
        if (event.getPos().equals(PICKUP_PERMISSION.get())) return;
        Level level = (Level) event.getLevel();
        if (level.isClientSide())
            return;
        BlockPos dropped = event.getPos();
        if (!isLootCrate(event.getState().getBlock()))
        {
            // Разборка сегмента составного объекта разбрасывает содержимое
            // якоря: ZCraft снимает якорь программно, без BreakEvent.
            if (!(level instanceof ServerLevel serverLevel))
                return;
            BlockPos anchor = storageAnchor(serverLevel, event.getPos(), event.getState());
            if (anchor == null)
                return;
            dropped = anchor;
        }
        dropContents(level, dropped);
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
        if (contents != null)
        {
            for (int slot = 0; slot < contents.getSlots(); slot++)
            {
                ItemStack stack = contents.getStackInSlot(slot);
                if (!stack.isEmpty()) {
                    DiscoveryStashLoot.clearBonusTag(stack);
                    Containers.dropItemStack(serverLevel, pos.getX(), pos.getY(), pos.getZ(), stack);
                }
            }
        }
        storage.remove(pos);
    }

    /**
     * Strips transient stash-session tags and empty legacy tags from player
     * storage crates so previously looted stash items stack with ordinary ones.
     */
    private static boolean sanitizeStoredCrateTags(ItemStackHandler contents)
    {
        boolean changed = false;
        for (int slot = 0; slot < contents.getSlots(); slot++)
        {
            ItemStack stack = contents.getStackInSlot(slot);
            if (stack.isEmpty()) continue;
            boolean stripped = DiscoveryStashLoot.clearBonusTag(stack);
            if (stack.getTag() != null && stack.getTag().isEmpty()) {
                stack.setTag(null);
                stripped = true;
            }
            if (stripped) changed = true;
        }
        return changed;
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
     * {@code loot.raidpack.crate.<path>} keys (see {@code ru_ru.json} /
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
            "yao_xiang_1", "yao_xiang_2", "yao_xiang_3", "yao_xiang_4", "yao_xiang_6",
            "sfz_bingxiang", "sfz_lengdongcang",
            "sfz_shipingui", "sfz_daxingshipingui", "sfz_kongshipingui",
            "sfz_ju_zi", "sfz_kong_ju_zi", "sfz_mu_yi_ju_guan",
            "sfz_wenjiangui", "sfz_caidanxiang", "tie_gui_2", "granit_gold_safe",
            "hideout_junk_box", "hideout_ammo_box", "hideout_med_cabinet", "hideout_vault_safe");

    private static Component crateTitle(Block block, CrateFilter filter)
    {
        ResourceLocation name = ForgeRegistries.BLOCKS.getKey(block);
        String path = name == null ? "" : name.getPath();
        Component base = NAMED_CRATE_PATHS.contains(path)
                ? Component.translatable("loot.raidpack.crate." + path)
                : block.getName();
        if (filter != null && filter != CrateFilter.NONE && !filter.hintKey().isBlank()) {
            return Component.empty().append(base).append(" · ").append(Component.translatable(filter.hintKey()));
        }
        return base;
    }
}
