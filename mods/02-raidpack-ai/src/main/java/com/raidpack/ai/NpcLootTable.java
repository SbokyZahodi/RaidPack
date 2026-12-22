package com.raidpack.ai;

import com.raidpack.ExampleMod;
import com.raidpack.content.TradeLootContent;
import com.raidpack.medical.MedicalContent;
import com.raidpack.simulation.api.Faction;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;

/**
 * Starting supplies rolled once per NPC identity and eventually carried by its corpse.
 *
 * <p>Equipped items and cash never drop: the corpse yields ammo for the
 * calibre the NPC was shooting, field medicine, trade loot and, rarely, a stalker PDA.
 * Military carry guaranteed matching ammo. Every rank carries a varied set
 * of valuables within its total fence-price budget, plus a separate small
 * chance of a rare trophy. Supplies and PDA rolls remain independent of that
 * budget; equipment, cash and saved NPC inventories are not regenerated.</p>
 */
public final class NpcLootTable {
    private static final double AMMO_CHANCE = 0.75D;
    private static final int AMMO_MIN = 6;
    private static final int AMMO_MAX = 20;

    private static final double MEDS_CHANCE = 0.30D;
    private static final double MEDS_MEDKIT = 0.65D;

    private static final double PDA_CHANCE = 0.025D;
    /** Combined chance for any one-shot locked-room key on a corpse. */
    private static final double VAULT_KEY_CHANCE = 0.022D;
    /** Chance for a ready-to-use North Trail Map (T2) on military/mercenary (skilled+) or high-rank corpses. */
    private static final double TIER2_PASS_PROFESSIONAL_CHANCE = 0.030D;
    private static final double TIER2_PASS_VETERAN_CHANCE = 0.015D;
    /** Independent one-percent chance for a rare suit modification kit on any corpse. */
    private static final double MODIFICATION_KIT_CHANCE = 0.01D;
    /** Independent two-percent chance for a compact small modification kit on any corpse. */
    private static final double SMALL_MODIFICATION_KIT_CHANCE = 0.02D;

    private static final int MILITARY_AMMO_MIN = 24;
    private static final int MILITARY_AMMO_MAX = 48;
    private static final double MILITARY_MEDS_CHANCE = 0.65D;
    private static final double MILITARY_MEDS_MEDKIT = 0.20D;

    private NpcLootTable() {
    }

    /** Rolls every entry for the NPC's rank and places what dropped into free container slots. */
    public static void fill(net.minecraft.world.Container container, Mob member, SquadRank rank,
                            Faction faction, ServerLevel level) {
        // Mercenaries field the same professional supply discipline as soldiers.
        boolean professional = faction == Faction.MILITARY || faction == Faction.MERCENARY;
        NpcLootBudget budget = NpcLootBudget.forFaction(rank, faction);
        if (professional || level.random.nextDouble() < budget.chance(AMMO_CHANCE)) {
            place(container, rollAmmo(member, level,
                    budget.count(professional ? MILITARY_AMMO_MIN : AMMO_MIN),
                    budget.count(professional ? MILITARY_AMMO_MAX : AMMO_MAX)));
        }
        if (level.random.nextDouble() < budget.chance(professional ? MILITARY_MEDS_CHANCE : MEDS_CHANCE)) {
            place(container, rollMeds(level, professional ? MILITARY_MEDS_MEDKIT : MEDS_MEDKIT));
        }
        double pdaMultiplier = com.raidpack.world.ActiveRaidState.current().pdaDropMultiplier(professional);
        if (level.random.nextDouble() < Math.min(1.0D, budget.chance(PDA_CHANCE) * pdaMultiplier)) {
            // Cache identity is assigned when the existing supplies become lootable.
            place(container, new ItemStack(ExampleMod.LOOT_PDA.get()));
        }
        if (level.random.nextDouble() < VAULT_KEY_CHANCE) {
            place(container, rollNpcRoomKey(level, professional));
        }
        boolean inSvalka = com.raidpack.pda.ContractLoot.insideSvalka(level, member.blockPosition());
        if (inSvalka && level.random.nextDouble() < 0.024D) {
            place(container, rollSvalkaNpcRoomKey(level, professional));
        }
        if (inSvalka && ((professional && rank.ordinal() >= SquadRank.SKILLED.ordinal())
                || rank.ordinal() >= SquadRank.VETERAN.ordinal())
                && level.random.nextDouble() < 0.025D) {
            place(container, TradeLootContent.randomSvalkaRareLoot(level.random));
        }
        double passChance = (professional && rank.ordinal() >= SquadRank.SKILLED.ordinal())
                ? TIER2_PASS_PROFESSIONAL_CHANCE
                : (rank.ordinal() >= SquadRank.VETERAN.ordinal() ? TIER2_PASS_VETERAN_CHANCE : 0.0D);
        if (passChance > 0.0D && level.random.nextDouble() < passChance) {
            place(container, new ItemStack(ExampleMod.TIER2_PASS.get()));
        }
        if (level.random.nextDouble() < MODIFICATION_KIT_CHANCE) {
            place(container, new ItemStack(com.raidpack.content.ModificationKitContent.KIT.get()));
        }
        if (level.random.nextDouble() < SMALL_MODIFICATION_KIT_CHANCE) {
            place(container, new ItemStack(com.raidpack.content.ModificationKitContent.SMALL_KIT.get()));
        }
        placeJunk(container, faction, level, rank, professional);
    }

