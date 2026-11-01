package com.example.examplemod.ai.boss;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/** Exact boss issue: registry armor and a loaded TaCZ gun, never a random roll. */
final class BossGear {
    private BossGear() {
    }

    static boolean equip(Mob npc, String armorId, String weaponId) {
        ItemStack armor = armor(armorId);
        ItemStack gun = gun(weaponId);
        if (armor.isEmpty() || gun.isEmpty()) {
            return false;
        }
        npc.setItemSlot(EquipmentSlot.CHEST, armor);
        npc.setItemSlot(EquipmentSlot.MAINHAND, gun);
        return true;
    }

    static ItemStack armor(String id) {
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    static ItemStack gun(String id) {
        try {
            ItemStack stack = GunItemBuilder.create().setId(new ResourceLocation(id)).build();
            IGun gun = IGun.getIGunOrNull(stack);
            if (gun == null || gun.getGunId(stack) == null) {
                return ItemStack.EMPTY;
            }
            var index = TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).orElse(null);
            if (index != null) {
                gun.setCurrentAmmoCount(stack, index.getGunData().getAmmoAmount());
                gun.setBulletInBarrel(stack, true);
            }
            return stack;
        } catch (RuntimeException error) {
            return ItemStack.EMPTY;
        }
    }

    static ItemStack ammo(String id, int count) {
        if (id == null || id.isBlank() || count <= 0) {
            return ItemStack.EMPTY;
        }
        try {
            ItemStack ammo = AmmoItemBuilder.create().setId(new ResourceLocation(id)).setCount(count).build();
            if (ammo == null || ammo.isEmpty()) {
                return ItemStack.EMPTY;
            }
            if (ammo.getCount() > ammo.getMaxStackSize()) {
                ammo.setCount(ammo.getMaxStackSize());
            }
            return ammo;
        } catch (RuntimeException error) {
            return ItemStack.EMPTY;
        }
    }
}
