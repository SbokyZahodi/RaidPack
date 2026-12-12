package com.raidpack.content.structures;

import com.raidpack.ExampleMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** World-only authored fixtures. These blocks are not inventory/loot items.
 * One non-ticking block entity draws each tank; the parts carry collision only. */
public final class StorageTankContent {
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS,ExampleMod.MODID);
    // Block entity ids are stored verbatim in world NBT and are not covered by
    // MissingMappingsEvent. Keep the pre-rename namespace so tanks in existing
    // worlds keep their block entity; new tanks simply write the same legacy id.
    private static final DeferredRegister<BlockEntityType<?>> TYPES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES,ExampleMod.LEGACY_MODID);
    public static final RegistryObject<Block> ANCHOR = BLOCKS.register("agroprom_storage_tank", TankBlock::new);
    public static final RegistryObject<Block> PART = BLOCKS.register("agroprom_storage_tank_part", PartBlock::new);
    public static final RegistryObject<BlockEntityType<StorageTankBlockEntity>> TYPE = TYPES.register(
            "agroprom_storage_tank", () -> BlockEntityType.Builder.of(StorageTankBlockEntity::new,ANCHOR.get()).build(null));
    private StorageTankContent() {}
    public static void register(IEventBus bus) { BLOCKS.register(bus); TYPES.register(bus); }
    private static BlockBehaviour.Properties properties() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(5,12).sound(SoundType.METAL).noOcclusion();
    }

    private static final class TankBlock extends BaseEntityBlock {
        TankBlock() { super(properties()); }
        @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
        @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state) { return new StorageTankBlockEntity(pos,state); }
    }

    public static final class PartBlock extends Block {
        public static final IntegerProperty X=IntegerProperty.create("part_x",0,13);
        public static final IntegerProperty Y=IntegerProperty.create("part_y",0,7);
        public static final IntegerProperty Z=IntegerProperty.create("part_z",0,13);
        private static final VoxelShape[] SHAPES = createShapes();
        PartBlock() {
            super(properties());
            registerDefaultState(stateDefinition.any().setValue(X,0).setValue(Y,0).setValue(Z,0));
        }
        private static VoxelShape[] createShapes() {
            VoxelShape[] shapes=new VoxelShape[14*14*8];
            for (int x=0;x<14;x++) for (int y=0;y<8;y++) for (int z=0;z<14;z++) {
                VoxelShape shape=Shapes.empty();
                for (double[] b:StorageTankGeometry.boxes(x,y,z))
                    shape=Shapes.or(shape,Shapes.box(b[0],b[1],b[2],b[3],b[4],b[5]));
                shapes[(y*14+z)*14+x]=shape.optimize();
            }
            return shapes;
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) { builder.add(X,Y,Z); }
        @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
        @Override public VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context) {
            return SHAPES[(state.getValue(Y)*14+state.getValue(Z))*14+state.getValue(X)];
        }
        @Override public VoxelShape getCollisionShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context) {
            return getShape(state,level,pos,context);
        }
    }
}
