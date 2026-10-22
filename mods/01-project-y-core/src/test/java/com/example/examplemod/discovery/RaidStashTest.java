package com.example.examplemod.discovery;

import com.example.examplemod.content.discovery.DiscoveryStashLoot;
import com.example.examplemod.extraction.RaidStashState;
import com.example.examplemod.network.SyncRaidIntelPacket;
import com.example.examplemod.pda.QuestLocation;
import com.example.examplemod.pda.RatingProgression.Rank;
import com.example.examplemod.trade.ProjectYTradeCatalog.Category;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Offline regressions for independent cache saves, location loot and the map wire contract. */
public final class RaidStashTest {
    public static void main(String[] args) {
        checkLootRanks();
        checkState();
        checkWire();
        System.out.println("Raid stashes: loot rank distribution, catalog pools, independent saves, "
                + "legacy migration, NPC identity and map packets passed (no game started).");
    }

    private static void checkLootRanks() {
        Rank local = StashLootRules.locationRank(QuestLocation.AGROPROM);
        require(local == Rank.EXPERIENCED, "Stashes must follow Agroprom's gear rank");
        int[] counts = new int[Rank.values().length];
        Random random = new Random(20261013);
        for (int i = 0; i < 100_000; i++) counts[StashLootRules.gearRank(local, random.nextDouble()).ordinal()]++;
        require(counts[Rank.EXPERIENCED.ordinal()] > 79_000
                && counts[Rank.EXPERIENCED.ordinal()] < 81_000, "Local equipment must dominate");
        require(counts[Rank.VETERAN.ordinal()] > 17_000
                && counts[Rank.VETERAN.ordinal()] < 19_000, "Above-location gear must remain possible");
        require(counts[Rank.MASTER.ordinal()] > 1_700
                && counts[Rank.MASTER.ordinal()] < 2_300, "Two-rank jackpots must remain rare");
        require(counts[Rank.LEGEND.ordinal()] == 0, "Level 1 must not roll endgame equipment");
        for (Rank base : Rank.values()) {
            for (double roll : new double[]{0, 0.019999, 0.02, 0.199999, 0.20, 0.999999}) {
                Rank result = StashLootRules.gearRank(base, roll);
                require(result.ordinal() >= base.ordinal() && result.ordinal() <= base.ordinal() + 2,
                        "Rank overflow or below-location equipment");
            }
        }
        for (Rank rank : Rank.values()) {
            for (Category category : List.of(Category.WEAPONS, Category.ARMOR)) {
                var pool = DiscoveryStashLoot.gearOffers(rank, category);
                if (pool.isEmpty() && category == Category.ARMOR && rank == Rank.LEGEND) {
                    // The suit plan deliberately leaves the Legend rank without armour.
                    continue;
                }
                require(!pool.isEmpty(), "Empty equipment tier: " + rank + " / " + category);
                require(pool.stream().allMatch(offer -> offer.minRank() == rank
                        && offer.category() == category && (category == Category.ARMOR || offer.gunId() != null)),
                        "Mixed equipment ranks or ammunition in the gear roll");
            }
        }
        for (double invalid : new double[]{-0.1, 1, Double.NaN, Double.POSITIVE_INFINITY}) {
            try {
                StashLootRules.gearRank(local, invalid);
                throw new AssertionError("Invalid loot roll accepted");
            } catch (IllegalArgumentException expected) { }
        }
    }