    /** Replaces the former independent junk rolls with one total-value plan. */
    private static void placeJunk(net.minecraft.world.Container container, Faction faction, ServerLevel level,
                                  SquadRank rank, boolean professional) {
        double rareOffset = com.raidpack.world.ActiveRaidState.current().rareTrophyBonus(professional);
        NpcTradeLoot.Roll loot = NpcTradeLoot.roll(rank, faction, level.random::nextInt, rareOffset);
        for (TradeLootContent.Definition item : loot.base()) {
            place(container, TradeLootContent.stackFor(item));
        }
        if (loot.rareBonus() != null) {
            place(container, TradeLootContent.stackFor(loot.rareBonus()));
        }
    }

    /**
     * Ammo of the same calibre the NPC's held gun consumes. No gun, unknown
     * gun data or unknown calibre simply cancels the roll.
     */
    private static ItemStack rollAmmo(Mob member, ServerLevel level, int min, int max) {
        ItemStack gun = member.getItemBySlot(EquipmentSlot.MAINHAND);
        IGun iGun = IGun.getIGunOrNull(gun);
        if (iGun == null) {
            return ItemStack.EMPTY;
        }
        ResourceLocation gunId = iGun.getGunId(gun);
        ResourceLocation ammoId = gunId == null ? null
                : TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> index.getGunData().getAmmoId())
                .orElse(null);
        if (ammoId == null) {
            return ItemStack.EMPTY;
        }
        int count = min + level.random.nextInt(max - min + 1);
        ItemStack ammo = AmmoItemBuilder.create()
                .setId(ammoId)
                .setCount(count)
                .build();
        if (ammo == null || ammo.isEmpty()) {
            return ItemStack.EMPTY;
        }
        if (ammo.getCount() > ammo.getMaxStackSize()) {
            ammo.setCount(ammo.getMaxStackSize());
        }
        return ammo;
    }

    private static ItemStack rollMeds(ServerLevel level, double medkitChance) {
        if (level.random.nextDouble() < 0.15D) {
            int pick = level.random.nextInt(100);
            if (pick < 45) return new ItemStack(MedicalContent.ANTIRAD_TABLETS.get());
            if (pick < 75) return new ItemStack(MedicalContent.BIO_SORBENT_TABLETS.get());
            return new ItemStack(MedicalContent.PSI_BLOCKER_TABLETS.get());
        }
        if (level.random.nextDouble() < medkitChance) {
            return new ItemStack(MedicalContent.MEDKIT.get());
        }
        return new ItemStack(MedicalContent.ARMY_MEDKIT.get());
    }

    private static ItemStack rollNpcRoomKey(ServerLevel level, boolean professional) {
        int roll = level.random.nextInt(100);
        if (professional) {
            if (roll < 35) return new ItemStack(ExampleMod.GRANIT_VAULT_KEY.get());
            if (roll < 70) return new ItemStack(ExampleMod.NII_LAB_KEY.get());
            if (roll < 85) return new ItemStack(ExampleMod.NII_ARCHIVE_KEY.get());
            return new ItemStack(ExampleMod.BUNKER_B12_KEY.get());
        }
        if (roll < 35) return new ItemStack(ExampleMod.BUNKER_B12_KEY.get());
        if (roll < 65) return new ItemStack(ExampleMod.NII_ARCHIVE_KEY.get());
        if (roll < 85) return new ItemStack(ExampleMod.NII_LAB_KEY.get());
        return new ItemStack(ExampleMod.GRANIT_VAULT_KEY.get());
    }

    private static ItemStack rollSvalkaNpcRoomKey(ServerLevel level, boolean professional) {
        int roll = level.random.nextInt(100);
        if (professional) {
            if (roll < 40) return new ItemStack(ExampleMod.SVALKA_ATP_KEY.get());
            if (roll < 75) return new ItemStack(ExampleMod.SVALKA_SUBSTATION_KEY.get());
            return new ItemStack(ExampleMod.SVALKA_DEPOT_KEY.get());
        }
        if (roll < 45) return new ItemStack(ExampleMod.SVALKA_DEPOT_KEY.get());
        if (roll < 75) return new ItemStack(ExampleMod.SVALKA_ATP_KEY.get());
        return new ItemStack(ExampleMod.SVALKA_SUBSTATION_KEY.get());
    }

    /** First-fit placement; silently drops the roll when the container is full. */
    private static void place(net.minecraft.world.Container container, ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            if (container.getItem(slot).isEmpty()) {
                container.setItem(slot, stack);
                return;
            }
        }
    }
}
