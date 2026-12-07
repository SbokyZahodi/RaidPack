package com.example.examplemod.content.structures;

import com.example.examplemod.ExampleMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;

/** A fixed bulkhead in Granit, with one state per tile of the continuous model. */
public final class GranitBulkheadBlock extends Block {
    private static final IntegerProperty PANEL = IntegerProperty.create("panel", 0, 34);
    private static final VoxelShape CLOSED = Block.box(0, 0, 1, 16, 16, 12);
    private static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, ExampleMod.MODID);

    static {
        BLOCKS.register("granit_bulkhead", GranitBulkheadBlock::new);
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
    }

    private GranitBulkheadBlock() {
        super(BlockBehaviour.Properties.of().noOcclusion().strength(-1.0F, 3600000.0F).noLootTable());
        registerDefaultState(stateDefinition.any().setValue(PANEL, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PANEL);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return CLOSED;
    }
}