    private static void checkState() {
        CompoundTag state = new CompoundTag();
        ListTag caches = RaidStashState.caches(state);
        for (int i = 0; i < StashLootRules.MAX_STASHES; i++) {
            require(RaidStashState.canAdd(state), "Reward budget closed too early");
            CompoundTag cache = new CompoundTag();
            cache.putString("Id", "cache-" + i);
            cache.putString("SourceId", "npc-" + i);
            cache.putLong("Cache", -1_000_000L + i);
            caches.add(cache);
        }
        require(!RaidStashState.canAdd(state), "Too many rewards in one raid");
        var first = RaidStashState.find(state, "cache-0");
        first.putBoolean("Found", true);
        require(!RaidStashState.canAdd(state), "Searching a cache must not replenish the budget");
        require(!RaidStashState.find(state, "cache-1").getBoolean("Found"), "Searching one cache finished another");
        require(RaidStashState.forSource(state, "npc-0") == first, "Reloading the same body must reuse its cache");
        RaidStashState.bindSource(state, "duplicate-npc", "cache-0");
        RaidStashState.bindSource(state, "duplicate-npc", "cache-1");
        require(RaidStashState.forSource(state, "duplicate-npc") == first,
                "A repeated body or duplicate clue created a different cache");
        require(RaidStashState.forSource(state, "").isEmpty(), "Unknown NPC must not reuse an unrelated cache");
        require(RaidStashState.reserved(state, -1_000_000L), "An already searched cache cannot be reused");
        require(!RaidStashState.reserved(state, 123L), "An unused crate was reserved");
        CompoundTag saved = state.copy();
        require(RaidStashState.forSource(saved, "duplicate-npc").getString("Id").equals("cache-0"),
                "Duplicate-clue binding lost on save");
        require(RaidStashState.caches(saved).size() == 4
                && RaidStashState.find(saved, "cache-0").getBoolean("Found")
                && !RaidStashState.find(saved, "cache-1").getBoolean("Found"), "Independent cache state lost on save");
        require(RaidStashState.find(state, "unknown").isEmpty(), "Unknown PDA ID must not authorize a cache");
        CompoundTag legacy = new CompoundTag();
        legacy.putBoolean("HasCache", true);
        legacy.putLong("Cache", 234L);
        legacy.putInt("AreaX", -40);
        legacy.putInt("AreaZ", 56);
        legacy.putBoolean("Revealed", true);
        var migrated = RaidStashState.find(legacy, "");
        require(migrated.getLong("Cache") == 234L && migrated.getInt("AreaX") == -40
                && migrated.getBoolean("Revealed"), "Old PDA lost its cache during migration");
        require(RaidStashState.caches(legacy).size() == 1, "Legacy migration duplicated rewards");
        require(RaidStashState.find(legacy, RaidStashState.LEGACY_ID) == migrated, "Old identity changed");
    }

    private static void checkWire() {
        roundTrip(SyncRaidIntelPacket.empty());
        List<SyncRaidIntelPacket.CacheView> views = new ArrayList<>();
        views.add(new SyncRaidIntelPacket.CacheView("hidden", 0, 0, 0, false, 1));
        views.add(new SyncRaidIntelPacket.CacheView("visible", -220, 514, 40, false, 1));
        views.add(new SyncRaidIntelPacket.CacheView("searched", 0, 0, 0, true, 1));
        views.add(new SyncRaidIntelPacket.CacheView("another", 210, -560, 40, false, 1));
        var snapshot = new SyncRaidIntelPacket("raid-a", "minecraft:overworld", views);
        views.clear();
        require(snapshot.caches().size() == 4, "Mutable source list corrupted the map snapshot");
        roundTrip(snapshot);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeUtf("raid-a");
            buffer.writeUtf("minecraft:overworld");
            buffer.writeVarInt(5);
            try {
                SyncRaidIntelPacket.decode(buffer);
                throw new AssertionError("Oversized map packet accepted");
            } catch (IllegalArgumentException expected) { }
        } finally {
            buffer.release();
        }
    }

    private static void roundTrip(SyncRaidIntelPacket packet) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SyncRaidIntelPacket.encode(packet, buffer);
            require(packet.equals(SyncRaidIntelPacket.decode(buffer)) && !buffer.isReadable(),
                    "Cache identities or map areas changed in transit");
        } finally {
            buffer.release();
        }
    }

    private static void require(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
}
