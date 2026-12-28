package com.raidpack.compat.zcraft;

import com.raidpack.client.vegetation.GrassGeometry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;

import java.util.List;

/** Pure geometry checks for ZCraft ceiling fixture lifting beneath top slabs and overhead panels. */
public final class ZcraftCeilingMountTest {
    public static void main(String[] args) {
        // Hideout ceiling: smooth_stone_slab[type=top] occupies Y = [0.5, 1.0].
        assertApprox(0.5f, ZcraftCeilingMount.computeCeilingLiftFromBoxes(
                List.of(new AABB(0, 0.5, 0, 1, 1, 1))), "Top slab must lift fixture by 0.5");

        // Regular full block ceiling: touches Y = 0.0 -> no lift.
        assertApprox(0.0f, ZcraftCeilingMount.computeCeilingLiftFromBoxes(
                List.of(new AABB(0, 0, 0, 1, 1, 1))), "Full block ceiling must not lift");

        // Bottom slab overhead: touches Y = 0.0 -> no lift.
        assertApprox(0.0f, ZcraftCeilingMount.computeCeilingLiftFromBoxes(
                List.of(new AABB(0, 0, 0, 1, 0.5, 1))), "Bottom slab ceiling must not lift");

        // Closed top trapdoor: Y = [0.8125, 1.0], thickness 3/16 >= 2/16 -> lift 0.8125.
        assertApprox(0.8125f, ZcraftCeilingMount.computeCeilingLiftFromBoxes(
                List.of(new AABB(0, 0.8125, 0, 1, 1, 1))), "Closed top trapdoor must lift by 13/16");

        // Open trapdoor (vertical against wall): touches Y = 0.0 -> no lift.
        assertApprox(0.0f, ZcraftCeilingMount.computeCeilingLiftFromBoxes(
                List.of(new AABB(0, 0, 0, 1, 1, 0.1875))), "Open vertical trapdoor must not lift");

        // Upside-down stairs: lower step touches Y = 0.0 -> no lift (avoid clipping into step).
        assertApprox(0.0f, ZcraftCeilingMount.computeCeilingLiftFromBoxes(
                List.of(new AABB(0, 0.5, 0, 1, 1, 1), new AABB(0, 0, 0, 1, 0.5, 0.5))),
                "Upside-down stairs must not lift into the lower step");

        // Ultra-thin 1px overhead sheet: thinner than 2px mounting lugs -> no lift.
        assertApprox(0.0f, ZcraftCeilingMount.computeCeilingLiftFromBoxes(
                List.of(new AABB(0, 0.9375, 0, 1, 1, 1))), "1px sheet is too thin to conceal lugs");

        // Narrow side beam not covering center -> no lift.
        assertApprox(0.0f, ZcraftCeilingMount.computeCeilingLiftFromBoxes(
                List.of(new AABB(0, 0.5, 0, 0.25, 1, 1))), "Side beam without center support must not lift");

        // Empty (air) -> no lift.
        assertApprox(0.0f, ZcraftCeilingMount.computeCeilingLiftFromBoxes(List.of()), "Air must not lift");

        // Fixture allowlist.
        require(ZcraftCeilingMount.isCeilingFixtureId("zcraft_decorations:deng_1"), "deng_1 must be ceiling fixture");
        require(ZcraftCeilingMount.isCeilingFixtureId("zcraft_decorations:brokenlight"), "brokenlight must be ceiling fixture");
        require(ZcraftCeilingMount.isCeilingFixtureId("zcraft_decorations:operatinglamp"), "operatinglamp must be ceiling fixture");
        require(ZcraftCeilingMount.isCeilingFixtureId("zcraft_decorations:sterilizinglamproof"), "sterilizinglamproof must be ceiling fixture");
        require(!ZcraftCeilingMount.isCeilingFixtureId("zcraft_decorations:tan_zhao_deng_1"), "wall fixture must not be lifted");
        require(!ZcraftCeilingMount.isCeilingFixtureId("zcraft_decorations:deng_3"), "floor tripod must not be lifted");
        require(!ZcraftCeilingMount.isCeilingFixtureId("minecraft:stone"), "vanilla block must not be lifted");

        // Positive Y shift on BakedQuad vertices keeps X/Z/attributes intact and lifts Y by +0.5.
        int[] src = new int[32];
        for (int i = 0; i < 4; i++) {
            int o = i * 8;
            src[o] = Float.floatToRawIntBits(0.25f * i);
            src[o + 1] = Float.floatToRawIntBits(0.875f + 0.05f * i);
            src[o + 2] = Float.floatToRawIntBits(0.5f);
            src[o + 3] = 0xFF112233 + i;
            src[o + 4] = Float.floatToRawIntBits(0.1f * i);
            src[o + 5] = Float.floatToRawIntBits(0.2f * i);
            src[o + 6] = 0x00F000F0;
            src[o + 7] = 0x00007F00;
        }
        int[] shifted = GrassGeometry.shiftQuadVerticesY(src, 0.5f);
        for (int i = 0; i < 4; i++) {
            int o = i * 8;
            assertApprox(0.25f * i, Float.intBitsToFloat(shifted[o]), "X must stay unchanged");
            assertApprox(1.375f + 0.05f * i, Float.intBitsToFloat(shifted[o + 1]), "Y must shift up by +0.5");
            assertApprox(0.5f, Float.intBitsToFloat(shifted[o + 2]), "Z must stay unchanged");
            require(shifted[o + 3] == src[o + 3] && shifted[o + 6] == src[o + 6] && shifted[o + 7] == src[o + 7],
                    "Color, light and normal must stay unchanged");
        }

        // Build-height bounds guard must skip getBlockState completely when pos.above() is out of bounds.
        BlockGetter failingGetter = new BlockGetter() {
            @Override
            public BlockEntity getBlockEntity(BlockPos pos) {
                throw new AssertionError("getBlockEntity must not be called out of bounds");
            }

            @Override
            public BlockState getBlockState(BlockPos pos) {
                throw new AssertionError("getBlockState must not be called out of bounds");
            }

            @Override
            public FluidState getFluidState(BlockPos pos) {
                throw new AssertionError("getFluidState must not be called out of bounds");
            }

            @Override
            public int getHeight() {
                return 384;
            }

            @Override
            public int getMinBuildHeight() {
                return -64;
            }
        };
        require(ZcraftCeilingMount.resolveLoadedBlockGetter(null, BlockPos.ZERO) == null, "null level must return null");
        require(ZcraftCeilingMount.resolveLoadedBlockGetter(failingGetter, null) == null, "null pos must return null");
        require(ZcraftCeilingMount.resolveLoadedBlockGetter(failingGetter, new BlockPos(0, 320, 0)) == null,
                "abovePos at maxBuildHeight must return null");
        require(ZcraftCeilingMount.resolveLoadedBlockGetter(failingGetter, new BlockPos(0, -65, 0)) == null,
                "abovePos below minBuildHeight must return null");
        require(ZcraftCeilingMount.resolveLoadedBlockGetter(failingGetter, new BlockPos(0, 64, 0)) == failingGetter,
                "non-Level BlockGetter within bounds must pass through directly");
        assertApprox(0.0f, ZcraftCeilingMount.ceilingLift(failingGetter, new BlockPos(0, 319, 0)),
                "ceilingLift at top build layer must not query above maxBuildHeight");

        System.out.println("ZCraft ceiling mount unit test passed (no game started).");
    }

    private static void assertApprox(float expected, float actual, String message) {
        if (Math.abs(expected - actual) > 1.0e-5f) {
            throw new AssertionError(message + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    private static void require(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
