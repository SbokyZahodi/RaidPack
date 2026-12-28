package com.raidpack.content.structures;

import com.raidpack.ExampleMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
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

    @FunctionalInterface
    public interface UseHandler {
        InteractionResult onBulkheadUse(ServerLevel level, BlockPos pos, ServerPlayer player);
    }

    private static volatile UseHandler useHandler;

    public static void setUseHandler(UseHandler handler) {
        useHandler = handler;
    }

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

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        UseHandler handler = useHandler;
        if (handler != null && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
            return handler.onBulkheadUse(serverLevel, pos, serverPlayer);
        }
        return InteractionResult.PASS;
    }
}
