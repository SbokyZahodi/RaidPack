package com.example.examplemod.compat.zcraft;

import com.example.examplemod.ExampleMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/** Optional ZCraft sofa integration; vanilla owns sleep checks, pose, time and respawn. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class SofaSleep {
    private static final double CAMERA_CLEARANCE = 0.2;

    private SofaSleep() { }

    /** Quarter turns from the model's facing to its longitudinal sleeping axis; -1 is not a sofa. */
    public static int sofaAxis(String blockId) {
        return switch (blockId) {
            case "zcraft_decorations:sfz_changshafa" -> 0;
            case "zcraft_decorations:sha_fa_1" -> 1;
            default -> -1;
        };
    }

    /**
     * Extra first-person camera height while sleeping on a sofa. Vanilla already lifts a sleeping
     * camera 0.3 above the sleeping eye; over this furniture that leaves the camera at 1.34375
     * above the block base, while the backrest top is 23.5/16 = 1.46875. The player then looks
     * straight into the backrest cap and reads it as being under the sofa. Raise only the camera
     * so the body still rests on the seat; the coremod applies this offset after vanilla's one.
     */
    public static double cameraLift(Entity entity, boolean detached) {
        if (detached || !(entity instanceof LivingEntity sleeper) || !sleeper.isSleeping()) return 0.0;
        BlockPos pos = sleeper.getSleepingPos().orElse(null);
        if (pos == null) return 0.0;
        var level = sleeper.level();
        if (!level.hasChunkAt(pos) || !isSofa(level.getBlockState(pos))) return 0.0;
        return CAMERA_CLEARANCE;
    }

    /** Called by the ZCraft block's injected Forge isBed hook on both logical sides. */
    public static boolean isSofa(BlockState state) {
        var id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        return id != null && sofaAxis(id.toString()) >= 0
                && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING);
    }

    /** Also used by vanilla sleep admission and wake-up, which otherwise read FACING directly. */
    public static Direction sleepDirection(BlockState state) {
        Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        var id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        return id != null && sofaAxis(id.toString()) == 1 ? facing.getClockWise() : facing;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void use(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || event.getEntity().isSecondaryUseActive()) return;
        var level = event.getLevel();
        BlockPos hit = event.getPos();
        if (!level.hasChunkAt(hit)) return;
        BlockPos pos = FurniturePickup.origin(level, hit);
        if (pos == null || !isSofa(level.getBlockState(pos))) return;

        // Consume the interaction on both sides, including proxy hits, before item placement/use.
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || !player.isAlive() || player.isSleeping() || !player.canReach(hit, 0)
                || !level.getWorldBorder().isWithinBounds(hit) || !level.getWorldBorder().isWithinBounds(pos)
                || !level.mayInteract(player, hit) || !level.mayInteract(player, pos)) return;

        // ZCraft has no OCCUPIED property: actual sleepers are the authority, with no stale saved flag.
        boolean occupied = !level.getEntitiesOfClass(LivingEntity.class, new AABB(pos).inflate(3),
                entity -> entity.isSleeping() && entity.getSleepingPos().filter(pos::equals).isPresent()).isEmpty();
        if (occupied) {
            player.displayClientMessage(Component.translatable("block.minecraft.bed.occupied"), true);
            return;
        }
        player.startSleepInBed(pos).ifRight(unit -> layOnSeat(player, pos));
    }

    /**
     * Vanilla anchors sleepers at the block centre, which on a sofa can put the head on one armrest
     * and the body across the other. Move the anchor to the far end of the seat so the 1.52-block
     * body stays between the armrests and rests on the seat surface instead of hanging off it.
     */
    private static void layOnSeat(ServerPlayer player, BlockPos pos) {
        Direction sleep = sleepDirection(player.level().getBlockState(pos));
        Direction backrest = sleep.getClockWise();
        BlockPos head = pos;
        // Connected sofa parts are collision proxies whose origin is the master block.
        for (int step = 0; step < 8; step++) {
            BlockPos next = head.relative(sleep);
            if (!pos.equals(FurniturePickup.origin(player.level(), next))) break;
            head = next;
        }
        // Seat top is 11.5/16; its depth centre is 5.75/16 from the block edge, 0.140625 from centre.
        player.teleportTo(head.getX() + 0.5 - backrest.getStepX() * (0.5 - 5.75 / 16),
                pos.getY() + 11.5 / 16 + 0.125,
                head.getZ() + 0.5 - backrest.getStepZ() * (0.5 - 5.75 / 16));
    }
}
