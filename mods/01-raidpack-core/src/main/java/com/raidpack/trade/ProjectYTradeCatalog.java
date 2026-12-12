package com.raidpack.trade;

import com.raidpack.decor.CrateCapacity;

import com.raidpack.armor.ArmorProfile;
import com.raidpack.compat.tacz.GeneratedGunMode;
import com.raidpack.content.artefact.ArtefactContainerContent;
import com.raidpack.pda.RatingProgression;
import com.raidpack.pda.RatingProgression.Rank;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-authoritative trade catalog for base traders.
 *
 * <p>Weapons are TaCZ guns and ammo only, built through the TaCZ item
 * builders so every stack arrives with valid NBT (model, name, fire mode).
 * Guns are grouped by the TaCZ weapon type (pistol, SMG, rifle, shotgun,
 * sniper, MG) and ammo forms its own group. Armor is OFT Legacy suits
 * from the content module, split into combat/combined/scientific/clothing. Consumables are
 * split into medicine and food. Furniture is a curated ZCraft selection for
 * the player's shelter. Each purchase delivers one item, or 60 rounds for
 * ammunition. Offers whose content is absent
 * (unknown gun/ammo data, missing item) resolve to empty and are hidden
 * automatically. Weapon and armor purchases require a character rank. Furniture,
 * consumables, devices and ammunition are available at every rank.</p>
 */
public final class ProjectYTradeCatalog {
    private static Offer artefactContainer(String item, int price, Rank rank) {
        return new Offer(item, Category.DEVICES, Sub.ARTEFACT_CONTAINERS, "raidpack:" + item, 1, price, rank);
    }

    public enum Category {
        WEAPONS,
        ARMOR,
        CONSUMABLES,
        FURNITURE,
        DEVICES
    }

    /** Second-level group inside a {@link Category}, shown as filter chips. */
    public enum Sub {
        PISTOL(Category.WEAPONS),
        SMG(Category.WEAPONS),
        RIFLE(Category.WEAPONS),
        SHOTGUN(Category.WEAPONS),
        SNIPER(Category.WEAPONS),
        MG(Category.WEAPONS),
        AMMO(Category.WEAPONS),
        ATTACHMENTS(Category.WEAPONS),
        ARMOR_COMBAT(Category.ARMOR),
        ARMOR_COMBINED(Category.ARMOR),
        ARMOR_SCIENTIFIC(Category.ARMOR),
        ARMOR_CLOTHING(Category.ARMOR),
        MEDICINE(Category.CONSUMABLES),
        FOOD(Category.CONSUMABLES),
        MISC(Category.CONSUMABLES),
        FURNITURE_REST(Category.FURNITURE),
        FURNITURE_STORAGE(Category.FURNITURE),
        FURNITURE_KITCHEN(Category.FURNITURE),
        FURNITURE_WORKSHOP(Category.FURNITURE),
        FURNITURE_LIGHTING(Category.FURNITURE),
        DETECTORS(Category.DEVICES),
        NVG(Category.DEVICES),
        ARTEFACTS(Category.DEVICES),
        ARTEFACT_CONTAINERS(Category.DEVICES);

        public final Category parent;

        Sub(Category parent) {
            this.parent = parent;
        }

