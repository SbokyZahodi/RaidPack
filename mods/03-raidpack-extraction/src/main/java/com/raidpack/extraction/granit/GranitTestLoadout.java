package com.raidpack.extraction.granit;

import com.raidpack.compat.tacz.GeneratedGunMode;
import com.raidpack.content.ArtefactDetectorContent;
import com.raidpack.content.NvgContent;
import com.raidpack.content.food.EnergyDrinkContent;
import com.raidpack.infection.InfectionLevels;
import com.raidpack.infection.PlayerInfections;
import com.raidpack.infection.PlayerToxicity;
import com.raidpack.inventory.BackpackExtraSync;
import com.raidpack.inventory.ProjectYArmorStorage;
import com.raidpack.inventory.ProjectYArmorSync;
import com.raidpack.inventory.ProjectYBackpackInventory;
import com.raidpack.inventory.ProjectYNvgStorage;
import com.raidpack.inventory.ProjectYNvgSync;
import com.raidpack.inventory.ProjectYPickupRelay;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import com.raidpack.inventory.WeaponLoadoutSync;
import com.raidpack.medical.MedicalContent;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Standard combat & contamination-ready loadout for rapid testing of the
 * Granit underground laboratory via {@code /raidpack granit test}.
 *
 * <p>Equips items directly into Project Y's dedicated equipment storages
 * (armor card, weapon cards 1 &amp; 2, headlamp/NVG card, quick-access slots
 * and backpack) without deleting any pre-existing user gear, tops up ammo and
 * medical supplies to baseline levels, resets player vitals/infections, and
 * launches a fresh Granit dungeon run.</p>
 */
public final class GranitTestLoadout {
    public static final String TEST_ARMOR_ID = "raidpack:legacy_armor_ao4";
    public static final String TEST_HEADLAMP_ID = "raidpack:headlamp";
    public static final String TEST_NVG_ID = "raidpack:makeshift_nvg";
    public static final String PRIMARY_GUN_ID = "tacz:m4a1";
    public static final String PRIMARY_AMMO_ID = "tacz:556x45";
    public static final int PRIMARY_AMMO_TARGET = 600;

    public static final String SECONDARY_GUN_ID = "tacz:m1014";
    public static final String SECONDARY_AMMO_ID = "tacz:12g";
    public static final int SECONDARY_AMMO_TARGET = 300;

    private static final Map<AttachmentType, String> PRIMARY_ATTACHMENTS = Map.of(
            AttachmentType.SCOPE, "tacz:sight_552",
            AttachmentType.MUZZLE, "tacz:muzzle_silencer_knight_qd",
            AttachmentType.GRIP, "tacz:grip_magpul_afg_2",
            AttachmentType.EXTENDED_MAG, "tacz:extended_mag_2"
    );
    private static final Map<AttachmentType, String> SECONDARY_ATTACHMENTS = Map.of(
            AttachmentType.SCOPE, "tacz:sight_t2"
    );

    private GranitTestLoadout() { }

    /**
     * Equips the standard Granit test kit, restores vitals/infections, switches to
     * Adventure mode (matching a live raid), syncs all Project Y inventories, and
     * starts a fresh Granit instance transition.
     */
    public static void equipAndEnter(ServerPlayer player) {
        if (player == null) return;

        // If already inside Granit or mid-transition, reset cleanly for a fresh run.
        if (GranitDungeonInstance.isInDungeon(player) || GranitDungeonInstance.isTransitioning(player)) {
            GranitDungeonInstance.clearForPlayer(player);
        }

        restoreVitals(player);
        if (!player.isSpectator() && player.gameMode.getGameModeForPlayer() != GameType.ADVENTURE) {
            player.setGameMode(GameType.ADVENTURE);
        }

        equipArmor(player);
        equipHeadDevices(player);
        equipWeaponsAndQuickSlots(player);
        topUpSupplies(player);
        syncAllStorages(player);

        GranitDungeonInstance.tryBeginEntry(
                player.serverLevel(), player.blockPosition(), player, false, false);
    }

