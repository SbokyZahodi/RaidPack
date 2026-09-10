package com.example.examplemod.ai;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.item.CashRoublesItem;
import com.example.examplemod.content.TradeLootContent;
import com.example.examplemod.medical.MedicalContent;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;

/**
 * Random loot packed into the backpack of a dead NPC instead of its gear.
 *
 * <p>Equipped items never drop: the corpse yields only cash, ammo for the
 * calibre the NPC was shooting, field medicine and, rarely, a stalker PDA.
 * Every roll is independent, so an unlucky corpse may carry nothing at all.
 * Expected yield per NPC roughly covers the consumables spent taking it down
 * (ammo + medicine) plus a small surplus; tune the constants below, the
 * traders' prices in {@code ProjectYTradeCatalog} are the reference:
 * a 60-round 7.62x39 box costs 5 500 ₽, a medkit 3 000 ₽, a bandage 750 ₽.</p>
 */
public final class NpcLootTable {
    private static final double CASH_CHANCE = 0.85D;
    private static final int CASH_MIN = 1_500;
    private static final int CASH_MAX = 4_000;

    private static final double AMMO_CHANCE = 0.75D;
    private static final int AMMO_MIN = 12;
    private static final int AMMO_MAX = 40;

    private static final double MEDS_CHANCE = 0.55D;
    private static final double MEDS_MEDKIT = 0.30D;
    private static final double MEDS_ARMY_MEDKIT = 0.45D;

    private static final double PDA_CHANCE = 0.15D;
    private static final double TRADE_LOOT_CHANCE = 0.55D;

    private NpcLootTable() {
    }

    /** Rolls every entry and places what dropped into free container slots. */
    public static void fill(net.minecraft.world.Container container, Mob member, ServerLevel level) {
        if (level.random.nextDouble() < CASH_CHANCE) {
            int value = CASH_MIN + level.random.nextInt(CASH_MAX - CASH_MIN + 1);
            place(container, CashRoublesItem.create(value));
        }
        if (level.random.nextDouble() < AMMO_CHANCE) {
            place(container, rollAmmo(member, level));
        }
        if (level.random.nextDouble() < MEDS_CHANCE) {
            place(container, rollMeds(level));
        }
        if (level.random.nextDouble() < PDA_CHANCE) {
            place(container, new ItemStack(ExampleMod.LOOT_PDA.get()));
        }
        if (level.random.nextDouble() < TRADE_LOOT_CHANCE) {
            place(container, TradeLootContent.randomLoot(level.random));
        }
    }

    /**
     * Ammo of the same calibre the NPC's held gun consumes. No gun, unknown
     * gun data or unknown calibre simply cancels the roll.
     */
    private static ItemStack rollAmmo(Mob member, ServerLevel level) {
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
        int count = AMMO_MIN + level.random.nextInt(AMMO_MAX - AMMO_MIN + 1);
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

    private static ItemStack rollMeds(ServerLevel level) {
        double roll = level.random.nextDouble();
        if (roll < MEDS_MEDKIT) {
            return new ItemStack(MedicalContent.MEDKIT.get());
        }
        if (roll < MEDS_ARMY_MEDKIT) {
            return new ItemStack(MedicalContent.ARMY_MEDKIT.get());
        }
        return new ItemStack(MedicalContent.BANDAGE.get(), 1 + level.random.nextInt(2));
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
