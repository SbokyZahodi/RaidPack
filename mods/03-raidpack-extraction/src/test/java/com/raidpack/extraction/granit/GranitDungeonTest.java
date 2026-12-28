package com.raidpack.extraction.granit;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.raidpack.ai.RaidSquadDirector;
import com.raidpack.ai.SquadRank;
import com.raidpack.ai.compat.tacznpcs.NpcFactions;
import com.raidpack.ai.events.RaidEventRules;
import com.raidpack.ai.mutant.UndergroundMutantDirector;
import com.raidpack.anomalies.AnomalyType;
import com.raidpack.content.TradeLootContent;
import com.raidpack.infection.InfectionDose;
import com.raidpack.infection.InfectionTier;
import com.raidpack.network.RaidTransitionPacket;
import com.raidpack.trade.ProjectYFenceCatalog;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Framework-free unit tests for the Granit underground raid instance:
 * 30-minute timer pause/resume arithmetic, 3-level floor mapping, Bio safe-pocket
 * carving, shootable psi-emitter decay and barrier tier step-down, subterranean
 * fauna constraints (zero dogs), and Report fence pricing (250 000 RUB).
 */
public final class GranitDungeonTest {
    public static void main(String[] args) {
        testTimerPauseAndResume();
        testTotalRaidDurationAndEventPauseShift();
        testLevelMappingAndBounds();
        testBioZonesAndSafePockets();
        testBioProximityEarlyWarning();
        testPsiEmittersAndBarriers();
        testSubterraneanFaunaAndAnomalies();
        testNpcAndMutantProtocolContracts();
        testRandomizedZombifiedHordePlanning();
        testLootCapsAndClamping();
        testQuickTestLoadoutConstants();
        testTitleFontGlyphCoverageAndNotifications();
        testBulkheadAudioAssetsAndTransitions();
        testReportPriceConstant();
        System.out.println("GranitDungeonTest: ALL CHECKS PASSED.");
    }

    private static void testTimerPauseAndResume() {
        check(GranitDungeonLayout.DUNGEON_DURATION_TICKS == 30L * 60L * 20L,
                "Dungeon instance timer must be exactly 30 minutes (36000 ticks)");
        long agropromDeadline = 100_000L;
        long enterTime = 88_000L;
        long paused = GranitDungeonLayout.computePausedRemaining(agropromDeadline, enterTime);
        check(paused == 12_000L, "Paused Agroprom remaining ticks must equal 12000, got " + paused);
        long exitTime = enterTime + 15_000L;
        long resumed = GranitDungeonLayout.computeResumedDeadline(exitTime, paused);
        check(resumed == exitTime + 12_000L, "Resumed deadline must preserve exact remaining Agroprom ticks");
        check(GranitDungeonLayout.computePausedRemaining(500L, 1000L) == 0L,
                "Past deadline clamps cleanly to zero");
    }

    private static void testTotalRaidDurationAndEventPauseShift() {
        long nominal = 24_000L; // 20 min surface raid
        // Case A: 5 min on surface (6000), 10 min in Granit (12000), exited, 5 min more on surface -> 20 min total (24000)
        int afterExit = GranitDungeonLayout.computeTotalRaidDurationTicks(
                nominal, 100_000L + 12_000L, 100_000L, false, 0L, 0L, 12_000L);
        check(afterExit == 24_000, "Total duration after exiting Granit must be 24000 ticks, got " + afterExit);

        // Case B: 5 min on surface (pausedRemaining = 18000), died after 10 min inside Granit (enterTick=50000, now=62000)
        int diedInside = GranitDungeonLayout.computeTotalRaidDurationTicks(
                nominal, 40_000L, 62_000L, true, 18_000L, 50_000L, 0L);
        check(diedInside == 18_000, "Total duration when dying inside Granit must be 18000 ticks, got " + diedInside);

        // Surface RaidEventRules pause shift: shifted schedule & assistance remain valid after underground trip
        RaidEventRules.Schedule sched = new RaidEventRules.Schedule(RaidEventRules.Channel.AIRDROP, 1000L, () -> 0);
        long before = sched.nextCheck();
        sched.shift(12_000L);
        check(sched.nextCheck() == before + 12_000L, "Schedule.shift must advance nextCheck by pause duration");
        RaidEventRules.Schedule prepop = new RaidEventRules.Schedule(RaidEventRules.Channel.HOTZONE, 1000L, () -> 0);
        prepop.shift(12_000L);
        check(prepop.nextCheck() == Long.MAX_VALUE, "Prepopulated schedule must not overflow Long.MAX_VALUE");

        UUID evidence = UUID.randomUUID();
        RaidEventRules.Assistance assist = new RaidEventRules.Assistance(evidence, 5000L);
        assist.shift(10_000L);
        check(assist.claim(evidence, 12_000L), "Shifted Assistance evidence must still be claimable after dungeon pause");
    }

    private static void testLevelMappingAndBounds() {
        check(GranitDungeonLayout.levelOfY(44) == 1, "Y=44 belongs to Level I");
        check(GranitDungeonLayout.levelOfY(30) == 2, "Y=30 belongs to Level II");
        check(GranitDungeonLayout.levelOfY(26) == 2, "Y=26 (Bio-Theater sunken floor) belongs to Level II");
        check(GranitDungeonLayout.levelOfY(-4) == 3, "Y=-4 (Catastrophe Hall) belongs to Level III");
        check(GranitDungeonLayout.levelOfY(-2) == 3, "Y=-2 (Adjoining Archive) belongs to Level III");
        check(GranitDungeonLayout.isInsideDungeon(GranitDungeonLayout.ARCHIVE_REPORT_SAFE_POS),
                "Archive report safe must lie inside dungeon bounds");
        check(GranitDungeonLayout.isInsideDungeon(GranitDungeonLayout.SHORTCUT_DOOR_POS),
                "One-way shortcut door must lie inside dungeon bounds");
        check(GranitDungeonLayout.isAgropromEntryBulkhead(new net.minecraft.core.BlockPos(-5474, 68, 2068)),
                "Agroprom bulkhead center must be recognized");
        check(GranitDungeonLayout.isDungeonExitBulkhead(new net.minecraft.core.BlockPos(-5864, 45, 1773)),
                "Dungeon exit bulkhead center must be recognized");
        // Ensure complete spatial isolation outside Agroprom raid_boundary (X >= -5603, Z >= 2036).
        check(GranitDungeonLayout.DUNGEON_BOUNDS.maxX() < -5603 && GranitDungeonLayout.DUNGEON_BOUNDS.maxZ() < 2036,
                "Granit dungeon bounds must sit strictly outside Agroprom raid_boundary");
    }

