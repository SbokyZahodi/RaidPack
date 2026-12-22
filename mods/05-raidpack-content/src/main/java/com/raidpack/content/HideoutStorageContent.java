package com.raidpack.content;

import com.raidpack.ExampleMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.Set;

/**
 * Craftable specialized storage containers for the player's hideout.
 * Each container is freely placeable, pickable with the construction hammer
 * (with its contents), and backed by DecorCrateStorage + CrateFilter.
 */
public final class HideoutStorageContent {
    public static final String JUNK_BOX_ID = "hideout_junk_box";
    public static final String AMMO_BOX_ID = "hideout_ammo_box";
    public static final String MED_CABINET_ID = "hideout_med_cabinet";
    public static final String VAULT_SAFE_ID = "hideout_vault_safe";

    public static final Set<String> ALL_PATHS = Set.of(
            JUNK_BOX_ID, AMMO_BOX_ID, MED_CABINET_ID, VAULT_SAFE_ID);

    public static final RegistryObject<Block> JUNK_BOX = registerBlock(JUNK_BOX_ID, Block.box(0.5, 0, 1.5, 15.5, 13.5, 14.5));
    public static final RegistryObject<Block> AMMO_BOX = registerBlock(AMMO_BOX_ID, Block.box(0.5, 0, 2.5, 15.5, 12, 13.5));
    public static final RegistryObject<Block> MED_CABINET = registerBlock(MED_CABINET_ID, Block.box(2, 0, 2.4, 14, 16, 14));
    public static final RegistryObject<Block> VAULT_SAFE = registerBlock(VAULT_SAFE_ID, Block.box(1.5, 0, 1, 14.5, 16, 14.5));

    public static final RegistryObject<Item> JUNK_BOX_ITEM = registerItem(JUNK_BOX_ID, JUNK_BOX, Rarity.UNCOMMON);
    public static final RegistryObject<Item> AMMO_BOX_ITEM = registerItem(AMMO_BOX_ID, AMMO_BOX, Rarity.UNCOMMON);
    public static final RegistryObject<Item> MED_CABINET_ITEM = registerItem(MED_CABINET_ID, MED_CABINET, Rarity.UNCOMMON);
    public static final RegistryObject<Item> VAULT_SAFE_ITEM = registerItem(VAULT_SAFE_ID, VAULT_SAFE, Rarity.RARE);

    private HideoutStorageContent() { }

    public static void register() { }

    public static boolean isStorageId(ResourceLocation id) {
        return id != null && ExampleMod.MODID.equals(id.getNamespace()) && ALL_PATHS.contains(id.getPath());
    }

    public static boolean isStorageBlock(Block block) {
        return block != null && isStorageId(ForgeRegistries.BLOCKS.getKey(block));
    }

    public static boolean isStorageItem(Item item) {
        return item != null && isStorageId(ForgeRegistries.ITEMS.getKey(item));
    }

    private static RegistryObject<Block> registerBlock(String id, VoxelShape shape) {
        return ExampleMod.BLOCKS.register(id, () -> new StorageBlock(shape));
    }

    private static RegistryObject<Item> registerItem(String id, RegistryObject<Block> block, Rarity rarity) {
        return ExampleMod.ITEMS.register(id, () -> new BlockItem(block.get(),
                new Item.Properties().stacksTo(1).rarity(rarity)));
    }

    private static final class StorageBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
        private final VoxelShape shape;

        private StorageBlock(VoxelShape shape) {
            super(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .sound(SoundType.METAL)
                    .strength(2.5F, 6.0F)
                    .noOcclusion()
                    .noLootTable());
            this.shape = shape;
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override
        public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return shape;
        }
    }
}