        public String key() {
            return "trader.raidpack.sub." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public record Offer(String id, Category category, Sub sub, String itemId, int count,
                        int price, Rank minRank, String gunId,
                        String ammoId, int ammoCount) {
        public Offer {
            if (category == Category.FURNITURE || category == Category.CONSUMABLES
                    || (category == Category.DEVICES && sub != Sub.ARTEFACT_CONTAINERS)
                    || sub == Sub.AMMO) {
                minRank = Rank.NOVICE;
            } else {
                java.util.Objects.requireNonNull(minRank, "Offer requires a minimum rank");
            }
        }

        public Offer(String id, Category category, Sub sub, String itemId, int count,
                     int price, Rank minRank) {
            this(id, category, sub, itemId, count, price, minRank, null, null, 0);
        }

        public static Offer gun(String id, String gunDataId, int price, Rank minRank,
                                Sub sub) {
            return new Offer(id, Category.WEAPONS, sub, "tacz:modern_kinetic_gun", 1,
                    price, minRank, gunDataId, null, 0);
        }

        public static Offer ammo(String id, String ammoDataId, int count,
                                 int price, Rank minRank) {
            return new Offer(id, Category.WEAPONS, Sub.AMMO, "tacz:ammo", count,
                    price, minRank, null, ammoDataId, count);
        }

        public static Offer suit(String id, String suitId) {
            ArmorProfile profile = java.util.Objects.requireNonNull(ArmorProfile.get(suitId),
                    "Unknown armor profile: " + suitId);
            Sub sub = switch (profile.suitClass()) {
                case COMBAT -> Sub.ARMOR_COMBAT;
                case COMBINED -> Sub.ARMOR_COMBINED;
                case SCIENTIFIC -> Sub.ARMOR_SCIENTIFIC;
                case CLOTHING -> Sub.ARMOR_CLOTHING;
            };
            return new Offer(id, Category.ARMOR, sub, "raidpack:legacy_armor_" + suitId, 1,
                    profile.price(), profile.rank(), null, null, 0);
        }

        public static Offer furniture(String blockId, int price, Sub sub) {
            return new Offer("furniture_" + blockId, Category.FURNITURE, sub,
                    "zcraft_decorations:" + blockId, 1, price, Rank.NOVICE);
        }

        public static Offer storage(String blockId, Sub sub) {
            int capacity = CrateCapacity.configured("zcraft_decorations:" + blockId);
            return furniture(blockId, CrateCapacity.price(capacity), sub);
        }

        public int capacity() {
            return category == Category.FURNITURE ? CrateCapacity.configured(itemId) : 0;
        }

        /** True when the referenced content resolves to a real stack. */
        public boolean isAvailable() {
            return !previewStack().isEmpty();
        }

        /** Builds a fresh sold stack, or {@link ItemStack#EMPTY} when unavailable. */
        public ItemStack createStack() {
            try {
                if (gunId() != null) {
                    ItemStack gun = GunItemBuilder.create()
                            .setId(new ResourceLocation(gunId()))
                            .build();
                    return GeneratedGunMode.preferAutomatic(gun);
                }
                if (ammoId() != null) {
                    ItemStack ammo = AmmoItemBuilder.create()
                            .setCount(Math.max(1, ammoCount()))
                            .setId(new ResourceLocation(ammoId()))
                            .build();
                    return ammo == null ? ItemStack.EMPTY : ammo;
                }
            } catch (Exception ignored) {
                return ItemStack.EMPTY;
            }
            Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId()));
            if (item == null) {
                return ItemStack.EMPTY;
            }
            return new ItemStack(item, Math.max(1, count()));
        }

        /**
         * Cached render copy. Builder calls do registry lookups, so the hot
         * render path reuses one copy per offer instead of rebuilding it.
         */
        public ItemStack previewStack() {
            return PREVIEWS.computeIfAbsent(id(), ignored -> createStack());
        }

        /** Shared client/server purchase rule; gear requires the named rank. */
        public boolean isUnlocked(int rating) {
            return RatingProgression.rankFor(rating).ordinal() >= minRank().ordinal();
        }
    }

    private static final Map<String, Offer> OFFERS = new LinkedHashMap<>();
    private static final Map<String, Integer> GUN_PRICES = new LinkedHashMap<>();
    private static final Map<String, ItemStack> PREVIEWS = new ConcurrentHashMap<>();

