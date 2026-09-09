package com.example.examplemod.trade;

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
 * sniper, MG, RPG) and ammo forms its own group. Armor is OFT Legacy suits
 * from the content module, split into light/medium/heavy. Consumables are
 * split into medicine, food and misc. Offers whose content is absent
 * (unknown gun/ammo data, missing item) resolve to empty and are hidden
 * automatically. Reputation gating reuses the PDA reputation scale
 * ({@code -100..1000}) owned by {@code ProjectYReputation}; this catalog
 * only stores the requirement.</p>
 */
public final class ProjectYTradeCatalog {
    public enum Category {
        WEAPONS,
        ARMOR,
        CONSUMABLES
    }

    /** Second-level group inside a {@link Category}, shown as filter chips. */
    public enum Sub {
        PISTOL(Category.WEAPONS),
        SMG(Category.WEAPONS),
        RIFLE(Category.WEAPONS),
        SHOTGUN(Category.WEAPONS),
        SNIPER(Category.WEAPONS),
        MG(Category.WEAPONS),
        RPG(Category.WEAPONS),
        AMMO(Category.WEAPONS),
        ARMOR_LIGHT(Category.ARMOR),
        ARMOR_MEDIUM(Category.ARMOR),
        ARMOR_HEAVY(Category.ARMOR),
        MEDICINE(Category.CONSUMABLES),
        FOOD(Category.CONSUMABLES),
        MISC(Category.CONSUMABLES);

        public final Category parent;

        Sub(Category parent) {
            this.parent = parent;
        }

