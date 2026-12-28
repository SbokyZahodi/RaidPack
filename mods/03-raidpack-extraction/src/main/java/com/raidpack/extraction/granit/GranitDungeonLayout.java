package com.raidpack.extraction.granit;

import com.raidpack.infection.InfectionDose;
import com.raidpack.infection.InfectionTier;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Pure, framework-free spatial blueprint and hazard mathematics for the
 * 3-level Granit underground raid instance located in region {@code r.-12.3.mca}
 * ({@code X = -5924..-5814, Z = 1756..1868, Y = -13..53}), strictly outside
 * Agroprom's {@code raid_boundary} and buried beneath >=10m of solid rock.
 *
 * <p>Every coordinate here is mirrored verbatim by the map builder
 * {@code _dev/tools/map-adapt/build_granit_dungeon.py} (v4 modular blueprint).</p>
 */
public final class GranitDungeonLayout {
    /** Total time budget inside the Granit dungeon instance: 30 minutes at 20 TPS. */
    public static final long DUNGEON_DURATION_TICKS = 30L * 60L * 20L;
    /** Base contamination dose per server tick inside Bio fields (100 units/sec before suit filter). */
    public static final int BASE_INFECTION_PER_TICK = 5;
    /** Tier of the floor-wide Granit psi grid: penetrates every suit and scales linearly with suit psi protection. */
    public static final InfectionTier PSI_LEVEL_TIER = InfectionTier.TIER_4;
    /**
     * Floor-wide raw psi pressure (units/sec before suit filtration) while >=1 emitter stays active on that level.
     * Tuned for ~2 minutes to serious buildup (~600) in combat/combined suits so a single Diazepam (-300/15s)
     * decisively relieves exposure while keeping steady pressure to clear every emitter on the floor.
     */
    public static final int PSI_RATE_LEVEL1_PER_SECOND = 6;
    public static final int PSI_RATE_LEVEL2_PER_SECOND = 8;
    public static final int PSI_RATE_LEVEL3_PER_SECOND = 10;
    /** Active psi-emitter roll bounds per level (out of 4 engineered nests per floor). */
    public static final int EMITTERS_MIN_L1 = 2;
    public static final int EMITTERS_MAX_L1 = 3;
    public static final int EMITTERS_MIN_L2 = 2;
    public static final int EMITTERS_MAX_L2 = 3;
    public static final int EMITTERS_MIN_L3 = 3;
    public static final int EMITTERS_MAX_L3 = 4;
    /** HP of each active psi-emitter relay (60 HP -> 3 rifle hits at 20 dmg or 1-2 shotgun blasts). */
    public static final float EMITTER_MAX_HP = 60.0F;
    /** Target zombified counts per level (29-38 total across the 3 levels). */
    public static final int ZOMBIFIED_MIN_L1 = 9;
    public static final int ZOMBIFIED_MAX_L1 = 12;
    public static final int ZOMBIFIED_MIN_L2 = 10;
    public static final int ZOMBIFIED_MAX_L2 = 13;
    public static final int ZOMBIFIED_MIN_L3 = 10;
    public static final int ZOMBIFIED_MAX_L3 = 13;
    /** Cap zombified inside the narrow Level III Archive wing so the main garrison guards the Catastrophe Hall. */
    public static final int MAX_L3_ARCHIVE_ZOMBIFIED = 2;

    private static final double MIN_ZOMBIE_SPREAD_SPACING_SQR = 4.5D * 4.5D;
    private static final double MIN_ZOMBIE_CLUSTER_DIST_SQR = 2.2D * 2.2D;
    private static final double MAX_ZOMBIE_CLUSTER_DIST_SQR = 6.5D * 6.5D;
    private static final double MIN_ZOMBIE_FALLBACK_SPACING_SQR = 2.0D * 2.0D;
    private static final double MIN_ZOMBIE_ANOMALY_SPACING_SQR = 3.5D * 3.5D;
    private static final double MIN_ZOMBIE_MUTANT_SPACING_SQR = 3.0D * 3.0D;
    private static final double MIN_ZOMBIE_EMITTER_SPACING_SQR = 2.2D * 2.2D;

    /** Overall 3D bounding box of the Granit dungeon instance (3 levels + 3 vertical shafts). */
    public static final Box3D DUNGEON_BOUNDS = new Box3D(-5924, -13, 1756, -5814, 53, 1868);

    /** Per-level 3D containment boxes used to isolate mutant AI and noise between floors. */
    public static final Box3D LEVEL1_BOUNDS = new Box3D(-5906, 43, 1772, -5822, 51, 1856);
    public static final Box3D LEVEL2_BOUNDS = new Box3D(-5915, 25, 1772, -5817, 36, 1836);
    public static final Box3D LEVEL3_BOUNDS = new Box3D(-5924, -10, 1760, -5824, 20, 1851);

    /** Existing 7x5 bulkhead on Agroprom (lower Granit corridor north end). */
    public static final Box3D AGROPROM_ENTRY_BULKHEAD = new Box3D(-5477, 67, 2068, -5471, 71, 2068);
    /** Safe landing point directly in front of the Agroprom bulkhead when returning from the instance. */
    public static final Anchor AGROPROM_RETURN_ANCHOR = new Anchor(-5474.5D, 67.0D, 2070.5D, 0.0F);

    /** Exit 7x5 bulkhead inside the Level I entry airlock (allows exiting at any moment). */
    public static final Box3D DUNGEON_EXIT_BULKHEAD = new Box3D(-5867, 44, 1773, -5861, 48, 1773);
    /** Sealed Level I entry airlock (Z <= 1783): shields arriving/departing players and lets them cool off from Level I Psi. */
    public static final Box3D ENTRY_AIRLOCK_BOUNDS = new Box3D(-5870, 43, 1773, -5858, 49, 1783);
    /** Safe landing point inside the Level I entry airlock upon entering the instance. */
    public static final Anchor DUNGEON_ENTRY_ANCHOR = new Anchor(-5864.5D, 44.0D, 1776.5D, 0.0F);