    private static void restoreVitals(ServerPlayer player) {
        player.removeAllEffects();
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(10.0F);
        PlayerInfections.drainAll(player, InfectionLevels.MAX_VALUE);
        PlayerToxicity.clear(player);
    }

    private static void equipArmor(ServerPlayer player) {
        Item armorItem = ForgeRegistries.ITEMS.getValue(new ResourceLocation(TEST_ARMOR_ID));
        if (armorItem == null || armorItem == Items.AIR) return;
        ProjectYArmorStorage storage = ProjectYArmorStorage.loadFor(player);
        ItemStack current = storage.getArmor();
        if (!current.isEmpty() && !current.is(armorItem)) {
            giveToBackpackOrDrop(player, current.copy());
        }
        storage.setItem(ProjectYArmorStorage.SLOT, new ItemStack(armorItem));
    }

    private static void equipHeadDevices(ServerPlayer player) {
        Item lampItem = NvgContent.HEADLAMP.get();
        Item nvgItem = NvgContent.MAKESHIFT_NVG.get();
        ProjectYNvgStorage storage = ProjectYNvgStorage.loadFor(player);
        ItemStack current = storage.getNvg();
        if (current.isEmpty() || (!current.is(lampItem) && !current.is(nvgItem))) {
            if (!current.isEmpty()) {
                giveToBackpackOrDrop(player, current.copy());
            }
            ItemStack carriedLamp = takeFirstFromBackpack(player, lampItem);
            storage.setItem(ProjectYNvgStorage.SLOT,
                    carriedLamp.isEmpty() ? new ItemStack(lampItem) : carriedLamp);
        }
        ItemStack equipped = storage.getNvg();
        if (!equipped.is(lampItem) && countCarriedItem(player, lampItem) == 0) {
            giveToBackpackOrDrop(player, new ItemStack(lampItem));
        }
        if (!equipped.is(nvgItem) && countCarriedItem(player, nvgItem) == 0) {
            giveToBackpackOrDrop(player, new ItemStack(nvgItem));
        }
    }

    private static ItemStack takeFirstFromBackpack(ServerPlayer player, Item item) {
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        for (int i = 0; i < ProjectYBackpackInventory.SLOT_COUNT; i++) {
            ItemStack s = backpack.getItem(i);
            if (!s.isEmpty() && s.is(item)) {
                return backpack.removeItem(i, 1);
            }
        }
        return ItemStack.EMPTY;
    }

    private static void equipWeaponsAndQuickSlots(ServerPlayer player) {
        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        loadout.stowActiveWeapon(player);

        ItemStack primary = buildLoadedGun(PRIMARY_GUN_ID, PRIMARY_ATTACHMENTS);
        if (!primary.isEmpty()) {
            ItemStack prev = loadout.getItem(ProjectYWeaponLoadout.PRIMARY_SLOT);
            if (!prev.isEmpty() && !sameGunId(prev, PRIMARY_GUN_ID)) {
                giveToBackpackOrDrop(player, prev.copy());
            }
            loadout.setItem(ProjectYWeaponLoadout.PRIMARY_SLOT, primary);
        }

        ItemStack secondary = buildLoadedGun(SECONDARY_GUN_ID, SECONDARY_ATTACHMENTS);
        if (!secondary.isEmpty()) {
            ItemStack prev = loadout.getItem(ProjectYWeaponLoadout.SECONDARY_SLOT);
            if (!prev.isEmpty() && !sameGunId(prev, SECONDARY_GUN_ID)) {
                giveToBackpackOrDrop(player, prev.copy());
            }
            loadout.setItem(ProjectYWeaponLoadout.SECONDARY_SLOT, secondary);
        }

        // Draw primary rifle immediately so the player enters combat-ready (and stows any prior held item).
        loadout.drawToMainHand(player, ProjectYWeaponLoadout.PRIMARY_SLOT);

        // Never occupy HAND_SLOT (slot 3): if a previous test run placed Radar there, move it out into the rig.
        Item radar = ArtefactDetectorContent.RADAR.get();
        ItemStack inHandSlot = loadout.getItem(ProjectYWeaponLoadout.HAND_SLOT);
        if (!inHandSlot.isEmpty() && inHandSlot.is(radar)) {
            loadout.setItem(ProjectYWeaponLoadout.HAND_SLOT, ItemStack.EMPTY);
        }

        // Populate empty quick-access rig ("Разгрузка") slots with core lab medical items + Radar detector.
        Map<Integer, Item> quickDefaults = new LinkedHashMap<>();
        quickDefaults.put(ProjectYWeaponLoadout.QUICK_SLOT_START, MedicalContent.SCI_MEDKIT.get());
        quickDefaults.put(ProjectYWeaponLoadout.QUICK_SLOT_START + 1, MedicalContent.ARMY_MEDKIT.get());
        quickDefaults.put(ProjectYWeaponLoadout.QUICK_SLOT_START + 2, MedicalContent.MED_COCKTAIL.get());
        quickDefaults.put(ProjectYWeaponLoadout.QUICK_SLOT_START + 3, MedicalContent.BIO_SORBENT_TABLETS.get());
        quickDefaults.put(ProjectYWeaponLoadout.QUICK_SLOT_START + 4, MedicalContent.PSI_BLOCKER_TABLETS.get());
        for (var entry : quickDefaults.entrySet()) {
            int slot = entry.getKey();
            if (loadout.getItem(slot).isEmpty()) {
                loadout.setItem(slot, new ItemStack(entry.getValue(), 1));
            }
        }
        if (countCarriedItem(player, radar) == 0) {
            placeInQuickRigOrBackpack(player, loadout, new ItemStack(radar, 1));
        }
    }

