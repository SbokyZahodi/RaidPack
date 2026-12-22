package com.raidpack.hideout.compat;

import com.raidpack.compat.tacz.TaczAttachmentPool;
import com.raidpack.hideout.HideoutProgression;
import com.raidpack.hideout.HideoutService;
import com.raidpack.hideout.HideoutSnapshotPacket;
import com.raidpack.inventory.BackpackExtraSync;
import com.raidpack.inventory.BackpackInsertion;
import com.raidpack.inventory.ProjectYBackpackInventory;
import com.raidpack.inventory.ProjectYCurrency;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Purchasing adapter around TaCZ's actual catalog, validation, magazine data and refit API. */
public final class TaczWorkshop {
    private TaczWorkshop() { }
    /** Logical equipment selectors stay stable while the active item lives in a backpack hand cell. */
    public record Target(int selector, int backpackSlot, int loadoutSlot, ItemStack stack) { }
    public static Target target(Player player, int selector) {
        var loadout = com.raidpack.inventory.ProjectYWeaponLoadout.loadFor(player);
        var backpack = ProjectYBackpackInventory.of(player);
        if (selector <= -100 && selector >= -101) {
            int slot = -100 - selector;
            if (loadout.getActiveSlot() == slot && loadout.getActiveInventorySlot() >= 0) {
                int active = loadout.getActiveInventorySlot();
                return new Target(selector, active, -1, backpack.getItem(active));
            }
            return new Target(selector, -1, slot, loadout.getItem(slot));
        }
        return selector >= 0 && selector < backpack.getContainerSize()
                ? new Target(selector, selector, -1, backpack.getItem(selector)) : null;
    }
    public static List<com.raidpack.hideout.HideoutWorkshop.Armor> weapons(Player player) {
        var result = new ArrayList<com.raidpack.hideout.HideoutWorkshop.Armor>();
        var used = new java.util.HashSet<Integer>();
        for (int selector : new int[]{-100, -101}) {
            Target target = target(player, selector);
            if (IGun.getIGunOrNull(target.stack()) != null) {
                result.add(new com.raidpack.hideout.HideoutWorkshop.Armor(selector, target.stack().copy()));
                if (target.backpackSlot() >= 0) used.add(target.backpackSlot());
            }
        }
        var backpack = ProjectYBackpackInventory.of(player);
        for (int i = 0; i < backpack.getContainerSize(); i++) if (!used.contains(i) && IGun.getIGunOrNull(backpack.getItem(i)) != null)
            result.add(new com.raidpack.hideout.HideoutWorkshop.Armor(i, backpack.getItem(i).copy()));
        return List.copyOf(result);
    }
    public static boolean supported(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        return gun != null && !gun.hasAttachmentLock(stack);
    }
    public static List<HideoutSnapshotPacket.Offer> catalog(ItemStack gunStack) {
        IGun gun = IGun.getIGunOrNull(gunStack);
        if (gun == null || gun.hasAttachmentLock(gunStack)) return List.of();
        List<HideoutSnapshotPacket.Offer> result = new ArrayList<>();
        for (ResourceLocation id : TaczAttachmentPool.ids()) {
            ItemStack part = AttachmentItemBuilder.create().setId(id).build();
            IAttachment attachment = IAttachment.getIAttachmentOrNull(part);
            if (attachment == null || part.isEmpty()) continue;
            AttachmentType type = attachment.getType(part);
            if (!gun.allowAttachmentType(gunStack, type) || !gun.allowAttachment(gunStack, part)
                    || !gun.getBuiltinAttachment(gunStack, type).isEmpty()) continue;
            int level = TimelessAPI.getCommonAttachmentIndex(id).map(i -> i.getData().getExtendedMagLevel()).orElse(0);
            int price = price(id, type, level);
            if (price > 0) result.add(new HideoutSnapshotPacket.Offer(id.toString(), type.name(), price, part));
            if (result.size() == 512) break;
        }
        result.sort(java.util.Comparator
                .comparingInt((HideoutSnapshotPacket.Offer o) -> requiredWorkshopLevel(o.stack()))
                .thenComparingInt(HideoutSnapshotPacket.Offer::price)
                .thenComparing(HideoutSnapshotPacket.Offer::id));
        return List.copyOf(result);
    }