    /** One-way shortcut door on Level I Lift Landing (locked from Level I, opens from Level III return shaft). */
    public static final BlockPos SHORTCUT_DOOR_POS = new BlockPos(-5853, 44, 1838);
    /** Level III Adjoining Archive Chief Researcher's Gold Safe holding the guaranteed Emergency Data Carrier (250 000 RUB). */
    public static final BlockPos ARCHIVE_REPORT_SAFE_POS = new BlockPos(-5828, -2, 1839);

    public record Anchor(double x, double y, double z, float yaw) { }

    public record Box3D(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public boolean contains(double x, double y, double z) {
            return x >= minX && x < maxX + 1.0D
                    && y >= minY && y < maxY + 1.0D
                    && z >= minZ && z < maxZ + 1.0D;
        }

        public boolean contains(BlockPos pos) {
            return pos != null
                    && pos.getX() >= minX && pos.getX() <= maxX
                    && pos.getY() >= minY && pos.getY() <= maxY
                    && pos.getZ() >= minZ && pos.getZ() <= maxZ;
        }
    }

    public record BioZone(String id, int level, InfectionTier tier, Box3D bounds) { }

    public record SafePocket(String id, int level, Box3D bounds) { }

    public record EmitterNest(String id, int level, BlockPos pos, String facing) { }

    public record PsiLevelZone(String id, int level, Box3D bounds) { }

    /** Floor-wide continuous psi exposure in raw units/sec before suit filtration. */
    public record PsiExposure(int level, int ratePerSecond, InfectionTier tier) { }

    public record SpawnSlot(String id, int level, BlockPos pos, String role) { }

    public record AnomalySlot(String id, int level, BlockPos pos, List<String> allowedTypes) { }

    /**
     * Bio contamination zones across the three levels, anchored strictly to physical
     * chemical/biological hazard sources (dry concrete transit staircases carry zero Bio):
     * <ul>
     *   <li>Level I: Arched Bio-Gallery packed with chemical barrels &amp; biohazard drums ({@code TIER_2});</li>
     *   <li>Level II: Western bio-control approach of Vestibule (chemical barrels &amp; specimen crate, {@code TIER_2})
     *       and Two-Story Bio-Theater ({@code TIER_2} overall, escalating to {@code TIER_3} inside the breached flooded
     *       cryo-chamber zone);</li>
     *   <li>Level III: Colossal Catastrophe Cavern ({@code TIER_2} outer deck, {@code TIER_3} flooded pit &amp;
     *       breached central reactor core).</li>
     * </ul>
     * Hermetic safe pockets carve out clean {@code Bio = 0} breathing rooms beside contaminated sectors.
     */
    public static final List<BioZone> BIO_ZONES = List.of(
            // Level I: Arched Bio-Gallery with chemical barrels & decon arches (stops cleanly before L1->L2 lift shaft)
            new BioZone("l1_bio_gallery", 1, InfectionTier.TIER_2, new Box3D(-5871, 43, 1805, -5857, 49, 1833)),
            // Level II: West Vestibule bio-barrel approach + Two-Story Bio-Theater (T2 overall, T3 breached cryo-chamber pit)
            new BioZone("l2_vestibule_bio", 2, InfectionTier.TIER_2, new Box3D(-5876, 29, 1824, -5871, 35, 1833)),
            new BioZone("l2_biolab_wing", 2, InfectionTier.TIER_2, new Box3D(-5914, 25, 1784, -5877, 35, 1827)),
            new BioZone("l2_biolab_breach", 2, InfectionTier.TIER_3, new Box3D(-5914, 25, 1788, -5897, 31, 1824)),
            // Level III: Colossal Catastrophe Cavern (Tier 2 outer deck, Tier 3 flooded pit & central breached core)
            new BioZone("l3_disaster_outer", 3, InfectionTier.TIER_2, new Box3D(-5918, -11, 1783, -5848, 20, 1850)),
            new BioZone("l3_disaster_core", 3, InfectionTier.TIER_3, new Box3D(-5897, -11, 1801, -5867, 20, 1831))
    );

    /**
     * Hermetic Bio-free breathing pockets where Bio contamination drops immediately to zero
     * (triggering RaidPack's instant 10/s passive detox). Placed strictly in sealed airlocks,
     * enclosed filtration/quarantine booths, concrete shelters and the elevated Archive wing —
     * never mid-stairwell or behind shattered observation windows. These pockets do NOT shield Psi:
     * only {@link #ENTRY_AIRLOCK_BOUNDS} and retreating to a cleared previous level cool off Psi.
     */
    public static final List<SafePocket> BIO_SAFE_POCKETS = List.of(
            // Level I: Sealed Entry Airlock (Z <= 1783) & Turquoise Filtration Pod off Bio-Gallery
            new SafePocket("l1_entry_airlock", 1, ENTRY_AIRLOCK_BOUNDS),
            new SafePocket("l1_pocket_booth", 1, new Box3D(-5856, 43, 1815, -5848, 48, 1823)),
            // Level II: Enclosed Turquoise Quarantine Med Booth directly beside West Vestibule barrels & Bio-Theater south entry
            new SafePocket("l2_pocket_med", 2, new Box3D(-5886, 29, 1828, -5877, 34, 1835)),
            // Level III: Entry Compression Threshold, SW Recessed Concrete Shelter & Elevated Adjoining Research/Archive Wing
            new SafePocket("l3_pocket_entry", 3, new Box3D(-5869, -5, 1760, -5862, 1, 1782)),
            new SafePocket("l3_pocket_sw_shelter", 3, new Box3D(-5923, -5, 1834, -5918, 0, 1843)),
            new SafePocket("l3_archive_shielded", 3, new Box3D(-5848, -3, 1796, -5824, 3, 1840))
    );

