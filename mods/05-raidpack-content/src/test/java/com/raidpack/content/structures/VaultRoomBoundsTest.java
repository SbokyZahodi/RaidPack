package com.raidpack.content.structures;

public final class VaultRoomBoundsTest {
    public static void main(String[] args) {
        coversAllVaultSafes();
        coversInteriorPropsAndExcludesCorridorsOutsideDoors();
        System.out.println("VaultRoomBoundsTest passed (no Minecraft started).");
    }

    private static void assertTrue(boolean condition) {
        if (!condition) {
            throw new AssertionError("Expected true");
        }
    }

    private static void assertFalse(boolean condition) {
        if (condition) {
            throw new AssertionError("Expected false");
        }
    }

    private static void coversAllVaultSafes() {
        assertTrue(VaultRoomBounds.contains(-5513, 74, 2128)); // Granit gold safe
        assertTrue(VaultRoomBounds.contains(-5534, 65, 2757)); // B-12 storage safe
        assertTrue(VaultRoomBounds.contains(-5175, 62, 2336)); // NII archive safe
        assertTrue(VaultRoomBounds.contains(-5295, 49, 2541)); // NII lab safe
        assertTrue(VaultRoomBounds.contains(-4298, 80, 2210)); // Svalka depot safe
        assertTrue(VaultRoomBounds.contains(-4467, 79, 1994)); // Svalka ATP safe
        assertTrue(VaultRoomBounds.contains(-3801, 65, 2634)); // Svalka substation safe
    }

    private static void coversInteriorPropsAndExcludesCorridorsOutsideDoors() {
        // Interior crates/desks inside vaults
        assertTrue(VaultRoomBounds.contains(-5534, 65, 2762)); // B-12 desk
        assertTrue(VaultRoomBounds.contains(-4298, 80, 2208)); // Depot weapon rack
        assertTrue(VaultRoomBounds.contains(-4467, 79, 1989)); // ATP cabinet
        assertTrue(VaultRoomBounds.contains(-5500, 74, 2128)); // Granit interior

        // Just outside each vault door (corridors / armoury)
        assertFalse(VaultRoomBounds.contains(-5495, 73, 2128)); // Granit armoury
        assertFalse(VaultRoomBounds.contains(-5538, 65, 2767)); // B-12 corridor
        assertFalse(VaultRoomBounds.contains(-5171, 62, 2345)); // NII archive corridor
        assertFalse(VaultRoomBounds.contains(-5284, 49, 2541)); // NII lab corridor
        assertFalse(VaultRoomBounds.contains(-4284, 80, 2210)); // Depot outside
        assertFalse(VaultRoomBounds.contains(-4457, 79, 1985)); // ATP outside
        assertFalse(VaultRoomBounds.contains(-3809, 65, 2634)); // Substation outside
    }
}
