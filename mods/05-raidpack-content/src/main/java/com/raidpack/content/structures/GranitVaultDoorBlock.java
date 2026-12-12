package com.raidpack.content.structures;

import com.raidpack.ExampleMod;
import com.raidpack.inventory.ProjectYBackpackInventory;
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
import net.minecraftforge.registries.RegistryObject;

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
    public static final RegistryObject<Block> BLOCK =
            BLOCKS.register("granit_vault_door", GranitVaultDoorBlock::new);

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
        boolean key = !emergency && consumeKeyCard(player, !player.getAbilities().instabuild);
        if (!key && !emergency) {
            level.playSound(null, pos, VaultSounds.REFUSE.get(), SoundSource.BLOCKS,
                    0.55F, 0.9F + level.random.nextFloat() * 0.15F);
            return InteractionResult.CONSUME;
        }
        setSealed(level, false);
        level.playSound(null, pos, VaultSounds.UNSEAL.get(), SoundSource.BLOCKS,
                1.0F, 0.95F + level.random.nextFloat() * 0.1F);
        // The leaf needs a moment to swing clear after the seal lets go.
        level.scheduleTick(pos, this, 14);
        return InteractionResult.CONSUME;
    }

    /**
     * Finds a key card anywhere the player carries it — main hand, backpack
     * cells or any other inventory slot — spends one card unless {@code spend}
     * is false, and reports whether a card was present.
     */
    private static boolean consumeKeyCard(Player player, boolean spend) {
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (held.is(ExampleMod.GRANIT_VAULT_KEY.get())) {
            if (spend) {
                held.shrink(1);
            }
            return true;
        }
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            ItemStack stack = backpack.getItem(slot);
            if (stack.is(ExampleMod.GRANIT_VAULT_KEY.get())) {
                if (spend) {
                    stack.shrink(1);
                    backpack.setChanged();
                }
                return true;
            }
        }
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(ExampleMod.GRANIT_VAULT_KEY.get())) {
                if (spend) {
                    stack.shrink(1);
                    player.getInventory().setChanged();
                }
                return true;
            }
        }
        ItemStack offhand = player.getItemInHand(InteractionHand.OFF_HAND);
        if (offhand.is(ExampleMod.GRANIT_VAULT_KEY.get())) {
            if (spend) {
                offhand.shrink(1);
            }
            return true;
        }
        return false;
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.getValue(SEALED)) {
            level.playSound(null, pos, VaultSounds.OPEN.get(), SoundSource.BLOCKS, 0.85F, 1.0F);
        }
    }

    /** Closes the whole 3x4 leaf (restoring missing vault blocks if needed); called at raid start. */
    public static void reseal(Level level) {
        boolean framePresent = !level.getBlockState(new BlockPos(-5496, 73, 2126)).isAir()
                && !level.getBlockState(new BlockPos(-5496, 73, 2130)).isAir();
        for (int y = 73; y <= 76; y++) {
            for (int z = 2127; z <= 2129; z++) {
                BlockPos pos = new BlockPos(-5496, y, z);
                BlockState state = level.getBlockState(pos);
                if (state.getBlock() instanceof GranitVaultDoorBlock) {
                    level.setBlock(pos, state.setValue(SEALED, true), 3);
                } else if (framePresent && state.isAir()) {
                    int panel = (y - 73) * 3 + (z - 2127);
                    level.setBlock(pos, BLOCK.get().defaultBlockState()
                            .setValue(PANEL, panel)
                            .setValue(SEALED, true), 3);
                }
            }
        }
        if (framePresent) {
            GranitGoldSafeBlock.restoreIfMissing(level);
        }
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