    /**
     * Workshop level required to fit a TaCZ attachment:
     * level 1 = collimators and entry-level grips/stocks/brakes/basic laser;
     * level 2 = mid-range optics, extended mags I-II, mid grips/stocks/lasers, entry suppressors;
     * level 3 = high-zoom optics, extended mags III, top suppressors and elite furniture.
     */
    public static int requiredWorkshopLevel(ResourceLocation id, AttachmentType type, int magazineLevel) {
        if (id == null || type == null || type == AttachmentType.NONE) return 1;
        if (type == AttachmentType.EXTENDED_MAG) {
            return magazineLevel >= 3 ? 3 : 2;
        }
        int p = price(id, type, magazineLevel);
        String path = id.getPath();
        return switch (type) {
            case SCOPE -> {
                if (path.startsWith("sight_")) yield 1;
                if (p <= 40_000 && !path.equals("scope_1873_6x")) yield 2;
                yield 3;
            }
            case GRIP -> p <= 12_000 ? 1 : p <= 16_000 ? 2 : 3;
            case MUZZLE -> (path.startsWith("bayonet_") || p <= 16_000) ? 1 : p <= 28_000 ? 2 : 3;
            case STOCK -> p <= 14_000 ? 1 : p <= 20_000 ? 2 : 3;
            case LASER -> p <= 10_000 ? 1 : p <= 18_000 ? 2 : 3;
            default -> 1;
        };
    }

