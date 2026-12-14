package com.raidpack.hideout;

import com.raidpack.compat.zcraft.SofaSleep;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import com.raidpack.inventory.WeaponLoadoutSync;
import com.raidpack.network.ModNetworking;
import com.raidpack.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Server-side entry check and sofa lookup for the hideout login cutscene.
 *
 * <p>Only runs when a player logs into their base safe zone (outside any active
 * raid) and an unobstructed hideout sofa is present. Places the player cleanly
 * on the standing cell in front of the sofa so the client can smoothly move
 * the camera from the seated sofa posture into normal standing eye position
 * with zero server collision snag or anti-cheat snap.</p>
 */
public final class HideoutIntroService {
    /** Default hideout sofa location in saves/projecty-world. */
    private static final BlockPos DEFAULT_SOFA_POS = new BlockPos(-5342, 71, 2728);
    private static final int HALL_MIN_X = -5364;
    private static final int HALL_MAX_X = -5341;
    private static final int HALL_MIN_Y = 70;
    private static final int HALL_MAX_Y = 72;
    private static final int HALL_MIN_Z = 2718;
    private static final int HALL_MAX_Z = 2733;

    private record SofaAnchor(BlockPos sofaPos, Direction forward) { }

    private HideoutIntroService() {
    }

    public static void tryStartOnLogin(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (level.dimension() != Level.OVERWORLD || !HideoutService.applicable(level)) {
            return;
        }
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.isPassenger()) {
            return;
        }
        if (AgropromRaid.isActive(player)) {
            return;
        }
        var safeZone = ZoneRegionStore.get(level).find("safe_zone").orElse(null);
        if (safeZone == null || !safeZone.contains(level.dimension().location().toString(), player.blockPosition())) {
            return;
        }

        SofaAnchor sofa = findHideoutSofa(level);
        if (sofa == null) {
            return;
        }
        BlockPos standCell = sofa.sofaPos().relative(sofa.forward());
        if (!isClearStandingSpot(level, standCell)) {
            return;
        }

        float facingYaw = sofa.forward().toYRot();
        double standX = standCell.getX() + 0.5D;
        double standY = standCell.getY();
        double standZ = standCell.getZ() + 0.5D;

        player.teleportTo(level, standX, standY, standZ, facingYaw, 0.0F);
        player.setDeltaMovement(0.0D, 0.0D, 0.0D);
        player.hurtMarked = true;

        int drawSlot = resolveIntroWeaponSlot(player);
        ModNetworking.sendToPlayer(player, new StartHideoutIntroPacket(
                sofa.sofaPos(), facingYaw, standX, standY, standZ, drawSlot));
    }

    private static int resolveIntroWeaponSlot(ServerPlayer player) {
        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        // If the player logged out with a loadout weapon in hand, stow it cleanly into
        // its card during the sofa rise so TaCZ plays a genuine empty->drawn animation
        // instead of popping the already-idle gun back onto screen.
        int stowedSlot = loadout.stowActiveWeapon(player);
        if (stowedSlot >= 0) {
            player.containerMenu.broadcastChanges();
            if (player.containerMenu != player.inventoryMenu) {
                player.inventoryMenu.broadcastChanges();
            }
            WeaponLoadoutSync.syncPlayer(player);
            return stowedSlot;
        }
        if (ProjectYWeaponLoadout.isTaCZWeapon(player.getMainHandItem())) {
            return StartHideoutIntroPacket.WEAPON_IN_HAND;
        }
        if (ProjectYWeaponLoadout.isTaCZWeapon(loadout.getItem(ProjectYWeaponLoadout.PRIMARY_SLOT))) {
            return ProjectYWeaponLoadout.PRIMARY_SLOT;
        }
        if (ProjectYWeaponLoadout.isTaCZWeapon(loadout.getItem(ProjectYWeaponLoadout.SECONDARY_SLOT))) {
            return ProjectYWeaponLoadout.SECONDARY_SLOT;
        }
        return StartHideoutIntroPacket.NO_WEAPON;
    }

    private static SofaAnchor findHideoutSofa(ServerLevel level) {
        SofaAnchor defaultHit = inspectSofaAt(level, DEFAULT_SOFA_POS);
        if (defaultHit != null) {
            return defaultHit;
        }
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int y = HALL_MIN_Y; y <= HALL_MAX_Y; y++) {
            for (int z = HALL_MIN_Z; z <= HALL_MAX_Z; z++) {
                for (int x = HALL_MIN_X; x <= HALL_MAX_X; x++) {
                    cursor.set(x, y, z);
                    SofaAnchor anchor = inspectSofaAt(level, cursor);
                    if (anchor != null) {
                        return anchor;
                    }
                }
            }
        }
        return null;
    }

    private static SofaAnchor inspectSofaAt(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) {
            return null;
        }
        BlockState state = level.getBlockState(pos);
        if (!SofaSleep.isSofa(state) || !state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            return null;
        }
        Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        var id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        // sha_fa_1 facing points directly forward off the seat cushion.
        if (id != null && SofaSleep.sofaAxis(id.toString()) == 1) {
            return new SofaAnchor(pos.immutable(), facing);
        }
        // Long sofa (sfz_changshafa) runs along facing; seat faces perpendicular to it.
        Direction right = facing.getClockWise();
        if (isClearStandingSpot(level, pos.relative(right))) {
            return new SofaAnchor(pos.immutable(), right);
        }
        Direction left = facing.getCounterClockWise();
        if (isClearStandingSpot(level, pos.relative(left))) {
            return new SofaAnchor(pos.immutable(), left);
        }
        return null;
    }

    private static boolean isClearStandingSpot(ServerLevel level, BlockPos cell) {
        if (!level.hasChunkAt(cell)) {
            return false;
        }
        BlockPos below = cell.below();
        BlockPos head = cell.above();
        return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
                && level.getBlockState(cell).getCollisionShape(level, cell).isEmpty()
                && level.getBlockState(head).getCollisionShape(level, head).isEmpty();
    }
}
