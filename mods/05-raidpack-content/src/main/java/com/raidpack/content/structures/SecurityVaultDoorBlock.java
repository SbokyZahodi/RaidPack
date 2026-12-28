package com.raidpack.content.structures;

import com.raidpack.ExampleMod;
import com.raidpack.inventory.ProjectYBackpackInventory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Reusable 1x2 armored security door for one-shot key-locked rooms across raid
 * locations (Forest Bunker B-12, NII underground lab archive & special block).
 *
 * <p>{@code FACING} points outward into the corridor; standing on the opposite
 * side (inside the locked room) triggers emergency release so a player can
 * never get trapped. All registered doors re-seal automatically when a new
 * raid begins.</p>
 */
public final class SecurityVaultDoorBlock extends Block {
    public enum LockKind implements StringRepresentable {
        B12_STORAGE("b12_storage", "item.raidpack.bunker_b12_key"),
        NII_ARCHIVE("nii_archive", "item.raidpack.nii_archive_key"),
        NII_LAB("nii_lab", "item.raidpack.nii_lab_key"),
        SVALKA_DEPOT("svalka_depot", "item.raidpack.svalka_depot_key"),
        SVALKA_ATP("svalka_atp", "item.raidpack.svalka_atp_key"),
        SVALKA_SUBSTATION("svalka_substation", "item.raidpack.svalka_substation_key"),
        GRANIT_SHORTCUT("granit_shortcut", "raid.raidpack.granit.shortcut_locked");

        private final String serialized;
        private final String keyNameKey;

        LockKind(String serialized, String keyNameKey) {
            this.serialized = serialized;
            this.keyNameKey = keyNameKey;
        }

        @Override
        public String getSerializedName() {
            return serialized;
        }

        public String keyNameKey() {
            return keyNameKey;
        }

        public Item keyItem() {
            return switch (this) {
                case B12_STORAGE -> ExampleMod.BUNKER_B12_KEY.get();
                case NII_ARCHIVE -> ExampleMod.NII_ARCHIVE_KEY.get();
                case NII_LAB -> ExampleMod.NII_LAB_KEY.get();
                case SVALKA_DEPOT -> ExampleMod.SVALKA_DEPOT_KEY.get();
                case SVALKA_ATP -> ExampleMod.SVALKA_ATP_KEY.get();
                case SVALKA_SUBSTATION -> ExampleMod.SVALKA_SUBSTATION_KEY.get();
                case GRANIT_SHORTCUT -> null;
            };
        }
    }

    /** Registered door instance (lower block coordinate + orientation + lock + optional safe). */
    public record DoorSite(LockKind lock, BlockPos lowerPos, Direction facing, BlockPos safePos) { }

    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    public static final BooleanProperty SEALED = BooleanProperty.create("sealed");
    public static final EnumProperty<LockKind> LOCK = EnumProperty.create("lock", LockKind.class);

    private static final VoxelShape CLOSED_NS = Block.box(0, 0, 5, 16, 16, 11);
    private static final VoxelShape CLOSED_EW = Block.box(5, 0, 0, 11, 16, 16);

