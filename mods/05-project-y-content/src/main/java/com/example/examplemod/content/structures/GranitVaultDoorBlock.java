package com.example.examplemod.content.structures;

import com.example.examplemod.ExampleMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Sealed special-storage door in the west wall of the Granit armoury.
 *
 * <p>Part of the Granit structure: plane {@code x = -5496}, opening
 * {@code z = 2127..2129}, {@code y = 73..76}. Each block carries one tile of
 * the 3x4 door: {@code panel = (y - 73) * 3 + (z - 2127)}. Closed panels are a
 * riveted steel leaf with a recessed card reader; open panels keep only the
 * jambs. The door is re-sealed at the start of every raid by
 * {@link #reseal(Level)}.</p>
 */
public final class GranitVaultDoorBlock extends Block {
    public static final IntegerProperty PANEL = IntegerProperty.create("panel", 0, 11);
    public static final BooleanProperty SEALED = BooleanProperty.create("sealed");

    private static final VoxelShape CLOSED = Block.box(0, 0, 0, 16, 16, 16);
    private static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, ExampleMod.MODID);

    static {
        BLOCKS.register("granit_vault_door", GranitVaultDoorBlock::new);
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
    }

    private GranitVaultDoorBlock() {
        super(BlockBehaviour.Properties.of().noOcclusion().strength(-1.0F, 3600000.0F).noLootTable());
        registerDefaultState(stateDefinition.any().setValue(PANEL, 0).setValue(SEALED, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PANEL, SEALED);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(SEALED) ? CLOSED : Shapes.empty();
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (!state.getValue(SEALED)) {
            return InteractionResult.PASS;
        }
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        // Emergency release: a player already inside the vault never gets trapped.
        boolean emergency = player.getX() < -5496.0D;
        ItemStack held = player.getItemInHand(hand);
        boolean key = held.is(ExampleMod.GRANIT_VAULT_KEY.get());
        if (!key && !emergency) {
            level.playSound(null, pos, VaultSounds.REFUSE.get(), SoundSource.BLOCKS,
                    0.55F, 0.9F + level.random.nextFloat() * 0.15F);
            return InteractionResult.CONSUME;
        }
        if (key && !player.getAbilities().instabuild) {
            held.shrink(1);
        }
        setSealed(level, false);
        level.playSound(null, pos, VaultSounds.UNSEAL.get(), SoundSource.BLOCKS,
                1.0F, 0.95F + level.random.nextFloat() * 0.1F);
        // The leaf needs a moment to swing clear after the seal lets go.
        level.scheduleTick(pos, this, 14);
        return InteractionResult.CONSUME;
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.getValue(SEALED)) {
            level.playSound(null, pos, VaultSounds.OPEN.get(), SoundSource.BLOCKS, 0.85F, 1.0F);
        }
    }

    /** Closes the whole 3x4 leaf; called at raid start. */
    public static void reseal(Level level) {
        setSealed(level, true);
    }

    private static void setSealed(Level level, boolean sealed) {
        for (int y = 73; y <= 76; y++) {
            for (int z = 2127; z <= 2129; z++) {
                BlockPos pos = new BlockPos(-5496, y, z);
                BlockState state = level.getBlockState(pos);
                if (state.getBlock() instanceof GranitVaultDoorBlock) {
                    level.setBlock(pos, state.setValue(SEALED, sealed), 3);
                }
            }
        }
    }
}
