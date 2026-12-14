package com.raidpack.hideout.client.compat;

import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.model.BedrockGunModel;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Set;

/** Verifies attachment install/uninstall sound mapping, fallbacks and bundled TaCZ samples. */
public final class WorkshopAttachmentSoundsTest {
    private WorkshopAttachmentSoundsTest() {
    }

    public static void verify() {
        verifySlotMappings();
        verifyThirdPartyOverridesAndFallbacks();
        verifyBundledSamplesExist();
    }

    private static void verifySlotMappings() {
        var magInstall = WorkshopAttachmentSounds.candidates(
                AttachmentType.EXTENDED_MAG, id("tacz", "extended_mag_1"), null, true);
        require(WorkshopAttachmentSounds.EXTENDED_MAG_INSTALL.equals(magInstall.get(0)),
                "extended magazine install should prefer extended_mag_install");

        var magUninstall = WorkshopAttachmentSounds.candidates(
                AttachmentType.EXTENDED_MAG, id("tacz", "extended_mag_1"), null, false);
        require(WorkshopAttachmentSounds.EXTENDED_MAG_UNINSTALL.equals(magUninstall.get(0)),
                "extended magazine detach should prefer extended_mag_uninstall");
        require(magUninstall.contains(WorkshopAttachmentSounds.ATTACHMENT_GENERAL_UNINSTALL),
                "extended magazine detach should fall back to general uninstall");

        var scopeDeclared = id("tacz", "attachments/scope_general_d");
        var scopeInstall = WorkshopAttachmentSounds.candidates(
                AttachmentType.SCOPE, id("tacz", "scope_elcan_4x"), scopeDeclared, true);
        require(scopeDeclared.equals(scopeInstall.get(0)),
                "scope install should keep its declared TaCZ scope variant");

        var scopeFallback = WorkshopAttachmentSounds.candidates(
                AttachmentType.SCOPE, id("custom", "optic_unknown"), null, true);
        require(WorkshopAttachmentSounds.SCOPE_GENERALS.contains(scopeFallback.get(0)),
                "undeclared scope should fall back to scope_general_a..e");
        require(scopeFallback.containsAll(WorkshopAttachmentSounds.SCOPE_GENERALS),
                "scope fallback chain should include all five scope_general variants");

        var muzzleSilencer = WorkshopAttachmentSounds.candidates(
                AttachmentType.MUZZLE, id("tacz", "muzzle_silencer_phantom_s1"),
                WorkshopAttachmentSounds.MUZZLE_GENERAL, true);
        require(WorkshopAttachmentSounds.MUZZLE_GENERAL.equals(muzzleSilencer.get(0)),
                "silencer install should use muzzle_general");

        var muzzleBrake = WorkshopAttachmentSounds.candidates(
                AttachmentType.MUZZLE, id("tacz", "muzzle_brake_cthulhu"),
                WorkshopAttachmentSounds.ATTACHMENT_GENERAL_A, true);
        require(WorkshopAttachmentSounds.MUZZLE_GENERAL.equals(muzzleBrake.get(0)),
                "muzzle brake should prefer muzzle_general over generic attachment_general_a");

        var bayonet = id("tacz", "attachments/bayonet_install");
        var muzzleBayonet = WorkshopAttachmentSounds.candidates(
                AttachmentType.MUZZLE, id("tacz", "bayonet_m9"), bayonet, true);
        require(bayonet.equals(muzzleBayonet.get(0)),
                "specific muzzle sounds like bayonet_install must be preserved");

        var laser = WorkshopAttachmentSounds.candidates(
                AttachmentType.LASER, id("tacz", "laser_peq15"),
                WorkshopAttachmentSounds.ATTACHMENT_GENERAL_B, true);
        require(WorkshopAttachmentSounds.LASER_GENERAL.equals(laser.get(0)),
                "laser should prefer laser_general over copy-pasted attachment_general_b");
        require(laser.contains(WorkshopAttachmentSounds.ATTACHMENT_GENERAL_B),
                "laser fallback chain should keep attachment_general_b");

        var grip = WorkshopAttachmentSounds.candidates(
                AttachmentType.GRIP, id("tacz", "grip_cobra"), null, true);
        require(WorkshopAttachmentSounds.ATTACHMENT_GENERAL_B.equals(grip.get(0)),
                "grip fallback should use attachment_general_b");

        var stock = WorkshopAttachmentSounds.candidates(
                AttachmentType.STOCK, id("tacz", "stock_moe"), null, true);
        require(WorkshopAttachmentSounds.ATTACHMENT_GENERAL_A.equals(stock.get(0)),
                "stock fallback should use attachment_general_a");

        var gripUninstall = WorkshopAttachmentSounds.candidates(
                AttachmentType.GRIP, id("tacz", "grip_cobra"), null, false);
        require(WorkshopAttachmentSounds.ATTACHMENT_GENERAL_UNINSTALL.equals(gripUninstall.get(0)),
                "non-magazine detach fallback should use attachment_general_uninstall");
    }

    private static void verifyThirdPartyOverridesAndFallbacks() {
        var customLaser = id("pack", "attachments/peq_click");
        var laserCandidates = WorkshopAttachmentSounds.candidates(
                AttachmentType.LASER, id("pack", "peq"), customLaser, true);
        require(customLaser.equals(laserCandidates.get(0)),
                "third-party custom laser sound must win over laser_general");
        require(WorkshopAttachmentSounds.LASER_GENERAL.equals(laserCandidates.get(1)),
                "missing third-party laser sound must fall back to laser_general");

        var available = Set.of(WorkshopAttachmentSounds.LASER_GENERAL);
        var selected = WorkshopAttachmentSounds.selectAvailable(laserCandidates, available::contains);
        require(WorkshopAttachmentSounds.LASER_GENERAL.equals(selected),
                "missing custom sound must resolve to the first existing fallback");

        var noneAvailable = WorkshopAttachmentSounds.selectAvailable(laserCandidates, id -> false);
        require(noneAvailable == null,
                "absent pack sounds must return null so UI fallback runs without errors");
    }

    private static void verifyBundledSamplesExist() {
        List<ResourceLocation> defaults = List.of(
                WorkshopAttachmentSounds.EXTENDED_MAG_INSTALL,
                WorkshopAttachmentSounds.EXTENDED_MAG_UNINSTALL,
                WorkshopAttachmentSounds.MUZZLE_GENERAL,
                WorkshopAttachmentSounds.LASER_GENERAL,
                WorkshopAttachmentSounds.ATTACHMENT_GENERAL_A,
                WorkshopAttachmentSounds.ATTACHMENT_GENERAL_B,
                WorkshopAttachmentSounds.ATTACHMENT_GENERAL_UNINSTALL,
                WorkshopAttachmentSounds.SCOPE_GENERALS.get(0),
                WorkshopAttachmentSounds.SCOPE_GENERALS.get(1),
                WorkshopAttachmentSounds.SCOPE_GENERALS.get(2),
                WorkshopAttachmentSounds.SCOPE_GENERALS.get(3),
                WorkshopAttachmentSounds.SCOPE_GENERALS.get(4)
        );
        for (ResourceLocation sound : defaults) {
            ResourceLocation file = WorkshopAttachmentSounds.soundFile(sound);
            String resource = "/assets/tacz/custom/tacz_default_gun/assets/" + file.getNamespace() + "/" + file.getPath();
            require(BedrockGunModel.class.getResource(resource) != null,
                    "Missing bundled TaCZ attachment sound " + resource);
        }
    }

    private static ResourceLocation id(String namespace, String path) {
        return new ResourceLocation(namespace, path);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
