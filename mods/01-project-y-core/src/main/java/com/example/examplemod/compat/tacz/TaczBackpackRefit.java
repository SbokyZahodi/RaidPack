package com.example.examplemod.compat.tacz;

import com.example.examplemod.inventory.BackpackExtraSync;
import com.example.examplemod.inventory.BackpackInsertion;
import com.example.examplemod.inventory.ProjectYBackpackInventory;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.inventory.RaidLootTracker;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ServerMessageRefreshRefitScreen;
import com.tacz.guns.resource.modifier.AttachmentPropertyManager;
import com.tacz.guns.resource.pojo.data.gun.FeedType;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Applies the stock TaCZ refit screen's requests to the Project Y backpack. */
public final class TaczBackpackRefit {
    private TaczBackpackRefit() {
    }

    public static void install(ServerPlayer player, int sourceSlot, int gunSlot, AttachmentType type) {
        if (!canRefit(player, gunSlot) || sourceSlot <= ProjectYBackpackInventory.HAND_SLOT
                || sourceSlot >= ProjectYBackpackInventory.SLOT_COUNT
                || sourceSlot == gunSlot) {
            return;
        }
        ItemStack current = player.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(current);
        ItemStack source = ProjectYBackpackInventory.of(player).getItem(sourceSlot);
        IAttachment attachment = IAttachment.getIAttachmentOrNull(source);
        if (gun == null || attachment == null || attachment.getType(source) != type
                || !canEdit(gun, current, type) || !gun.allowAttachment(current, source)) {
            return;
        }

        ItemStack part = RaidLootTracker.split(ProjectYWeaponLoadout.copyWithoutActiveMarker(source), 1);
        ItemStack result = current.copy();
        List<ItemStack> returned = new ArrayList<>();
        ItemStack oldPart = gun.getAttachment(current, type);
        if (!oldPart.isEmpty()) {
            returned.add(oldPart.copy());
        }
        gun.installAttachment(result, part);
        if (ItemStack.matches(current, result)) {
            return;
        }
        commit(player, sourceSlot, gunSlot, type, gun, result, returned);
    }

    public static void remove(ServerPlayer player, int gunSlot, AttachmentType type) {
        if (!canRefit(player, gunSlot)) {
            return;
        }
        ItemStack current = player.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(current);
        if (gun == null || !canEdit(gun, current, type)) {
            return;
        }
        ItemStack part = gun.getAttachment(current, type);
        if (part.isEmpty()) {
            return;
        }

        ItemStack result = current.copy();
        gun.unloadAttachment(result, type);
        if (gun.getAttachment(result, type).isEmpty()) {
            commit(player, -1, gunSlot, type, gun, result, new ArrayList<>(List.of(part.copy())));
        }
    }

    private static boolean canRefit(ServerPlayer player, int gunSlot) {
        return player != null && player.isAlive() && !player.isSpectator()
                && gunSlot == ProjectYBackpackInventory.HAND_SLOT && gunSlot == player.getInventory().selected;
    }

    private static boolean canEdit(IGun gun, ItemStack stack, AttachmentType type) {
        return type != null && type != AttachmentType.NONE && !gun.hasAttachmentLock(stack)
                && gun.allowAttachmentType(stack, type) && gun.getBuiltinAttachment(stack, type).isEmpty();
    }

    private static void commit(ServerPlayer player, int sourceSlot, int gunSlot, AttachmentType type,
                               IGun gun, ItemStack result, List<ItemStack> returned) {
        if (type != AttachmentType.EXTENDED_MAG || unloadMagazine(player, gun, result, returned)) {
            var change = BackpackInsertion.prepareRefit(player, sourceSlot, gunSlot, result, returned);
            if (change != null) {
                change.commit(player);
                AttachmentPropertyManager.postChangeEvent(player, player.getMainHandItem());
            }
        }
        BackpackExtraSync.syncPlayer(player);
        NetworkHandler.sendToClientPlayer(new ServerMessageRefreshRefitScreen(), player);
    }

    private static boolean unloadMagazine(ServerPlayer player, IGun gun, ItemStack stack, List<ItemStack> returned) {
        int count = gun.getCurrentAmmoCount(stack);
        if (count <= 0 || gun.useInventoryAmmo(stack)) {
            return true;
        }
        var index = TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).orElse(null);
        if (index == null) {
            return false;
        }
        var data = index.getGunData();
        boolean fuel = data.getReloadData().getType() == FeedType.FUEL;
        if (gun.useDummyAmmo(stack)) {
            if (!fuel) {
                gun.addDummyAmmoAmount(stack, count);
            }
        } else if (player.isCreative()) {
            gun.setCurrentAmmoCount(stack, AttachmentDataUtils.getAmmoCountWithAttachment(stack, data));
            return true;
        } else if (!fuel) {
            ItemStack ammo = AmmoItemBuilder.create().setId(data.getAmmoId()).build();
            if (ammo.isEmpty()) {
                return false;
            }
            ammo.setCount(count);
            returned.add(ammo);
        }
        gun.setCurrentAmmoCount(stack, 0);
        return true;
    }
}
