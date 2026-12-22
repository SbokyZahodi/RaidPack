package com.raidpack.extraction;

import com.raidpack.region.ZoneRegion;
import net.minecraft.core.BlockPos;

/** Offline checks for extraction zone vertical bounds; no level or server is created. */
public final class AgropromRaidExitHeightTest {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static int checks;

    public static void main(String[] args) {
        checkBoundedRegion();
        checkLegacyFullHeightRegion();
        checkOutsideHorizontalAndDimension();
        System.out.println("AgropromRaidExitHeightTest: " + checks + " offline checks passed");
    }

    private static void checkBoundedRegion() {
        ZoneRegion exfilCentral = new ZoneRegion(
                "exfil_central", "extraction", OVERWORLD,
                new BlockPos(-5165, 70, 2451), new BlockPos(-5149, 84, 2467));
        check(!AgropromRaid.isInsideExitRegion(exfilCentral, OVERWORLD, new BlockPos(-5157, 50, 2459), 70),
                "underground lab floor under bounded exit must not extract");
        check(!AgropromRaid.isInsideExitRegion(exfilCentral, OVERWORLD, new BlockPos(-5157, 68, 2459), 70),
                "upper underground ceiling under bounded exit must not extract");
        check(AgropromRaid.isInsideExitRegion(exfilCentral, OVERWORLD, new BlockPos(-5157, 70, 2459), 70),
                "lower inclusive Y of bounded exit extracts");
        check(AgropromRaid.isInsideExitRegion(exfilCentral, OVERWORLD, new BlockPos(-5157, 71, 2459), 70),
                "surface player inside bounded exit extracts");
        check(AgropromRaid.isInsideExitRegion(exfilCentral, OVERWORLD, new BlockPos(-5157, 84, 2459), 70),
                "upper inclusive Y of bounded exit extracts");
        check(!AgropromRaid.isInsideExitRegion(exfilCentral, OVERWORLD, new BlockPos(-5157, 85, 2459), 70),
                "above bounded exit must not extract");
    }

    private static void checkLegacyFullHeightRegion() {
        ZoneRegion legacy = new ZoneRegion(
                "exfil_northeast", "extraction", OVERWORLD,
                new BlockPos(-5194, -64, 2354), new BlockPos(-5178, 320, 2370));
        check(!AgropromRaid.isInsideExitRegion(legacy, OVERWORLD, new BlockPos(-5186, 52, 2362), 70),
                "underground lab floor under legacy full-height exit must not extract");
        check(!AgropromRaid.isInsideExitRegion(legacy, OVERWORLD, new BlockPos(-5186, 67, 2362), 70),
                "underground lab ceiling under legacy full-height exit must not extract");
        check(!AgropromRaid.isInsideExitRegion(legacy, OVERWORLD, new BlockPos(-5186, 68, 2362), 70),
                "two blocks below anchorY under legacy full-height exit must not extract");
        check(AgropromRaid.isInsideExitRegion(legacy, OVERWORLD, new BlockPos(-5186, 69, 2362), 70),
                "one block below anchorY in legacy exit extracts");
        check(AgropromRaid.isInsideExitRegion(legacy, OVERWORLD, new BlockPos(-5186, 71, 2362), 70),
                "surface player in legacy exit extracts");
        check(AgropromRaid.isInsideExitRegion(legacy, OVERWORLD, new BlockPos(-5186, 84, 2362), 70),
                "upper limit of legacy exit safety band extracts");
        check(!AgropromRaid.isInsideExitRegion(legacy, OVERWORLD, new BlockPos(-5186, 85, 2362), 70),
                "far above legacy exit must not extract");
    }

    private static void checkOutsideHorizontalAndDimension() {
        ZoneRegion region = new ZoneRegion(
                "exfil_south", "extraction", OVERWORLD,
                new BlockPos(-5229, -64, 2608), new BlockPos(-5213, 320, 2624));
        check(!AgropromRaid.isInsideExitRegion(region, OVERWORLD, new BlockPos(-5230, 75, 2616), 75),
                "outside X boundary must not extract");
        check(!AgropromRaid.isInsideExitRegion(region, NETHER, new BlockPos(-5221, 75, 2616), 75),
                "wrong dimension must not extract");
        check(!AgropromRaid.isInsideExitRegion(null, OVERWORLD, new BlockPos(-5221, 75, 2616), 75),
                "null region must not extract");
    }

    private static void check(boolean value, String name) {
        checks++;
        if (!value) {
            throw new AssertionError(name);
        }
    }
}
