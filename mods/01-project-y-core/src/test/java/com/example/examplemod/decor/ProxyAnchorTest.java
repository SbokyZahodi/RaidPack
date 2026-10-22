package com.example.examplemod.decor;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Offline checks for resolving clicks on multi-block ZCraft objects
 * ({@code collision_proxy} segments) to their anchor crate without starting
 * the game: NBT parsing, name matching and the packed position round trip.
 */
public final class ProxyAnchorTest {
    public static void main(String[] args) {
        // A matching claim resolves with the full id or the bare path of the anchor.
        require(DecorCrateEvents.proxyAnchorsCrate("sfz_bingxiang", true,
                        "zcraft_decorations:sfz_bingxiang"),
                "a bare path claim matches the full anchor id");
        require(DecorCrateEvents.proxyAnchorsCrate("zcraft_decorations:sfz_bingxiang", true,
                        "zcraft_decorations:sfz_bingxiang"),
                "a full id claim matches the full anchor id");
        require(DecorCrateEvents.proxyAnchorsCrate("sfz_daxingwuqixiang", true, "sfz_daxingwuqixiang"),
                "bare ids keep working for bare claims");

        // Mismatched, empty, null or non-crate anchors Open nothing.
        require(!DecorCrateEvents.proxyAnchorsCrate("sfz_muyigui", true,
                        "zcraft_decorations:sfz_bingxiang"),
                "a proxy claiming another block must not open this anchor");
        require(!DecorCrateEvents.proxyAnchorsCrate("sfz_bingxiang", false,
                        "zcraft_decorations:sfz_bingxiang"),
                "anchors that are not loot crates stay inert");
        require(!DecorCrateEvents.proxyAnchorsCrate("sfz_bingxiang", true, ""),
                "an unresolvable anchor block never opens");
        require(!DecorCrateEvents.proxyAnchorsCrate("", true, "zcraft_decorations:sfz_bingxiang"),
                "proxies without a claimed name never open");
        require(!DecorCrateEvents.proxyAnchorsCrate(null, true, "zcraft_decorations:sfz_bingxiang"),
                "null claims never open");

        // The parser uses the actual keys ZCraft writes on save.
        require("BlockName".equals(DecorCrateEvents.PROXY_BLOCK_NAME_KEY),
                "the block name key matches the real ZCraft save format");
        require("Origin".equals(DecorCrateEvents.PROXY_ORIGIN_KEY),
                "the origin key matches the real ZCraft save format");

        // Complete proxy NBT like ZCraft writes it parses to an exact claim.
        CompoundTag good = new CompoundTag();
        good.putString(DecorCrateEvents.PROXY_BLOCK_NAME_KEY, "sfz_bingxiang");
        good.putLong(DecorCrateEvents.PROXY_ORIGIN_KEY, BlockPos.asLong(-3, 64, 7));
        DecorCrateEvents.ProxyClaim claim = DecorCrateEvents.proxyClaim(good);
        require(claim != null, "a complete proxy NBT parses");
        require("sfz_bingxiang".equals(claim.blockName()), "the claimed anchor name survives parsing");
        BlockPos origin = BlockPos.of(claim.packedOrigin());
        require(origin.getX() == -3 && origin.getY() == 64 && origin.getZ() == 7,
                "negative and vertical proxy coordinates survive the packed long round trip");

        // Wrong-typed or partial NBT never resolves to a crash or a wrong anchor.
        CompoundTag wrongType = new CompoundTag();
        wrongType.putString(DecorCrateEvents.PROXY_BLOCK_NAME_KEY, "sfz_bingxiang");
        wrongType.putString(DecorCrateEvents.PROXY_ORIGIN_KEY, "-3,64,7");
        require(DecorCrateEvents.proxyClaim(wrongType) == null,
                "a non-long origin value is rejected, not parsed defensively");
        CompoundTag unnamed = new CompoundTag();
        unnamed.putLong(DecorCrateEvents.PROXY_ORIGIN_KEY, BlockPos.asLong(1, 65, 1));
        require(DecorCrateEvents.proxyClaim(unnamed) == null,
                "proxy NBT without a claimed name is rejected");
        CompoundTag emptyName = new CompoundTag();
        emptyName.putString(DecorCrateEvents.PROXY_BLOCK_NAME_KEY, "");
        emptyName.putLong(DecorCrateEvents.PROXY_ORIGIN_KEY, BlockPos.asLong(1, 65, 1));
        require(DecorCrateEvents.proxyClaim(emptyName) == null,
                "an empty claimed name is rejected");

        // Far anchor coordinates outside one chunk stay exact.
        CompoundTag far = new CompoundTag();
        far.putString(DecorCrateEvents.PROXY_BLOCK_NAME_KEY, "sfz_bingxiang");
        far.putLong(DecorCrateEvents.PROXY_ORIGIN_KEY, BlockPos.asLong(-61_023, 319, 61_023));
        BlockPos farPos = BlockPos.of(DecorCrateEvents.proxyClaim(far).packedOrigin());
        require(farPos.getX() == -61_023 && farPos.getY() == 319 && farPos.getZ() == 61_023,
                "large world coordinates survive the packed long round trip");

        System.out.println("Collision proxy anchor resolution: name matching, NBT parsing and packed position round trips passed (no game started).");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
