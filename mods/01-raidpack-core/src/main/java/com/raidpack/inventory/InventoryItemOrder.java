package com.raidpack.inventory;

import com.raidpack.ai.events.AnomalousContainerItem;
import com.raidpack.ai.events.AnomalyScannerItem;
import com.raidpack.armor.ArmorProfile;
import com.raidpack.armor.ArmorStats;
import com.raidpack.compat.tacz.UniqueWeapons;
import com.raidpack.content.ArtefactDetectorContent;
import com.raidpack.content.ModificationKitContent;
import com.raidpack.content.TradeLootContent;
import com.raidpack.content.artefact.ArtefactContainerItem;
import com.raidpack.content.artefact.ArtefactItem;
import com.raidpack.content.discovery.RaidIntelData;
import com.raidpack.content.food.EnergyDrinkContent;
import com.raidpack.item.CashRoublesItem;
import com.raidpack.medical.MedicalItem;
import com.raidpack.pda.ProjectYQuestDirector;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Locale;

/**
 * Shared, deterministic ordering for both loot containers and backpack sorting.
 *
 * <p>Footprint size always comes first (larger items before smaller ones) so
 * multi-cell grids pack densely without trapped empty holes and server-side
 * size-only admission checks stay mathematically identical to visual packing.
 * Inside each footprint, stacks are grouped by intuitive gameplay categories:
 * weapons, armor, attachments, ammo, medicine, food, devices, artefacts,
 * modification kits, quest/intel, cash, trade loot, furniture and misc.</p>
 */
public final class InventoryItemOrder {
    private InventoryItemOrder() {
    }

    public enum Category {
        WEAPON,
        ARMOR,
        ATTACHMENT,
        AMMO,
        MEDICAL,
        FOOD,
        DEVICE,
        ARTEFACT,
        MODIFICATION,
        QUEST_INTEL,
        CASH,
        TRADE_LOOT,
        FURNITURE,
        OTHER
    }

    /**
     * Immutable sort key for one stack. Computing it once per slot keeps
     * frame-time container layout cheap and guarantees a strict weak ordering.
     */
    public record SortKey(InventoryItemSize size,
                          Category category,
                          int subGroup,
                          int tierScore,
                          String primaryId,
                          int secondaryScore,
                          long durabilityRemaining,
                          long durabilityMax,
                          int count,
                          String tagFallback) implements Comparable<SortKey> {
        @Override
        public int compareTo(SortKey other) {
            int footprint = compareSize(this.size, other.size);
            if (footprint != 0) {
                return footprint;
            }
            int cat = Integer.compare(this.category.ordinal(), other.category.ordinal());
            if (cat != 0) {
                return cat;
            }
            int sub = Integer.compare(this.subGroup, other.subGroup);
            if (sub != 0) {
                return sub;
            }
            int tier = Integer.compare(other.tierScore, this.tierScore);
            if (tier != 0) {
                return tier;
            }
            int id = this.primaryId.compareTo(other.primaryId);
            if (id != 0) {
                return id;
            }
            int secondary = Integer.compare(other.secondaryScore, this.secondaryScore);
            if (secondary != 0) {
                return secondary;
            }
            int durability = compareDurabilityDescending(
                    this.durabilityRemaining, this.durabilityMax,
                    other.durabilityRemaining, other.durabilityMax);
            if (durability != 0) {
                return durability;
            }
            int qty = Integer.compare(other.count, this.count);
            if (qty != 0) {
                return qty;
            }
            return this.tagFallback.compareTo(other.tagFallback);
        }
    }

    /**
     * Packs larger rectangular footprints before smaller ones: area descending,
     * then height descending (keeps 2-row bands aligned), then width descending.
     */
    public static int compareSize(InventoryItemSize first, InventoryItemSize second) {
        if (first == second) {
            return 0;
        }
        if (first == null) {
            return 1;
        }
        if (second == null) {
            return -1;
        }
        int area = Integer.compare(
                second.width() * second.height(),
                first.width() * first.height());
        if (area != 0) {
            return area;
        }
        int height = Integer.compare(second.height(), first.height());
        if (height != 0) {
            return height;
        }
        return Integer.compare(second.width(), first.width());
    }

    public static int compare(ItemStack first, ItemStack second) {
        boolean firstEmpty = first == null || first.isEmpty();
        boolean secondEmpty = second == null || second.isEmpty();
        if (firstEmpty && secondEmpty) {
            return 0;
        }
        if (firstEmpty) {
            return 1;
        }
        if (secondEmpty) {
            return -1;
        }
        return keyOf(first).compareTo(keyOf(second));
    }

