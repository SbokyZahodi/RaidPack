package com.raidpack.ai.boss;

import com.raidpack.ai.SquadRank;
import com.raidpack.ai.compat.tacznpcs.NpcFactions;
import com.raidpack.ai.tactics.NpcCombatStyle;
import com.raidpack.compat.tacz.UniqueWeapons;
import com.raidpack.network.SyncMapMarkersPacket;
import com.raidpack.pda.RatingProgression.Rank;
import com.raidpack.simulation.api.Faction;
import com.tacz.guns.api.item.gun.FireMode;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

import java.util.List;
import java.util.Locale;

/** Catalog, chance, gear, loot and unique-weapon checks; no game is started. */
public final class BossRulesTest {
    private static int checks;

    public static void main(String[] args) {
        List<BossDefinition> all = BossCatalog.all();
        check(all.size() == 2, "two bosses in the current catalog (Polkovnik and Reaper)");
        check(BossCatalog.forLocation("agroprom").size() == 1, "one Agroprom boss");
        check(BossCatalog.forLocation("svalka").size() == 1, "one Svalka boss");
        BossDefinition boss = BossCatalog.get("polkovnik").orElseThrow();
        check(boss.name().equals("Полковник"), "Colonel display name");
        check(boss.location().equals("agroprom"), "Colonel belongs to Agroprom");
        check(Math.abs(boss.spawnChance() - 0.30D) < 1e-9D, "30% spawn chance");
        check(boss.faction() == Faction.MILITARY, "military faction");
        check(boss.template().equals("project_y_master"), "boss catalog uses base template");
        check(NpcFactions.template(boss.template(), boss.faction()).equals("project_y_master__military"),
                "boss resolves to the configured military template");
        check(boss.rank() == SquadRank.MASTER, "boss aim/damage rank is Master");
        check(boss.boss().armor().equals("raidpack:legacy_armor_sc2019_25353"),
                "boss wears SBA TANK");
        check(boss.boss().weapon().equals("tacz:ak47"), "boss carries an AK platform");
        check(boss.boss().health() > 100, "boss is tougher than a normal operator");
        check(boss.guards().count() == 4, "four guards");
        check(boss.guards().rank() == SquadRank.VETERAN, "guards use veteran aim");
        check(boss.guards().gear().armor().equals("raidpack:legacy_armor_altyn"), "guards wear Altyn");
        check(boss.guards().gear().weapon().equals("tacz:ak47"), "guards carry AK-platform rifles");
        check(boss.zones().size() == 2, "two possible zones: Granit and NII");
        check(boss.zones().stream().anyMatch(zone -> zone.id().equals("granit")
                && Math.abs(zone.x() + 5462) <= 2 && Math.abs(zone.z() - 2185) <= 2),
                "Granit zone is next to the bunker");
        check(boss.zones().stream().anyMatch(zone -> zone.id().equals("nii")
                && Math.abs(zone.x() + 5103) <= 2 && Math.abs(zone.z() - 2425) <= 2),
                "NII zone is next to the complex");
        check(boss.loot().value() == 50_000, "declared 50k loot");
        check(BossLoot.tradeValue(boss) == 50_000, "configured valuables are worth exactly 50k");
        check(boss.loot().items().stream().allMatch(entry -> entry.count() == 1),
                "one stack per boss valuable");
        check(boss.loot().uniqueWeapon().equals("prikaz"), "unique AKM is the boss reward");

        UniqueWeapons.Blueprint unique = UniqueWeapons.get("prikaz");
        check(unique != null, "Prikaz exists in the unique weapon catalog");
        check(unique.bossOnly(), "Prikaz is boss-exclusive");
        check(unique.name().equals("Приказ"), "Prikaz name");
        check(unique.attachments().size() >= 4, "Prikaz is heavily equipped");
        check(UniqueWeapons.forRank(Rank.LEGEND).stream()
                        .noneMatch(blueprint -> blueprint.id().equals("prikaz")),
                "Prikaz never enters ordinary rank rewards");
        check(UniqueWeapons.forRewards().stream()
                        .noneMatch(blueprint -> blueprint.bossOnly()),
                "random rewards contain no boss-only blueprints");

        check(BossSpawnRules.roll(List.of(boss), bound -> 2999).isPresent(),
                "ticket 2999 hits the 30% band");
        check(BossSpawnRules.roll(List.of(boss), bound -> 3_000).isEmpty(),
                "ticket 3000 misses the 30% band");
        check(BossSpawnRules.chooseZone(boss, bound -> 0).id().equals("granit"),
                "first zone selected deterministically");
        check(BossSpawnRules.chooseZone(boss, bound -> 1).id().equals("nii"),
                "second zone selected deterministically");

        SyncMapMarkersPacket markerPacket = new SyncMapMarkersPacket("boss", "minecraft:overworld",
                List.of(new SyncMapMarkersPacket.Marker("polkovnik", "boss", "Полковник",
                        -5103, 70, 2425, 0)));
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        SyncMapMarkersPacket.encode(markerPacket, buffer);
        check(markerPacket.equals(SyncMapMarkersPacket.decode(buffer)),
                "boss map marker packet round trip");

        BossDefinition riper = BossCatalog.get("riper").orElseThrow();
        check(riper.name().equals("Рипер"), "Reaper display name");
        check(riper.location().equals("svalka"), "Reaper belongs to Svalka");
        check(Math.abs(riper.spawnChance() - 0.30D) < 1e-9D, "Reaper 30% spawn chance");
        check(riper.faction() == Faction.BANDIT, "Reaper belongs to bandits");
        check(riper.template().equals("project_y_master"), "Reaper uses base master template");
        check(NpcFactions.template(riper.template(), riper.faction()).equals("project_y_master__bandit"),
                "Reaper resolves to the configured bandit template");
        check(riper.rank() == SquadRank.MASTER, "Reaper aim/damage rank is Master");
        check(riper.boss().armor().equals("raidpack:legacy_armor_sc2019_25067"),
                "Reaper wears Osh protective suit");
        check(riper.boss().weapon().equals("tacz:sks_tactical"), "Reaper carries SKS platform");
        check(riper.boss().health() > 100, "Reaper is tougher than a normal operator");
        check(riper.boss().combatStyle() == NpcCombatStyle.STANDARD, "Reaper fires precise marksman shots");
        check(riper.guards().count() == 4, "Reaper has four guards");
        check(riper.guards().rank() == SquadRank.VETERAN, "Reaper guards use veteran rank");
        check(riper.guards().gear().armor().equals("raidpack:legacy_armor_sc2019_25071"),
                "Reaper guards wear Mast exoskeleton");
        check(riper.guards().gear().weapon().equals("tacz:rpk"), "Reaper guards carry RPK machine guns");
        check("tacz:extended_mag_3".equals(riper.guards().gear().attachments().get("EXTENDED_MAG")),
                "Reaper guard RPKs carry 75-round extended drum magazines");
        check(riper.guards().gear().combatStyle() == NpcCombatStyle.SUPPRESSIVE,
                "Reaper guards use relentless suppressive machine-gun doctrine");
        check(riper.zones().size() == 3, "three Svalka zones: Depot, North Camp, East Docks");
        check(riper.zones().stream().anyMatch(zone -> zone.id().equals("depot")), "Depot zone configured");
        check(riper.zones().stream().anyMatch(zone -> zone.id().equals("north_camp")), "North camp zone configured");
        check(riper.zones().stream().anyMatch(zone -> zone.id().equals("east_docks")), "East docks zone configured");
        check(riper.loot().value() == 72_000, "declared 72k Tier-2 Svalka boss loot");
        check(BossLoot.tradeValue(riper) == 72_000, "configured Reaper valuables are worth exactly 72k");
        check(riper.loot().items().stream().allMatch(entry -> entry.count() == 1),
                "one stack per Reaper valuable");
        check(riper.loot().uniqueWeapon().equals("vyshibala"), "unique SKS Vyshibala is Reaper reward");

        UniqueWeapons.Blueprint vyshibala = UniqueWeapons.get("vyshibala");
        check(vyshibala != null, "Vyshibala exists in the unique weapon catalog");
        check(vyshibala.bossOnly(), "Vyshibala is boss-exclusive");
        check(vyshibala.gun().equals("tacz:sks_tactical"), "Vyshibala uses SKS base");
        check(vyshibala.name().equals("Вышибала"), "Vyshibala name");
        check(vyshibala.attachments().size() == 5, "Vyshibala fills all five SKS attachment slots");
        check(vyshibala.fireModes().equals(List.of(FireMode.AUTO, FireMode.SEMI)),
                "Vyshibala supports full-auto and semi-auto fire modes");
        check(unique.fireModes().isEmpty(), "Prikaz keeps standard AKM fire modes");
        check(UniqueWeapons.forRank(Rank.LEGEND).stream()
                        .noneMatch(blueprint -> blueprint.id().equals("vyshibala")),
                "Vyshibala never enters ordinary rank rewards");
        check(BossSpawnRules.roll(List.of(riper), bound -> 2999).isPresent(),
                "Reaper ticket 2999 hits the 30% band");
        check(BossSpawnRules.roll(List.of(riper), bound -> 3_000).isEmpty(),
                "Reaper ticket 3000 misses the 30% band");
        check(BossSpawnRules.chooseZone(riper, bound -> 0).id().equals("depot"),
                "Reaper first zone selected deterministically");
        check(BossSpawnRules.chooseZone(riper, bound -> 2).id().equals("east_docks"),
                "Reaper third zone selected deterministically");

        System.out.printf(Locale.ROOT,
                "Boss rules: %d checks passed; %s (%d ₽ + %s) & %s (%d ₽ + %s). No game started.%n",
                checks, boss.name(), BossLoot.tradeValue(boss), unique.name(),
                riper.name(), BossLoot.tradeValue(riper), vyshibala.name());
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