        public String key() {
            return "trader.examplemod.sub." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public record Offer(String id, Category category, Sub sub, String itemId, int count,
                        int price, int minReputation, String gunId,
                        String ammoId, int ammoCount) {
        public Offer(String id, Category category, Sub sub, String itemId, int count,
                     int price, int minReputation) {
            this(id, category, sub, itemId, count, price, minReputation, null, null, 0);
        }

        public static Offer gun(String id, String gunDataId, int price, int minReputation,
                                Sub sub) {
            return new Offer(id, Category.WEAPONS, sub, "tacz:modern_kinetic_gun", 1,
                    price, minReputation, gunDataId, null, 0);
        }

        public static Offer ammo(String id, String ammoDataId, int count,
                                 int price, int minReputation) {
            return new Offer(id, Category.WEAPONS, Sub.AMMO, "tacz:ammo", count,
                    price, minReputation, null, ammoDataId, count);
        }

        public static Offer suit(String id, String suitId, int price, int minReputation,
                                 Sub sub) {
            return new Offer(id, Category.ARMOR, sub, "examplemod:legacy_armor_" + suitId, 1,
                    price, minReputation, null, null, 0);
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
                    return gun == null ? ItemStack.EMPTY : gun;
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

        /** True when the player's reputation with the trader unlocks this offer. */
        public boolean isUnlocked(int reputation) {
            return reputation >= minReputation();
        }
    }

    private static final Map<String, Offer> OFFERS = new LinkedHashMap<>();
    private static final Map<String, ItemStack> PREVIEWS = new ConcurrentHashMap<>();

    static {
        // Every gun from the TaCZ default pack, grouped by the type declared
        // in the pack's gun index (pistol / smg / rifle / shotgun / sniper /
        // mg / rpg). Unknown gun data resolves to empty and hides the row
        // instead of showing a broken stack.
        // NOTE: reputation gates are parked at 0 for now. The gating system
        // (Offer.minReputation, lock visuals, server checks) stays in place
        // and can be re-tuned per offer later.
        // --- Pistols ---
        add(Offer.gun("pistol_taurus943", "tacz:taurus943", 22_000, 0, Sub.PISTOL));
        add(Offer.gun("pistol_glock", "tacz:glock_17", 25_000, 0, Sub.PISTOL));
        add(Offer.gun("pistol_cz75", "tacz:cz75", 26_000, 0, Sub.PISTOL));
        add(Offer.gun("pistol_p320", "tacz:p320", 27_000, 0, Sub.PISTOL));
        add(Offer.gun("pistol_m1911", "tacz:m1911", 28_000, 0, Sub.PISTOL));
        add(Offer.gun("pistol_m9a4", "tacz:m9a4", 29_000, 0, Sub.PISTOL));
        add(Offer.gun("pistol_b93r", "tacz:b93r", 30_000, 0, Sub.PISTOL));
        add(Offer.gun("pistol_rhino357", "tacz:rhino357", 36_000, 0, Sub.PISTOL));
        add(Offer.gun("pistol_mk23", "tacz:hk_mk23", 38_000, 0, Sub.PISTOL));
        add(Offer.gun("pistol_lonetrail", "tacz:lonetrail", 40_000, 0, Sub.PISTOL));
        add(Offer.gun("pistol_taurus500", "tacz:taurus500", 44_000, 0, Sub.PISTOL));
        add(Offer.gun("pistol_deagle", "tacz:deagle", 45_000, 0, Sub.PISTOL));
        add(Offer.gun("pistol_timeless50", "tacz:timeless50", 48_000, 0, Sub.PISTOL));
        add(Offer.gun("pistol_deagle_golden", "tacz:deagle_golden", 60_000, 0, Sub.PISTOL));
        // --- SMGs ---
        add(Offer.gun("smg_uzi", "tacz:uzi", 30_000, 0, Sub.SMG));
        add(Offer.gun("smg_ump45", "tacz:ump45", 46_000, 0, Sub.SMG));
        add(Offer.gun("smg_mp5", "tacz:hk_mp5a5", 48_000, 0, Sub.SMG));
        add(Offer.gun("smg_p90", "tacz:p90", 52_000, 0, Sub.SMG));
        add(Offer.gun("smg_vector", "tacz:vector45", 55_000, 0, Sub.SMG));
        // --- Rifles ---
        add(Offer.gun("rifle_m16a1", "tacz:m16a1", 45_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_type81", "tacz:type_81", 48_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_m16a4", "tacz:m16a4", 50_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_qbz95", "tacz:qbz_95", 52_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_g36k", "tacz:g36k", 56_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_aug", "tacz:aug", 58_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_hkg3", "tacz:hk_g3", 58_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_ak47", "tacz:ak47", 60_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_fnfal", "tacz:fn_fal", 62_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_scarl", "tacz:scar_l", 64_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_m4a1", "tacz:m4a1", 65_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_qbz191", "tacz:qbz_191", 66_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_mk14", "tacz:mk14", 68_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_hk416", "tacz:hk416d", 70_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_spr15", "tacz:spr15hb", 72_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_scarh", "tacz:scar_h", 75_000, 0, Sub.RIFLE));
        add(Offer.gun("rifle_sks", "tacz:sks_tactical", 42_000, 0, Sub.RIFLE));
        // --- Shotguns ---
        add(Offer.gun("shotgun_db_short", "tacz:db_short", 32_000, 0, Sub.SHOTGUN));
        add(Offer.gun("shotgun_db_long", "tacz:db_long", 36_000, 0, Sub.SHOTGUN));
        add(Offer.gun("shotgun_m870", "tacz:m870", 40_000, 0, Sub.SHOTGUN));
        add(Offer.gun("shotgun_m1014", "tacz:m1014", 50_000, 0, Sub.SHOTGUN));
        add(Offer.gun("shotgun_spas12", "tacz:spas_12", 58_000, 0, Sub.SHOTGUN));
        add(Offer.gun("shotgun_aa12", "tacz:aa12", 72_000, 0, Sub.SHOTGUN));
        // --- Snipers ---
        add(Offer.gun("sniper_springfield1873", "tacz:springfield1873", 48_000, 0, Sub.SNIPER));
        add(Offer.gun("sniper_kar98", "tacz:kar98", 55_000, 0, Sub.SNIPER));
        add(Offer.gun("sniper_m700", "tacz:m700", 60_000, 0, Sub.SNIPER));
        add(Offer.gun("sniper_m95", "tacz:m95", 85_000, 0, Sub.SNIPER));
        add(Offer.gun("sniper_awp", "tacz:ai_awp", 90_000, 0, Sub.SNIPER));
        add(Offer.gun("sniper_m107", "tacz:m107", 120_000, 0, Sub.SNIPER));
        // --- Machine guns ---
        add(Offer.gun("mg_rpk", "tacz:rpk", 65_000, 0, Sub.MG));
        add(Offer.gun("mg_evolys", "tacz:fn_evolys", 95_000, 0, Sub.MG));
        add(Offer.gun("mg_m249", "tacz:m249", 100_000, 0, Sub.MG));
        add(Offer.gun("mg_minigun", "tacz:minigun", 150_000, 0, Sub.MG));
        // --- Launchers ---
        add(Offer.gun("rpg_m320", "tacz:m320", 90_000, 0, Sub.RPG));
        add(Offer.gun("rpg_rpg7", "tacz:rpg7", 110_000, 0, Sub.RPG));
        // TaCZ ammunition boxes for every caliber used by the pack.
        add(Offer.ammo("ammo_9mm", "tacz:9mm", 60, 3_000, 0));
        add(Offer.ammo("ammo_45acp", "tacz:45acp", 42, 3_500, 0));
        add(Offer.ammo("ammo_22wmr", "tacz:22wmr", 40, 3_200, 0));
        add(Offer.ammo("ammo_12g", "tacz:12g", 24, 4_000, 0));
        add(Offer.ammo("ammo_50ae", "tacz:50ae", 21, 5_000, 0));
        add(Offer.ammo("ammo_357mag", "tacz:357mag", 30, 4_200, 0));
        add(Offer.ammo("ammo_556", "tacz:556x45", 60, 5_000, 0));
        add(Offer.ammo("ammo_762x39", "tacz:762x39", 60, 5_500, 0));
        add(Offer.ammo("ammo_57x28", "tacz:57x28", 50, 6_000, 0));
        add(Offer.ammo("ammo_58x42", "tacz:58x42", 50, 5_800, 0));
        add(Offer.ammo("ammo_308", "tacz:308", 40, 6_000, 0));
        add(Offer.ammo("ammo_792x57", "tacz:792x57", 30, 6_000, 0));
        add(Offer.ammo("ammo_3006", "tacz:30_06", 30, 6_500, 0));
        add(Offer.ammo("ammo_45_70", "tacz:45_70", 20, 7_000, 0));
        add(Offer.ammo("ammo_500mag", "tacz:500mag", 15, 7_500, 0));
        add(Offer.ammo("ammo_338", "tacz:338", 20, 8_000, 0));
        add(Offer.ammo("ammo_50bmg", "tacz:50bmg", 10, 12_000, 0));
        add(Offer.ammo("ammo_40mm", "tacz:40mm", 6, 15_000, 0));
        add(Offer.ammo("ammo_rpg_rocket", "tacz:rpg_rocket", 3, 25_000, 0));

        // OFT Legacy suits, grouped by armor weight: light jackets and
        // cloths, plated mid-tier rigs, heavy sealed/exo systems.
        add(Offer.suit("armor_kyrtka", "kyrtka", 6_000, 0, Sub.ARMOR_LIGHT));
        add(Offer.suit("armor_gorka", "gorka", 8_000, 0, Sub.ARMOR_LIGHT));
        add(Offer.suit("armor_zarya", "zarya", 18_000, 0, Sub.ARMOR_LIGHT));
        add(Offer.suit("armor_ozk", "ozk", 20_000, 0, Sub.ARMOR_LIGHT));
        add(Offer.suit("armor_bronj", "bronj", 12_000, 0, Sub.ARMOR_MEDIUM));
        add(Offer.suit("armor_bover", "bover", 15_000, 0, Sub.ARMOR_MEDIUM));
        add(Offer.suit("armor_dio", "dio", 22_000, 0, Sub.ARMOR_MEDIUM));
        add(Offer.suit("armor_berill", "berill", 25_000, 0, Sub.ARMOR_MEDIUM));
        add(Offer.suit("armor_seva", "seva", 35_000, 0, Sub.ARMOR_MEDIUM));
        add(Offer.suit("armor_altyn", "altyn", 45_000, 0, Sub.ARMOR_HEAVY));
        add(Offer.suit("armor_bulat", "bulat", 55_000, 0, Sub.ARMOR_HEAVY));
        add(Offer.suit("armor_zseva", "zseva", 60_000, 0, Sub.ARMOR_HEAVY));

        // Consumables: medicine, food and misc field supplies.
        add(new Offer("bandage", Category.CONSUMABLES, Sub.MEDICINE, "examplemod:bandage", 2, 1_500, 0));
        add(new Offer("medkit", Category.CONSUMABLES, Sub.MEDICINE, "examplemod:medkit", 1, 3_000, 0));
        add(new Offer("medkit_plus", Category.CONSUMABLES, Sub.MEDICINE, "examplemod:medkit", 2, 5_500, 0));
        add(new Offer("ration_bread", Category.CONSUMABLES, Sub.FOOD, "minecraft:bread", 5, 500, 0));
        add(new Offer("ration_beef", Category.CONSUMABLES, Sub.FOOD, "minecraft:cooked_beef", 5, 1_200, 0));
        add(new Offer("milk_bucket", Category.CONSUMABLES, Sub.FOOD, "minecraft:milk_bucket", 1, 700, 0));
        add(new Offer("rations_carrot", Category.CONSUMABLES, Sub.FOOD, "minecraft:golden_carrot", 5, 3_500, 0));
        add(new Offer("torch_bundle", Category.CONSUMABLES, Sub.MISC, "minecraft:torch", 16, 400, 0));
        add(new Offer("totem", Category.CONSUMABLES, Sub.MISC, "minecraft:totem_of_undying", 1, 40_000, 0));
    }

    private ProjectYTradeCatalog() {
    }

    private static void add(Offer offer) {
        OFFERS.put(offer.id(), offer);
    }

    public static Offer byId(String offerId) {
        return offerId == null ? null : OFFERS.get(offerId);
    }

    /**
     * Sub-groups offered for a tab, in display order (the screen prepends
     * its own "all" chip).
     */
    public static List<Sub> subsOf(Category category) {
        List<Sub> subs = new ArrayList<>();
        for (Sub sub : Sub.values()) {
            if (sub.parent == category) {
                subs.add(sub);
            }
        }
        return Collections.unmodifiableList(subs);
    }

    /**
     * Visible offers of one tab, optionally narrowed to a sub-group
     * ({@code sub == null} keeps the whole tab): registered content only,
     * reputation-locked last.
     */
    public static List<Offer> visible(Category category, Sub sub, int reputation) {
        List<Offer> unlocked = new ArrayList<>();
        List<Offer> locked = new ArrayList<>();
        for (Offer offer : OFFERS.values()) {
            if (offer.category() != category || !offer.isAvailable()) {
                continue;
            }
            if (sub != null && offer.sub() != sub) {
                continue;
            }
            if (offer.isUnlocked(reputation)) {
                unlocked.add(offer);
            } else {
                locked.add(offer);
            }
        }
        unlocked.addAll(locked);
        return Collections.unmodifiableList(unlocked);
    }

    /** Count of visible offers per tab, for the navigation badges. */
    public static int visibleCount(Category category, int reputation) {
        int count = 0;
        for (Offer offer : OFFERS.values()) {
            if (offer.category() == category && offer.isAvailable()) {
                count++;
            }
        }
        return count;
    }
}