    /**
     * Twelve engineered psi-emitter relay sockets (4 per level; exact mirror of granit_v4/common.py).
     * Each fresh run activates a dynamic subset (2-3 on Level I, 2-3 on Level II, 3-4 on Level III).
     * Every active emitter sustains its entire floor's psi field at full strength; only destroying
     * the last active emitter on a level clears that level's psi field.
     */
    public static final List<EmitterNest> EMITTER_NESTS = List.of(
            // Level I (4 nests -> 2-3 active per run, mounted on cable pedestal y=45)
            new EmitterNest("l1_psy_kpp_s", 1, new BlockPos(-5853, 45, 1802), "west"),
            new EmitterNest("l1_psy_barracks_w", 1, new BlockPos(-5903, 45, 1796), "east"),
            new EmitterNest("l1_psy_armory_e", 1, new BlockPos(-5825, 45, 1796), "west"),
            new EmitterNest("l1_psy_gallery_w", 1, new BlockPos(-5869, 45, 1820), "east"),
            // Level II (4 nests -> 2-3 active per run: Bio-Theater y=27, Server Canyon y=31)
            new EmitterNest("l2_psy_biolab_nw", 2, new BlockPos(-5903, 27, 1790), "south"),
            new EmitterNest("l2_psy_biolab_sw", 2, new BlockPos(-5903, 27, 1822), "north"),
            new EmitterNest("l2_psy_server_ne", 2, new BlockPos(-5820, 31, 1792), "west"),
            new EmitterNest("l2_psy_server_se", 2, new BlockPos(-5820, 31, 1820), "west"),
            // Level III (4 nests -> 3-4 active per run, mounted on cavern deck pedestals y=-3)
            new EmitterNest("l3_psy_hall_nw", 3, new BlockPos(-5894, -3, 1790), "south"),
            new EmitterNest("l3_psy_hall_ne", 3, new BlockPos(-5856, -3, 1790), "south"),
            new EmitterNest("l3_psy_hall_sw", 3, new BlockPos(-5894, -3, 1842), "north"),
            new EmitterNest("l3_psy_hall_se", 3, new BlockPos(-5856, -3, 1842), "north")
    );

    /**
     * Floor-wide psi-field footprints across all three laboratory levels.
     * Bio safe pockets ({@link #BIO_SAFE_POCKETS}) do NOT block Psi — only {@link #ENTRY_AIRLOCK_BOUNDS},
     * retreating to a cleared previous level (including its mid-shaft/mid-drift landing), or entering the
     * sealed Emergency Return Stair Shaft (X -5823..-5815) stops Psi exposure.
     */
    public static final List<PsiLevelZone> PSI_LEVEL_ZONES = List.of(
            // Level I: KPP, West Barracks, East Armory, Bio-Gallery (+ Bio booth), Upper Freight-Lift Shaft, West Flight & Mid-Shaft Landing (Y=37)
            new PsiLevelZone("l1_psi_main", 1, new Box3D(-5906, 43, 1784, -5822, 51, 1834)),
            new PsiLevelZone("l1_psi_lift_top", 1, new Box3D(-5875, 38, 1835, -5853, 51, 1856)),
            new PsiLevelZone("l1_psi_lift_west_bottom", 1, new Box3D(-5875, 37, 1840, -5870, 37, 1848)),
            new PsiLevelZone("l1_psi_lift_mid", 1, new Box3D(-5875, 37, 1849, -5853, 37, 1856)),
            // Level II: Lower Freight-Lift Shaft & East Flight, Vestibule (+ Med booth), Bio-Theater (+ Observation gallery), Server Canyon, North Psi-Hub, Upper Cable-Drift & Mid-Drift Landing (Y=13)
            new PsiLevelZone("l2_psi_lift_east_top", 2, new Box3D(-5857, 37, 1841, -5853, 37, 1848)),
            new PsiLevelZone("l2_psi_lift_lower", 2, new Box3D(-5875, 29, 1835, -5853, 36, 1856)),
            new PsiLevelZone("l2_psi_vestibule", 2, new Box3D(-5886, 29, 1828, -5851, 36, 1834)),
            new PsiLevelZone("l2_psi_wings", 2, new Box3D(-5915, 25, 1774, -5817, 36, 1827)),
            new PsiLevelZone("l2_psi_drift_upper", 2, new Box3D(-5868, 13, 1768, -5845, 36, 1773)),
            new PsiLevelZone("l2_psi_drift_mid", 2, new Box3D(-5844, 12, 1759, -5836, 18, 1772)),
            // Level III: Lower Cable-Drift Flight 2, Entry Threshold, entire Colossal Catastrophe Cavern (+ SW shelter) & Adjoining Archive
            new PsiLevelZone("l3_psi_drift_lower", 3, new Box3D(-5861, -5, 1759, -5845, 18, 1766)),
            new PsiLevelZone("l3_psi_entry", 3, new Box3D(-5869, -5, 1760, -5862, 1, 1781)),
            new PsiLevelZone("l3_psi_cavern", 3, new Box3D(-5923, -11, 1782, -5848, 20, 1850)),
            new PsiLevelZone("l3_psi_archive", 3, new Box3D(-5847, -3, 1796, -5824, 3, 1840))
    );

