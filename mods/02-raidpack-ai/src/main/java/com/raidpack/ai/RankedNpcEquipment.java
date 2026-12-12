package com.raidpack.ai;

import com.raidpack.pda.RatingProgression.Rank;
import com.raidpack.simulation.api.Faction;
import com.raidpack.trade.ProjectYTradeCatalog;
import com.raidpack.trade.ProjectYTradeCatalog.Offer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Independent rank-exact rolls, performed before supplies and equipment are persisted.
 *
 * <p>Stalkers and bandits draw weapon and suit randomly from the rank-exact slice of the trade
 * catalog, so a novice may end up in civilian clothing. Soldiers and mercenaries are never rolled
 * that way: both are issued combat suits, but their rifles differ. Military detachments carry the
 * AK-47 in every case, while a mercenary team fields NATO-pattern rifles instead — 5.56x45 in the
 * lower ranks, occasionally 7.62x51 for veterans and masters — with a rare captured AK-47 as the
 * exception. Novices and skilled soldiers wear either the Altyn or the Berill; veterans and masters
 * wear the Bulat. Zombified raiders keep rank weapons but are guaranteed a combat suit (Berill, then
 * Altyn or Bulat), never civilian clothing. See {@code raid-simulation.md}, "Ранги бойцов" and
 * "Наёмники и зомбированные".</p>
 */
public final class RankedNpcEquipment {
    /** Issue suits of the lower ranks ({@code ArmorProfile} ids), picked evenly per soldier. */
    private static final List<String> ISSUE_SUITS_LOW = List.of("altyn", "berill");
    /** Issue suit of veterans and masters. */
    private static final String ISSUE_SUIT_HIGH = "bulat";
    /** Issue rifle of the military: the AK-47 offer of the trade catalog, as in {@code __military}. */
    private static final String ISSUE_RIFLE = "tacz:ak47";
    /** Mercenary rifle pool of novices: M16A4 dominates, a captured AK-47 is the exception. */
    private static final List<String> MERCENARY_RIFLES_NOVICE =
            List.of("tacz:m16a4", "tacz:m16a4", "tacz:m16a4", "tacz:ak47");
    /** Mercenary rifle pool of skilled fighters: M4A1 and SCAR-L, a captured AK-47 is the exception. */
    private static final List<String> MERCENARY_RIFLES_SKILLED =
            List.of("tacz:m4a1", "tacz:m4a1", "tacz:scar_l", "tacz:scar_l", "tacz:ak47");
    /** Mercenary rifle pool of veterans: AUG, G3, FAL and M16A1, a captured AK-47 is the exception. */
    private static final List<String> MERCENARY_RIFLES_VETERAN = List.of(
            "tacz:aug", "tacz:aug", "tacz:hk_g3", "tacz:hk_g3", "tacz:fn_fal", "tacz:m16a1", "tacz:ak47");
    /** Mercenary rifle pool of masters: G36K, MK14 and SPR15HB, a captured AK-47 is the exception. */
    private static final List<String> MERCENARY_RIFLES_MASTER = List.of(
            "tacz:g36k", "tacz:g36k", "tacz:mk14", "tacz:mk14", "tacz:spr15hb", "tacz:ak47");

    private RankedNpcEquipment() {}

    public static Rank catalogRank(SquadRank rank) {
        return switch (rank) {
            case NOVICE -> Rank.NOVICE;
            case SKILLED -> Rank.EXPERIENCED;
            case VETERAN -> Rank.VETERAN;
            case MASTER -> Rank.MASTER;
        };
    }

    public static List<Offer> candidates(SquadRank rank, boolean weapon) {
        return ProjectYTradeCatalog.all().stream()
                .filter(offer -> offer.minRank() == catalogRank(rank))
                .filter(offer -> weapon ? offer.gunId() != null
                        : offer.category() == ProjectYTradeCatalog.Category.ARMOR)
                .toList();
    }

    public static void equip(Mob npc, SquadRank rank, Faction faction, ServerLevel level) {
        if (faction == Faction.MILITARY) {
            // The military fields its professional issue kit: an AK-47 and a combat suit in every rank.
            npc.setItemSlot(EquipmentSlot.MAINHAND, issueGun(ISSUE_RIFLE));
            npc.setItemSlot(EquipmentSlot.CHEST, issueSuit(rank, level));
            return;
        }
        if (faction == Faction.MERCENARY) {
            // Mercenaries also wear issue armor, but carry NATO-pattern rifles instead of the AK-47.
            npc.setItemSlot(EquipmentSlot.MAINHAND, mercenaryRifle(rank, level));
            npc.setItemSlot(EquipmentSlot.CHEST, issueSuit(rank, level));
            return;
        }
        if (faction == Faction.ZOMBIFIED) {
            // The infected still wear serviceable armor, but it is worn and mismatched.
            npc.setItemSlot(EquipmentSlot.MAINHAND, roll(rank, true, level));
            npc.setItemSlot(EquipmentSlot.CHEST, zombifiedSuit(rank, level));
            return;
        }
        npc.setItemSlot(EquipmentSlot.MAINHAND, roll(rank, true, level));
        npc.setItemSlot(EquipmentSlot.CHEST, roll(rank, false, level));
    }

