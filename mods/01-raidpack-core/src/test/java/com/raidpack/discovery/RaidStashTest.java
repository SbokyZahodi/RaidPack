package com.raidpack.discovery;

import com.raidpack.content.discovery.DiscoveryStashLoot;
import com.raidpack.extraction.RaidStashState;
import com.raidpack.network.SyncRaidIntelPacket;
import com.raidpack.pda.QuestLocation;
import com.raidpack.pda.RatingProgression.Rank;
import com.raidpack.trade.ProjectYTradeCatalog.Category;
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
        checkVaultSafeRules();
        checkAttachmentOdds();
        checkUniqueGunOdds();
        checkState();
        checkHintDistribution();
        checkWire();
        System.out.println("Raid stashes: loot rank distribution, vault safe haul, attachment slot odds, "
                + "catalog pools, independent saves, legacy migration, NPC identity, clue distribution and "
                + "map packets passed (no game started).");
    }

    private static void checkLootRanks() {
        Rank local = StashLootRules.locationRank(QuestLocation.AGROPROM);
        require(local == Rank.EXPERIENCED, "Stashes must follow Agroprom's gear rank");
        for (QuestLocation location : List.of(QuestLocation.AGROPROM, QuestLocation.CORDON)) {
            require(DiscoveryStashLoot.existingGearExceedsCeiling(location, "tacz:ak47", null),
                    "A veteran gun in ordinary crate loot must not bypass the T1 stash ceiling");
            require(!DiscoveryStashLoot.existingGearExceedsCeiling(location, "tacz:m870", null),
                    "Experienced crate weapons must remain eligible for T1 stashes");
            for (var offer : com.raidpack.trade.ProjectYTradeCatalog.all()) {
                if (offer.category() == Category.ARMOR && offer.minRank().ordinal() > local.ordinal()) {
                    require(DiscoveryStashLoot.existingGearExceedsCeiling(location, null, offer.itemId()),
                            "Higher-tier armor in ordinary crate loot bypassed the T1 ceiling");
                }
            }
        }
        require(!DiscoveryStashLoot.existingGearExceedsCeiling(QuestLocation.SVALKA, "tacz:ak47", null),
                "Higher-level crate selection must remain unchanged");
        for (QuestLocation location : QuestLocation.values()) {
            Random rolls = new Random(20261103);
            for (int i = 0; i < 100_000; i++) {
                double roll = rolls.nextDouble();
                Rank result = StashLootRules.gearRank(location, roll);
                if (location.level() == 1) {
                    require(result.ordinal() <= Rank.EXPERIENCED.ordinal(),
                            "Level-one stash rolled veteran/master gear: " + location);
                } else {
                    require(result == StashLootRules.gearRank(StashLootRules.locationRank(location), roll),
                            "Higher-level stash balance changed: " + location);
                }
            }
            for (double roll : new double[]{0, Math.nextDown(0.02D), 0.02D,
                    Math.nextDown(0.20D), 0.20D, Math.nextDown(1.0D)}) {
                if (location.level() == 1) {
                    require(StashLootRules.gearRank(location, roll) == Rank.EXPERIENCED,
                            "Level-one ceiling failed at bonus boundary: " + location);
                }
            }
        }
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

    /** Registry-free part of the vault safe: odds, location rank and the rouble target. */
    private static void checkVaultSafeRules() {
        require(DiscoveryStashLoot.VAULT_ARMOR_CHANCE == 0.30D
                        && DiscoveryStashLoot.VAULT_WEAPON_CHANCE == 0.30D
                        && DiscoveryStashLoot.VAULT_DEVICE_CHANCE == 0.30D,
                "Vault safe armour, weapon and device rolls must stay at 30% each");
        require(DiscoveryStashLoot.VAULT_DEVICE_IDS.containsAll(List.of(
                        "raidpack:detector_otklik", "raidpack:detector_radar", "raidpack:makeshift_nvg")),
                "Every vault device must keep its own independent roll");
        require(DiscoveryStashLoot.VAULT_VALUABLES_MIN == 75_000
                        && DiscoveryStashLoot.VAULT_VALUABLES_SPAN == 75_001,
                "Vault safe valuables must target 75 000-150 000 roubles");
        require(DiscoveryStashLoot.VAULT_UNIQUE_GUN_CHANCE == 0.20D,
                "Vault weapons must become unique 20% of the time");
        require(DiscoveryStashLoot.VAULT_UNIQUE_GUN_CHANCE != StashLootRules.UNIQUE_GUN_CHANCE,
                "The vault safe must not share the ordinary unique gun rate");
        require(DiscoveryStashLoot.vaultGearRank(QuestLocation.AGROPROM) == Rank.EXPERIENCED,
                "The Agroprom vault safe must roll gear of its own location rank");
        for (QuestLocation location : QuestLocation.values()) {
            require(DiscoveryStashLoot.vaultGearRank(location) == StashLootRules.locationRank(location),
                    "Vault safe gear rank drifted from its location: " + location);
        }
        require(DiscoveryStashLoot.vaultGearRank(null)
                        == DiscoveryStashLoot.vaultGearRank(QuestLocation.AGROPROM),
                "A missing location must keep the Agroprom vault haul");
        require(DiscoveryStashLoot.vaultGearRank(QuestLocation.SVALKA) == Rank.VETERAN,
                "A higher-level vault safe must roll its own location rank");
    }

    private static void checkUniqueGunOdds() {
        require(StashLootRules.UNIQUE_GUN_CHANCE == 0.10D, "Unique guns replace 10% of gun rewards");
        require(StashLootRules.uniqueGunHits(0) && StashLootRules.uniqueGunHits(Math.nextDown(0.10D)),
                "Unique roll must include the full winning interval");
        for (double roll : new double[]{0.10D, 0.99D, -0.1D, Double.NaN, Double.POSITIVE_INFINITY}) {
            require(!StashLootRules.uniqueGunHits(roll), "Invalid or losing unique roll must not win");
        }
        Random random = new Random(20261101);
        int weapons = 0, unique = 0;
        for (int i = 0; i < 1_000_000; i++) {
            if (random.nextDouble() < StashLootRules.GUN_CHANCE) {
                weapons++;
                if (StashLootRules.uniqueGunHits(random.nextDouble())) unique++;
            }
        }
        require(weapons > 248_000 && weapons < 252_000, "Overall weapon frequency changed");
        require(unique > 24_000 && unique < 26_000, "Unique frequency must be 2.5% per stash");
    }

    private static void checkAttachmentOdds() {
        require(StashLootRules.ATTACHMENT_SLOT_CHANCE == 0.10D,
                "Every supported attachment slot must keep a 10% chance");
        require(StashLootRules.attachmentSlotHits(0.0D), "The first roll of the range must win");
        require(StashLootRules.attachmentSlotHits(0.099999_9D),
                "The roll just below the threshold must win");
        require(!StashLootRules.attachmentSlotHits(0.10D), "The threshold itself must already lose");
        require(!StashLootRules.attachmentSlotHits(0.5D)
                && !StashLootRules.attachmentSlotHits(0.999_999_9D), "Ordinary rolls must never win");
        for (double invalid : new double[]{-0.1D, Double.NaN, Double.POSITIVE_INFINITY}) {
            require(!StashLootRules.attachmentSlotHits(invalid),
                    "Invalid attachment roll must not win: " + invalid);
        }

        Random random = new Random(20261031);
        int rolls = 2_000_000;
        int wins = 0;
        for (int i = 0; i < rolls; i++) {
            if (StashLootRules.attachmentSlotHits(random.nextDouble())) wins++;
        }
        // Expected 200 000; the window is about four standard deviations wide.
        require(wins > 198_000 && wins < 202_000,
                "Attachment slot rate drifted away from 10%: " + wins + " wins in " + rolls);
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

    private static void checkHintDistribution() {
        CompoundTag state = new CompoundTag();
        ListTag caches = RaidStashState.caches(state);
        for (int i = 0; i < 3; i++) {
            CompoundTag cache = new CompoundTag();
            cache.putString("Id", "hint-" + i);
            cache.putString("SourceId", "npc-" + i);
            caches.add(cache);
        }
        require(RaidStashState.claim(state, "npc-0") == RaidStashState.Claim.BODY,
                "A body with its own stash must reuse it");
        require(RaidStashState.claim(state, "") == RaidStashState.Claim.NEW,
                "A clue within the budget must earn its own stash");
        var first = RaidStashState.leastHinted(state);
        require(first.getString("Id").equals("hint-0") && RaidStashState.hints(first) == 0,
                "The first shared clue must start on a stash without hints");
        RaidStashState.addHint(first);
        require(RaidStashState.hints(RaidStashState.find(state, "hint-0")) == 1, "A clue was not counted");
        require(RaidStashState.leastHinted(state).getString("Id").equals("hint-1"),
                "A second shared clue must not pile onto the same stash");
        RaidStashState.addHint(RaidStashState.leastHinted(state));
        RaidStashState.addHint(RaidStashState.leastHinted(state));
        RaidStashState.addHint(RaidStashState.leastHinted(state));
        require(RaidStashState.hints(RaidStashState.find(state, "hint-0")) == 2
                && RaidStashState.hints(RaidStashState.find(state, "hint-1")) == 1
                && RaidStashState.hints(RaidStashState.find(state, "hint-2")) == 1,
                "Shared clues must spread over stashes instead of stacking on one");
        RaidStashState.find(state, "hint-2").putBoolean("Found", true);
        require(RaidStashState.leastHinted(state).getString("Id").equals("hint-1"),
                "A searched stash must not receive new clues");
        for (int i = 0; i < 3; i++) RaidStashState.find(state, "hint-" + i).putBoolean("Found", true);
        require(RaidStashState.leastHinted(state).isEmpty(), "A searched stash was offered again");
        CompoundTag trapState = new CompoundTag();
        CompoundTag trap = new CompoundTag();
        trap.putString("Id", "trap-0");
        trap.putBoolean("Trap", true);
        RaidStashState.caches(trapState).add(trap);
        require(RaidStashState.leastHinted(trapState).isEmpty(), "A trap stash must not receive shared clues");
        CompoundTag saved = state.copy();
        require(RaidStashState.hints(RaidStashState.find(saved, "hint-0")) == 2
                && RaidStashState.hints(RaidStashState.find(saved, "hint-1")) == 1, "Hint counters lost on save");
        CompoundTag legacy = new CompoundTag();
        legacy.putBoolean("HasCache", true);
        legacy.putLong("Cache", 99L);
        require(RaidStashState.hints(RaidStashState.caches(legacy).getCompound(0)) == 0,
                "A migrated stash must start without hints");
        CompoundTag full = new CompoundTag();
        ListTag fullCaches = RaidStashState.caches(full);
        for (int i = 0; i < StashLootRules.MAX_STASHES; i++) {
            CompoundTag cache = new CompoundTag();
            cache.putString("Id", "full-" + i);
            cache.putLong("Cache", i);
            fullCaches.add(cache);
        }
        require(RaidStashState.claim(full, "") == RaidStashState.Claim.SHARED,
                "An exhausted budget must share a stash");
        require(RaidStashState.claim(full, "npc-new") == RaidStashState.Claim.SHARED,
                "An exhausted budget must not open a new reward for a new body");
        RaidStashState.bindSource(full, "npc-duplicate", "full-0");
        require(RaidStashState.claim(full, "npc-duplicate") == RaidStashState.Claim.BODY,
                "A repeated clue must reuse its already bound stash");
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