    public static SortKey keyOf(ItemStack stack) {
        InventoryItemSize size = InventoryItemSize.resolve(stack);
        long durMax = stack.isDamageableItem() ? Math.max(1L, stack.getMaxDamage()) : 1L;
        long durRem = stack.isDamageableItem() ? Math.max(0L, durMax - stack.getDamageValue()) : 1L;
        int count = stack.getCount();
        String fallbackTag = stack.hasTag() ? String.valueOf(stack.getTag()) : "";

        if (stack.getItem() instanceof IGun gun) {
            ResourceLocation gunId = safeGunId(gun, stack);
            String id = gunId != null ? gunId.toString() : itemId(stack);
            int subGroup = gunTypeRank(gunId, stack);
            int tier = isUniqueWeapon(stack) ? 1 : 0;
            int loadedAmmo = safeGunAmmo(gun, stack);
            return new SortKey(size, Category.WEAPON, subGroup, tier, id, loadedAmmo, durRem, durMax, count, fallbackTag);
        }

        if (isArmor(stack)) {
            String suitId = safeSuitId(stack);
            ArmorProfile profile = suitId != null ? ArmorProfile.get(suitId) : null;
            int subGroup = profile != null ? profile.suitClass().ordinal() : 4;
            int tier = profile != null ? profile.rank().ordinal() + 1 : 0;
            String id = suitId != null && !suitId.isEmpty() ? suitId : itemId(stack);
            return new SortKey(size, Category.ARMOR, subGroup, tier, id, 0, durRem, durMax, count, fallbackTag);
        }

        if (stack.getItem() instanceof IAttachment attachment) {
            int subGroup = attachmentTypeRank(attachment, stack);
            ResourceLocation attachmentId = safeAttachmentId(attachment, stack);
            String id = attachmentId != null ? attachmentId.toString() : itemId(stack);
            return new SortKey(size, Category.ATTACHMENT, subGroup, 0, id, 0, durRem, durMax, count, fallbackTag);
        }

        if (stack.getItem() instanceof IAmmo ammo) {
            ResourceLocation ammoId = safeAmmoId(ammo, stack);
            String id = ammoId != null ? ammoId.toString() : itemId(stack);
            return new SortKey(size, Category.AMMO, 0, 0, id, 0, durRem, durMax, count, fallbackTag);
        }

        if (stack.getItem() instanceof MedicalItem) {
            return new SortKey(size, Category.MEDICAL, 0, 0, itemId(stack), 0, durRem, durMax, count, fallbackTag);
        }

        if (isFoodOrDrink(stack)) {
            return new SortKey(size, Category.FOOD, 0, 0, itemId(stack), 0, durRem, durMax, count, fallbackTag);
        }

        if (isDevice(stack)) {
            int subGroup = deviceSubGroup(stack);
            return new SortKey(size, Category.DEVICE, subGroup, 0, itemId(stack), 0, durRem, durMax, count, fallbackTag);
        }

        if (stack.getItem() instanceof ArtefactItem artefact) {
            int tier = artefact.profile().tier();
            int brightness = ArtefactItem.brightness(stack);
            return new SortKey(size, Category.ARTEFACT, 0, tier, itemId(stack), brightness, durRem, durMax, count, fallbackTag);
        }

        if (stack.getItem() instanceof ModificationKitContent.KitItem) {
            return new SortKey(size, Category.MODIFICATION, 0, 0, itemId(stack), 0, durRem, durMax, count, fallbackTag);
        }
        if (stack.getItem() instanceof ModificationKitContent.SmallKitItem) {
            return new SortKey(size, Category.MODIFICATION, 1, 0, itemId(stack), 0, durRem, durMax, count, fallbackTag);
        }

        if (isQuestOrIntel(stack)) {
            int subGroup = safeQuestBound(stack) ? 0 : 1;
            return new SortKey(size, Category.QUEST_INTEL, subGroup, 0, itemId(stack), 0, durRem, durMax, count, fallbackTag);
        }

        if (stack.getItem() instanceof CashRoublesItem) {
            return new SortKey(size, Category.CASH, 0, 0, itemId(stack), 0, durRem, durMax, count, fallbackTag);
        }

        if (stack.getItem() instanceof TradeLootContent.LootItem loot) {
            int subGroup = primaryLootCategoryRank(loot);
            return new SortKey(size, Category.TRADE_LOOT, subGroup, 0, itemId(stack), 0, durRem, durMax, count, fallbackTag);
        }

        if (isFurnitureSafe(stack)) {
            return new SortKey(size, Category.FURNITURE, 0, 0, itemId(stack), 0, durRem, durMax, count, fallbackTag);
        }

        return new SortKey(size, Category.OTHER, 0, 0, itemId(stack), 0, durRem, durMax, count, fallbackTag);
    }

    static int compareDurabilityDescending(long remA, long maxA, long remB, long maxB) {
        long left = remA * Math.max(1L, maxB);
        long right = remB * Math.max(1L, maxA);
        return Long.compare(right, left);
    }