    private static void topUpSupplies(ServerPlayer player) {
        topUpAmmo(player, PRIMARY_AMMO_ID, PRIMARY_AMMO_TARGET);
        topUpAmmo(player, SECONDARY_AMMO_ID, SECONDARY_AMMO_TARGET);

        topUpItem(player, MedicalContent.SCI_MEDKIT.get(), 4);
        topUpItem(player, MedicalContent.ARMY_MEDKIT.get(), 4);
        topUpItem(player, MedicalContent.MED_COCKTAIL.get(), 4);
        topUpItem(player, MedicalContent.BIO_SORBENT_TABLETS.get(), 4);
        topUpItem(player, MedicalContent.PSI_BLOCKER_TABLETS.get(), 4);
        topUpItem(player, MedicalContent.ENTEROSORBENT_TABLETS.get(), 3);
        topUpItem(player, MedicalContent.ADRENALINE.get(), 2);
        topUpItem(player, EnergyDrinkContent.ENERGY_DRINK.get(), 3);
        topUpItem(player, Items.COOKED_BEEF, 4);
    }

    private static void syncAllStorages(ServerPlayer player) {
        ProjectYArmorSync.syncPlayer(player);
        ProjectYNvgSync.syncPlayer(player);
        WeaponLoadoutSync.syncPlayer(player);
        BackpackExtraSync.syncPlayer(player);
        player.inventoryMenu.broadcastChanges();
    }