    private static void testBioZonesAndSafePockets() {
        // Level I Bio-Gallery (packed with chemical barrels & biohazard drums) -> Tier 2 Bio
        InfectionDose l1Bio = GranitDungeonLayout.bioDoseAt(-5864.5, 44.0, 1817.5);
        check(l1Bio != null && l1Bio.tier() == InfectionTier.TIER_2,
                "L1 Bio gallery (chemical barrels) must inflict Tier 2 Bio");

        // Stepping into L1 hermetic filtration pod -> Bio = 0 (null)
        check(GranitDungeonLayout.isInSafePocket(-5850.0, 44.0, 1817.0), "L1 filtration pod must be a Bio safe pocket");
        check(GranitDungeonLayout.bioDoseAt(-5850.0, 44.0, 1817.0) == null,
                "Bio dose inside L1 safe pocket must be null for instant passive detox");

        // Dry vertical transit staircases (L1->L2 Freight-Lift & L2->L3 Cable-Drift) must NEVER inflict Bio!
        check(GranitDungeonLayout.bioDoseAt(-5873.5, 40.0, 1844.5) == null,
                "L1->L2 West lift stairs must be Bio-free");
        check(GranitDungeonLayout.bioDoseAt(-5864.5, 37.0, 1852.5) == null,
                "L1->L2 mid-shaft landing must be Bio-free");
        check(GranitDungeonLayout.bioDoseAt(-5855.5, 33.0, 1844.5) == null,
                "L1->L2 East lift stairs must be Bio-free");
        check(GranitDungeonLayout.bioDoseAt(-5853.5, 21.0, 1770.5) == null,
                "L2->L3 Cable-Drift Flight 1 stairs must be Bio-free");
        check(GranitDungeonLayout.bioDoseAt(-5840.5, 13.0, 1766.5) == null,
                "L2->L3 mid-drift landing must be Bio-free");
        check(GranitDungeonLayout.bioDoseAt(-5853.5, 4.0, 1762.5) == null,
                "L2->L3 Cable-Drift Flight 2 stairs must be Bio-free");

        // Level II Vestibule: center/east transit is clean, west barrel approach is Tier 2, enclosed Med Booth is Bio = 0
        check(GranitDungeonLayout.bioDoseAt(-5864.5, 30.0, 1830.5) == null,
                "L2 Vestibule center arrival must be Bio-free");
        InfectionDose l2VestBarrels = GranitDungeonLayout.bioDoseAt(-5873.5, 30.0, 1828.5);
        check(l2VestBarrels != null && l2VestBarrels.tier() == InfectionTier.TIER_2,
                "L2 West Vestibule chemical-barrel approach must inflict Tier 2 Bio");
        check(GranitDungeonLayout.isInSafePocket(-5882.0, 30.0, 1831.0),
                "L2 enclosed Quarantine Med Booth must be a Bio safe pocket");
        check(GranitDungeonLayout.bioDoseAt(-5882.0, 30.0, 1831.0) == null,
                "L2 Quarantine Med Booth must carve out Bio = 0");

        // Level II Bio-Theater: open shattered-window upper gallery & east aisle are Tier 2, breached cryo-chamber zone is Tier 3!
        InfectionDose l2Obs = GranitDungeonLayout.bioDoseAt(-5881.0, 30.0, 1810.0);
        check(l2Obs != null && l2Obs.tier() == InfectionTier.TIER_2,
                "L2 Bio-Theater upper gallery (shattered window + open stairs) must inflict Tier 2 Bio");
        InfectionDose l2EastAisle = GranitDungeonLayout.bioDoseAt(-5892.0, 26.0, 1810.0);
        check(l2EastAisle != null && l2EastAisle.tier() == InfectionTier.TIER_2,
                "L2 Bio-Theater lower east aisle must inflict Tier 2 Bio");
        InfectionDose l2Breach = GranitDungeonLayout.bioDoseAt(-5904.0, 26.0, 1811.0);
        check(l2Breach != null && l2Breach.tier() == InfectionTier.TIER_3,
                "L2 Bio-Theater breached flooded cryo-chamber epicenter must escalate to Tier 3 Bio");

        // Level III: Entry threshold, SW concrete shelter & elevated Archive are Bio = 0; Outer deck is Tier 2; Core pit is Tier 3
        check(GranitDungeonLayout.bioDoseAt(-5865.5, -4.0, 1772.5) == null,
                "L3 Entry threshold must be Bio = 0");
        InfectionDose l3Outer = GranitDungeonLayout.bioDoseAt(-5865.5, -4.0, 1788.5);
        check(l3Outer != null && l3Outer.tier() == InfectionTier.TIER_2,
                "L3 Catastrophe outer deck must inflict Tier 2 Bio");
        InfectionDose l3Core = GranitDungeonLayout.bioDoseAt(-5882.0, -4.0, 1816.0);
        check(l3Core != null && l3Core.tier() == InfectionTier.TIER_3, "L3 core must inflict Tier 3 Bio");
        check(GranitDungeonLayout.bioDoseAt(-5920.0, -4.0, 1838.0) == null,
                "L3 SW concrete shelter must be Bio = 0");
        check(GranitDungeonLayout.bioDoseAt(-5836.0, -2.0, 1820.0) == null,
                "L3 Adjoining Archive must be Bio = 0");
    }

