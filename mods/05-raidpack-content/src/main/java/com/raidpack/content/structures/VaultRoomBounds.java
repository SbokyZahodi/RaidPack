package com.raidpack.content.structures;

import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * Interior bounding boxes of all key-locked special-storage rooms.
 *
 * <p>Used to keep random discovery stashes and event stashes (e.g. RUNNER)
 * out of locked vaults. Keep in sync with {@link GranitVaultDoorBlock} and
 * {@link SecurityVaultDoorBlock#sites()} when adding or moving a vault room.</p>
 */
public final class VaultRoomBounds {
    public record Box(String id, int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        public boolean contains(int x, int y, int z) {
            return x >= minX && x <= maxX
                    && y >= minY && y <= maxY
                    && z >= minZ && z <= maxZ;
        }
    }

    private static final List<Box> ROOMS = List.of(
            new Box("granit_vault", -5513, -5497, 73, 78, 2122, 2134),
            new Box("b12_storage", -5542, -5534, 65, 68, 2757, 2765),
            new Box("nii_archive", -5176, -5166, 62, 66, 2336, 2343),
            new Box("nii_lab", -5295, -5286, 49, 52, 2538, 2544),
            new Box("svalka_depot", -4298, -4286, 80, 82, 2207, 2211),
            new Box("svalka_atp", -4467, -4453, 79, 83, 1987, 1995),
            new Box("svalka_substation", -3807, -3799, 65, 67, 2631, 2636)
    );

    private VaultRoomBounds() { }

    public static List<Box> all() {
        return ROOMS;
    }

    public static boolean contains(BlockPos pos) {
        return pos != null && contains(pos.getX(), pos.getY(), pos.getZ());
    }

    public static boolean contains(int x, int y, int z) {
        for (Box box : ROOMS) {
            if (box.contains(x, y, z)) {
                return true;
            }
        }
        return false;
    }
}
