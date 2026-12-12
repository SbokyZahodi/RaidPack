package com.raidpack.content.discovery;

import net.minecraft.util.RandomSource;

import java.util.HashSet;
import java.util.List;

/** Pure checks for the vault gear guarantee order; does not bootstrap Forge or launch Minecraft. */
public final class DiscoveryStashLootTest {
    private DiscoveryStashLootTest() {
    }

    public static void main(String[] args) {
        for (long seed = 0; seed < 200; seed++) {
            List<Integer> order = DiscoveryStashLoot.vaultGuaranteeOrder(RandomSource.create(seed));
            check(order.size() == 5, "guarantee order must list all five gear families");
            check(new HashSet<>(order).size() == 5, "guarantee order must not repeat a family");
            for (int family = 0; family < 5; family++) {
                check(order.contains(family), "guarantee order lost family " + family);
            }
        }
        List<Integer> first = DiscoveryStashLoot.vaultGuaranteeOrder(RandomSource.create(424242L));
        List<Integer> second = DiscoveryStashLoot.vaultGuaranteeOrder(RandomSource.create(424242L));
        check(first.equals(second), "same seed must produce the same guarantee order");
        boolean varied = false;
        for (long seed = 0; seed < 8 && !varied; seed++) {
            varied = !DiscoveryStashLoot.vaultGuaranteeOrder(RandomSource.create(seed))
                    .equals(DiscoveryStashLoot.vaultGuaranteeOrder(RandomSource.create(99L)));
        }
        check(varied, "guarantee order must depend on the random source");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