    /** Verified open-floor 3x3 walkable spawn slots for Zombified garrison personnel across all 3 levels. */
    public static final List<SpawnSlot> ZOMBIFIED_SLOTS = List.of(
            // Level I (pool of 16 -> 9-12 spawned per run across KPP, barracks, armory, bio-gallery & lift hub)
            new SpawnSlot("l1_z_cp_1", 1, new BlockPos(-5864, 44, 1798), "light"),
            new SpawnSlot("l1_z_cp_2", 1, new BlockPos(-5855, 44, 1795), "light"),
            new SpawnSlot("l1_z_cp_3", 1, new BlockPos(-5862, 44, 1788), "light"),
            new SpawnSlot("l1_z_cp_4", 1, new BlockPos(-5874, 44, 1798), "medium"),
            new SpawnSlot("l1_z_bar_1", 1, new BlockPos(-5892, 44, 1800), "medium"),
            new SpawnSlot("l1_z_bar_2", 1, new BlockPos(-5884, 44, 1804), "light"),
            new SpawnSlot("l1_z_bar_3", 1, new BlockPos(-5903, 44, 1788), "medium"),
            new SpawnSlot("l1_z_bar_4", 1, new BlockPos(-5903, 44, 1805), "light"),
            new SpawnSlot("l1_z_bar_5", 1, new BlockPos(-5890, 44, 1788), "light"),
            new SpawnSlot("l1_z_arm_1", 1, new BlockPos(-5839, 44, 1794), "medium"),
            new SpawnSlot("l1_z_arm_2", 1, new BlockPos(-5828, 44, 1802), "medium"),
            new SpawnSlot("l1_z_arm_3", 1, new BlockPos(-5847, 44, 1789), "medium"),
            new SpawnSlot("l1_z_arm_4", 1, new BlockPos(-5826, 44, 1788), "light"),
            new SpawnSlot("l1_z_gal_1", 1, new BlockPos(-5864, 44, 1815), "light"),
            new SpawnSlot("l1_z_gal_2", 1, new BlockPos(-5857, 44, 1819), "medium"),
            new SpawnSlot("l1_z_hub_1", 1, new BlockPos(-5864, 44, 1835), "medium"),
            // Level II (pool of 17 -> 10-13 spawned per run across vestibule, Bio-Theater, server canyon & psi-hub)
            new SpawnSlot("l2_z_vest_1", 2, new BlockPos(-5862, 30, 1831), "medium"),
            new SpawnSlot("l2_z_bio_1", 2, new BlockPos(-5898, 26, 1817), "medium"),
            new SpawnSlot("l2_z_bio_2", 2, new BlockPos(-5900, 26, 1801), "heavy"),
            new SpawnSlot("l2_z_bio_3", 2, new BlockPos(-5912, 26, 1816), "medium"),
            new SpawnSlot("l2_z_bio_4", 2, new BlockPos(-5912, 26, 1806), "heavy"),
            new SpawnSlot("l2_z_bio_5", 2, new BlockPos(-5887, 26, 1821), "medium"),
            new SpawnSlot("l2_z_srv_1", 2, new BlockPos(-5847, 30, 1818), "heavy"),
            new SpawnSlot("l2_z_srv_2", 2, new BlockPos(-5835, 30, 1818), "medium"),
            new SpawnSlot("l2_z_srv_3", 2, new BlockPos(-5848, 30, 1802), "heavy"),
            new SpawnSlot("l2_z_srv_4", 2, new BlockPos(-5820, 30, 1786), "heavy"),
            new SpawnSlot("l2_z_srv_5", 2, new BlockPos(-5826, 30, 1786), "medium"),
            new SpawnSlot("l2_z_srv_6", 2, new BlockPos(-5832, 30, 1786), "heavy"),
            new SpawnSlot("l2_z_srv_7", 2, new BlockPos(-5822, 30, 1792), "medium"),
            new SpawnSlot("l2_z_srv_8", 2, new BlockPos(-5831, 30, 1792), "heavy"),
            new SpawnSlot("l2_z_cor_1", 2, new BlockPos(-5871, 30, 1785), "heavy"),
            new SpawnSlot("l2_z_cor_2", 2, new BlockPos(-5858, 30, 1783), "medium"),
            new SpawnSlot("l2_z_cor_3", 2, new BlockPos(-5864, 30, 1777), "heavy"),
            // Level III (pool of 16 -> 10-13 heavy zombified per run across Catastrophe Hall & Archive Wing)
            new SpawnSlot("l3_z_hall_nw", 3, new BlockPos(-5898, -4, 1796), "heavy"),
            new SpawnSlot("l3_z_hall_ne", 3, new BlockPos(-5864, -4, 1786), "heavy"),
            new SpawnSlot("l3_z_hall_w", 3, new BlockPos(-5892, -4, 1797), "heavy"),
            new SpawnSlot("l3_z_hall_e", 3, new BlockPos(-5853, -4, 1816), "heavy"),
            new SpawnSlot("l3_z_hall_sw", 3, new BlockPos(-5898, -4, 1844), "heavy"),
            new SpawnSlot("l3_z_hall_se", 3, new BlockPos(-5857, -4, 1846), "heavy"),
            new SpawnSlot("l3_z_hall_nw2", 3, new BlockPos(-5900, -4, 1784), "heavy"),
            new SpawnSlot("l3_z_hall_n2", 3, new BlockPos(-5874, -4, 1787), "heavy"),
            new SpawnSlot("l3_z_hall_mw1", 3, new BlockPos(-5900, -4, 1818), "heavy"),
            new SpawnSlot("l3_z_hall_mw2", 3, new BlockPos(-5889, -4, 1816), "heavy"),
            new SpawnSlot("l3_z_hall_mc1", 3, new BlockPos(-5883, -4, 1813), "heavy"),
            new SpawnSlot("l3_z_hall_mc2", 3, new BlockPos(-5882, -4, 1821), "heavy"),
            new SpawnSlot("l3_z_hall_sw2", 3, new BlockPos(-5897, -4, 1824), "heavy"),
            new SpawnSlot("l3_z_hall_sw3", 3, new BlockPos(-5904, -4, 1829), "heavy"),
            new SpawnSlot("l3_z_arch_1", 3, new BlockPos(-5845, -2, 1815), "heavy"),
            new SpawnSlot("l3_z_arch_2", 3, new BlockPos(-5837, -2, 1833), "heavy")
    );