    private static void testBioProximityEarlyWarning() {
        // Inside L1 Bio gallery -> distance 0.0
        check(GranitDungeonLayout.bioDistanceWithin(-5864.5, 44.0, 1817.5, 3.0D) == 0.0D,
                "Inside Bio zone must report distance 0.0");
        // 2 blocks north of L1 Bio gallery (Z=1805) -> ~2.0 blocks warning
        double nearDist = GranitDungeonLayout.bioDistanceWithin(-5864.5, 44.0, 1803.0, 3.0D);
        check(Double.isFinite(nearDist) && nearDist > 1.5D && nearDist <= 2.5D,
                "Approaching L1 Bio gallery from 2 blocks away must trigger early proximity, got " + nearDist);
        // Hermetic safe pockets & dry transit stairwells must report POSITIVE_INFINITY (silent bio detector)
        check(Double.isInfinite(GranitDungeonLayout.bioDistanceWithin(-5850.0, 44.0, 1817.0, 3.0D)),
                "L1 safe pocket must report infinite Bio proximity");
        check(Double.isInfinite(GranitDungeonLayout.bioDistanceWithin(-5873.5, 40.0, 1844.5, 3.0D)),
                "L1->L2 Freight-Lift stairs must report infinite Bio proximity");
        check(Double.isInfinite(GranitDungeonLayout.bioDistanceWithin(-5864.5, 30.0, 1830.5, 3.0D)),
                "L2 Vestibule center must report infinite Bio proximity");
        check(Double.isInfinite(GranitDungeonLayout.bioDistanceWithin(-5882.0, 30.0, 1831.0, 3.0D)),
                "L2 Quarantine Med Booth must report infinite Bio proximity");
        check(Double.isInfinite(GranitDungeonLayout.bioDistanceWithin(-5853.5, 21.0, 1770.5, 3.0D)),
                "L2->L3 Cable-Drift stairs must report infinite Bio proximity");
        check(Double.isInfinite(GranitDungeonLayout.bioDistanceWithin(-5836.0, -2.0, 1820.0, 3.0D)),
                "L3 Adjoining Archive must report infinite Bio proximity");
        // Outside dungeon -> POSITIVE_INFINITY
        check(Double.isInfinite(GranitDungeonLayout.bioDistanceWithin(-5474.0, 67.0, 2070.0, 3.0D)),
                "Outside dungeon must report infinite Bio proximity");
    }