    public static int requiredWorkshopLevel(ItemStack part) {
        if (part == null || part.isEmpty()) return 1;
        IAttachment api = IAttachment.getIAttachmentOrNull(part);
        if (api == null) return 1;
        ResourceLocation id = api.getAttachmentId(part);
        AttachmentType type = api.getType(part);
        int magLevel = id == null ? 0
                : TimelessAPI.getCommonAttachmentIndex(id).map(i -> i.getData().getExtendedMagLevel()).orElse(0);
        return requiredWorkshopLevel(id, type, magLevel);
    }
    /** One portable ID has one price, regardless of the selected weapon. */
    public static int price(ResourceLocation id, AttachmentType type, int magazineLevel) {
        int base = switch (type) {
            case EXTENDED_MAG -> magazineLevel >= 3 ? 70_000 : magazineLevel == 2 ? 40_000 : 25_000;
            case SCOPE -> 20_000;
            case GRIP -> 8_000;
            case MUZZLE -> 12_000;
            case STOCK -> 9_000;
            case LASER -> 8_000;
            default -> 0;
        };
        if (type == AttachmentType.EXTENDED_MAG || type == AttachmentType.NONE
                || !id.getNamespace().equals("tacz")) return base;

        // Price every active bundled part by its actual bonuses and drawbacks. For optics, include zoom modes.
        return switch (id.getPath()) {
            case "sight_okp7", "sight_uh1" -> 16_000;
            case "sight_552", "sight_t2" -> 18_000;
            case "sight_exp3", "sight_t1", "sight_srs_02" -> 20_000;
            case "sight_coyote", "sight_acro_pistol", "sight_deltapoint_pistol",
                    "sight_deltapoint_rifle", "sight_fastfire_pistol", "sight_fastfire_rifle",
                    "sight_pk06_pistol", "sight_pk06_rifle" -> 22_000;
            case "sight_acro_rifle", "sight_sro_dot" -> 24_000;
            case "sight_rmr_dot" -> 26_000;
            case "scope_acog_ta31", "scope_qmk152", "scope_retro_2x" -> 30_000;
            case "scope_98k" -> 32_000;
            case "scope_contender" -> 36_000;
            case "scope_1873_6x", "scope_elcan_4x" -> 40_000;
            case "scope_lpvo_1_6" -> 44_000;
            case "scope_hamr", "scope_standard_8x" -> 48_000;
            case "scope_vudu" -> 52_000;
            case "scope_mk5hd" -> 58_000;

            case "grip_cobra", "grip_magpul_afg_2" -> 10_000;
            case "grip_rk0", "grip_osovets_black" -> 12_000;
            case "grip_cqr", "grip_se_5", "grip_rk6", "grip_td" -> 14_000;
            case "grip_vertical_talon", "grip_rk1_b25u" -> 16_000;
            case "grip_vertical_military" -> 20_000;
            case "grip_vertical_ranger" -> 24_000;

            case "bayonet_m9", "bayonet_6h3" -> 10_000;
            case "muzzle_brake_cthulhu", "muzzle_brake_pioneer" -> 14_000;
            case "muzzle_brake_trex", "muzzle_brake_mastiff_sg" -> 16_000;
            case "muzzle_brake_cyclone_d2" -> 18_000;
            case "muzzle_choke_sg", "muzzle_compensator_trident" -> 20_000;
            case "muzzle_silencer_phantom_s1" -> 24_000;
            case "muzzle_silencer_ptilopsis", "muzzle_silencer_sg" -> 28_000;
            case "deagle_golden_long_barrel", "muzzle_silencer_ursus" -> 30_000;
            case "muzzle_silencer_mirage", "muzzle_silencer_knight_qd" -> 32_000;
            case "muzzle_brake_timeless50", "muzzle_silencer_vulture" -> 36_000;
            case "muzzle_silencer_wraith" -> 40_000;

            case "stock_ripstock" -> 10_000;
            case "stock_moe", "stock_m4ss" -> 12_000;
            case "oem_stock_light", "stock_carbon_bone_c5", "stock_sba3" -> 14_000;
            case "stock_hk_slim_line" -> 16_000;
            case "stock_ak12", "oem_stock_tactical" -> 18_000;
            case "stock_tactical_ar", "stock_tactical_spas_12" -> 20_000;
            case "oem_stock_heavy" -> 22_000;
            case "stock_heavy_spas_12", "stock_militech_b5" -> 26_000;

            case "laser_nightstick" -> 8_000;
            case "laser_compact" -> 16_000;
            case "laser_peq15" -> 18_000;
            case "laser_lopro" -> 22_000;
            default -> base;
        };
    }
    public static int ownedSlot(Player player, String id) {
        var backpack = ProjectYBackpackInventory.of(player);
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            ItemStack part = backpack.getItem(i);
            IAttachment api = IAttachment.getIAttachmentOrNull(part);
            if (!part.isEmpty() && api != null && api.getAttachmentId(part).toString().equals(id)) return i;
        }
        return -1;
    }
    public static java.util.Set<String> ownedIds(Player player) {
        var result = new java.util.HashSet<String>();
        var backpack = ProjectYBackpackInventory.of(player);
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            ItemStack part = backpack.getItem(i);
            IAttachment api = IAttachment.getIAttachmentOrNull(part);
            if (!part.isEmpty() && api != null) result.add(api.getAttachmentId(part).toString());
        }
        return java.util.Set.copyOf(result);
    }
    public static int value(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) return 0;
        int value = 0;
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) continue;
            ItemStack part = gun.getAttachment(stack, type);
            IAttachment api = IAttachment.getIAttachmentOrNull(part);
            if (api == null || part.isEmpty()) continue;
            ResourceLocation id = api.getAttachmentId(part);
            int level = TimelessAPI.getCommonAttachmentIndex(id).map(i -> i.getData().getExtendedMagLevel()).orElse(0);
            value += price(id, type, level);
        }
        return value;
    }
    public static String install(ServerPlayer player, String id, ItemStack expected, int expectedSlot) {
        Target target = target(player, expectedSlot);
        ItemStack current = target == null ? ItemStack.EMPTY : target.stack();
        if (!ItemStack.matches(current, expected)) return "g2.weapon.changed";
        IGun gun = IGun.getIGunOrNull(current);
        if (gun == null || gun.hasAttachmentLock(current)) return "g2.weapon.unavailable";
        var offer = catalog(current).stream().filter(o -> o.id().equals(id)).findFirst().orElse(null);
        if (offer == null) return "g2.weapon.attachment_unavailable";
        int requiredLevel = requiredWorkshopLevel(offer.stack());
        if (HideoutService.level(player, "workshop") < requiredLevel) {
            return "g2.weapon.requires_workshop_level\u0001" + HideoutProgression.roman(requiredLevel);
        }
        IAttachment api = IAttachment.getIAttachmentOrNull(offer.stack());
        AttachmentType type = api.getType(offer.stack());
        if (id.equals(String.valueOf(gun.getAttachmentId(current, type)))) return "g2.weapon.already_installed";
        int owned = ownedSlot(player, id);
        int due = owned >= 0 ? 0 : offer.price();
        if (ProjectYCurrency.getRoubles(player) < due) return "g2.hideout.not_enough_roubles";
        ItemStack part = owned >= 0 ? ProjectYBackpackInventory.of(player).getItem(owned).copyWithCount(1) : offer.stack().copy();
        part = com.raidpack.inventory.ProjectYWeaponLoadout.copyWithoutActiveMarker(part);
        ItemStack result = current.copy();
        List<ItemStack> returned = new ArrayList<>();
        ItemStack old = gun.getAttachment(current, type);
        if (!old.isEmpty()) returned.add(old.copy());
        gun.unloadAttachment(result, type);
        gun.installAttachment(result, part);
        if (!id.equals(String.valueOf(gun.getAttachmentId(result, type)))) return "g2.weapon.not_installed";
        String ammoError = returnExcessAmmo(result, gun, returned);
        if (!ammoError.isEmpty()) return ammoError;
        return commit(player, target, owned, result, returned, due);
    }
    public static String remove(ServerPlayer player, String typeName, ItemStack expected, int selector) {
        Target target = target(player, selector);
        if (target == null || !ItemStack.matches(target.stack(), expected)) return "g2.weapon.changed";
        IGun gun = IGun.getIGunOrNull(target.stack());
        if (gun == null || gun.hasAttachmentLock(target.stack())) return "g2.weapon.unavailable";
        AttachmentType type;
        try { type = AttachmentType.valueOf(typeName); } catch (IllegalArgumentException e) { return "g2.weapon.attachment_unavailable"; }
        if (type == AttachmentType.NONE || !gun.getBuiltinAttachment(target.stack(), type).isEmpty()) return "g2.weapon.fixed";
        ItemStack part = gun.getAttachment(target.stack(), type);
        if (part.isEmpty()) return "";
        ItemStack result = target.stack().copy();
        gun.unloadAttachment(result, type);
        List<ItemStack> returned = new ArrayList<>(); returned.add(part.copy());
        String error = returnExcessAmmo(result, gun, returned);
        return error.isEmpty() ? commit(player, target, -1, result, returned, 0) : error;
    }
    public static String laser(ServerPlayer player, String argument, ItemStack expected, int selector) {
        Target target = target(player, selector);
        if (target == null || !ItemStack.matches(target.stack(), expected)) return "g2.weapon.changed";
        IGun gun = IGun.getIGunOrNull(target.stack());
        if (gun == null || gun.hasAttachmentLock(target.stack())) return "g2.weapon.unavailable";
        String[] values = argument.split(":", -1);
        if (values.length != 2) return "g2.weapon.color_unavailable";
        AttachmentType type; int color;
        try { type = AttachmentType.valueOf(values[0]); color = Integer.parseUnsignedInt(values[1]) & 0xFFFFFF; }
        catch (IllegalArgumentException e) { return "g2.weapon.color_unavailable"; }
        ItemStack result = target.stack().copy();
        if (type == AttachmentType.NONE) gun.setLaserColor(result, color);
        else {
            ItemStack part = gun.getAttachment(result, type).copy();
            IAttachment attachment = IAttachment.getIAttachmentOrNull(part);
            if (attachment == null || part.isEmpty()) return "g2.weapon.attachment_unavailable";
            attachment.setLaserColor(part, color); gun.unloadAttachment(result, type); gun.installAttachment(result, part);
        }
        return commit(player, target, -1, result, List.of(), 0);
    }
    private static String returnExcessAmmo(ItemStack result, IGun gun, List<ItemStack> returned) {
        var index = TimelessAPI.getCommonGunIndex(gun.getGunId(result)).orElse(null);
        if (index == null) return "g2.weapon.unavailable";
        var data = index.getGunData();
        var attachmentId = gun.getAttachmentId(result, AttachmentType.EXTENDED_MAG);
        var exclusive = attachmentId == null || data.getExclusiveAttachments() == null ? null : data.getExclusiveAttachments().get(attachmentId);
        int level = attachmentId == null ? 0 : exclusive != null ? exclusive.getExtendedMagLevel()
                : TimelessAPI.getCommonAttachmentIndex(attachmentId).map(i -> i.getData().getExtendedMagLevel()).orElse(0);
        int[] capacities = data.getExtendedMagAmmoAmount();
        int capacity = level > 0 && capacities != null && level <= capacities.length
                ? capacities[level - 1] : data.getAmmoAmount();
        int overflow = gun.getCurrentAmmoCount(result) - capacity;
        if (overflow > 0) {
            if (gun.useDummyAmmo(result)) return "g2.weapon.unload_first";
            ItemStack ammo = AmmoItemBuilder.create().setId(data.getAmmoId()).build();
            if (ammo.isEmpty()) return "g2.weapon.unload_first";
            ammo.setCount(overflow); returned.add(ammo);
            gun.setCurrentAmmoCount(result, capacity);
        }
        return "";
    }
    private static String commit(ServerPlayer player, Target target, int owned, ItemStack result, List<ItemStack> returned, int due) {
        var transaction = BackpackInsertion.prepareRefit(player, owned, target.backpackSlot(), result, returned);
        if (transaction == null) return "g2.weapon.no_backpack_space";
        transaction.commit(player);
        if (target.loadoutSlot() >= 0) com.raidpack.inventory.ProjectYWeaponLoadout.loadFor(player).setItem(target.loadoutSlot(), result);
        ProjectYCurrency.addRoubles(player, -due);
        BackpackExtraSync.syncPlayer(player);
        com.raidpack.inventory.WeaponLoadoutSync.syncPlayer(player);
        if (target.backpackSlot() == player.getInventory().selected) {
            com.tacz.guns.resource.modifier.AttachmentPropertyManager.postChangeEvent(player, player.getMainHandItem());
            com.tacz.guns.network.NetworkHandler.sendToClientPlayer(new com.tacz.guns.network.message.ServerMessageRefreshRefitScreen(), player);
        }
        return "";
    }
}
