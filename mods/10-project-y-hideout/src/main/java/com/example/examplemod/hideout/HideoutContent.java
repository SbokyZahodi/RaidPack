package com.example.examplemod.hideout;

import com.example.examplemod.ExampleMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.BlockGetter;
import net.minecraftforge.registries.RegistryObject;

/** Legacy save compatibility only. New installations use complete ZCraft models, not these blocks. */
public final class HideoutContent {
    public static final RegistryObject<Block> BOARD = object("hideout_board", "board");
    public static final RegistryObject<Block> KITCHEN = object("hideout_kitchen", "kitchen");
    public static final RegistryObject<Block> LAPTOP = object("hideout_laptop", "laptop");
    public static final RegistryObject<Block> MARKER = object("hideout_reservation", "marker");
    private HideoutContent() { }
    public static void register() { }
    private static RegistryObject<Block> object(String id, String kind) {
        return ExampleMod.BLOCKS.register(id, () -> new ObjectBlock(kind));
    }
    private static final class ObjectBlock extends HorizontalDirectionalBlock {
        private final String kind;
        ObjectBlock(String kind) {
            super(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY)
                    .strength(-1, 3_600_000).noOcclusion().noLootTable());
            this.kind = kind;
            registerDefaultState(stateDefinition.any().setValue(FACING, net.minecraft.core.Direction.EAST));
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }
        @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return kind.equals("marker") ? Block.box(3, 0, 3, 13, 14, 13)
                    : kind.equals("board") ? Block.box(1, 0, 3, 15, 16, 13)
                    : Block.box(0, 0, 0, 16, 15, 16);
        }
        @Override public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                                InteractionHand hand, BlockHitResult hit) {
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
    }
}