    private static void testPsiEmittersAndBarriers() {
        check(GranitDungeonLayout.EMITTER_NESTS.size() == 12, "Must define 12 emitter nests (4 per level)");
        check(GranitDungeonLayout.EMITTERS_MIN_L1 == 2 && GranitDungeonLayout.EMITTERS_MAX_L1 == 3,
                "Level I must roll 2-3 active emitters");
        check(GranitDungeonLayout.EMITTERS_MIN_L2 == 2 && GranitDungeonLayout.EMITTERS_MAX_L2 == 3,
                "Level II must roll 2-3 active emitters");
        check(GranitDungeonLayout.EMITTERS_MIN_L3 == 3 && GranitDungeonLayout.EMITTERS_MAX_L3 == 4,
                "Level III must roll 3-4 active emitters");
        check(GranitDungeonLayout.PSI_LEVEL_TIER == InfectionTier.TIER_4,
                "Floor-wide Granit psi grid must use TIER_4 so every suit feels pressure scaled by psi protection");
        check(GranitDungeonLayout.PSI_RATE_LEVEL1_PER_SECOND == 6
                        && GranitDungeonLayout.PSI_RATE_LEVEL2_PER_SECOND == 8
                        && GranitDungeonLayout.PSI_RATE_LEVEL3_PER_SECOND == 10,
                "Floor-wide psi rates must stay tuned for ~2 min to serious buildup (6 / 8 / 10 raw units/sec)");

        // Level I: Entry airlock is clean, stepping past doorway Z=1783 into KPP (Z=1784) immediately hits full L1 Psi!
        Set<String> l1Alive = new HashSet<>(Set.of("l1_psy_barracks_w", "l1_psy_armory_e", "l1_psy_gallery_w"));
        check(GranitDungeonLayout.psiExposureAt(
                        GranitDungeonLayout.DUNGEON_ENTRY_ANCHOR.x(),
                        GranitDungeonLayout.DUNGEON_ENTRY_ANCHOR.y(),
                        GranitDungeonLayout.DUNGEON_ENTRY_ANCHOR.z(), l1Alive) == null,
                "Level I entry airlock spawn must be shielded from Psi");
        var l1KppEntry = GranitDungeonLayout.psiExposureAt(-5864.5, 44.0, 1784.5, l1Alive);
        check(l1KppEntry != null && l1KppEntry.level() == 1
                        && l1KppEntry.ratePerSecond() == GranitDungeonLayout.PSI_RATE_LEVEL1_PER_SECOND
                        && l1KppEntry.tier() == InfectionTier.TIER_4,
                "Stepping out of L1 airlock into KPP must immediately inflict full Level I T4 Psi");

        // Destroying one L1 emitter does NOT clear Psi around that broken emitter or anywhere else on Level I!
        l1Alive.remove("l1_psy_barracks_w");
        var l1AtBrokenEmitter = GranitDungeonLayout.psiExposureAt(-5902.0, 44.0, 1796.0, l1Alive);
        check(l1AtBrokenEmitter != null
                        && l1AtBrokenEmitter.ratePerSecond() == GranitDungeonLayout.PSI_RATE_LEVEL1_PER_SECOND,
                "Destroying 1 of 3 L1 emitters must keep Level I Psi at full strength even beside the broken relay");
        l1Alive.remove("l1_psy_armory_e");
        var l1OneLeft = GranitDungeonLayout.psiExposureAt(-5826.0, 44.0, 1796.0, l1Alive);
        check(l1OneLeft != null
                        && l1OneLeft.ratePerSecond() == GranitDungeonLayout.PSI_RATE_LEVEL1_PER_SECOND,
                "With 1 L1 emitter still alive, Level I Psi must remain at full strength across the entire floor");
        // Destroying the final L1 emitter immediately drops the whole Level I floor to zero!
        l1Alive.remove("l1_psy_gallery_w");
        check(GranitDungeonLayout.psiExposureAt(-5864.5, 44.0, 1784.5, l1Alive) == null
                        && GranitDungeonLayout.psiExposureAt(-5902.0, 44.0, 1796.0, l1Alive) == null
                        && GranitDungeonLayout.psiExposureAt(-5864.5, 44.0, 1837.0, l1Alive) == null,
                "Destroying the final Level I emitter must clear Psi across the entire Level I floor");

        // Level II: full floor (Vestibule, Bio-Theater lower floor, Server Canyon, North Psi-Hub) holds full L2 rate until all L2 emitters fall
        Set<String> l2Alive = new HashSet<>(Set.of("l2_psy_biolab_nw", "l2_psy_server_se"));
        var l2Vestibule = GranitDungeonLayout.psiExposureAt(-5864.0, 30.0, 1830.0, l2Alive);
        var l2Server = GranitDungeonLayout.psiExposureAt(-5830.0, 30.0, 1806.0, l2Alive);
        var l2BioLower = GranitDungeonLayout.psiExposureAt(-5895.0, 26.0, 1810.0, l2Alive);
        check(l2Vestibule != null && l2Vestibule.level() == 2
                        && l2Vestibule.ratePerSecond() == GranitDungeonLayout.PSI_RATE_LEVEL2_PER_SECOND
                        && l2Server != null && l2Server.ratePerSecond() == GranitDungeonLayout.PSI_RATE_LEVEL2_PER_SECOND
                        && l2BioLower != null && l2BioLower.ratePerSecond() == GranitDungeonLayout.PSI_RATE_LEVEL2_PER_SECOND,
                "Active L2 emitters must cover Vestibule, Bio-Theater floor and Server Canyon at full Level II rate");
        l2Alive.remove("l2_psy_server_se");
        check(GranitDungeonLayout.psiExposureAt(-5830.0, 30.0, 1806.0, l2Alive) != null
                        && GranitDungeonLayout.psiExposureAt(-5830.0, 30.0, 1806.0, l2Alive).ratePerSecond()
                        == GranitDungeonLayout.PSI_RATE_LEVEL2_PER_SECOND,
                "Destroying 1 of 2 L2 emitters must keep Server Canyon at full Level II Psi until last L2 emitter falls");
        l2Alive.clear();
        check(GranitDungeonLayout.psiExposureAt(-5830.0, 30.0, 1806.0, l2Alive) == null,
                "Destroying all L2 emitters must clear Level II Psi");

        // Level III: entire Catastrophe Cavern holds full L3 rate until the final L3 emitter is destroyed
        Set<String> l3Alive = new HashSet<>(Set.of("l3_psy_hall_nw", "l3_psy_hall_ne", "l3_psy_hall_sw"));
        var l3Deck = GranitDungeonLayout.psiExposureAt(-5856.0, -4.0, 1816.0, l3Alive);
        check(l3Deck != null && l3Deck.level() == 3
                        && l3Deck.ratePerSecond() == GranitDungeonLayout.PSI_RATE_LEVEL3_PER_SECOND
                        && l3Deck.tier() == InfectionTier.TIER_4,
                "Active L3 emitters must inflict full Level III T4 Psi across Catastrophe Hall");
        l3Alive.remove("l3_psy_hall_sw");
        l3Alive.remove("l3_psy_hall_ne");
        var l3OneLeft = GranitDungeonLayout.psiExposureAt(-5856.0, -4.0, 1842.0, l3Alive);
        check(l3OneLeft != null && l3OneLeft.ratePerSecond() == GranitDungeonLayout.PSI_RATE_LEVEL3_PER_SECOND,
                "With 1 alive L3 emitter, far corner of Catastrophe Hall must stay at full Level III Psi");
        l3Alive.clear();
        check(GranitDungeonLayout.psiExposureAt(-5856.0, -4.0, 1816.0, l3Alive) == null,
                "Destroying all emitters on Level III must clear Catastrophe Hall Psi");

        // Strict cross-level isolation: L3 emitters NEVER leak onto L1/L2, and L1 emitters NEVER leak onto L2/L3
        Set<String> onlyL3 = Set.of("l3_psy_hall_nw");
        check(GranitDungeonLayout.psiExposureAt(-5864.5, 44.0, 1790.0, onlyL3) == null
                        && GranitDungeonLayout.psiExposureAt(-5894.0, 26.0, 1790.0, onlyL3) == null,
                "Level III emitter must never leak Psi onto Level I or Level II");
        Set<String> onlyL1 = Set.of("l1_psy_kpp_s");
        check(GranitDungeonLayout.psiExposureAt(-5864.0, 30.0, 1830.0, onlyL1) == null
                        && GranitDungeonLayout.psiExposureAt(-5882.0, -4.0, 1816.0, onlyL1) == null,
                "Level I emitter must never leak Psi onto Level II or Level III");

        // Bio safe pockets shield Bio ONLY — NOT Psi! Players must either clear the floor's emitters
        // or retreat to the entry airlock (on L1) / a cleared previous level to cool off from Psi.
        Set<String> allEmitters = new HashSet<>();
        for (var nest : GranitDungeonLayout.EMITTER_NESTS) {
            allEmitters.add(nest.id());
        }
        check(GranitDungeonLayout.psiExposureAt(-5864.5, 44.0, 1776.5, allEmitters) == null,
                "L1 entry airlock must shield from Psi");
        check(GranitDungeonLayout.psiExposureAt(-5850.0, 44.0, 1817.0, allEmitters) != null
                        && GranitDungeonLayout.psiExposureAt(-5850.0, 44.0, 1817.0, allEmitters).level() == 1,
                "L1 Bio-Gallery filtration booth must still receive Level I Psi (Bio-only pocket)");
        check(GranitDungeonLayout.psiExposureAt(-5864.0, 37.0, 1852.0, allEmitters) != null
                        && GranitDungeonLayout.psiExposureAt(-5864.0, 37.0, 1852.0, allEmitters).level() == 1,
                "L1->L2 mid-shaft landing must receive Level I Psi while L1 emitters are alive");
        check(GranitDungeonLayout.psiExposureAt(-5882.0, 30.0, 1831.0, allEmitters) != null
                        && GranitDungeonLayout.psiExposureAt(-5882.0, 30.0, 1831.0, allEmitters).level() == 2,
                "L2 quarantine med booth must still receive Level II Psi (Bio-only pocket)");
        check(GranitDungeonLayout.psiExposureAt(-5881.0, 30.0, 1810.0, allEmitters) != null
                        && GranitDungeonLayout.psiExposureAt(-5881.0, 30.0, 1810.0, allEmitters).level() == 2,
                "L2 Bio-Theater upper observation gallery must receive Level II Psi while L2 emitters are alive");
        check(GranitDungeonLayout.psiExposureAt(-5840.0, 13.0, 1766.0, allEmitters) != null
                        && GranitDungeonLayout.psiExposureAt(-5840.0, 13.0, 1766.0, allEmitters).level() == 2,
                "L2->L3 mid-drift landing must receive Level II Psi while L2 emitters are alive");
        check(GranitDungeonLayout.psiExposureAt(-5865.5, -4.0, 1775.0, allEmitters) != null
                        && GranitDungeonLayout.psiExposureAt(-5865.5, -4.0, 1775.0, allEmitters).level() == 3,
                "L3 Entry threshold must receive Level III Psi (Bio-only pocket)");
        check(GranitDungeonLayout.psiExposureAt(-5920.0, -4.0, 1838.0, allEmitters) != null
                        && GranitDungeonLayout.psiExposureAt(-5920.0, -4.0, 1838.0, allEmitters).level() == 3,
                "L3 SW concrete shelter must still receive Level III Psi (Bio-only pocket)");
        check(GranitDungeonLayout.psiExposureAt(-5836.0, -2.0, 1820.0, allEmitters) != null
                        && GranitDungeonLayout.psiExposureAt(-5836.0, -2.0, 1820.0, allEmitters).level() == 3,
                "L3 Adjoining Archive must still receive Level III Psi while L3 emitters remain active");
        check(GranitDungeonLayout.psiExposureAt(-5819.0, 30.0, 1835.0, allEmitters) == null
                        && GranitDungeonLayout.psiExposureAt(-5835.0, 44.0, 1838.0, allEmitters) == null,
                "Sealed Emergency Return Stair Shaft & top escape corridor must stay clear of Psi");

        // Retreating to a cleared previous level cools off Psi cleanly!
        Set<String> onlyL2L3 = new HashSet<>(allEmitters);
        onlyL2L3.removeIf(id -> id.startsWith("l1_"));
        check(GranitDungeonLayout.psiExposureAt(-5864.0, 37.0, 1852.0, onlyL2L3) == null
                        && GranitDungeonLayout.psiExposureAt(-5864.5, 44.0, 1837.0, onlyL2L3) == null,
                "Once Level I is cleared, retreating from Level II up to L1 / mid-shaft landing must cool off Psi");
        Set<String> onlyL3Alive = new HashSet<>(onlyL2L3);
        onlyL3Alive.removeIf(id -> id.startsWith("l2_"));
        check(GranitDungeonLayout.psiExposureAt(-5840.0, 13.0, 1766.0, onlyL3Alive) == null
                        && GranitDungeonLayout.psiExposureAt(-5864.0, 30.0, 1783.0, onlyL3Alive) == null,
                "Once Level II is cleared, retreating from Level III up to L2 / mid-drift landing must cool off Psi");
    }