    private static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, ExampleMod.MODID);
    public static final RegistryObject<Block> BLOCK =
            BLOCKS.register("security_vault_door", SecurityVaultDoorBlock::new);

    private static final List<DoorSite> REGISTERED_SITES = new CopyOnWriteArrayList<>(List.of(
            new DoorSite(LockKind.B12_STORAGE, new BlockPos(-5538, 65, 2766), Direction.SOUTH,
                    new BlockPos(-5534, 65, 2757)),
            new DoorSite(LockKind.NII_ARCHIVE, new BlockPos(-5171, 62, 2344), Direction.SOUTH,
                    new BlockPos(-5175, 62, 2336)),
            new DoorSite(LockKind.NII_LAB, new BlockPos(-5285, 49, 2541), Direction.EAST,
                    new BlockPos(-5295, 49, 2541)),
            new DoorSite(LockKind.SVALKA_DEPOT, new BlockPos(-4285, 80, 2210), Direction.EAST,
                    new BlockPos(-4298, 80, 2210)),
            new DoorSite(LockKind.SVALKA_ATP, new BlockPos(-4457, 79, 1986), Direction.NORTH,
                    new BlockPos(-4467, 79, 1994)),
            new DoorSite(LockKind.SVALKA_SUBSTATION, new BlockPos(-3808, 65, 2634), Direction.WEST,
                    new BlockPos(-3801, 65, 2634)),
            new DoorSite(LockKind.GRANIT_SHORTCUT, new BlockPos(-5853, 44, 1838), Direction.WEST, null)
    ));

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
    }

    public static void registerSite(DoorSite site) {
        if (site == null) return;
        REGISTERED_SITES.removeIf(existing -> existing.lowerPos().equals(site.lowerPos()));
        REGISTERED_SITES.add(site);
    }

    public static List<DoorSite> sites() {
        return List.copyOf(REGISTERED_SITES);
    }

    /** Resolves which locked-room profile owns a safe at {@code pos}, or null if none. */
    public static LockKind lockForSafe(BlockPos pos) {
        if (pos == null) return null;
        for (DoorSite site : REGISTERED_SITES) {
            if (site.safePos() != null && site.safePos().equals(pos)) {
                return site.lock();
            }
        }
        return null;
    }

    private SecurityVaultDoorBlock() {
        super(BlockBehaviour.Properties.of().noOcclusion().strength(-1.0F, 3600000.0F).noLootTable());
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(HALF, DoubleBlockHalf.LOWER)
                .setValue(SEALED, true)
                .setValue(LOCK, LockKind.B12_STORAGE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HALF, SEALED, LOCK);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (!state.getValue(SEALED)) return Shapes.empty();
        Direction facing = state.getValue(FACING);
        return (facing == Direction.EAST || facing == Direction.WEST) ? CLOSED_EW : CLOSED_NS;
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
        Direction facing = state.getValue(FACING);
        LockKind lock = state.getValue(LOCK);
        boolean emergency = isInsideRoom(player, pos, facing);
        boolean key = !emergency && lock.keyItem() != null
                && consumeKey(player, lock.keyItem(), !player.getAbilities().instabuild);
        if (!key && !emergency) {
            level.playSound(null, pos, VaultSounds.REFUSE.get(), SoundSource.BLOCKS,
                    0.55F, 0.9F + level.random.nextFloat() * 0.15F);
            if (lock == LockKind.GRANIT_SHORTCUT) {
                player.displayClientMessage(Component.translatable("raid.raidpack.granit.shortcut_locked"), true);
            } else {
                player.displayClientMessage(Component.translatable("raid.raidpack.door.key_required",
                        Component.translatable(lock.keyNameKey())), true);
            }
            return InteractionResult.CONSUME;
        }
        BlockPos lower = state.getValue(HALF) == DoubleBlockHalf.LOWER ? pos : pos.below();
        setDoorSealed(level, lower, false);
        level.playSound(null, lower, VaultSounds.UNSEAL.get(), SoundSource.BLOCKS,
                1.0F, 0.95F + level.random.nextFloat() * 0.1F);
        level.scheduleTick(lower, this, 14);
        return InteractionResult.CONSUME;
    }

    /** True when the player stands on the interior side opposite {@code facing}. */
    public static boolean isInsideRoom(Player player, BlockPos doorPos, Direction facing) {
        double dx = player.getX() - (doorPos.getX() + 0.5D);
        double dz = player.getZ() - (doorPos.getZ() + 0.5D);
        double dot = dx * facing.getStepX() + dz * facing.getStepZ();
        return dot < -0.15D;
    }

    private static boolean consumeKey(Player player, Item keyItem, boolean spend) {
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (held.is(keyItem)) {
            if (spend) held.shrink(1);
            return true;
        }
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        for (int slot = 0; slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            ItemStack stack = backpack.getItem(slot);
            if (stack.is(keyItem)) {
                if (spend) {
                    stack.shrink(1);
                    backpack.setChanged();
                }
                return true;
            }
        }
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(keyItem)) {
                if (spend) {
                    stack.shrink(1);
                    player.getInventory().setChanged();
                }
                return true;
            }
        }
        ItemStack offhand = player.getItemInHand(InteractionHand.OFF_HAND);
        if (offhand.is(keyItem)) {
            if (spend) offhand.shrink(1);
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

    /** Re-seals every registered security door at raid start (restoring from air or placeholder iron door). */
    public static void resealAll(Level level) {
        for (DoorSite site : REGISTERED_SITES) {
            BlockPos lower = site.lowerPos();
            BlockPos upper = lower.above();
            BlockState lowerState = level.getBlockState(lower);
            BlockState upperState = level.getBlockState(upper);
            boolean frameOk = hasFrame(level, lower, site.facing());
            if (lowerState.getBlock() instanceof SecurityVaultDoorBlock) {
                level.setBlock(lower, lowerState
                        .setValue(FACING, site.facing())
                        .setValue(HALF, DoubleBlockHalf.LOWER)
                        .setValue(LOCK, site.lock())
                        .setValue(SEALED, true), 3);
            } else if ((lowerState.isAir() || lowerState.is(net.minecraft.world.level.block.Blocks.IRON_DOOR)) && frameOk) {
                level.setBlock(lower, BLOCK.get().defaultBlockState()
                        .setValue(FACING, site.facing())
                        .setValue(HALF, DoubleBlockHalf.LOWER)
                        .setValue(LOCK, site.lock())
                        .setValue(SEALED, true), 3);
            }
            if (upperState.getBlock() instanceof SecurityVaultDoorBlock) {
                level.setBlock(upper, upperState
                        .setValue(FACING, site.facing())
                        .setValue(HALF, DoubleBlockHalf.UPPER)
                        .setValue(LOCK, site.lock())
                        .setValue(SEALED, true), 3);
            } else if ((upperState.isAir() || upperState.is(net.minecraft.world.level.block.Blocks.IRON_DOOR)) && frameOk) {
                level.setBlock(upper, BLOCK.get().defaultBlockState()
                        .setValue(FACING, site.facing())
                        .setValue(HALF, DoubleBlockHalf.UPPER)
                        .setValue(LOCK, site.lock())
                        .setValue(SEALED, true), 3);
            }
        }
    }

    private static boolean hasFrame(Level level, BlockPos lower, Direction facing) {
        Direction side = facing.getClockWise();
        return !level.getBlockState(lower.relative(side)).isAir()
                && !level.getBlockState(lower.relative(side.getOpposite())).isAir();
    }

    /** Re-seals a single registered door site (e.g. Granit Level III->I shortcut on dungeon reset). */
    public static void resealSite(Level level, BlockPos lowerPos) {
        for (DoorSite site : REGISTERED_SITES) {
            if (site.lowerPos().equals(lowerPos)) {
                setDoorSealed(level, lowerPos, true);
                return;
            }
        }
    }

    private static void setDoorSealed(Level level, BlockPos lower, boolean sealed) {
        for (BlockPos p : new BlockPos[] { lower, lower.above() }) {
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof SecurityVaultDoorBlock) {
                level.setBlock(p, s.setValue(SEALED, sealed), 3);
            }
        }
    }
}