    /**
     * Issue-grade suits of a soldier, as {@code ArmorProfile} ids: novices and skilled soldiers get
     * either the Altyn or the Berill, veterans and masters the Bulat. These are the suits of the
     * {@code project_y_<rank>__military} templates.
     */
    public static List<String> militarySuits(SquadRank rank) {
        return switch (rank) {
            case NOVICE, SKILLED -> ISSUE_SUITS_LOW;
            case VETERAN, MASTER -> List.of(ISSUE_SUIT_HIGH);
        };
    }

    /** Even pick among the issued suits that resolve to a real item. */
    private static ItemStack issueSuit(SquadRank rank, ServerLevel level) {
        List<ItemStack> available = militarySuits(rank).stream()
                .map(RankedNpcEquipment::issueStack)
                .filter(stack -> !stack.isEmpty())
                .toList();
        if (available.isEmpty()) throw new IllegalStateException("Missing issue armor for " + rank);
        return available.get(level.random.nextInt(available.size()));
    }

    /**
     * Armor of a zombified raider. The infection does not strip a combat suit, so
     * the lowest rank still wears the Berill, but the kit is never civilian clothing.
     */
    public static List<String> zombifiedSuits(SquadRank rank) {
        return switch (rank) {
            case NOVICE, SKILLED -> List.of("berill");
            case VETERAN -> List.of("berill", "altyn");
            case MASTER -> List.of("altyn", "bulat");
        };
    }

    private static ItemStack zombifiedSuit(SquadRank rank, ServerLevel level) {
        List<ItemStack> available = zombifiedSuits(rank).stream()
                .map(RankedNpcEquipment::issueStack)
                .filter(stack -> !stack.isEmpty())
                .toList();
        if (available.isEmpty()) throw new IllegalStateException("Missing zombified armor for " + rank);
        return available.get(level.random.nextInt(available.size()));
    }

    private static ItemStack issueStack(String suitId) {
        String itemId = "raidpack:legacy_armor_" + suitId;
        return ProjectYTradeCatalog.all().stream()
                .filter(offer -> offer.itemId().equals(itemId))
                .findFirst()
                .map(Offer::createStack)
                .orElseThrow(() -> new IllegalStateException("Missing issue armor " + itemId));
    }

    /**
     * Mercenary rifles of a rank by gun id, as a uniform pool: repeated ids weigh more, and the
     * captured AK-47 appears once so NATO-pattern rifles dominate. These are the rifles of the
     * {@code __mercenary} loadouts.
     */
    public static List<String> mercenaryRifles(SquadRank rank) {
        return switch (rank) {
            case NOVICE -> MERCENARY_RIFLES_NOVICE;
            case SKILLED -> MERCENARY_RIFLES_SKILLED;
            case VETERAN -> MERCENARY_RIFLES_VETERAN;
            case MASTER -> MERCENARY_RIFLES_MASTER;
        };
    }

    /** Even pick among the mercenary rifles of the rank, so repeats act as weight. */
    private static ItemStack mercenaryRifle(SquadRank rank, ServerLevel level) {
        List<String> pool = mercenaryRifles(rank);
        if (pool.isEmpty()) throw new IllegalStateException("Missing mercenary rifle pool for " + rank);
        return issueGun(pool.get(level.random.nextInt(pool.size())));
    }

    /** Loaded stack of the catalog gun with the given id, shared by every issue rifle. */
    private static ItemStack issueGun(String gunId) {
        return ProjectYTradeCatalog.all().stream()
                .filter(offer -> gunId.equals(offer.gunId()))
                .findFirst()
                .map(Offer::createStack)
                .map(RankedNpcEquipment::charge)
                .orElseThrow(() -> new IllegalStateException("Missing issue gun " + gunId
                        + " in the trade catalog"));
    }

    private static ItemStack roll(SquadRank rank, boolean weapon, ServerLevel level) {
        List<ItemStack> available = candidates(rank, weapon).stream()
                .map(Offer::createStack).filter(stack -> !stack.isEmpty()).toList();
        if (available.isEmpty()) throw new IllegalStateException("Missing NPC gear for " + rank);
        ItemStack stack = available.get(level.random.nextInt(available.size()));
        return weapon ? charge(stack) : stack;
    }

    private static ItemStack charge(ItemStack stack) {
        var gun = com.tacz.guns.api.item.IGun.getIGunOrNull(stack);
        var index = com.tacz.guns.api.TimelessAPI.getCommonGunIndex(gun.getGunId(stack))
                .orElseThrow(() -> new IllegalStateException("Missing NPC gun data"));
        gun.setCurrentAmmoCount(stack, index.getGunData().getAmmoAmount());
        gun.setBulletInBarrel(stack, true);
        return stack;
    }
}