    static {
        // Every gun from the TaCZ default pack that fits the Zone concept,
        // grouped by the type declared in the pack's gun index (pistol / smg /
        // rifle / shotgun / sniper / mg). Heavy western military hardware
        // (M249, FN Evolys, minigun, M107, M320, RPG-7) is deliberately not
        // sold. Prices follow the raid-income/class progression documented in
        // _dev/docs/architecture/economy.md §7. Unknown gun data resolves to
        // empty and hides the row instead of showing a broken stack.
        // Purchases use the character rank; quest gear uses its location's rank ceiling.
        // Ammo, furniture and consumables are always available at Novice.
        // --- Pistols ---
        // Novice pistols leave room for a jacket and supplies within 30k.
        // The 30.10.2026 rank plan moves the Taurus to Master; its price stays.
        // Advanced gear costs several successful raids at ~20-25k net per raid.
        // Raw pellet DPS does not determine shotgun prices: at the same rank
        // they remain cheaper than rifles, which cover a broader combat role.
        add(Offer.gun("pistol_taurus943", "tacz:taurus943", 8_000, Rank.MASTER, Sub.PISTOL));
        add(Offer.gun("pistol_glock", "tacz:glock_17", 10_000, Rank.NOVICE, Sub.PISTOL));
        add(Offer.gun("pistol_m9a4", "tacz:m9a4", 11_000, Rank.NOVICE, Sub.PISTOL));
        add(Offer.gun("pistol_rhino357", "tacz:rhino357", 24_000, Rank.VETERAN, Sub.PISTOL));
        add(Offer.gun("pistol_b93r", "tacz:b93r", 28_000, Rank.EXPERIENCED, Sub.PISTOL));
        add(Offer.gun("pistol_m1911", "tacz:m1911", 14_000, Rank.NOVICE, Sub.PISTOL));
        add(Offer.gun("pistol_p320", "tacz:p320", 25_000, Rank.EXPERIENCED, Sub.PISTOL));
        add(Offer.gun("pistol_deagle", "tacz:deagle", 40_000, Rank.VETERAN, Sub.PISTOL));
        add(Offer.gun("pistol_cz75", "tacz:cz75", 30_000, Rank.EXPERIENCED, Sub.PISTOL));
        add(Offer.gun("pistol_deagle_golden", "tacz:deagle_golden", 45_000, Rank.MASTER, Sub.PISTOL));
        add(Offer.gun("pistol_timeless50", "tacz:timeless50", 55_000, Rank.LEGEND, Sub.PISTOL));
        add(Offer.gun("pistol_taurus500", "tacz:taurus500", 70_000, Rank.LEGEND, Sub.PISTOL));
        // --- SMGs ---
        add(Offer.gun("smg_uzi", "tacz:uzi", 45_000, Rank.NOVICE, Sub.SMG));
        add(Offer.gun("smg_mp5", "tacz:hk_mp5a5", 60_000, Rank.NOVICE, Sub.SMG));
        add(Offer.gun("smg_ump45", "tacz:ump45", 65_000, Rank.EXPERIENCED, Sub.SMG));
        add(Offer.gun("smg_vector", "tacz:vector45", 95_000, Rank.MASTER, Sub.SMG));
        add(Offer.gun("smg_p90", "tacz:p90", 130_000, Rank.VETERAN, Sub.SMG));
        // --- Rifles ---
        add(Offer.gun("rifle_m16a4", "tacz:m16a4", 80_000, Rank.NOVICE, Sub.RIFLE));
        add(Offer.gun("rifle_sks", "tacz:sks_tactical", 70_000, Rank.NOVICE, Sub.RIFLE));
        add(Offer.gun("rifle_m16a1", "tacz:m16a1", 125_000, Rank.VETERAN, Sub.RIFLE));
        add(Offer.gun("rifle_m4a1", "tacz:m4a1", 135_000, Rank.EXPERIENCED, Sub.RIFLE));
        add(Offer.gun("rifle_qbz191", "tacz:qbz_191", 175_000, Rank.VETERAN, Sub.RIFLE));
        add(Offer.gun("rifle_g36k", "tacz:g36k", 180_000, Rank.MASTER, Sub.RIFLE));
        add(Offer.gun("rifle_ak47", "tacz:ak47", 120_000, Rank.VETERAN, Sub.RIFLE));
        add(Offer.gun("rifle_fnfal", "tacz:fn_fal", 145_000, Rank.VETERAN, Sub.RIFLE));
        add(Offer.gun("rifle_scarl", "tacz:scar_l", 140_000, Rank.EXPERIENCED, Sub.RIFLE));
        add(Offer.gun("rifle_qbz95", "tacz:qbz_95", 130_000, Rank.VETERAN, Sub.RIFLE));
        add(Offer.gun("rifle_aug", "tacz:aug", 170_000, Rank.VETERAN, Sub.RIFLE));
        add(Offer.gun("rifle_hkg3", "tacz:hk_g3", 140_000, Rank.VETERAN, Sub.RIFLE));
        add(Offer.gun("rifle_mk14", "tacz:mk14", 190_000, Rank.MASTER, Sub.RIFLE));
        add(Offer.gun("rifle_type81", "tacz:type_81", 125_000, Rank.VETERAN, Sub.RIFLE));
        add(Offer.gun("rifle_spr15", "tacz:spr15hb", 160_000, Rank.MASTER, Sub.RIFLE));
        add(Offer.gun("rifle_scarh", "tacz:scar_h", 260_000, Rank.LEGEND, Sub.RIFLE));
        // --- Shotguns ---
        add(Offer.gun("shotgun_db_short", "tacz:db_short", 30_000, Rank.NOVICE, Sub.SHOTGUN));
        add(Offer.gun("shotgun_db_long", "tacz:db_long", 35_000, Rank.NOVICE, Sub.SHOTGUN));
        add(Offer.gun("shotgun_m870", "tacz:m870", 50_000, Rank.EXPERIENCED, Sub.SHOTGUN));
        add(Offer.gun("shotgun_m1014", "tacz:m1014", 95_000, Rank.VETERAN, Sub.SHOTGUN));
        add(Offer.gun("shotgun_aa12", "tacz:aa12", 150_000, Rank.LEGEND, Sub.SHOTGUN));
        add(Offer.gun("shotgun_spas12", "tacz:spas_12", 110_000, Rank.MASTER, Sub.SHOTGUN));
        // --- Snipers ---
        add(Offer.gun("sniper_springfield1873", "tacz:springfield1873", 45_000, Rank.NOVICE, Sub.SNIPER));
        add(Offer.gun("sniper_m700", "tacz:m700", 140_000, Rank.VETERAN, Sub.SNIPER));
        add(Offer.gun("sniper_kar98", "tacz:kar98", 100_000, Rank.EXPERIENCED, Sub.SNIPER));
        add(Offer.gun("sniper_awp", "tacz:ai_awp", 220_000, Rank.MASTER, Sub.SNIPER));
        add(Offer.gun("sniper_m95", "tacz:m95", 320_000, Rank.LEGEND, Sub.SNIPER));
        // --- Machine guns ---
        add(Offer.gun("mg_rpk", "tacz:rpk", 200_000, Rank.MASTER, Sub.MG));
        // TaCZ ammunition sold in 60-round packs; prices scale with caliber penetration tier:
        // light (5% AP): 2 400-3 900 (12g shells 7 200), medium (10%): 6 000-7 800,
        // medium-heavy (20%): 10 800, heavy / sniper (30%): 16 800-72 000.
        add(Offer.ammo("ammo_22wmr", "tacz:22wmr", 60, 2_400, Rank.NOVICE));
        add(Offer.ammo("ammo_9mm", "tacz:9mm", 60, 3_000, Rank.NOVICE));
        add(Offer.ammo("ammo_45acp", "tacz:45acp", 60, 3_900, Rank.NOVICE));
        add(Offer.ammo("ammo_12g", "tacz:12g", 60, 7_200, Rank.NOVICE));
        add(Offer.ammo("ammo_556", "tacz:556x45", 60, 6_000, Rank.NOVICE));
        add(Offer.ammo("ammo_57x28", "tacz:57x28", 60, 6_600, Rank.NOVICE));
        add(Offer.ammo("ammo_58x42", "tacz:58x42", 60, 6_600, Rank.NOVICE));
        add(Offer.ammo("ammo_357mag", "tacz:357mag", 60, 7_800, Rank.NOVICE));
        add(Offer.ammo("ammo_762x39", "tacz:762x39", 60, 10_800, Rank.NOVICE));
        add(Offer.ammo("ammo_308", "tacz:308", 60, 16_800, Rank.NOVICE));
        add(Offer.ammo("ammo_50ae", "tacz:50ae", 60, 18_000, Rank.NOVICE));
        add(Offer.ammo("ammo_792x57", "tacz:792x57", 60, 19_200, Rank.NOVICE));
        add(Offer.ammo("ammo_3006", "tacz:30_06", 60, 19_800, Rank.NOVICE));
        add(Offer.ammo("ammo_45_70", "tacz:45_70", 60, 22_800, Rank.NOVICE));
        add(Offer.ammo("ammo_500mag", "tacz:500mag", 60, 28_800, Rank.NOVICE));
        add(Offer.ammo("ammo_338", "tacz:338", 60, 30_000, Rank.NOVICE));
        add(Offer.ammo("ammo_50bmg", "tacz:50bmg", 60, 72_000, Rank.NOVICE));

        // Stable offer ids preserve saved rewards. Shared profiles also drive
        // item descriptions and special orders, keeping class/rank/price in sync.
        ArmorProfile.all().stream().filter(ArmorProfile::soldByTrader)
                .sorted(java.util.Comparator.comparing(ArmorProfile::rank)
                        .thenComparingInt(ArmorProfile::price).thenComparing(ArmorProfile::suitId))
                .forEach(profile -> add(Offer.suit("armor_" + profile.suitId(), profile.suitId())));

        // Basic field devices are available at every character rank.
        add(new Offer("detector_otklik", Category.DEVICES, Sub.DETECTORS,
                "raidpack:detector_otklik", 1, 15_000, Rank.NOVICE));
        add(new Offer("detector_radar", Category.DEVICES, Sub.DETECTORS,
                "raidpack:detector_radar", 1, 45_000, Rank.NOVICE));
        add(new Offer("nvg_makeshift", Category.DEVICES, Sub.NVG,
                "raidpack:makeshift_nvg", 1, 18_000, Rank.NOVICE));
        add(artefactContainer(ArtefactContainerContent.MAKESHIFT_ID, 100_000, Rank.NOVICE));
        add(artefactContainer(ArtefactContainerContent.STALKER_ID, 350_000, Rank.EXPERIENCED));
        add(artefactContainer(ArtefactContainerContent.MASTERWORK_ID, 500_000, Rank.VETERAN));

        // Consumables: medicine and basic food, sold one item per purchase.
        add(new Offer("medkit", Category.CONSUMABLES, Sub.MEDICINE, "raidpack:medkit", 1, 3_000, Rank.NOVICE));
        add(new Offer("army_medkit", Category.CONSUMABLES, Sub.MEDICINE, "raidpack:army_medkit", 1, 5_000, Rank.NOVICE));
        add(new Offer("sci_medkit", Category.CONSUMABLES, Sub.MEDICINE, "raidpack:sci_medkit", 1, 7_000, Rank.NOVICE));
        add(new Offer("med_cocktail", Category.CONSUMABLES, Sub.MEDICINE, "raidpack:med_cocktail", 1, 6_000, Rank.NOVICE));
        add(new Offer("caffeine_tablets", Category.CONSUMABLES, Sub.MEDICINE, "raidpack:caffeine_tablets", 1, 750, Rank.NOVICE));
        add(new Offer("antirad_tablets", Category.CONSUMABLES, Sub.MEDICINE, "raidpack:antirad_tablets", 1, 1_800, Rank.NOVICE));
        add(new Offer("bio_sorbent_tablets", Category.CONSUMABLES, Sub.MEDICINE, "raidpack:bio_sorbent_tablets", 1, 2_000, Rank.NOVICE));
        add(new Offer("psi_blocker_tablets", Category.CONSUMABLES, Sub.MEDICINE, "raidpack:psi_blocker_tablets", 1, 2_200, Rank.NOVICE));
        add(new Offer("enterosorbent_tablets", Category.CONSUMABLES, Sub.MEDICINE, "raidpack:enterosorbent_tablets", 1, 1_500, Rank.NOVICE));
        add(new Offer("ration_bread", Category.CONSUMABLES, Sub.FOOD, "minecraft:bread", 1, 100, Rank.NOVICE));
        add(new Offer("ration_beef", Category.CONSUMABLES, Sub.FOOD, "minecraft:cooked_beef", 1, 240, Rank.NOVICE));
        add(new Offer("ration_energy_drink", Category.CONSUMABLES, Sub.FOOD,
                "raidpack:energy_drink", 1, 300, Rank.NOVICE));
        add(new Offer("ration_sausage", Category.CONSUMABLES, Sub.FOOD,
                "minecraft:golden_carrot", 1, 180, Rank.NOVICE));

        // Shelter furnishings only: intact indoor furniture and a few workshop
        // props. No wreckage, outdoor machinery, or loot-generating raid crates.
        // ZCraft remains optional: missing items use the normal availability filter.
        add(new Offer("construction_sledgehammer", Category.FURNITURE, Sub.FURNITURE_WORKSHOP,
                "raidpack:construction_sledgehammer", 1, 3_500, Rank.NOVICE));
        add(Offer.furniture("sfz_chuandian_1", 1_500, Sub.FURNITURE_REST));
        add(Offer.furniture("sfz_tiejiachuang", 4_000, Sub.FURNITURE_REST));
        add(Offer.furniture("sfz_mubanchuang", 3_000, Sub.FURNITURE_REST));
        add(Offer.furniture("sfz_zhuozi_3", 2_000, Sub.FURNITURE_REST));
        add(Offer.furniture("sfz_zhuozi", 2_500, Sub.FURNITURE_REST));
        add(Offer.furniture("sfz_hongsedengzi", 1_000, Sub.FURNITURE_REST));
        add(Offer.furniture("sfz_dengzi", 750, Sub.FURNITURE_REST));
        add(Offer.furniture("sfz_changshafa", 5_000, Sub.FURNITURE_REST));

        add(Offer.furniture("sfz_muyigui", 4_000, Sub.FURNITURE_STORAGE));
        add(Offer.furniture("sfz_huangsetiepigui", 3_000, Sub.FURNITURE_STORAGE));
        add(Offer.furniture("sfz_huowujia", 3_500, Sub.FURNITURE_STORAGE));
        add(Offer.furniture("sfz_huojia", 2_500, Sub.FURNITURE_STORAGE));
        add(Offer.furniture("sfz_tiejiazi", 5_000, Sub.FURNITURE_STORAGE));

        // These blocks use DecorCrateStorage and accept deposited items.
        // Shelter crates are excluded from raid loot refills by the safe zone.
        add(Offer.storage("sfz_cangkuxiangzi", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_mutouxiangzi", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_yiliaoxiangzi", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_baoxiangui", Sub.FURNITURE_STORAGE));

        // Every registered weapon crate and weapon cabinet from ZCraft is
        // sold in storage furniture. All of them are loot-capable
        // DecorCrateStorage blocks (CrateCategory.WEAPON / AMMO-safe guard),
        // and their Russian names already ship in the zcraft_decorations
        // translation. Prices follow the existing container scale: wooden and
        // steel crates sit between the warehouse and green boxes, the stacked
        // crates and the large box hold more gear, the weapon cabinet and the
        // weapon safe match the cupboard/safe tier.
        add(Offer.storage("sfz_wuqimuxiang", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_wqx_11", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_lvsewuqixiang", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_duidiewuqimuxiang", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_daxingwuqixiang", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_qiangguizi", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_wuqibaoxianxiang", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_csdanyaoxiang", Sub.FURNITURE_STORAGE));

        add(Offer.storage("sfz_bingxiang", Sub.FURNITURE_KITCHEN));
        add(Offer.furniture("sfz_zaotai", 7_000, Sub.FURNITURE_KITCHEN));
        add(Offer.furniture("sfz_xishouchi", 2_500, Sub.FURNITURE_KITCHEN));

        add(Offer.furniture("sfz_shouyinji", 3_000, Sub.FURNITURE_WORKSHOP));
        add(Offer.furniture("sfz_lantugongjutai", 4_500, Sub.FURNITURE_WORKSHOP));
        add(Offer.storage("sfz_wenjiangui", Sub.FURNITURE_WORKSHOP));
        add(Offer.furniture("sfz_dianbiao", 3_000, Sub.FURNITURE_WORKSHOP));

        // Shelter-appropriate ZCraft lighting fixtures (indoor lamps,
        // caged wall/ceiling light and tripod work floodlight).
        add(Offer.furniture("sfz_taidengai", 1_000, Sub.FURNITURE_LIGHTING));
        add(Offer.furniture("sfz_taidenggao", 1_800, Sub.FURNITURE_LIGHTING));
        add(Offer.furniture("deng_1", 2_000, Sub.FURNITURE_LIGHTING));
        add(Offer.furniture("tan_zhao_deng_1", 2_500, Sub.FURNITURE_LIGHTING));
        add(Offer.furniture("deng_3", 3_500, Sub.FURNITURE_LIGHTING));

        // Additional shelter containers. These blocks are registered ZCraft
        // cupboards, food cabinets and the cryo chamber that open the Project Y
        // storage screen (DecorCrateStorage) once the player places them in the base.
        add(Offer.storage("sfz_shipingui", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_daxingshipingui", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_kongshipingui", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_lengdongcang", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_ju_zi", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_kong_ju_zi", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_mu_yi_ju_guan", Sub.FURNITURE_STORAGE));
        add(Offer.storage("sfz_caidanxiang", Sub.FURNITURE_STORAGE));
    }

    private ProjectYTradeCatalog() {
    }

    private static void add(Offer offer) {
        OFFERS.put(offer.id(), offer);
        if (offer.gunId() != null) {
            GUN_PRICES.putIfAbsent(offer.gunId(), offer.price());
        }
    }

    /** Trader price for a TaCZ gun id, or 0 when the weapon is not in the catalog. */
    public static int gunPrice(String gunId) {
        if (gunId == null || gunId.isBlank()) {
            return 0;
        }
        return GUN_PRICES.getOrDefault(gunId, 0);
    }

    /** Catalog metadata; querying it never resolves an item stack or accesses a world. */
    public static List<Offer> all() {
        return List.copyOf(OFFERS.values());
    }

    public static Offer byId(String offerId) {
        return offerId == null ? null : OFFERS.get(offerId);
    }

    /**
     * Registered offers of one sub-group whose content resolves in this
     * instance (guns/ammo with present TaCZ data, existing items). Used by
     * the quest reward table; purchase ranks are ignored on purpose —
     * quest loot is earned in the field, not bought.
     */
    public static List<Offer> availableOf(Sub sub) {
        List<Offer> result = new ArrayList<>();
        for (Offer offer : OFFERS.values()) {
            if (offer.sub() == sub && offer.isAvailable()) {
                result.add(offer);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Sub-groups offered for a tab, in display order (the screen prepends
     * its own "all" chip).
     */
    public static List<Sub> subsOf(Category category) {
        List<Sub> subs = new ArrayList<>();
        for (Sub sub : Sub.values()) {
            if (sub.parent == category
                    && OFFERS.values().stream().anyMatch(offer -> offer.sub() == sub)) {
                subs.add(sub);
            }
        }
        return Collections.unmodifiableList(subs);
    }

    /**
     * Visible offers of one tab, optionally narrowed to a sub-group
     * ({@code sub == null} keeps the whole tab): registered content only.
     *
     * <p>Default storefront order follows the filter chips: pistols, SMGs,
     * rifles, shotguns, snipers, machine guns, ammunition, then the next
     * category's groups. Inside one group unlocked offers come first, then
     * rank-locked ones, both cheapest first. The screen starts every group on
     * a fresh grid row, so the catalogue reads row by row instead of mixing
     * classes.</p>
     */
    public static List<Offer> visible(Category category, Sub sub, int rating) {
        List<Offer> offers = new ArrayList<>();
        for (Offer offer : OFFERS.values()) {
            if (offer.category() != category || !offer.isAvailable()) {
                continue;
            }
            if (sub != null && offer.sub() != sub) {
                continue;
            }
            offers.add(offer);
        }
        offers.sort(java.util.Comparator
                .comparingInt((Offer offer) -> offer.sub().ordinal())
                .thenComparingInt(offer -> offer.isUnlocked(rating) ? 0 : 1)
                .thenComparingInt(Offer::price)
                .thenComparing(Offer::id));
        return Collections.unmodifiableList(offers);
    }

    /** Count of visible offers per tab, for the navigation badges. */
    public static int visibleCount(Category category, int rating) {
        int count = 0;
        for (Offer offer : OFFERS.values()) {
            if (offer.category() == category && offer.isAvailable()) {
                count++;
            }
        }
        return count;
    }
}
