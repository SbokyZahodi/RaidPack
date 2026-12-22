package com.raidpack.ai.boss;

import com.raidpack.ai.NpcSupplies;
import com.raidpack.compat.tacz.UniqueWeapons;
import com.raidpack.content.TradeLootContent;
import com.raidpack.medical.MedicalContent;
import com.mojang.logging.LogUtils;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;

/**
 * Deterministic boss reward plan. The declared value is the fence value of the
 * configured valuables; the unique weapon, ammo and medical supplies are
 * extra, so the corpse both matches the catalog and stays useful in the field.
 */
public final class BossLoot {
    private BossLoot() {
    }

    /** Fence value of the configured valuables, independent of item registration. */
    public static int tradeValue(BossDefinition definition) {
        int sum = 0;
        for (BossDefinition.Entry entry : definition.loot().items()) {
            sum += TradeLootContent.find(entry.id())
                    .map(item -> item.price() * entry.count()).orElse(0);
        }
        return sum;
    }

    static SimpleContainer build(BossDefinition definition) {
        SimpleContainer loot = new SimpleContainer(NpcSupplies.SLOTS);
        String uniqueId = definition.loot().uniqueWeapon();
        if (!uniqueId.isBlank()) {
            ItemStack unique = UniqueWeapons.create(uniqueId);
            if (unique.isEmpty()) {
                LogUtils.getLogger().error("Boss {}: unique weapon {} could not be created; using a plain gun",
                        definition.id(), uniqueId);
                place(loot, BossGear.gun(definition.boss().weapon()));
            } else {
                place(loot, unique);
            }
        }
        for (BossDefinition.Entry entry : definition.loot().items()) {
            var item = TradeLootContent.find(entry.id()).orElse(null);
            if (item == null) {
                LogUtils.getLogger().error("Boss {}: unknown loot id {}", definition.id(), entry.id());
                continue;
            }
            for (int count = 0; count < entry.count(); count++) {
                place(loot, TradeLootContent.stackFor(item));
            }
        }
        ItemStack ammo = BossGear.ammo(definition.loot().ammoId(), definition.loot().ammoCount());
        while (!ammo.isEmpty()) {
            ItemStack part = ammo.copyWithCount(Math.min(ammo.getCount(), ammo.getMaxStackSize()));
            ammo.shrink(part.getCount());
            place(loot, part);
        }
        for (int count = 0; count < definition.loot().medkits(); count++) {
            place(loot, new ItemStack(MedicalContent.ARMY_MEDKIT.get()));
        }
        // Agroprom boss carries a guaranteed one-shot North Trail Map to Tier 2.
        if ("agroprom".equals(definition.location())) {
            place(loot, new ItemStack(com.raidpack.ExampleMod.TIER2_PASS.get()));
        }
        int actual = tradeValue(definition);
        if (actual != definition.loot().value()) {
            LogUtils.getLogger().warn("Boss {}: loot value {} does not match declared {}",
                    definition.id(), actual, definition.loot().value());
        }
        return loot;
    }

    private static void place(SimpleContainer container, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            if (container.getItem(slot).isEmpty()) {
                container.setItem(slot, stack);
                return;
            }
        }
        LogUtils.getLogger().warn("Boss loot container is full; dropped {}", stack);
    }
}
