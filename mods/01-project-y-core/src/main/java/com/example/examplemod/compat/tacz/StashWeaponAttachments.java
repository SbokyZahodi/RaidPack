package com.example.examplemod.compat.tacz;

import com.example.examplemod.discovery.StashLootRules;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Pre-installed attachments on weapons rolled by stashes and jackpots.
 *
 * <p>Every free slot the gun supports makes its own 10% roll, so two identical
 * guns can differ by a scope, muzzle, stock, grip, laser or extended magazine.
 * Only attachments the gun accepts are considered; a pack without a matching
 * attachment simply leaves that slot empty.</p>
 */
public final class StashWeaponAttachments {
    /** Every real TaCZ attachment slot; {@link AttachmentType#NONE} is not a slot. */
    private static final List<AttachmentType> SLOTS = List.of(
            AttachmentType.SCOPE, AttachmentType.MUZZLE, AttachmentType.STOCK,
            AttachmentType.GRIP, AttachmentType.LASER, AttachmentType.EXTENDED_MAG);

    private StashWeaponAttachments() { }

    /**
     * Installs a random compatible attachment into each supported slot with an
     * independent {@link StashLootRules#ATTACHMENT_SLOT_CHANCE} roll. Does
     * nothing for non-gun stacks, unsupported slots and empty attachment pools.
     */
    public static void addRandomAttachments(ItemStack gun, RandomSource random) {
        if (gun == null || gun.isEmpty() || random == null) return;
        IGun gunApi = IGun.getIGunOrNull(gun);
        if (gunApi == null) return;
        if (gunApi.hasAttachmentLock(gun)) return;
        List<ResourceLocation> ids = TaczAttachmentPool.ids();
        if (ids.isEmpty()) return;

        for (AttachmentType type : SLOTS) {
            if (!gunApi.allowAttachmentType(gun, type)) continue;
            // A loot gun starts bare; never overwrite an installed or built-in part.
            if (!gunApi.getAttachment(gun, type).isEmpty()
                    || !gunApi.getBuiltinAttachment(gun, type).isEmpty()) {
                continue;
            }
            if (!StashLootRules.attachmentSlotHits(random.nextDouble())) continue;

            ItemStack attachment = pickCompatible(gunApi, gun, type, ids, random);
            if (attachment.isEmpty()) continue;
            try {
                gunApi.installAttachment(gun, attachment);
            } catch (Exception ignored) {
                // A broken pack attachment must never invalidate the whole stash roll.
            }
        }
    }

    /** Uniform pick among the attachments of this slot type that the gun accepts. */
    private static ItemStack pickCompatible(IGun gunApi, ItemStack gun, AttachmentType type,
                                            List<ResourceLocation> ids, RandomSource random) {
        List<ItemStack> candidates = new ArrayList<>();
        for (ResourceLocation id : ids) {
            try {
                ItemStack attachment = AttachmentItemBuilder.create().setId(id).build();
                if (attachment == null || attachment.isEmpty()) continue;
                IAttachment item = IAttachment.getIAttachmentOrNull(attachment);
                if (item == null || item.getType(attachment) != type) continue;
                if (!gunApi.allowAttachment(gun, attachment)) continue;
                candidates.add(attachment);
            } catch (Exception ignored) {
                // An unavailable attachment is absent from the roll.
            }
        }
        return candidates.isEmpty() ? ItemStack.EMPTY
                : candidates.get(random.nextInt(candidates.size()));
    }
}
