package com.example.examplemod.ai.boss;

import com.example.examplemod.ai.SquadRank;
import com.example.examplemod.ai.compat.tacznpcs.NpcFactions;
import com.example.examplemod.compat.tacz.UniqueWeapons;
import com.example.examplemod.network.SyncMapMarkersPacket;
import com.example.examplemod.pda.RatingProgression.Rank;
import com.example.examplemod.simulation.api.Faction;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

import java.util.List;
import java.util.Locale;

/** Catalog, chance, gear, loot and unique-weapon checks; no game is started. */
public final class BossRulesTest {
    private static int checks;

    public static void main(String[] args) {
        List<BossDefinition> all = BossCatalog.all();
        check(all.size() == 1, "one boss in the current catalog");
        BossDefinition boss = BossCatalog.get("polkovnik").orElseThrow();
        check(boss.name().equals("Полковник"), "Colonel display name");
        check(boss.location().equals("agroprom"), "Colonel belongs to Agroprom");
        check(Math.abs(boss.spawnChance() - 0.30D) < 1e-9D, "30% spawn chance");
        check(boss.faction() == Faction.MILITARY, "military faction");
        check(boss.template().equals("project_y_master"), "boss catalog uses base template");
        check(NpcFactions.template(boss.template(), boss.faction()).equals("project_y_master__military"),
                "boss resolves to the configured military template");
        check(boss.rank() == SquadRank.MASTER, "boss aim/damage rank is Master");
        check(boss.boss().armor().equals("examplemod:legacy_armor_sc2019_25353"),
                "boss wears SBA TANK");
        check(boss.boss().weapon().equals("tacz:ak47"), "boss carries an AK platform");
        check(boss.boss().health() > 100, "boss is tougher than a normal operator");
        check(boss.guards().count() == 4, "four guards");
        check(boss.guards().rank() == SquadRank.VETERAN, "guards use veteran aim");
        check(boss.guards().gear().armor().equals("examplemod:legacy_armor_altyn"), "guards wear Altyn");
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

        System.out.printf(Locale.ROOT,
                "Boss rules: %d checks passed; %s at %.0f%% with %d guards, %d roubles + %s. No game started.%n",
                checks, boss.name(), boss.spawnChance() * 100, boss.guards().count(),
                BossLoot.tradeValue(boss), unique.name());
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