    private static void testSubterraneanFaunaAndAnomalies() {
        for (var slot : GranitDungeonLayout.MUTANT_SLOTS) {
            check(!slot.role().contains("dog") && !slot.role().contains("boar") && !slot.role().contains("flesh"),
                    "Surface fauna must never appear in Granit dungeon: " + slot.role());
            check(GranitDungeonLayout.isInsideDungeon(slot.pos()), "Mutant slot inside dungeon: " + slot.id());
        }
        int[] anomaliesPerLevel = new int[4];
        for (var slot : GranitDungeonLayout.STATIC_ANOMALY_SLOTS) {
            check(!slot.allowedTypes().isEmpty(), "Anomaly slot must specify allowed types: " + slot.id());
            for (String typeId : slot.allowedTypes()) {
                AnomalyType resolved = AnomalyType.fromId(typeId);
                check(resolved != null,
                        "Unknown AnomalyType id '" + typeId + "' in slot " + slot.id());
            }
            check(!GranitDungeonLayout.isInSafePocket(
                    slot.pos().getX() + 0.5, slot.pos().getY(), slot.pos().getZ() + 0.5),
                    "Static anomaly must never spawn inside a Bio safe pocket: " + slot.id());
            check(GranitDungeonLayout.isInsideDungeon(slot.pos()), "Anomaly slot inside dungeon: " + slot.id());
            // Ensure no static anomaly sits directly on top of or inside a 1-block hitbox of any mob spawn slot.
            for (var mob : GranitDungeonLayout.ZOMBIFIED_SLOTS) {
                if (mob.level() == slot.level()) {
                    double dSq = mob.pos().distSqr(slot.pos());
                    check(dSq >= 4.0D, "Anomaly " + slot.id() + " overlaps zombified slot " + mob.id());
                }
            }
            for (var mob : GranitDungeonLayout.MUTANT_SLOTS) {
                if (mob.level() == slot.level()) {
                    double dSq = mob.pos().distSqr(slot.pos());
                    check(dSq >= 4.0D, "Anomaly " + slot.id() + " overlaps mutant slot " + mob.id());
                }
            }
            anomaliesPerLevel[slot.level()]++;
        }
        check(anomaliesPerLevel[1] >= 12, "Level I anomaly candidate pool must be >= 12, got " + anomaliesPerLevel[1]);
        check(anomaliesPerLevel[2] >= 16, "Level II anomaly candidate pool must be >= 16, got " + anomaliesPerLevel[2]);
        check(anomaliesPerLevel[3] >= 18, "Level III anomaly candidate pool must be >= 18, got " + anomaliesPerLevel[3]);
    }

