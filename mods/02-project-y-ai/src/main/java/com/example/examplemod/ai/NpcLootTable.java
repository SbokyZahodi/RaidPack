package com.example.examplemod.ai;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.TradeLootContent;
import com.example.examplemod.medical.MedicalContent;
import com.example.examplemod.simulation.api.Faction;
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
 * Military carry guaranteed matching ammo and a military trade item;
 * other factions can roll an empty inventory.
 * Half of successful junk rolls choose that faction's signature items.
 * How much drops scales with the squad rank through {@link NpcLootBudget}: a
 * Novice carries less than a Veteran or Master, whose stacks are larger and
 * who add guaranteed trade-loot entries.
 * Trade loot is never a single guaranteed item for seasoned ranks: Skilled
 * and above always carry at least one junk entry, and further entries keep
 * rolling with a halving chance, so hoards happen but stay rare.
 * Tune the constants below against the traders' prices in
 * {@code ProjectYTradeCatalog}:
 * a 60-round 7.62x39 box costs 5 500 ₽, a medkit 3 000 ₽.</p>
 */
public final class NpcLootTable {
    private static final double AMMO_CHANCE = 0.75D;
    private static final int AMMO_MIN = 6;
    private static final int AMMO_MAX = 20;

    private static final double MEDS_CHANCE = 0.30D;
    private static final double MEDS_MEDKIT = 0.65D;

    private static final double PDA_CHANCE = 0.05D;
    private static final double TRADE_LOOT_CHANCE = 0.55D;
    /** Every extra junk roll past the first halves its success chance. */
    private static final double JUNK_BONUS_DECAY = 0.5D;

    private static final int MILITARY_AMMO_MIN = 24;
    private static final int MILITARY_AMMO_MAX = 48;
    private static final double MILITARY_MEDS_CHANCE = 0.65D;
    private static final double MILITARY_MEDS_MEDKIT = 0.20D;

    private NpcLootTable() {
    }

    /** Rolls every entry for the NPC's rank and places what dropped into free container slots. */
    public static void fill(net.minecraft.world.Container container, Mob member, SquadRank rank,
                            Faction faction, ServerLevel level) {
        boolean military = faction == Faction.MILITARY;
        NpcLootBudget budget = NpcLootBudget.forRank(rank);
        if (military || level.random.nextDouble() < budget.chance(AMMO_CHANCE)) {
            place(container, rollAmmo(member, level,
                    budget.count(military ? MILITARY_AMMO_MIN : AMMO_MIN),
                    budget.count(military ? MILITARY_AMMO_MAX : AMMO_MAX)));
        }
        if (level.random.nextDouble() < budget.chance(military ? MILITARY_MEDS_CHANCE : MEDS_CHANCE)) {
            place(container, rollMeds(level, military ? MILITARY_MEDS_MEDKIT : MEDS_MEDKIT));
        }
        if (level.random.nextDouble() < budget.chance(PDA_CHANCE)) {
            // Cache identity is assigned when the existing supplies become lootable.
            place(container, new ItemStack(ExampleMod.LOOT_PDA.get()));
        }
        placeJunk(container, faction, level, budget, rank, military);
    }

    /**
     * Guaranteed junk first: military always carry one entry, Veteran/Master
     * add their {@link NpcLootBudget#extraRolls()}, and Skilled+ non-military
     * never leave a corpse without loot. On top of the guarantee every NPC
     * rolls a decaying chain of extra entries: each further roll halves the
     * chance, so two or three pieces of junk happen, hoards stay rare.
     */
    private static void placeJunk(net.minecraft.world.Container container, Faction faction, ServerLevel level,
                                  NpcLootBudget budget, SquadRank rank, boolean military) {
        int guaranteed = budget.extraRolls() + (military ? 1 : 0);
        if (guaranteed == 0 && rank != null && rank.ordinal() >= SquadRank.SKILLED.ordinal()) {
            guaranteed = 1;
        }
        for (int roll = 0; roll < guaranteed; roll++) {
            place(container, TradeLootContent.randomFactionLoot(faction, level.random));
        }
        double bonus = budget.chance(TRADE_LOOT_CHANCE);
        while (level.random.nextDouble() < bonus) {
            place(container, TradeLootContent.randomFactionLoot(faction, level.random));
            bonus *= JUNK_BONUS_DECAY;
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
        if (level.random.nextDouble() < medkitChance) {
            return new ItemStack(MedicalContent.MEDKIT.get());
        }
        return new ItemStack(MedicalContent.ARMY_MEDKIT.get());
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
