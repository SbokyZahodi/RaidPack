package com.raidpack.decor;

import com.raidpack.ExampleMod;
import com.raidpack.content.ModificationKitContent;
import com.raidpack.content.RadioCassetteContent;
import com.raidpack.content.TradeLootContent;
import com.raidpack.content.artefact.ArtefactContainerItem;
import com.raidpack.content.artefact.ArtefactItem;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Item admission filter for specialized craftable hideout storage containers.
 * Shared identically by server validation and client slot admission checks.
 */
public enum CrateFilter {
    NONE(0, ""),
    JUNK(1, "loot.raidpack.filter.junk"),
    AMMO(2, "loot.raidpack.filter.ammo"),
    MEDICAL(3, "loot.raidpack.filter.medical"),
    SAFE(4, "loot.raidpack.filter.safe");

    private final int wireId;
    private final String hintKey;

    CrateFilter(int wireId, String hintKey) {
        this.wireId = wireId;
        this.hintKey = hintKey;
    }

    public int wireId() {
        return wireId;
    }

    public String hintKey() {
        return hintKey;
    }

    public static CrateFilter fromWire(int wireId) {
        for (CrateFilter filter : values()) {
            if (filter.wireId == wireId) return filter;
        }
        return NONE;
    }

    public static CrateFilter forId(String blockId) {
        if (blockId == null) return NONE;
        return switch (blockId) {
            case "raidpack:hideout_junk_box" -> JUNK;
            case "raidpack:hideout_ammo_box" -> AMMO;
            case "raidpack:hideout_med_cabinet" -> MEDICAL;
            case "raidpack:hideout_vault_safe" -> SAFE;
            default -> NONE;
        };
    }

    public static CrateFilter forBlock(Block block) {
        if (block == null) return NONE;
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(block);
        return forId(id == null ? null : id.toString());
    }

    public boolean allows(ItemStack stack) {
        if (this == NONE || stack == null || stack.isEmpty()) return true;
        Item item = stack.getItem();
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(item);
        String path = id == null ? "" : id.getPath();
        return switch (this) {
            case NONE -> true;
            case JUNK -> item instanceof TradeLootContent.LootItem
                    || RadioCassetteContent.isCassette(stack)
                    || item == ModificationKitContent.KIT.get()
                    || item == ModificationKitContent.SMALL_KIT.get()
                    || item == ExampleMod.LOOT_PDA.get()
                    || item == ExampleMod.GRANIT_VAULT_KEY.get()
                    || item == ExampleMod.GRANIT_DUNGEON_PASS.get()
                    || item == ExampleMod.GRANIT_INCIDENT_REPORT.get()
                    || item == ExampleMod.TIER2_PASS.get()
                    || path.startsWith("mutant_part_");
            case AMMO -> IAmmo.getIAmmoOrNull(stack) != null
                    || IAttachment.getIAttachmentOrNull(stack) != null
                    || (id != null && id.getNamespace().equals("tacz") && path.contains("ammo"))
                    || path.contains("grenade");
            case MEDICAL -> item.getClass().getName().startsWith("com.raidpack.medical.");
            case SAFE -> item instanceof ArtefactItem
                    || item instanceof ArtefactContainerItem
                    || item == ExampleMod.LOOT_PDA.get()
                    || item == ExampleMod.GRANIT_VAULT_KEY.get()
                    || item == ExampleMod.GRANIT_DUNGEON_PASS.get()
                    || item == ExampleMod.GRANIT_INCIDENT_REPORT.get()
                    || item == ExampleMod.TIER2_PASS.get()
                    || item == ModificationKitContent.KIT.get()
                    || item == ModificationKitContent.SMALL_KIT.get()
                    || RadioCassetteContent.isCassette(stack)
                    || (item instanceof TradeLootContent.LootItem loot && (
                            loot.categories().contains(TradeLootContent.LootCategory.VALUABLES)
                            || loot.categories().contains(TradeLootContent.LootCategory.DOCUMENTS)
                            || stack.getRarity() != Rarity.COMMON));
        };
    }
}
