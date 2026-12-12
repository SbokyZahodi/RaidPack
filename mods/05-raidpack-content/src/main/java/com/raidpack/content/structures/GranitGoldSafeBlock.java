package com.raidpack.content.structures;

import com.raidpack.ExampleMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * Special-storage safe of the Granit vault: a brass/gold re-skin of the ZCraft
 * safe with a 36-slot loot container and the location-grade jackpot roll.
 */
public final class GranitGoldSafeBlock extends Block {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BlockPos VAULT_POS = new BlockPos(-5513, 74, 2128);
    private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 16, 14);
    private static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, ExampleMod.MODID);
    public static final RegistryObject<Block> BLOCK =
            BLOCKS.register("granit_gold_safe", GranitGoldSafeBlock::new);

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
    }

    /**
     * Restores the vault safe on its pedestal if an older character save lost
     * the block to air after the mod id rename while the pedestal stayed intact.
     */
    public static void restoreIfMissing(Level level) {
        if (!level.getBlockState(VAULT_POS).isAir() || level.getBlockState(VAULT_POS.below()).isAir()) {
            return;
        }
        level.setBlock(VAULT_POS, BLOCK.get().defaultBlockState().setValue(FACING, Direction.EAST), 3);
    }

    private GranitGoldSafeBlock() {
        super(BlockBehaviour.Properties.of().noOcclusion().strength(2.5F).noLootTable());
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }
}
