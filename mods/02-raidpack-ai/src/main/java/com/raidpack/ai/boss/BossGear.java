package com.raidpack.ai.boss;

import com.mojang.logging.LogUtils;
import com.raidpack.compat.tacz.GeneratedGunMode;
import com.raidpack.compat.tacz.UniqueWeapons;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Map;

/** Exact boss issue: registry armor and a loaded TaCZ gun (with optional attachments or unique build). */
final class BossGear {
    private BossGear() {
    }

    static boolean equip(Mob npc, String armorId, String weaponId) {
        return equip(npc, new BossDefinition.Gear(armorId, weaponId, 20.0D), "");
    }

    static boolean equip(Mob npc, BossDefinition.Gear gear, String uniqueWeaponId) {
        ItemStack armor = armor(gear.armor());
        ItemStack gun = ItemStack.EMPTY;
        if (uniqueWeaponId != null && !uniqueWeaponId.isBlank()) {
            gun = charge(UniqueWeapons.create(uniqueWeaponId));
        }
        if (gun.isEmpty()) {
            gun = gun(gear.weapon(), gear.attachments());
        }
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
        return gun(id, Map.of());
    }

    static ItemStack gun(String id, Map<String, String> attachments) {
        try {
            ItemStack stack = GunItemBuilder.create().setId(new ResourceLocation(id)).build();
            IGun gun = IGun.getIGunOrNull(stack);
            if (gun == null || gun.getGunId(stack) == null) {
                return ItemStack.EMPTY;
            }
            if (attachments != null && !attachments.isEmpty()) {
                for (var entry : attachments.entrySet()) {
                    installAttachment(gun, stack, entry.getKey(), entry.getValue());
                }
            }
            return charge(stack);
        } catch (RuntimeException error) {
            return ItemStack.EMPTY;
        }
    }

    private static void installAttachment(IGun gun, ItemStack stack, String slotName, String attachmentName) {
        try {
            AttachmentType type = AttachmentType.valueOf(slotName);
            ResourceLocation attachmentId = new ResourceLocation(attachmentName);
            ItemStack part = AttachmentItemBuilder.create().setId(attachmentId).build();
            IAttachment attachment = IAttachment.getIAttachmentOrNull(part);
            if (attachment != null && attachment.getType(part) == type
                    && gun.allowAttachmentType(stack, type)
                    && gun.allowAttachment(stack, part)
                    && gun.getBuiltinAttachment(stack, type).isEmpty()) {
                gun.installAttachment(stack, part);
            } else {
                LogUtils.getLogger().warn("[Boss] Incompatible attachment {} for slot {} on {}",
                        attachmentName, slotName, gun.getGunId(stack));
            }
        } catch (RuntimeException error) {
            LogUtils.getLogger().warn("[Boss] Failed to install attachment {} for slot {}",
                    attachmentName, slotName, error);
        }
    }

    static ItemStack charge(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null || gun.getGunId(stack) == null) {
            return ItemStack.EMPTY;
        }
        var index = TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).orElse(null);
        if (index != null) {
            int capacity = AttachmentDataUtils.getAmmoCountWithAttachment(stack, index.getGunData());
            gun.setCurrentAmmoCount(stack, Math.max(capacity, index.getGunData().getAmmoAmount()));
            gun.setBulletInBarrel(stack, true);
        }
        return GeneratedGunMode.preferAutomatic(stack);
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