    private static void testNpcAndMutantProtocolContracts() {
        check(RaidSquadDirector.usesCorpseLootTag(Set.of(GranitDungeonDirector.ENTITY_TAG)),
                "Granit dungeon zombified NPCs must be recognized by RaidSquadDirector.usesCorpseLootTag for ragdoll corpses & awareness");
        check(RaidSquadDirector.preservesCorpses(false, true),
                "Corpses must stay alive inside Granit even when entered without an active surface raid");
        check(!RaidSquadDirector.preservesCorpses(false, false),
                "Corpses must still sweep once neither a raid nor Granit is active");
        check(NpcFactions.sameDungeonGarrisonTags(
                        Set.of(GranitDungeonDirector.ENTITY_TAG),
                        Set.of(GranitDungeonDirector.ENTITY_TAG, UndergroundMutantDirector.BOUNDED_TAG)),
                "Granit garrison zombified & mutants must share dungeon peace pact (no floor-wide infighting)");
        check(!NpcFactions.sameDungeonGarrisonTags(
                        Set.of(GranitDungeonDirector.ENTITY_TAG),
                        Set.of()),
                "Granit garrison mobs must remain hostile to players and untagged targets");
        check(!UndergroundMutantDirector.BOUNDED_TAG.equals(UndergroundMutantDirector.TAG),
                "Granit underground mutant containment tag must be distinct from NII session-ownership TAG");
        for (var slot : GranitDungeonLayout.ZOMBIFIED_SLOTS) {
            check(GranitDungeonLayout.isZombifiedSpawnAllowed(slot.level(), slot.pos()),
                    "Every seed zombified slot must satisfy isZombifiedSpawnAllowed: " + slot.id());
            SquadRank rank = switch (slot.role()) {
                case "heavy" -> slot.level() >= 3 ? SquadRank.MASTER : SquadRank.VETERAN;
                case "medium" -> SquadRank.SKILLED;
                default -> SquadRank.NOVICE;
            };
            check(!SquadRank.RANKED_TEMPLATE.equals(rank.templateId()),
                    "Zombified slot must resolve to a concrete ranked template, not generic project_y_raid: " + slot.id());
        }
    }

    private static void testRandomizedZombifiedHordePlanning() {
        // Verify baseline garrison counts per floor (29-38 total across the 3 levels).
        check(GranitDungeonLayout.ZOMBIFIED_MIN_L1 == 9 && GranitDungeonLayout.ZOMBIFIED_MAX_L1 == 12,
                "L1 zombified target must be 9-12");
        check(GranitDungeonLayout.ZOMBIFIED_MIN_L2 == 10 && GranitDungeonLayout.ZOMBIFIED_MAX_L2 == 13,
                "L2 zombified target must be 10-13");
        check(GranitDungeonLayout.ZOMBIFIED_MIN_L3 == 10 && GranitDungeonLayout.ZOMBIFIED_MAX_L3 == 13,
                "L3 zombified target must be 10-13");

        // Airlock & tiny breathing booths must stay excluded; L3 Archive remains allowed.
        check(!GranitDungeonLayout.isZombifiedSpawnAllowed(1, new BlockPos(-5864, 44, 1776)),
                "L1 entry airlock must stay excluded from zombified spawns");
        check(!GranitDungeonLayout.isZombifiedSpawnAllowed(1, new BlockPos(-5852, 44, 1819)),
                "L1 filtration booth must stay excluded from zombified spawns");
        check(!GranitDungeonLayout.isZombifiedSpawnAllowed(3, new BlockPos(-5865, -4, 1775)),
                "L3 entry threshold must stay excluded from zombified spawns");
        check(GranitDungeonLayout.isZombifiedSpawnAllowed(3, new BlockPos(-5837, -2, 1825)),
                "L3 Secret Archive must remain allowed (under archive cap)");

        // Synthetic L3 floor pool (Catastrophe Hall Y=-4 + Archive Y=-2): verify exact count,
        // archive cap <= MAX_L3_ARCHIVE_ZOMBIFIED, hazard avoidance and genuine run-to-run variety.
        List<BlockPos> syntheticL3 = new ArrayList<>();
        for (int x = -5914; x <= -5852; x += 2) {
            for (int z = 1785; z <= 1845; z += 2) {
                syntheticL3.add(new BlockPos(x, -4, z));
            }
        }
        for (int x = -5846; x <= -5826; x += 2) {
            for (int z = 1798; z <= 1838; z += 2) {
                syntheticL3.add(new BlockPos(x, -2, z));
            }
        }
        List<BlockPos> anomalies = List.of(new BlockPos(-5882, -4, 1810), new BlockPos(-5866, -4, 1820));
        List<BlockPos> mutants = List.of(new BlockPos(-5900, -4, 1800));
        List<BlockPos> emitters = GranitDungeonLayout.EMITTER_NESTS.stream()
                .filter(e -> e.level() == 3)
                .map(GranitDungeonLayout.EmitterNest::pos)
                .toList();

        var runA = GranitDungeonLayout.pickRandomZombifiedSpots(
                3, syntheticL3, List.of(), anomalies, mutants, emitters, 12, new Random(101L));
        var runB = GranitDungeonLayout.pickRandomZombifiedSpots(
                3, syntheticL3, List.of(), anomalies, mutants, emitters, 12, new Random(202L));

        check(runA.size() == 12 && runB.size() == 12,
                "Randomized picker must fill full target garrison count (12), got " + runA.size() + " / " + runB.size());

        int archiveCountA = 0;
        Set<BlockPos> posA = new HashSet<>();
        for (var s : runA) {
            posA.add(s.pos());
            check("heavy".equals(s.role()), "L3 zombified must always be heavy, got " + s.role());
            if (GranitDungeonLayout.isInLevel3Archive(s.pos())) archiveCountA++;
            for (BlockPos a : anomalies) {
                check(s.pos().distSqr(a) >= 3.5D * 3.5D, "Zombified spawned too close to active anomaly");
            }
        }
        check(archiveCountA <= GranitDungeonLayout.MAX_L3_ARCHIVE_ZOMBIFIED,
                "L3 Archive zombified must stay capped at " + GranitDungeonLayout.MAX_L3_ARCHIVE_ZOMBIFIED
                        + ", got " + archiveCountA);
        Set<BlockPos> posB = new HashSet<>();
        for (var s : runB) posB.add(s.pos());
        Set<BlockPos> overlap = new HashSet<>(posA);
        overlap.retainAll(posB);
        check(overlap.size() <= 4,
                "Distinct run seeds must yield genuinely different zombified placements (overlap=" + overlap.size() + ")");
    }