    private static boolean isArmor(ItemStack stack) {
        if (stack.getItem() instanceof ArmorItem) {
            return true;
        }
        String suitId = safeSuitId(stack);
        return suitId != null && ArmorStats.get(suitId) != null;
    }

    private static boolean isFoodOrDrink(ItemStack stack) {
        return stack.isEdible()
                || stack.getItem() instanceof EnergyDrinkContent.EnergyDrinkItem
                || stack.getUseAnimation() == UseAnim.DRINK;
    }

    private static boolean isDevice(ItemStack stack) {
        var item = stack.getItem();
        return item instanceof ArtefactContainerItem
                || item instanceof AnomalousContainerItem
                || item instanceof AnomalyScannerItem
                || item instanceof NvgItem
                || item instanceof HeadlampItem
                || safeIsDetector(stack);
    }

    private static int deviceSubGroup(ItemStack stack) {
        var item = stack.getItem();
        if (item instanceof ArtefactContainerItem) return 0;
        if (item instanceof AnomalousContainerItem) return 1;
        if (item instanceof NvgItem || item instanceof HeadlampItem) return 2;
        if (item instanceof AnomalyScannerItem) return 3;
        return 4;
    }

    private static boolean isQuestOrIntel(ItemStack stack) {
        return safeQuestBound(stack) || safeHasIntel(stack);
    }

    private static int primaryLootCategoryRank(TradeLootContent.LootItem loot) {
        int best = Integer.MAX_VALUE;
        for (TradeLootContent.LootCategory category : loot.categories()) {
            best = Math.min(best, category.ordinal());
        }
        return best;
    }

    private static int gunTypeRank(ResourceLocation gunId, ItemStack stack) {
        String type = null;
        if (gunId != null) {
            try {
                type = TimelessAPI.getCommonGunIndex(gunId)
                        .map(index -> index.getType())
                        .orElse(null);
            } catch (LinkageError | RuntimeException ignored) {
            }
        }
        if (type == null || type.isBlank()) {
            return InventoryItemSize.isPistol(stack) ? 5 : 7;
        }
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "rifle" -> 0;
            case "sniper" -> 1;
            case "mg" -> 2;
            case "smg" -> 3;
            case "shotgun" -> 4;
            case "pistol" -> 5;
            case "rpg" -> 6;
            default -> 7;
        };
    }

    private static int attachmentTypeRank(IAttachment attachment, ItemStack stack) {
        try {
            AttachmentType type = attachment.getType(stack);
            if (type == null) {
                return 6;
            }
            return switch (type) {
                case SCOPE -> 0;
                case MUZZLE -> 1;
                case GRIP -> 2;
                case EXTENDED_MAG -> 3;
                case STOCK -> 4;
                case LASER -> 5;
                default -> 6;
            };
        } catch (LinkageError | RuntimeException ignored) {
            return 6;
        }
    }

    private static ResourceLocation safeGunId(IGun gun, ItemStack stack) {
        try {
            return gun.getGunId(stack);
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }

    private static int safeGunAmmo(IGun gun, ItemStack stack) {
        try {
            return Math.max(0, gun.getCurrentAmmoCount(stack));
        } catch (LinkageError | RuntimeException ignored) {
            return 0;
        }
    }

    private static boolean isUniqueWeapon(ItemStack stack) {
        try {
            return UniqueWeapons.of(stack) != null;
        } catch (LinkageError | RuntimeException ignored) {
            return false;
        }
    }

    private static ResourceLocation safeAttachmentId(IAttachment attachment, ItemStack stack) {
        try {
            return attachment.getAttachmentId(stack);
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }

    private static ResourceLocation safeAmmoId(IAmmo ammo, ItemStack stack) {
        try {
            return ammo.getAmmoId(stack);
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }

    private static String safeSuitId(ItemStack stack) {
        try {
            return ArmorStats.suitIdOf(stack);
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }

    private static boolean safeIsDetector(ItemStack stack) {
        try {
            return ArtefactDetectorContent.isAnyDetector(stack);
        } catch (LinkageError | RuntimeException ignored) {
            return false;
        }
    }

    private static boolean safeQuestBound(ItemStack stack) {
        try {
            return ProjectYQuestDirector.isQuestBound(stack);
        } catch (LinkageError | RuntimeException ignored) {
            return false;
        }
    }

    private static boolean safeHasIntel(ItemStack stack) {
        try {
            return RaidIntelData.hasIntel(stack);
        } catch (LinkageError | RuntimeException ignored) {
            return false;
        }
    }

    private static boolean isFurnitureSafe(ItemStack stack) {
        try {
            return ProjectYInventoryMenu.isFurniture(stack);
        } catch (LinkageError | RuntimeException ignored) {
            return false;
        }
    }

    private static String itemId(ItemStack stack) {
        try {
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (key != null) {
                return key.toString();
            }
        } catch (LinkageError | RuntimeException ignored) {
        }
        return stack.getDescriptionId();
    }
}
