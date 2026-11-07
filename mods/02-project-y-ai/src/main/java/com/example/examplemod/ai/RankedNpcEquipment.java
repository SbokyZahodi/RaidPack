package com.example.examplemod.ai;

import com.example.examplemod.pda.RatingProgression.Rank;
import com.example.examplemod.simulation.api.Faction;
import com.example.examplemod.trade.ProjectYTradeCatalog;
import com.example.examplemod.trade.ProjectYTradeCatalog.Offer;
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
 * that way: the military detachments are issued combat suits and an AK-47 in every case, and a
 * mercenary team gets the same professional kit. Novices and skilled soldiers wear either the Altyn
 * or the Berill; veterans and masters wear the Bulat. Zombified raiders keep rank weapons but are
 * guaranteed a combat suit (Berill, then Altyn or Bulat), never civilian clothing. See
 * {@code raid-simulation.md}, "Ранги бойцов" and "Наёмники и зомбированные".</p>
 */
public final class RankedNpcEquipment {
    /** Issue suits of the lower ranks ({@code ArmorProfile} ids), picked evenly per soldier. */
    private static final List<String> ISSUE_SUITS_LOW = List.of("altyn", "berill");
    /** Issue suit of veterans and masters. */
    private static final String ISSUE_SUIT_HIGH = "bulat";
    /** Issue rifle: the AK-47 offer of the trade catalog, same gun as {@code __military} loadouts. */
    private static final String ISSUE_RIFLE = "tacz:ak47";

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
        if (faction == Faction.MILITARY || faction == Faction.MERCENARY) {
            // Both field a professional issue kit: a rifle and a combat suit in every rank.
            npc.setItemSlot(EquipmentSlot.MAINHAND, issueRifle());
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
        String itemId = "examplemod:legacy_armor_" + suitId;
        return ProjectYTradeCatalog.all().stream()
                .filter(offer -> offer.itemId().equals(itemId))
                .findFirst()
                .map(Offer::createStack)
                .orElseThrow(() -> new IllegalStateException("Missing issue armor " + itemId));
    }

    private static ItemStack issueRifle() {
        return ProjectYTradeCatalog.all().stream()
                .filter(offer -> ISSUE_RIFLE.equals(offer.gunId()))
                .findFirst()
                .map(Offer::createStack)
                .map(RankedNpcEquipment::charge)
                .orElseThrow(() -> new IllegalStateException("Missing issue rifle " + ISSUE_RIFLE));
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
