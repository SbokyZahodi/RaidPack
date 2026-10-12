package com.example.examplemod.discovery;

import java.util.Random;

/** Offline checks: stale intel cannot regain validity and approximate areas remain truthful. */
public final class RaidIntelRulesTest {
    public static void main(String[] args) {
        check(RaidIntelRules.status("raid-a", "raid-b", false, false)
                == RaidIntelRules.Status.EXPIRED, "An unread PDA from a previous raid must expire");
        check(RaidIntelRules.status("raid-a", "raid-b", true, true)
                == RaidIntelRules.Status.EXPIRED, "Completion does not authorize a different raid");
        check(RaidIntelRules.status("raid-a", "", true, false)
                == RaidIntelRules.Status.EXPIRED, "Extraction removes authorization");
        check(RaidIntelRules.status("", "", false, false)
                == RaidIntelRules.Status.EXPIRED, "An ordinary PDA is not a discovery");
        check(RaidIntelRules.status("raid-a", "raid-a", false, false)
                == RaidIntelRules.Status.UNREAD, "A fresh lead remains unread");
        check(RaidIntelRules.status("raid-a", "raid-a", true, false)
                == RaidIntelRules.Status.READ, "Reading keeps the same session");
        check(RaidIntelRules.status("raid-a", "raid-a", false, true)
                == RaidIntelRules.Status.FOUND, "Finding a stash before reading must still finish it");

        Random random = new Random(20261002);
        for (int index = 0; index < 20_000; index++) {
            int x = random.nextInt(60_000_001) - 30_000_000;
            int z = random.nextInt(60_000_001) - 30_000_000;
            var area = RaidIntelRules.searchArea(x, z, random.nextDouble() * Math.PI * 2,
                    16 + random.nextInt(15));
            long dx = (long) area.x() - x;
            long dz = (long) area.z() - z;
            check(dx != 0 || dz != 0, "The search pin must not disclose the exact cache column");
            check(dx * dx + dz * dz < (long) area.radius() * area.radius(),
                    "The real cache must be strictly inside the search area, including negative coordinates");
            check(area.radius() == 40, "Search area scale must remain stable");
        }
        expectRejected(Double.NaN, 20);
        expectRejected(0, 0);
        expectRejected(0, 40);
        System.out.println("Raid intel rules: session scope and 20000 search areas passed");
    }

    private static void expectRejected(double angle, int offset) {
        try {
            RaidIntelRules.searchArea(0, 0, angle, offset);
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Invalid search area accepted");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
