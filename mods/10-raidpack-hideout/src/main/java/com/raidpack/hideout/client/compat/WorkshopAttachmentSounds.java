package com.raidpack.hideout.client.compat;

import com.raidpack.client.ProjectYUiSounds;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.client.sound.GunSoundInstance;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.config.common.GunConfig;
import com.tacz.guns.sound.SoundManager;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;

/** Native TaCZ attachment install/uninstall audio for the hideout weapon workshop. */
public final class WorkshopAttachmentSounds {
    static final FileToIdConverter TACZ_SOUND_LISTER = new FileToIdConverter("tacz_sounds", ".ogg");
    static final ResourceLocation EXTENDED_MAG_INSTALL = new ResourceLocation("tacz", "attachments/extended_mag_install");
    static final ResourceLocation EXTENDED_MAG_UNINSTALL = new ResourceLocation("tacz", "attachments/extended_mag_uninstall");
    static final ResourceLocation MUZZLE_GENERAL = new ResourceLocation("tacz", "attachments/muzzle_general");
    static final ResourceLocation LASER_GENERAL = new ResourceLocation("tacz", "attachments/laser_general");
    static final ResourceLocation ATTACHMENT_GENERAL_A = new ResourceLocation("tacz", "attachments/attachment_general_a");
    static final ResourceLocation ATTACHMENT_GENERAL_B = new ResourceLocation("tacz", "attachments/attachment_general_b");
    static final ResourceLocation ATTACHMENT_GENERAL_UNINSTALL = new ResourceLocation("tacz", "attachments/attachment_general_uninstall");
    static final List<ResourceLocation> SCOPE_GENERALS = List.of(
            new ResourceLocation("tacz", "attachments/scope_general_a"),
            new ResourceLocation("tacz", "attachments/scope_general_b"),
            new ResourceLocation("tacz", "attachments/scope_general_c"),
            new ResourceLocation("tacz", "attachments/scope_general_d"),
            new ResourceLocation("tacz", "attachments/scope_general_e")
    );
    private static final float VOLUME = 1.0F;
    private static final float PITCH = 1.0F;
    private static final int DEFAULT_SOUND_DISTANCE = 16;

    private WorkshopAttachmentSounds() {
    }

    public static void play(ItemStack attachmentStack, AttachmentType fallbackType, boolean install) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return;

        IAttachment api = attachmentStack == null || attachmentStack.isEmpty()
                ? null : IAttachment.getIAttachmentOrNull(attachmentStack);
        AttachmentType type = api != null ? api.getType(attachmentStack) : fallbackType;
        if (type == null || type == AttachmentType.NONE) type = fallbackType == null ? AttachmentType.NONE : fallbackType;
        ResourceLocation attachmentId = api != null ? api.getAttachmentId(attachmentStack) : null;
        String soundKey = install ? SoundManager.INSTALL_SOUND : SoundManager.UNINSTALL_SOUND;
        ResourceLocation declared = attachmentId == null ? null : TimelessAPI.getClientAttachmentIndex(attachmentId)
                .map(ClientAttachmentIndex::getSounds)
                .map(sounds -> sounds.get(soundKey))
                .orElse(null);

        var resources = mc.getResourceManager();
        ResourceLocation chosen = selectAvailable(candidates(type, attachmentId, declared, install),
                id -> resources != null && resources.getResource(soundFile(id)).isPresent());
        if (chosen != null) {
            GunSoundInstance played = SoundPlayManager.playClientSound(mc.player, chosen, VOLUME, PITCH, soundDistance());
            if (played != null) return;
        }
        if (install) ProjectYUiSounds.confirm();
        else ProjectYUiSounds.click();
    }

    static ResourceLocation soundFile(ResourceLocation soundId) {
        return TACZ_SOUND_LISTER.idToFile(soundId);
    }

    static List<ResourceLocation> candidates(AttachmentType type, ResourceLocation attachmentId,
                                             ResourceLocation declared, boolean install) {
        AttachmentType slot = type == null ? AttachmentType.NONE : type;
        var ordered = new LinkedHashSet<ResourceLocation>();
        if (!install) {
            addIfPresent(ordered, declared);
            if (slot == AttachmentType.EXTENDED_MAG) ordered.add(EXTENDED_MAG_UNINSTALL);
            ordered.add(ATTACHMENT_GENERAL_UNINSTALL);
            return List.copyOf(ordered);
        }

        switch (slot) {
            case EXTENDED_MAG -> {
                addIfPresent(ordered, declared);
                ordered.add(EXTENDED_MAG_INSTALL);
                ordered.add(ATTACHMENT_GENERAL_A);
                ordered.add(ATTACHMENT_GENERAL_B);
            }
            case SCOPE -> {
                addIfPresent(ordered, declared);
                int start = attachmentId == null ? 0 : Math.floorMod(attachmentId.toString().hashCode(), SCOPE_GENERALS.size());
                for (int i = 0; i < SCOPE_GENERALS.size(); i++) {
                    ordered.add(SCOPE_GENERALS.get((start + i) % SCOPE_GENERALS.size()));
                }
                ordered.add(ATTACHMENT_GENERAL_A);
                ordered.add(ATTACHMENT_GENERAL_B);
            }
            case MUZZLE -> {
                if (isSpecificSound(declared)) {
                    ordered.add(declared);
                    ordered.add(MUZZLE_GENERAL);
                } else {
                    ordered.add(MUZZLE_GENERAL);
                    addIfPresent(ordered, declared);
                }
                ordered.add(ATTACHMENT_GENERAL_A);
                ordered.add(ATTACHMENT_GENERAL_B);
            }
            case LASER -> {
                if (isSpecificSound(declared)) {
                    ordered.add(declared);
                    ordered.add(LASER_GENERAL);
                } else {
                    ordered.add(LASER_GENERAL);
                    addIfPresent(ordered, declared);
                }
                ordered.add(ATTACHMENT_GENERAL_B);
                ordered.add(ATTACHMENT_GENERAL_A);
            }
            case GRIP -> {
                addIfPresent(ordered, declared);
                ordered.add(ATTACHMENT_GENERAL_B);
                ordered.add(ATTACHMENT_GENERAL_A);
            }
            default -> {
                addIfPresent(ordered, declared);
                ordered.add(ATTACHMENT_GENERAL_A);
                ordered.add(ATTACHMENT_GENERAL_B);
            }
        }
        return List.copyOf(ordered);
    }

    static ResourceLocation selectAvailable(List<ResourceLocation> candidates, Predicate<ResourceLocation> exists) {
        if (candidates == null || exists == null) return null;
        for (ResourceLocation candidate : candidates) {
            if (candidate != null && exists.test(candidate)) return candidate;
        }
        return null;
    }

    private static boolean isSpecificSound(ResourceLocation sound) {
        return sound != null && !ATTACHMENT_GENERAL_A.equals(sound) && !ATTACHMENT_GENERAL_B.equals(sound);
    }

    private static void addIfPresent(LinkedHashSet<ResourceLocation> target, ResourceLocation sound) {
        if (sound != null) target.add(sound);
    }

    private static int soundDistance() {
        try {
            return GunConfig.DEFAULT_GUN_OTHER_SOUND_DISTANCE.get();
        } catch (RuntimeException ignored) {
            return DEFAULT_SOUND_DISTANCE;
        }
    }
}
