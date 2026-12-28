package com.raidpack.content.structures;

import com.raidpack.ExampleMod;
import com.tacz.guns.api.event.server.AmmoHitBlockEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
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
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shootable industrial psi-emitter relay inside the Granit underground dungeon.
 *
 * <p>While {@link #ACTIVE} is {@code true}, the relay sustains its floor's
 * level-wide psi grid at full strength. Gunfire ({@link AmmoHitBlockEvent}),
 * projectiles, or melee hits damage the relay until it shatters to
 * {@code active=false}; once the final relay on a level is destroyed, the
 * entire floor's psi field immediately shuts down.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PsyEmitterBlock extends Block {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");

    private static final VoxelShape SHAPE_ACTIVE = Block.box(2.0, 0.0, 2.0, 14.0, 16.0, 14.0);
    private static final VoxelShape SHAPE_DESTROYED = Block.box(2.0, 0.0, 2.0, 14.0, 11.0, 14.0);
    private static final long MELEE_COOLDOWN_TICKS = 14L;
    private static final Map<UUID, Long> LAST_MELEE_HIT_TICK = new ConcurrentHashMap<>();

    private static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, ExampleMod.MODID);
    private static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, ExampleMod.MODID);

    public static final RegistryObject<Block> BLOCK =
            BLOCKS.register("psy_emitter", PsyEmitterBlock::new);
    public static final RegistryObject<Item> ITEM =
            ITEMS.register("psy_emitter", () -> new BlockItem(BLOCK.get(), new Item.Properties()));

    @FunctionalInterface
    public interface DamageHandler {
        /**
         * Handles a hit against an active psi-emitter block.
         *
         * @return {@code true} if the emitter is now destroyed and should flip to {@code active=false}.
         */
        boolean onEmitterHit(ServerLevel level, BlockPos pos, ServerPlayer shooter, float damage);
    }

    private static volatile DamageHandler damageHandler;

    public static void setDamageHandler(DamageHandler handler) {
        damageHandler = handler;
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
    }

    private PsyEmitterBlock() {
        super(BlockBehaviour.Properties.of()
                .sound(SoundType.METAL)
                .noOcclusion()
                .strength(-1.0F, 3600000.0F)
                .lightLevel(state -> state.getValue(ACTIVE) ? 7 : 0)
                .noLootTable());
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(ACTIVE, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ACTIVE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(ACTIVE, true);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(ACTIVE) ? SHAPE_ACTIVE : SHAPE_DESTROYED;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }

    public static void setActive(ServerLevel level, BlockPos pos, boolean active) {
        BlockState current = level.getBlockState(pos);
        if (current.getBlock() instanceof PsyEmitterBlock && current.getValue(ACTIVE) != active) {
            level.setBlock(pos, current.setValue(ACTIVE, active), 3);
        }
    }

    public static void applyDamage(ServerLevel level, BlockPos pos, ServerPlayer shooter, float damage) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof PsyEmitterBlock) || !state.getValue(ACTIVE)) {
            return;
        }
        DamageHandler handler = damageHandler;
        boolean destroyed = handler == null || handler.onEmitterHit(level, pos, shooter, Math.max(1.0F, damage));
        if (destroyed) {
            level.setBlock(pos, state.setValue(ACTIVE, false), 3);
            level.playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.15F, 0.72F);
            level.playSound(null, pos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.25F, 0.65F);
        } else {
            level.playSound(null, pos, SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.45F, 1.45F);
        }
    }

    @SubscribeEvent
    public static void onAmmoHitBlock(AmmoHitBlockEvent event) {
        if (event.getLevel() == null || event.getLevel().isClientSide
                || !(event.getLevel() instanceof ServerLevel level)
                || event.getHitResult() == null) {
            return;
        }
        BlockPos pos = event.getHitResult().getBlockPos();
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof PsyEmitterBlock) || !state.getValue(ACTIVE)) {
            return;
        }
        ServerPlayer shooter = null;
        if (event.getAmmo() != null) {
            Entity owner = event.getAmmo().getOwner();
            if (owner instanceof ServerPlayer sp) {
                shooter = sp;
            }
        }
        // Only player fire damages emitters; stray NPC gunfire must never destroy dungeon relays.
        if (shooter == null) {
            return;
        }
        // Standard TaCZ bullet impact (~20 dmg -> 3 rifle hits or 1-2 close shotgun blasts destroy a 60 HP relay).
        applyDamage(level, pos, shooter, 20.0F);
    }

    @SubscribeEvent
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        if (event.getProjectile() == null || event.getProjectile().level().isClientSide
                || !(event.getProjectile().level() instanceof ServerLevel level)) {
            return;
        }
        HitResult hit = event.getRayTraceResult();
        if (!(hit instanceof BlockHitResult blockHit)) {
            return;
        }
        BlockPos pos = blockHit.getBlockPos();
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof PsyEmitterBlock) || !state.getValue(ACTIVE)) {
            return;
        }
        if (!(event.getProjectile().getOwner() instanceof ServerPlayer shooter)) {
            return;
        }
        applyDamage(level, pos, shooter, 18.0F);
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getLevel().isClientSide || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isCreative()) {
            return;
        }
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof PsyEmitterBlock) || !state.getValue(ACTIVE)) {
            return;
        }
        long now = level.getGameTime();
        Long last = LAST_MELEE_HIT_TICK.get(player.getUUID());
        if (last != null && now - last < MELEE_COOLDOWN_TICKS) {
            return;
        }
        LAST_MELEE_HIT_TICK.put(player.getUUID(), now);
        applyDamage(level, pos, player, 12.0F);
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() != null) {
            LAST_MELEE_HIT_TICK.remove(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        LAST_MELEE_HIT_TICK.clear();
    }
}