    /**
     * Verified open-floor 3x3 walkable spawn slots for strictly subterranean mutants
     * (tushkan, snork, krovosos, plus rare apex chimera/pseudogigant on Level III; NO dogs).
     */
    public static final List<SpawnSlot> MUTANT_SLOTS = List.of(
            // Level I: tushkan packs + lone snorks
            new SpawnSlot("l1_m_bar", 1, new BlockPos(-5900, 44, 1801), "tushkan_pack"),
            new SpawnSlot("l1_m_arm", 1, new BlockPos(-5845, 44, 1803), "snork"),
            new SpawnSlot("l1_m_gal", 1, new BlockPos(-5866, 44, 1808), "snork"),
            new SpawnSlot("l1_m_gal2", 1, new BlockPos(-5864, 44, 1829), "tushkan_pack"),
            // Level II: snorks + bloodsuckers + tushkans
            new SpawnSlot("l2_m_bio_1", 2, new BlockPos(-5889, 26, 1808), "snork"),
            new SpawnSlot("l2_m_bio_2", 2, new BlockPos(-5903, 26, 1799), "krovosos"),
            new SpawnSlot("l2_m_bio_3", 2, new BlockPos(-5894, 26, 1815), "tushkan_pack"),
            new SpawnSlot("l2_m_srv_1", 2, new BlockPos(-5825, 30, 1806), "krovosos"),
            new SpawnSlot("l2_m_srv_2", 2, new BlockPos(-5836, 30, 1795), "snork"),
            new SpawnSlot("l2_m_cor", 2, new BlockPos(-5872, 30, 1779), "snork"),
            // Level III: bloodsucker pairs, snorks, plus central apex slot (chimera or pseudogigant)
            new SpawnSlot("l3_m_w1", 3, new BlockPos(-5904, -4, 1795), "krovosos"),
            new SpawnSlot("l3_m_e1", 3, new BlockPos(-5861, -4, 1817), "krovosos"),
            new SpawnSlot("l3_m_sw", 3, new BlockPos(-5890, -4, 1846), "snork"),
            new SpawnSlot("l3_m_se", 3, new BlockPos(-5873, -4, 1847), "snork"),
            new SpawnSlot("l3_m_n", 3, new BlockPos(-5879, -4, 1784), "tushkan_pack"),
            new SpawnSlot("l3_m_apex", 3, new BlockPos(-5867, -4, 1796), "apex")
    );

    /**
     * Verified static-anomaly candidate positions across all 3 levels (100% open 3x3 floor tiles).
     * Strictly outside safe pockets, staircases, emitter pedestals, airlock entry/exit and doorways.
     * Every type id must match {@link com.raidpack.anomalies.AnomalyType#id()}.
     */
    public static final List<AnomalySlot> STATIC_ANOMALY_SLOTS = List.of(
            // Level I (12 verified candidates -> 7-9 active per run)
            new AnomalySlot("l1_a1", 1, new BlockPos(-5872, 44, 1786), List.of("carousel", "trampoline", "electra")),
            new AnomalySlot("l1_a2", 1, new BlockPos(-5889, 44, 1805), List.of("carousel", "trampoline")),
            new AnomalySlot("l1_a3", 1, new BlockPos(-5843, 44, 1806), List.of("electra", "trampoline")),
            new AnomalySlot("l1_a4", 1, new BlockPos(-5869, 44, 1806), List.of("kissel", "steam")),
            new AnomalySlot("l1_a5", 1, new BlockPos(-5865, 44, 1822), List.of("kissel", "carousel")),
            new AnomalySlot("l1_a6", 1, new BlockPos(-5870, 44, 1837), List.of("carousel", "electra")),
            new AnomalySlot("l1_a7", 1, new BlockPos(-5897, 44, 1796), List.of("trampoline", "electra")),
            new AnomalySlot("l1_a8", 1, new BlockPos(-5882, 44, 1793), List.of("carousel", "steam")),
            new AnomalySlot("l1_a9", 1, new BlockPos(-5831, 44, 1794), List.of("electra", "carousel")),
            new AnomalySlot("l1_a10", 1, new BlockPos(-5866, 44, 1826), List.of("kissel", "trampoline")),
            new AnomalySlot("l1_a11", 1, new BlockPos(-5859, 44, 1836), List.of("electra", "trampoline")),
            new AnomalySlot("l1_a12", 1, new BlockPos(-5862, 44, 1806), List.of("kissel", "steam")),
            // Level II (16 verified candidates -> 10-13 active per run)
            new AnomalySlot("l2_a1", 2, new BlockPos(-5868, 30, 1831), List.of("carousel", "trampoline")),
            new AnomalySlot("l2_a2", 2, new BlockPos(-5902, 26, 1825), List.of("kissel", "steam")),
            new AnomalySlot("l2_a3", 2, new BlockPos(-5890, 26, 1799), List.of("kissel", "carousel")),
            new AnomalySlot("l2_a4", 2, new BlockPos(-5904, 26, 1787), List.of("kissel", "blackhole")),
            new AnomalySlot("l2_a5", 2, new BlockPos(-5841, 30, 1821), List.of("electra", "carousel")),
            new AnomalySlot("l2_a6", 2, new BlockPos(-5829, 30, 1805), List.of("electra", "carousel")),
            new AnomalySlot("l2_a7", 2, new BlockPos(-5849, 30, 1786), List.of("electra", "trampoline")),
            new AnomalySlot("l2_a8", 2, new BlockPos(-5874, 30, 1783), List.of("carousel", "blackhole")),
            new AnomalySlot("l2_a9", 2, new BlockPos(-5856, 30, 1781), List.of("electra", "carousel")),
            new AnomalySlot("l2_a10", 2, new BlockPos(-5859, 30, 1830), List.of("carousel", "trampoline")),
            new AnomalySlot("l2_a11", 2, new BlockPos(-5896, 26, 1811), List.of("kissel", "blackhole")),
            new AnomalySlot("l2_a12", 2, new BlockPos(-5892, 26, 1790), List.of("kissel", "steam")),
            new AnomalySlot("l2_a13", 2, new BlockPos(-5899, 26, 1813), List.of("kissel", "carousel")),
            new AnomalySlot("l2_a14", 2, new BlockPos(-5843, 30, 1798), List.of("electra", "steam")),
            new AnomalySlot("l2_a15", 2, new BlockPos(-5831, 30, 1823), List.of("electra", "trampoline")),
            new AnomalySlot("l2_a16", 2, new BlockPos(-5824, 30, 1822), List.of("electra", "blackhole")),
            // Level III (18 verified candidates -> 12-15 active per run)
            new AnomalySlot("l3_a1", 3, new BlockPos(-5914, -4, 1784), List.of("kissel", "carousel")),
            new AnomalySlot("l3_a2", 3, new BlockPos(-5884, -4, 1784), List.of("carousel", "blackhole")),
            new AnomalySlot("l3_a3", 3, new BlockPos(-5853, -4, 1786), List.of("kissel", "electra")),
            new AnomalySlot("l3_a4", 3, new BlockPos(-5882, -4, 1798), List.of("kissel", "blackhole")),
            new AnomalySlot("l3_a5", 3, new BlockPos(-5869, -4, 1802), List.of("kissel", "steam")),
            new AnomalySlot("l3_a6", 3, new BlockPos(-5853, -4, 1806), List.of("kissel", "trampoline")),
            new AnomalySlot("l3_a7", 3, new BlockPos(-5866, -4, 1816), List.of("electra", "carousel")),
            new AnomalySlot("l3_a8", 3, new BlockPos(-5853, -4, 1826), List.of("carousel", "trampoline")),
            new AnomalySlot("l3_a9", 3, new BlockPos(-5867, -4, 1832), List.of("kissel", "blackhole")),
            new AnomalySlot("l3_a10", 3, new BlockPos(-5882, -4, 1834), List.of("kissel", "blackhole")),
            new AnomalySlot("l3_a11", 3, new BlockPos(-5894, -4, 1839), List.of("electra", "carousel")),
            new AnomalySlot("l3_a12", 3, new BlockPos(-5910, -4, 1844), List.of("electra", "trampoline")),
            new AnomalySlot("l3_a13", 3, new BlockPos(-5905, -4, 1847), List.of("kissel", "steam")),
            new AnomalySlot("l3_a14", 3, new BlockPos(-5881, -4, 1846), List.of("kissel", "steam")),
            new AnomalySlot("l3_a15", 3, new BlockPos(-5865, -4, 1846), List.of("carousel", "blackhole")),
            new AnomalySlot("l3_a16", 3, new BlockPos(-5852, -4, 1844), List.of("electra", "blackhole")),
            new AnomalySlot("l3_a17", 3, new BlockPos(-5876, -4, 1797), List.of("trampoline", "electra")),
            new AnomalySlot("l3_a18", 3, new BlockPos(-5858, -4, 1790), List.of("carousel", "electra"))
    );