    private static void testLootCapsAndClamping() {
        check(GranitDungeonLoot.isExcludedPropId("zcraft_decorations:sfz_lengdongcang"),
                "Cryo capsules must be excluded from Granit loot tables");
        check(!GranitDungeonLoot.isExcludedPropId("zcraft_decorations:sfz_baoxiangui"),
                "Safes must remain eligible loot containers");
        check(GranitDungeonLoot.clampStackCount(60, 36) == 36,
                "Rolled ammo stack exceeding maxStackSize must clamp cleanly");
        check(GranitDungeonLoot.clampStackCount(24, 60) == 24,
                "Valid ammo stack must stay unchanged");
        check(GranitDungeonLoot.clampStackCount(0, 60) == 1,
                "Non-positive ammo roll must clamp to 1");

        GranitDungeonLoot.RunBudget budget = new GranitDungeonLoot.RunBudget();
        for (int i = 0; i < GranitDungeonLoot.MAX_GUNS_L1; i++) {
            check(budget.takeGun(1), "Level I gun slot " + i);
        }
        check(!budget.takeGun(1), "Level I must cap at " + GranitDungeonLoot.MAX_GUNS_L1 + " guns");
        for (int i = 0; i < GranitDungeonLoot.MAX_GUNS_L2; i++) {
            check(budget.takeGun(2), "Level II gun slot " + i);
        }
        check(!budget.takeGun(2), "Level II must cap at " + GranitDungeonLoot.MAX_GUNS_L2 + " guns");
        for (int i = 0; i < GranitDungeonLoot.MAX_ARMORS_L1; i++) {
            check(budget.takeArmor(1), "Level I armor slot " + i);
        }
        check(!budget.takeArmor(1), "Level I must cap at " + GranitDungeonLoot.MAX_ARMORS_L1 + " armors");
        for (int i = 0; i < GranitDungeonLoot.MAX_ARMORS_L2; i++) {
            check(budget.takeArmor(2), "Level II armor slot " + i);
        }
        check(!budget.takeArmor(2), "Level II must cap at " + GranitDungeonLoot.MAX_ARMORS_L2 + " armors");
        for (int i = 0; i < GranitDungeonLoot.MAX_DEVICES_PER_RUN; i++) {
            check(budget.takeDevice(), "Device slot " + i);
        }
        check(!budget.takeDevice(), "Devices must cap at " + GranitDungeonLoot.MAX_DEVICES_PER_RUN + " per run");
        for (int i = 0; i < GranitDungeonLoot.MAX_BONUS_ARTEFACTS_PER_RUN; i++) {
            check(budget.takeBonusArtefact(), "Bonus artefact slot " + i);
        }
        check(!budget.takeBonusArtefact(),
                "Bonus artefacts outside Archive gold safe must cap at " + GranitDungeonLoot.MAX_BONUS_ARTEFACTS_PER_RUN);
        check(!GranitDungeonLoot.LEVEL1_VALUABLE_IDS.isEmpty()
                        && !GranitDungeonLoot.LEVEL2_VALUABLE_IDS.isEmpty()
                        && !GranitDungeonLoot.LEVEL3_VALUABLE_IDS.isEmpty(),
                "Curated valuable pools must be non-empty across all 3 levels");
        Set<String> allCurated = GranitDungeonLoot.allCuratedTradeLootIds();
        check(!allCurated.isEmpty(), "All curated lab loot ids must be non-empty");
        for (String id : allCurated) {
            check(TradeLootContent.find(id).isPresent(),
                    "Granit lab loot id must exist in TradeLootContent: " + id);
        }
        Set<String> forbiddenInLab = Set.of(
                "gold_chain", "wedding_ring_box", "silver_cigarette_case",
                "substation_resonator", "convoy_cipher", "flight_recorder_module",
                "cigarettes", "lighter", "wristwatch", "sewing_kit", "spark_plug",
                "copper_wire", "battery_pack", "electrical_tape");
        for (String banned : forbiddenInLab) {
            check(!allCurated.contains(banned),
                    "Non-laboratory / bandit / surface item must never appear in Granit loot pools: " + banned);
        }
        check(GranitDungeonLayout.ZOMBIFIED_SLOTS.size() >= 45,
                "Expanded zombified garrison must define >= 45 slots across 3 floors, got "
                        + GranitDungeonLayout.ZOMBIFIED_SLOTS.size());
    }

