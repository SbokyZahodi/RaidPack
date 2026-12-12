package com.raidpack.ai;

import com.raidpack.armor.ArmorProfile;
import com.raidpack.trade.ProjectYTradeCatalog;

import java.util.List;

/**
 * Standalone checks for the military issue kit. Only catalog ids and armor profiles are inspected,
 * so no item stack and no Minecraft registry is needed.
 */
public final class RankedNpcEquipmentTest {
    private static int checks;

    public static void main(String[] args) { run(); }

    static void run() {
        check(RankedNpcEquipment.militarySuits(SquadRank.NOVICE).equals(List.of("altyn", "berill")),
                "a novice soldier is issued the Altyn or the Berill, never civilian clothing");
        check(RankedNpcEquipment.militarySuits(SquadRank.SKILLED).equals(List.of("altyn", "berill")),
                "a skilled soldier is issued the Altyn or the Berill");
        check(RankedNpcEquipment.militarySuits(SquadRank.VETERAN).equals(List.of("bulat")),
                "a veteran soldier is issued the Bulat");
        check(RankedNpcEquipment.militarySuits(SquadRank.MASTER).equals(List.of("bulat")),
                "a master soldier is issued the Bulat");

        for (SquadRank rank : SquadRank.values()) {
            for (String suit : RankedNpcEquipment.militarySuits(rank)) {
                ArmorProfile profile = ArmorProfile.get(suit);
                check(profile != null, "issued suit has an armor profile: " + suit);
                check(profile.suitClass() == ArmorProfile.SuitClass.COMBAT,
                        "a soldier never wears clothing; issued suit is combat armor: " + suit);
                String itemId = "raidpack:legacy_armor_" + suit;
                check(ProjectYTradeCatalog.all().stream()
                                .anyMatch(offer -> offer.itemId().equals(itemId)),
                        "issued suit stays purchasable, otherwise equip() fails: " + itemId);
            }
        }
        check(ProjectYTradeCatalog.all().stream()
                        .anyMatch(offer -> "tacz:ak47".equals(offer.gunId())),
                "issued rifle stays available in the trade catalog: tacz:ak47");

        for (SquadRank rank : SquadRank.values()) {
            for (String gunId : RankedNpcEquipment.mercenaryRifles(rank)) {
                check(ProjectYTradeCatalog.all().stream()
                                .anyMatch(offer -> gunId.equals(offer.gunId())),
                        "mercenary rifle of " + rank + " stays available in the trade catalog: " + gunId);
            }
            check(RankedNpcEquipment.mercenaryRifles(rank).stream()
                            .anyMatch(gunId -> !"tacz:ak47".equals(gunId)),
                    "mercenaries of " + rank + " carry NATO rifles, not only the captured AK-47");
        }

        for (SquadRank rank : SquadRank.values()) {
            for (String suit : RankedNpcEquipment.zombifiedSuits(rank)) {
                ArmorProfile profile = ArmorProfile.get(suit);
                check(profile != null, "infected suit has an armor profile: " + suit);
                check(profile.suitClass() == ArmorProfile.SuitClass.COMBAT,
                        "an infected raider still wears combat armor, never clothing: " + suit);
                String itemId = "raidpack:legacy_armor_" + suit;
                check(ProjectYTradeCatalog.all().stream()
                                .anyMatch(offer -> offer.itemId().equals(itemId)),
                        "infected suit stays purchasable: " + itemId);
            }
        }
        check(!RankedNpcEquipment.zombifiedSuits(SquadRank.SKILLED).contains("kyrtka"),
                "infected never wear a civilian jacket");

        System.out.println("Military issue kit: " + checks + " checks passed (no game started).");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