    private GranitDungeonLayout() { }

    public static boolean isInsideDungeon(BlockPos pos) {
        return DUNGEON_BOUNDS.contains(pos);
    }

    public static boolean isInsideDungeon(double x, double y, double z) {
        return DUNGEON_BOUNDS.contains(x, y, z);
    }

    public static boolean isAgropromEntryBulkhead(BlockPos pos) {
        return AGROPROM_ENTRY_BULKHEAD.contains(pos);
    }

    public static boolean isDungeonExitBulkhead(BlockPos pos) {
        return DUNGEON_EXIT_BULKHEAD.contains(pos);
    }

    /** Resolves logical floor level (1, 2 or 3) from world Y inside the dungeon. */
    public static int levelOfY(int y) {
        if (y >= 40) return 1;
        if (y >= 24) return 2;
        return 3;
    }

    /** True if the coordinate sits inside any hermetic Bio-free breathing pocket. */
    public static boolean isInSafePocket(double x, double y, double z) {
        for (SafePocket pocket : BIO_SAFE_POCKETS) {
            if (pocket.bounds().contains(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    /** True if the position sits inside the Level III Adjoining Secret Archive (Y=-2). */
    public static boolean isInLevel3Archive(BlockPos pos) {
        return pos != null
                && pos.getY() == -2
                && pos.getX() >= -5848 && pos.getX() <= -5824
                && pos.getZ() >= 1796 && pos.getZ() <= 1840;
    }

    /**
     * Pure spatial filter defining where zombified garrison members may spawn or shamble on each floor:
     * keeps entry airlocks, stair shafts and small hermetic breathing booths clear while allowing all
     * main corridors, rooms, Bio-Theater floors, Server Canyon, Catastrophe Hall and (capped) L3 Archive.
     */
    public static boolean isZombifiedSpawnAllowed(int level, BlockPos pos) {
        if (pos == null) return false;
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();
        double cx = x + 0.5D;
        double cz = z + 0.5D;
        return switch (level) {
            case 1 -> y == 44
                    && x >= -5905 && x <= -5823
                    && z >= 1783 && z <= 1841
                    && !isInSafePocket(cx, y, cz);
            case 2 -> (y == 26 || y == 30)
                    && x >= -5914 && x <= -5818
                    && z >= 1776 && z <= 1833
                    && !isInSafePocket(cx, y, cz);
            case 3 -> (y == -4 || y == -2)
                    && x >= -5920 && x <= -5824
                    && z >= 1783 && z <= 1849
                    && (isInLevel3Archive(pos) || !isInSafePocket(cx, y, cz));
            default -> false;
        };
    }

    /**
     * Pure, framework-free randomized selector for zombified horde positions on one floor:
     * ~70% spread across the entire floor ({@code >= 4.5m} spacing) for broad room coverage,
     * plus ~30% paired cluster buddies ({@code 2.2..6.5m} from existing anchors on the same Y)
     * so rooms naturally hold both lone shamblers and small infected squads.
     */
    public static List<SpawnSlot> pickRandomZombifiedSpots(
            int floor,
            List<BlockPos> bfsCandidates,
            List<BlockPos> fallbackSeeds,
            List<BlockPos> activeAnomalies,
            List<BlockPos> plannedMutants,
            List<BlockPos> emitters,
            int targetCount,
            Random random) {
        if (targetCount <= 0) return List.of();
        List<BlockPos> pool = new ArrayList<>();
        if (bfsCandidates != null) {
            for (BlockPos p : bfsCandidates) {
                if (isZombifiedSpawnAllowed(floor, p)
                        && isClearOfHazards(p, activeAnomalies, plannedMutants, emitters)) {
                    pool.add(p);
                }
            }
        }
        if (pool.size() < targetCount && fallbackSeeds != null) {
            Set<BlockPos> seen = new HashSet<>(pool);
            for (BlockPos p : fallbackSeeds) {
                if (seen.add(p) && isClearOfHazards(p, activeAnomalies, plannedMutants, emitters)) {
                    pool.add(p);
                }
            }
        }
        Collections.shuffle(pool, random);

        List<BlockPos> chosen = new ArrayList<>(targetCount);
        int archiveCount = 0;
        int spreadTarget = Math.max(1, (int) Math.round(targetCount * 0.70D));

        // Pass 1: broad floor-wide spread (>= 4.5m apart) so every wing sees unpredictable threats.
        for (BlockPos p : pool) {
            if (chosen.size() >= spreadTarget) break;
            boolean inArchive = floor == 3 && isInLevel3Archive(p);
            if (inArchive && archiveCount >= MAX_L3_ARCHIVE_ZOMBIFIED) continue;
            if (isNearAnySameY(p, chosen, MIN_ZOMBIE_SPREAD_SPACING_SQR)) continue;
            chosen.add(p);
            if (inArchive) archiveCount++;
        }

        // Pass 2: natural infected clusters (2.2m..6.5m from an existing anchor on the same Y).
        for (BlockPos p : pool) {
            if (chosen.size() >= targetCount) break;
            if (chosen.contains(p)) continue;
            boolean inArchive = floor == 3 && isInLevel3Archive(p);
            if (inArchive && archiveCount >= MAX_L3_ARCHIVE_ZOMBIFIED) continue;
            if (isNearAnySameY(p, chosen, MIN_ZOMBIE_CLUSTER_DIST_SQR)) continue;
            if (!hasAnchorInRangeSameY(p, chosen, MIN_ZOMBIE_CLUSTER_DIST_SQR, MAX_ZOMBIE_CLUSTER_DIST_SQR)) continue;
            chosen.add(p);
            if (inArchive) archiveCount++;
        }

        // Pass 3: top up any remaining slots with relaxed spacing (>= 2.0m).
        for (BlockPos p : pool) {
            if (chosen.size() >= targetCount) break;
            if (chosen.contains(p)) continue;
            boolean inArchive = floor == 3 && isInLevel3Archive(p);
            if (inArchive && archiveCount >= MAX_L3_ARCHIVE_ZOMBIFIED) continue;
            if (isNearAnySameY(p, chosen, MIN_ZOMBIE_FALLBACK_SPACING_SQR)) continue;
            chosen.add(p);
            if (inArchive) archiveCount++;
        }

        List<SpawnSlot> result = new ArrayList<>(chosen.size());
        for (int i = 0; i < chosen.size(); i++) {
            BlockPos p = chosen.get(i);
            String role = rollZombifiedRole(floor, random);
            result.add(new SpawnSlot("l" + floor + "_z_dyn_" + i, floor, p, role));
        }
        return List.copyOf(result);
    }

    private static String rollZombifiedRole(int floor, Random random) {
        return switch (floor) {
            case 1 -> random.nextDouble() < 0.45D ? "light" : "medium";
            case 2 -> random.nextDouble() < 0.45D ? "medium" : "heavy";
            default -> "heavy";
        };
    }

    private static boolean isClearOfHazards(BlockPos p, List<BlockPos> anomalies,
                                            List<BlockPos> mutants, List<BlockPos> emitters) {
        return (anomalies == null || !isNearAnySameY(p, anomalies, MIN_ZOMBIE_ANOMALY_SPACING_SQR))
                && (mutants == null || !isNearAnySameY(p, mutants, MIN_ZOMBIE_MUTANT_SPACING_SQR))
                && (emitters == null || !isNearAnyHoriz(p, emitters, MIN_ZOMBIE_EMITTER_SPACING_SQR));
    }

    private static boolean isNearAnyHoriz(BlockPos pos, List<BlockPos> others, double minDistSqr) {
        for (BlockPos other : others) {
            double dx = pos.getX() - other.getX();
            double dz = pos.getZ() - other.getZ();
            if (dx * dx + dz * dz < minDistSqr) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNearAnySameY(BlockPos pos, List<BlockPos> others, double minDistSqr) {
        for (BlockPos other : others) {
            if (Math.abs(pos.getY() - other.getY()) > 2) continue;
            double dx = pos.getX() - other.getX();
            double dz = pos.getZ() - other.getZ();
            if (dx * dx + dz * dz < minDistSqr) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAnchorInRangeSameY(BlockPos pos, List<BlockPos> anchors,
                                                 double minDistSqr, double maxDistSqr) {
        for (BlockPos other : anchors) {
            if (pos.getY() != other.getY()) continue;
            double dx = pos.getX() - other.getX();
            double dz = pos.getZ() - other.getZ();
            double dSq = dx * dx + dz * dz;
            if (dSq >= minDistSqr && dSq <= maxDistSqr) {
                return true;
            }
        }
        return false;
    }

    /**
     * Authoritative Bio contamination dose at {@code (x, y, z)} inside the dungeon.
     * Returns {@code null} inside any hermetic breathing pocket or outside Bio zones.
     */
    public static InfectionDose bioDoseAt(double x, double y, double z) {
        if (!DUNGEON_BOUNDS.contains(x, y, z) || isInSafePocket(x, y, z)) {
            return null;
        }
        InfectionDose strongest = null;
        for (BioZone zone : BIO_ZONES) {
            if (zone.bounds().contains(x, y, z)) {
                InfectionDose dose = new InfectionDose(BASE_INFECTION_PER_TICK, zone.tier());
                strongest = strongest == null ? dose : strongest.merge(dose);
            }
        }
        return strongest;
    }

    /** Raw floor-wide psi rate (units/sec before suit filtration) for dungeon {@code level} (1..3). */
    public static int psiRatePerSecondForLevel(int level) {
        return switch (level) {
            case 1 -> PSI_RATE_LEVEL1_PER_SECOND;
            case 2 -> PSI_RATE_LEVEL2_PER_SECOND;
            case 3 -> PSI_RATE_LEVEL3_PER_SECOND;
            default -> 0;
        };
    }

    /**
     * Resolves which dungeon level's floor-wide psi field covers {@code (x, y, z)} (1, 2 or 3),
     * or {@code 0} outside the dungeon, inside the Level I entry airlock, or inside the sealed
     * Emergency Return Shaft. Bio breathing pockets do NOT shield Psi — players cool off by
     * retreating to a cleared previous level (or the entry airlock on Level I).
     */
    public static int psiLevelAt(double x, double y, double z) {
        if (!DUNGEON_BOUNDS.contains(x, y, z) || ENTRY_AIRLOCK_BOUNDS.contains(x, y, z)) {
            return 0;
        }
        for (PsiLevelZone zone : PSI_LEVEL_ZONES) {
            if (zone.bounds().contains(x, y, z)) {
                return zone.level();
            }
        }
        return 0;
    }

    /**
     * Authoritative floor-wide Psi exposure at {@code (x, y, z)} given the set of currently
     * alive psi-emitter nest IDs. Only the Level I entry airlock ({@link #ENTRY_AIRLOCK_BOUNDS}),
     * the Emergency Return Shaft, and already-cleared levels are Psi-free; Bio pockets still
     * take their floor's Psi while at least one emitter remains intact on that floor.
     */
    public static PsiExposure psiExposureAt(double x, double y, double z, Set<String> activeEmitterIds) {
        if (activeEmitterIds == null || activeEmitterIds.isEmpty()) {
            return null;
        }
        int level = psiLevelAt(x, y, z);
        if (level <= 0 || aliveEmittersOnLevel(level, activeEmitterIds) <= 0) {
            return null;
        }
        int rate = psiRatePerSecondForLevel(level);
        return rate > 0 ? new PsiExposure(level, rate, PSI_LEVEL_TIER) : null;
    }

    /** Counts how many emitters from {@code activeEmitterIds} belong to {@code level}. */
    public static int aliveEmittersOnLevel(int level, Set<String> activeEmitterIds) {
        if (activeEmitterIds == null || activeEmitterIds.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (EmitterNest nest : EMITTER_NESTS) {
            if (nest.level() == level && activeEmitterIds.contains(nest.id())) {
                count++;
            }
        }
        return count;
    }

    /** Finds the emitter nest registered at {@code pos}, or {@code null}. */
    public static EmitterNest emitterAt(BlockPos pos) {
        if (pos == null) return null;
        for (EmitterNest nest : EMITTER_NESTS) {
            if (nest.pos().equals(pos)) {
                return nest;
            }
        }
        return null;
    }

    /** Computes paused surface-raid ticks remaining at the moment of dungeon entry. */
    public static long computePausedRemaining(long agropromDeadline, long now) {
        return Math.max(0L, agropromDeadline - now);
    }

    /** Computes the resumed surface-raid deadline upon exiting the dungeon. */
    public static long computeResumedDeadline(long now, long pausedRemaining) {
        return now + Math.max(0L, pausedRemaining);
    }

    /**
     * Computes actual elapsed raid duration (surface time + cumulative Granit dungeon time)
     * for the PDA archive, even when the raid ends via death or timeout while the surface
     * deadline is frozen inside Granit.
     */
    public static int computeTotalRaidDurationTicks(long nominalRaidTicks, long agropromDeadline, long now,
                                                    boolean inDungeon, long pausedRemaining,
                                                    long enterTick, long priorDungeonTicks) {
        long surfaceElapsed;
        if (inDungeon) {
            surfaceElapsed = Math.max(0L, nominalRaidTicks - Math.max(0L, pausedRemaining));
        } else if (agropromDeadline > 0L) {
            long remaining = Math.max(0L, agropromDeadline - now);
            surfaceElapsed = Math.max(0L, nominalRaidTicks - remaining);
        } else {
            surfaceElapsed = 0L;
        }
        long currentDungeonElapsed = (inDungeon && enterTick > 0L) ? Math.max(0L, now - enterTick) : 0L;
        long total = surfaceElapsed + Math.max(0L, priorDungeonTicks) + currentDungeonElapsed;
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, total));
    }

    /**
     * 3D Euclidean distance from {@code (x, y, z)} to the nearest Granit Bio zone within
     * {@code maxDistance}, or {@link Double#POSITIVE_INFINITY} outside the dungeon or inside
     * a hermetic safe pocket. Returns {@code 0.0} when already inside a Bio zone.
     */
    public static double bioDistanceWithin(double x, double y, double z, double maxDistance) {
        if (maxDistance < 0.0D || !DUNGEON_BOUNDS.contains(x, y, z) || isInSafePocket(x, y, z)) {
            return Double.POSITIVE_INFINITY;
        }
        double bestSq = maxDistance * maxDistance;
        boolean found = false;
        for (BioZone zone : BIO_ZONES) {
            Box3D b = zone.bounds();
            double dx = axisDistance(x, b.minX(), b.maxX() + 1.0D);
            double dy = axisDistance(y, b.minY(), b.maxY() + 1.0D);
            double dz = axisDistance(z, b.minZ(), b.maxZ() + 1.0D);
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq <= bestSq) {
                bestSq = distSq;
                found = true;
                if (bestSq == 0.0D) {
                    return 0.0D;
                }
            }
        }
        return found ? Math.sqrt(bestSq) : Double.POSITIVE_INFINITY;
    }

    private static double axisDistance(double value, double min, double max) {
        if (value < min) return min - value;
        if (value > max) return value - max;
        return 0.0D;
    }
}