    private static void testQuickTestLoadoutConstants() {
        check(GranitTestLoadout.TEST_ARMOR_ID.startsWith("raidpack:legacy_armor_"),
                "Test loadout armor must reference a RaidPack suit");
        check("raidpack:headlamp".equals(GranitTestLoadout.TEST_HEADLAMP_ID),
                "Test loadout must include headlamp");
        check("raidpack:makeshift_nvg".equals(GranitTestLoadout.TEST_NVG_ID),
                "Test loadout must include makeshift NVG");
        check(!GranitTestLoadout.PRIMARY_GUN_ID.isBlank() && !GranitTestLoadout.SECONDARY_GUN_ID.isBlank(),
                "Test loadout must define primary and secondary guns");
        check(GranitTestLoadout.PRIMARY_AMMO_TARGET >= 600 && GranitTestLoadout.SECONDARY_AMMO_TARGET >= 300,
                "Test loadout must provide generous lab ammo reserves");
    }

    private static void testTitleFontGlyphCoverageAndNotifications() {
        JsonObject fontJson = loadJsonResource("assets/raidpack/font/raid_title.json");
        Set<Character> glyphs = new HashSet<>();
        JsonArray providers = fontJson.getAsJsonArray("providers");
        for (JsonElement elem : providers) {
            JsonObject provider = elem.getAsJsonObject();
            if (!"bitmap".equals(provider.get("type").getAsString())) continue;
            for (JsonElement row : provider.getAsJsonArray("chars")) {
                String line = row.getAsString();
                for (int i = 0; i < line.length(); i++) {
                    char ch = line.charAt(i);
                    if (ch != '\0') glyphs.add(ch);
                }
            }
        }
        for (String langPath : new String[]{"assets/raidpack/lang/ru_ru.json", "assets/raidpack/lang/en_us.json"}) {
            JsonObject lang = loadJsonResource(langPath);
            String title = lang.get("pda.raidpack.raid.granit.name").getAsString();
            check(!title.isBlank(), "Granit title must not be blank in " + langPath);
            for (int i = 0; i < title.length(); i++) {
                char ch = title.charAt(i);
                if (Character.isWhitespace(ch)) continue;
                check(glyphs.contains(ch),
                        "Missing raid_title glyph '" + ch + "' for '" + title + "' in " + langPath);
            }
            String subtitle = lang.get("pda.raidpack.raid.granit.subtitle").getAsString();
            check(!subtitle.contains("30:00"),
                    "Granit subtitle must not embed raw HUD timer in " + langPath + ": " + subtitle);
            check(!lang.has("raid.raidpack.granit.emitter_destroyed"),
                    "Diegetic violation: emitter_destroyed actionbar message must stay removed in " + langPath);
            check(!lang.has("raid.raidpack.granit.exited"),
                    "Redundant exit confirmation actionbar message must stay removed in " + langPath);
            check(!lang.has("item.raidpack.cash_roubles"),
                    "Removed physical cash item must not exist in lang file: " + langPath);
            check(lang.has("pda.raidpack.map.no_signal") && !lang.get("pda.raidpack.map.no_signal").getAsString().isBlank(),
                    "PDA underground no-signal title must exist in " + langPath);
            check(!lang.has("pda.raidpack.map.no_signal_sub"),
                    "Redundant PDA underground no-signal subtitle must stay removed in " + langPath);
        }
    }

    private static JsonObject loadJsonResource(String path) {
        try (InputStream in = GranitDungeonTest.class.getClassLoader().getResourceAsStream(path)) {
            check(in != null, "Missing classpath resource: " + path);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            throw new AssertionError("Failed reading " + path, e);
        }
    }

    private static void testBulkheadAudioAssetsAndTransitions() {
        JsonObject sounds = loadJsonResource("assets/raidpack/sounds.json");
        String[] requiredEvents = {
                GranitDungeonInstance.BULKHEAD_TRANSITION_CUE,
                "granit_bulkhead_open_world"
        };
        for (String eventId : requiredEvents) {
            check(sounds.has(eventId), "Missing sound event in sounds.json: " + eventId);
            JsonArray entries = sounds.getAsJsonObject(eventId).getAsJsonArray("sounds");
            check(entries != null && entries.size() > 0, "Empty sound entries for: " + eventId);
            for (JsonElement entry : entries) {
                String soundRef = entry.isJsonObject()
                        ? entry.getAsJsonObject().get("name").getAsString()
                        : entry.getAsString();
                check(soundRef.startsWith("raidpack:"), "Expected raidpack namespace for " + eventId + ": " + soundRef);
                String relPath = "assets/raidpack/sounds/" + soundRef.substring("raidpack:".length()) + ".ogg";
                try (InputStream in = GranitDungeonTest.class.getClassLoader().getResourceAsStream(relPath)) {
                    check(in != null, "Missing OGG resource on classpath: " + relPath);
                    check(in.readAllBytes().length > 4096, "OGG resource unexpectedly tiny: " + relPath);
                } catch (Exception e) {
                    throw new AssertionError("Failed reading OGG resource " + relPath, e);
                }
            }
        }
        // Verify packet round-trip for airlock fadeOut, Granit arrival without stinger, silent exit arrival, and cancel.
        RaidTransitionPacket[] samples = {
                RaidTransitionPacket.fadeOut(),
                RaidTransitionPacket.fadeOut(GranitDungeonInstance.BULKHEAD_TRANSITION_CUE),
                RaidTransitionPacket.arrived("pda.raidpack.raid.granit.name", "pda.raidpack.raid.granit.subtitle", "", false),
                RaidTransitionPacket.arrivedSilent(),
                RaidTransitionPacket.cancel()
        };
        for (RaidTransitionPacket expected : samples) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            RaidTransitionPacket.encode(expected, buf);
            RaidTransitionPacket actual = RaidTransitionPacket.decode(buf);
            check(expected.equals(actual), "RaidTransitionPacket round-trip mismatch: expected " + expected + ", got " + actual);
            check(buf.readableBytes() == 0, "Trailing bytes after decoding RaidTransitionPacket");
        }
    }

    private static void testReportPriceConstant() {
        check(ProjectYFenceCatalog.GRANIT_INCIDENT_REPORT_PRICE == 250_000,
                "Granit Incident Report fence price must be exactly 250 000 RUB");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("GranitDungeonTest failed: " + message);
        }
    }
}
