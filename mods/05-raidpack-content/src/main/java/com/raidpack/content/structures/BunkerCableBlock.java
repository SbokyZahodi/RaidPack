package com.raidpack.content.structures;

import com.raidpack.ExampleMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * Industrial armored bunker power & signal cable bundle with steel wall clamps
 * and overhead ceiling cable trays, replacing decorative chains in underground facilities.
 */
public final class BunkerCableBlock extends Block {
    public enum Mount implements StringRepresentable {
        WALL_NORTH("wall_north"),
        WALL_SOUTH("wall_south"),
        WALL_WEST("wall_west"),
        WALL_EAST("wall_east"),
        CEILING("ceiling");

        private final String serialized;

        Mount(String serialized) {
            this.serialized = serialized;
        }

        @Override
        public String getSerializedName() {
            return serialized;
        }
    }

    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    public static final EnumProperty<Mount> MOUNT = EnumProperty.create("mount", Mount.class);

    private static final VoxelShape SHAPE_WALL_EAST = Block.box(13.0, 7.2, 0.0, 16.0, 15.0, 16.0);
    private static final VoxelShape SHAPE_WALL_WEST = Block.box(0.0, 7.2, 0.0, 3.0, 15.0, 16.0);
    private static final VoxelShape SHAPE_WALL_SOUTH = Block.box(0.0, 7.2, 13.0, 16.0, 15.0, 16.0);
    private static final VoxelShape SHAPE_WALL_NORTH = Block.box(0.0, 7.2, 0.0, 16.0, 15.0, 3.0);
    private static final VoxelShape SHAPE_CEILING_Z = Block.box(4.5, 12.2, 0.0, 11.5, 16.0, 16.0);
    private static final VoxelShape SHAPE_CEILING_X = Block.box(0.0, 12.2, 4.5, 16.0, 16.0, 11.5);
    private static final VoxelShape SHAPE_VERT_EAST = Block.box(13.0, 0.0, 4.5, 16.0, 16.0, 11.5);
    private static final VoxelShape SHAPE_VERT_WEST = Block.box(0.0, 0.0, 4.5, 3.0, 16.0, 11.5);
    private static final VoxelShape SHAPE_VERT_SOUTH = Block.box(4.5, 0.0, 13.0, 11.5, 16.0, 16.0);
    private static final VoxelShape SHAPE_VERT_NORTH = Block.box(4.5, 0.0, 0.0, 11.5, 16.0, 3.0);

    private static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, ExampleMod.MODID);
    private static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, ExampleMod.MODID);

    public static final RegistryObject<Block> BLOCK =
            BLOCKS.register("bunker_cable", BunkerCableBlock::new);
    public static final RegistryObject<Item> ITEM =
            ITEMS.register("bunker_cable", () -> new BlockItem(BLOCK.get(), new Item.Properties()));

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
    }

    private BunkerCableBlock() {
        super(BlockBehaviour.Properties.of()
                .sound(SoundType.METAL)
                .noOcclusion()
                .strength(1.5F, 6.0F));
        registerDefaultState(stateDefinition.any()
                .setValue(AXIS, Direction.Axis.Z)
                .setValue(MOUNT, Mount.WALL_EAST));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS, MOUNT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        Mount mount;
        Direction.Axis axis;
        if (face == Direction.DOWN || face == Direction.UP) {
            mount = Mount.CEILING;
            axis = context.getHorizontalDirection().getAxis();
        } else {
            Direction wall = face.getOpposite();
            mount = switch (wall) {
                case NORTH -> Mount.WALL_NORTH;
                case SOUTH -> Mount.WALL_SOUTH;
                case WEST -> Mount.WALL_WEST;
                case EAST -> Mount.WALL_EAST;
                default -> Mount.CEILING;
            };
            axis = wall.getAxis() == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        }
        return defaultBlockState()
                .setValue(AXIS, axis)
                .setValue(MOUNT, mount);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        Direction.Axis axis = state.getValue(AXIS);
        Mount mount = state.getValue(MOUNT);
        if (axis == Direction.Axis.Y) {
            return switch (mount) {
                case WALL_EAST -> SHAPE_VERT_EAST;
                case WALL_WEST -> SHAPE_VERT_WEST;
                case WALL_SOUTH -> SHAPE_VERT_SOUTH;
                case WALL_NORTH -> SHAPE_VERT_NORTH;
                case CEILING -> SHAPE_VERT_EAST;
            };
        }
        return switch (mount) {
            case WALL_EAST -> SHAPE_WALL_EAST;
            case WALL_WEST -> SHAPE_WALL_WEST;
            case WALL_SOUTH -> SHAPE_WALL_SOUTH;
            case WALL_NORTH -> SHAPE_WALL_NORTH;
            case CEILING -> axis == Direction.Axis.X ? SHAPE_CEILING_X : SHAPE_CEILING_Z;
        };
    }
}