    private static ItemStack buildLoadedGun(String gunId, Map<AttachmentType, String> attachments) {
        try {
            ItemStack stack = GunItemBuilder.create().setId(new ResourceLocation(gunId)).build();
            IGun gun = IGun.getIGunOrNull(stack);
            if (gun == null || gun.getGunId(stack) == null) return ItemStack.EMPTY;
            if (attachments != null) {
                for (var entry : attachments.entrySet()) {
                    installAttachmentIfCompatible(gun, stack, entry.getKey(), entry.getValue());
                }
            }
            var index = TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).orElse(null);
            if (index != null) {
                int capacity = AttachmentDataUtils.getAmmoCountWithAttachment(stack, index.getGunData());
                gun.setCurrentAmmoCount(stack, Math.max(capacity, index.getGunData().getAmmoAmount()));
                gun.setBulletInBarrel(stack, true);
            }
            return GeneratedGunMode.preferAutomatic(stack);
        } catch (RuntimeException ignored) {
            return ItemStack.EMPTY;
        }
    }

    private static void installAttachmentIfCompatible(IGun gun, ItemStack stack,
                                                      AttachmentType type, String attachmentId) {
        try {
            ItemStack part = AttachmentItemBuilder.create().setId(new ResourceLocation(attachmentId)).build();
            IAttachment att = IAttachment.getIAttachmentOrNull(part);
            if (att != null && att.getType(part) == type
                    && gun.allowAttachmentType(stack, type)
                    && gun.allowAttachment(stack, part)
                    && gun.getBuiltinAttachment(stack, type).isEmpty()) {
                gun.installAttachment(stack, part);
            }
        } catch (RuntimeException ignored) {
        }
    }

    private static boolean sameGunId(ItemStack stack, String gunId) {
        IGun gun = IGun.getIGunOrNull(stack);
        return gun != null && new ResourceLocation(gunId).equals(gun.getGunId(stack));
    }

    private static void topUpItem(ServerPlayer player, Item item, int targetCount) {
        int missing = targetCount - countCarriedItem(player, item);
        if (missing <= 0) return;
        int maxStack = Math.max(1, new ItemStack(item).getMaxStackSize());
        while (missing > 0) {
            int batch = Math.min(missing, maxStack);
            giveToBackpackOrDrop(player, new ItemStack(item, batch));
            missing -= batch;
        }
    }

    private static void topUpAmmo(ServerPlayer player, String ammoId, int targetCount) {
        ResourceLocation targetId = new ResourceLocation(ammoId);
        int missing = targetCount - countCarriedAmmo(player, targetId);
        if (missing <= 0) return;
        try {
            ItemStack probe = AmmoItemBuilder.create().setId(targetId).setCount(1).build();
            if (probe == null || probe.isEmpty()) return;
            int maxStack = Math.max(1, probe.getMaxStackSize());
            while (missing > 0) {
                int batch = Math.min(missing, maxStack);
                ItemStack stack = AmmoItemBuilder.create().setId(targetId).setCount(batch).build();
                if (stack == null || stack.isEmpty()) break;
                stack.setCount(GranitDungeonLoot.clampStackCount(stack.getCount(), maxStack));
                giveToBackpackOrDrop(player, stack);
                missing -= batch;
            }
        } catch (RuntimeException ignored) {
        }
    }

    private static int countCarriedItem(ServerPlayer player, Item item) {
        int total = 0;
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        for (int i = 0; i < ProjectYBackpackInventory.SLOT_COUNT; i++) {
            ItemStack s = backpack.getItem(i);
            if (s.is(item)) total += s.getCount();
        }
        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        for (int i = 0; i < ProjectYWeaponLoadout.SLOT_COUNT; i++) {
            ItemStack s = loadout.getItem(i);
            if (s.is(item)) total += s.getCount();
        }
        return total;
    }

    private static int countCarriedAmmo(ServerPlayer player, ResourceLocation ammoId) {
        int total = 0;
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        for (int i = 0; i < ProjectYBackpackInventory.SLOT_COUNT; i++) {
            ItemStack s = backpack.getItem(i);
            com.tacz.guns.api.item.IAmmo ammo = com.tacz.guns.api.item.IAmmo.getIAmmoOrNull(s);
            if (ammo != null && ammoId.equals(ammo.getAmmoId(s))) {
                total += s.getCount();
            }
        }
        return total;
    }

    private static void placeInQuickRigOrBackpack(ServerPlayer player, ProjectYWeaponLoadout loadout, ItemStack stack) {
        for (int slot = ProjectYWeaponLoadout.QUICK_SLOT_START; slot < ProjectYWeaponLoadout.SLOT_COUNT; slot++) {
            if (loadout.getItem(slot).isEmpty()) {
                loadout.setItem(slot, stack);
                return;
            }
        }
        giveToBackpackOrDrop(player, stack);
    }

    private static void giveToBackpackOrDrop(ServerPlayer player, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), stack);
        if (!remainder.isEmpty()) {
            player.drop(remainder, false);
        }
    }
}
