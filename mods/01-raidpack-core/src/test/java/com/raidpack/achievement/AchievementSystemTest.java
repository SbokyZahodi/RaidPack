package com.raidpack.achievement;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.raidpack.armor.ArmorProfile;
import com.raidpack.armor.ArmorProgression;
import com.raidpack.armor.ArmorStats;
import com.raidpack.network.ShowAchievementUnlockedPacket;
import com.raidpack.network.SyncAchievementsPacket;
import com.raidpack.pda.RatingProgression;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Offline verification for the 20-achievement catalog, state rules, packets and assets. */
public final class AchievementSystemTest {
    public static void main(String[] args) throws Exception {
        verifyCatalogAndResources();
        verifyExtractionAndStreak();
        verifyTieredAchievements();
        verifyConditionalExtractions();
        verifyNbtRoundTripAndCopy();
        verifyPackets();
        verifyArmorFullUpgradeRule();
        verifyMoneyBagBalanceRule();
        System.out.println("AchievementSystemTest OK (" + AchievementCatalog.all().size() + " achievements)");
    }

    private static void verifyCatalogAndResources() throws Exception {
        List<AchievementCatalog.Definition> all = AchievementCatalog.all();
        require(all.size() == 21, "expected exactly 21 achievements, got " + all.size());

        Path resRoot = Path.of("../mods/01-raidpack-core/src/main/resources/assets/raidpack");
        JsonObject ru = JsonParser.parseString(Files.readString(resRoot.resolve("lang/ru_ru.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject en = JsonParser.parseString(Files.readString(resRoot.resolve("lang/en_us.json"), StandardCharsets.UTF_8)).getAsJsonObject();

        for (AchievementCatalog.Category cat : AchievementCatalog.Category.values()) {
            require(ru.has(cat.titleKey()), "missing ru key: " + cat.titleKey());
            require(en.has(cat.titleKey()), "missing en key: " + cat.titleKey());
        }
        for (AchievementCatalog.Definition def : all) {
            require(AchievementCatalog.find(def.id()) == def, "lookup mismatch for " + def.id());
            Path png = resRoot.resolve("textures/gui/pda/achievements/" + def.id() + ".png");
            Path meta = resRoot.resolve("textures/gui/pda/achievements/" + def.id() + ".png.mcmeta");
            require(Files.isRegularFile(png) && Files.size(png) > 100, "missing icon PNG: " + png);
            require(Files.isRegularFile(meta), "missing icon mcmeta: " + meta);
            require(ru.has(def.titleKey()) && ru.has(def.descriptionKey()), "missing ru strings for " + def.id());
            require(en.has(def.titleKey()) && en.has(def.descriptionKey()), "missing en strings for " + def.id());
        }
        JsonObject sounds = JsonParser.parseString(Files.readString(resRoot.resolve("sounds.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        require(sounds.has("notification_achievement"), "missing notification_achievement entry in sounds.json");
        Path soundOgg = resRoot.resolve("sounds/notification/achievement_unlocked.ogg");
        require(Files.isRegularFile(soundOgg) && Files.size(soundOgg) > 1000, "missing achievement sound OGG: " + soundOgg);
    }

    private static void verifyExtractionAndStreak() {
        AchievementState state = new AchievementState();
        var plain = new AchievementState.ExtractionCheck(false, false, false, false, 0, 4, 0L);

        List<AchievementState.Unlock> first = state.settleExtraction(plain, 1000L);
        require(first.size() == 1 && first.get(0).id().equals(AchievementCatalog.FIRST_EXTRACTION),
                "first extraction unlocks first_extraction only");
        require(state.extractionStreak() == 1, "streak should be 1");

        // Three more extractions -> streak 4 (not yet 5), then death resets streak.
        for (int i = 0; i < 3; i++) {
            require(state.settleExtraction(plain, 2000L + i).isEmpty(), "no extra unlocks at streak " + (i + 2));
        }
        require(state.extractionStreak() == 4, "streak should be 4");
        require(!state.entry(AchievementCatalog.LUCKY_STREAK).unlocked(), "streak 4 does not unlock lucky_streak");

        state.resetStreak();
        require(state.extractionStreak() == 0, "death resets streak");
        require(state.entry(AchievementCatalog.LUCKY_STREAK).progress() == 0, "locked streak display resets");

        // Five consecutive extractions unlock lucky_streak.
        for (int i = 1; i <= 4; i++) {
            state.settleExtraction(plain, 3000L + i);
            require(!state.entry(AchievementCatalog.LUCKY_STREAK).unlocked(), "not unlocked at " + i);
        }
        List<AchievementState.Unlock> fifth = state.settleExtraction(plain, 4000L);
        require(fifth.stream().anyMatch(u -> u.id().equals(AchievementCatalog.LUCKY_STREAK)),
                "5th consecutive extraction unlocks lucky_streak");

        // Dying after unlocking keeps lucky_streak unlocked.
        state.resetStreak();
        require(state.entry(AchievementCatalog.LUCKY_STREAK).unlocked(), "unlocked lucky_streak stays unlocked after death");
    }

    private static void verifyTieredAchievements() {
        AchievementState state = new AchievementState();
        var plain = new AchievementState.ExtractionCheck(false, false, false, false, 0, 4, 0L);

        for (int i = 1; i <= 100; i++) {
            List<AchievementState.Unlock> unlocks = state.settleExtraction(plain, 10_000L + i);
            boolean hitWontDie = unlocks.stream().anyMatch(u -> u.id().equals(AchievementCatalog.WONT_DIE_HERE));
            if (i == 10 || i == 35 || i == 100) {
                require(hitWontDie, "expected wont_die_here tier unlock at extraction " + i);
            } else {
                require(!hitWontDie, "unexpected wont_die_here unlock at extraction " + i);
            }
        }
        require(state.entry(AchievementCatalog.WONT_DIE_HERE).unlockedTier() == 3, "wont_die_here reached tier III");

        // Contracts: 10 / 35 / 75
        for (int i = 1; i <= 75; i++) {
            List<AchievementState.Unlock> unlocks = state.addProgress(AchievementCatalog.MERCENARY, 1, 20_000L + i);
            if (i == 10 || i == 35 || i == 75) {
                require(unlocks.size() == 1 && unlocks.get(0).id().equals(AchievementCatalog.MERCENARY),
                        "expected mercenary tier at " + i);
            } else {
                require(unlocks.isEmpty(), "unexpected mercenary unlock at " + i);
            }
        }
        require(state.entry(AchievementCatalog.MERCENARY).unlockedTier() == 3, "mercenary reached tier III");
    }

    private static void verifyConditionalExtractions() {
        AchievementState state = new AchievementState();

        // Just under thresholds must not unlock.
        var almost = new AchievementState.ExtractionCheck(true, false, false, false, 3, 1, 249_999L);
        state.settleExtraction(almost, 100L);
        require(!state.entry(AchievementCatalog.ON_A_PRAYER).unlocked(), "critical HP without infection must not unlock");
        require(!state.entry(AchievementCatalog.CLEAN_WORK).unlocked(), "3/4 assignments must not unlock");
        require(!state.entry(AchievementCatalog.BIG_SCORE).unlocked(), "249 999 must not unlock big_score");
        require(!state.entry(AchievementCatalog.BLOWOUT_SURVIVOR).unlocked(), "no blowout strike");
        require(!state.entry(AchievementCatalog.IS_THAT_FOR_ME).unlocked(), "no airdrop");
        require(!state.entry(AchievementCatalog.BY_A_TIP).unlocked(), "no tip stash");

        // Exact thresholds + active raid flags unlock everything cleanly.
        state.beginRaid();
        state.markBlowoutStruck();
        state.markAirdropLooted();
        state.markTipStashOpened();
        var full = new AchievementState.ExtractionCheck(true, true, true, true, 4, 0, 250_000L);
        List<AchievementState.Unlock> unlocks = state.settleExtraction(full, 200L);
        for (String expected : List.of(
                AchievementCatalog.BLOWOUT_SURVIVOR,
                AchievementCatalog.ON_A_PRAYER,
                AchievementCatalog.MY_EYES,
                AchievementCatalog.LEGENDARY_FIND,
                AchievementCatalog.CLEAN_WORK,
                AchievementCatalog.BIG_SCORE,
                AchievementCatalog.IS_THAT_FOR_ME,
                AchievementCatalog.BY_A_TIP)) {
            require(unlocks.stream().anyMatch(u -> u.id().equals(expected)), "expected unlock: " + expected);
        }
        // Transient flags are cleared after settlement.
        require(!state.blowoutStruck() && !state.airdropLooted() && !state.tipStashOpened(),
                "raid flags must clear on settlement");
    }

    private static void verifyNbtRoundTripAndCopy() {
        AchievementState state = new AchievementState();
        state.unlock(AchievementCatalog.RETIRED_COLONEL, 123456L);
        state.addProgress(AchievementCatalog.MERCENARY, 12, 234567L);
        state.markBlowoutStruck();

        CompoundTag playerOriginal = new CompoundTag();
        playerOriginal.put(AchievementState.ROOT_KEY, state.save());

        CompoundTag playerClone = new CompoundTag();
        AchievementState.copy(playerOriginal, playerClone);

        AchievementState restored = AchievementState.load(playerClone.getCompound(AchievementState.ROOT_KEY));
        require(restored.entry(AchievementCatalog.RETIRED_COLONEL).unlocked(), "retired_colonel persisted");
        require(restored.entry(AchievementCatalog.RETIRED_COLONEL).unlockedAtMillis() == 123456L, "timestamp persisted");
        require(restored.entry(AchievementCatalog.MERCENARY).progress() == 12, "mercenary progress persisted");
        require(restored.entry(AchievementCatalog.MERCENARY).unlockedTier() == 1, "mercenary tier persisted");
        require(restored.blowoutStruck(), "active raid blowout flag persisted across restart");
    }

    private static void verifyPackets() {
        AchievementState state = new AchievementState();
        state.unlock(AchievementCatalog.BLUE_TAPE, 55555L);
        state.addProgress(AchievementCatalog.WONT_DIE_HERE, 35, 66666L);

        FriendlyByteBuf buf1 = new FriendlyByteBuf(Unpooled.buffer());
        SyncAchievementsPacket.encode(SyncAchievementsPacket.fromState(state), buf1);
        SyncAchievementsPacket decodedSync = SyncAchievementsPacket.decode(buf1);
        require(decodedSync.entries().get(AchievementCatalog.BLUE_TAPE).unlocked(), "sync packet preserves blue_tape");
        require(decodedSync.entries().get(AchievementCatalog.WONT_DIE_HERE).unlockedTier() == 2,
                "sync packet preserves tier II");

        FriendlyByteBuf buf2 = new FriendlyByteBuf(Unpooled.buffer());
        ShowAchievementUnlockedPacket.encode(new ShowAchievementUnlockedPacket(AchievementCatalog.MERCENARY, 2), buf2);
        ShowAchievementUnlockedPacket decodedToast = ShowAchievementUnlockedPacket.decode(buf2);
        require(AchievementCatalog.MERCENARY.equals(decodedToast.achievementId()) && decodedToast.tier() == 2,
                "toast packet round-trip");
    }

    private static void verifyArmorFullUpgradeRule() {
        ArmorProfile novice = new ArmorProfile("test_novice", ArmorProfile.SuitClass.CLOTHING,
                ArmorProfile.Breathing.NONE, RatingProgression.Rank.NOVICE,
                new ArmorStats(100, 0.1F, 0.1F, 0, 0, 0, 0), true);
        require(!ArmorProgression.isFullyUpgraded(novice, ArmorProgression.State.EMPTY), "unupgraded suit is false");
        require(!ArmorProgression.isFullyUpgraded(novice, new ArmorProgression.State(0, 0, 0, 2, 0, 0, 0)),
                "tier 2 utility is not fully upgraded");
        require(ArmorProgression.isFullyUpgraded(novice, new ArmorProgression.State(0, 0, 0, 3, 0, 0, 1)),
                "tier 3 utility novice suit is fully upgraded");

        ArmorProfile combat = new ArmorProfile("test_combat", ArmorProfile.SuitClass.COMBAT,
                ArmorProfile.Breathing.FILTER, RatingProgression.Rank.VETERAN,
                new ArmorStats(300, 0.6F, 0.4F, 0.2F, 0.2F, 0.2F, 0.1F), true);
        require(!ArmorProgression.isFullyUpgraded(combat, new ArmorProgression.State(3, 2, 3, 3, 0, 0, 0)),
                "mutants tier 2 leaves combat suit incomplete");
        require(ArmorProgression.isFullyUpgraded(combat, new ArmorProgression.State(3, 3, 3, 3, 1, 0, 1)),
                "all 4 branches at tier 3 is fully upgraded");
    }

    private static void verifyMoneyBagBalanceRule() {
        AchievementState state = new AchievementState();
        require(state.setProgress(AchievementCatalog.MONEY_BAG, 500_000, 100L).isEmpty(),
                "500 000 ₽ must not unlock money_bag");
        require(state.entry(AchievementCatalog.MONEY_BAG).progress() == 500_000,
                "progress reflects current balance while locked");

        // Spending money lowers progress until the achievement is actually unlocked.
        require(state.setProgress(AchievementCatalog.MONEY_BAG, 200_000, 200L).isEmpty(),
                "spending must not unlock money_bag");
        require(state.entry(AchievementCatalog.MONEY_BAG).progress() == 200_000,
                "progress drops when balance drops before unlock");

        // Reaching 1 000 000 ₽ unlocks money_bag permanently.
        List<AchievementState.Unlock> unlocks = state.setProgress(AchievementCatalog.MONEY_BAG, 1_000_000, 300L);
        require(unlocks.size() == 1 && unlocks.get(0).id().equals(AchievementCatalog.MONEY_BAG),
                "1 000 000 ₽ unlocks money_bag");

        // Spending after unlocking never revokes the achievement.
        require(state.setProgress(AchievementCatalog.MONEY_BAG, 50_000, 400L).isEmpty(),
                "no duplicate unlock after spending");
        require(state.entry(AchievementCatalog.MONEY_BAG).unlocked(),
                "money_bag stays unlocked after spending money");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
