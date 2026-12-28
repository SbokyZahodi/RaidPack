package com.raidpack.compat.tacz;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.resource.pojo.data.attachment.AttachmentData;
import net.minecraft.resources.ResourceLocation;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Checks loot and workshop eligibility without starting Minecraft.
 */
public final class TaczAttachmentPoolTest {
    private TaczAttachmentPoolTest() {
    }

    public static void main(String[] args) {
        // The curated fallback is a valid, duplicate-free id list.
        List<ResourceLocation> fallback = TaczAttachmentPool.fallback();
        check(!fallback.isEmpty(), "fallback is not empty");
        check(new HashSet<>(fallback).size() == fallback.size(), "fallback has no duplicates");
        for (ResourceLocation id : fallback) {
            check(id.getNamespace().equals("tacz"), "fallback id namespace: " + id);
        }
        // The pool used before the TaCZ index is loaded is the fallback.
        check(TaczAttachmentPool.ids().size() >= fallback.size(), "pool is not smaller than the fallback");

        // The shared list keeps regular parts, including ordinary extended magazines.
        List<ResourceLocation> raw = new ArrayList<>();
        raw.add(new ResourceLocation("tacz:sight_t1"));
        raw.add(new ResourceLocation("tacz:scope_acog_ta31"));
        raw.add(new ResourceLocation("tacz:laser_peq15"));
        raw.add(new ResourceLocation("tacz:grip_cqr"));
        raw.add(new ResourceLocation("tacz:extended_mag_3"));
        raw.add(new ResourceLocation("tacz:shotgun_extended_mag_2"));
        raw.add(new ResourceLocation("tacz:scope_aug_default"));
        raw.add(new ResourceLocation("tacz:sight_p90"));
        raw.add(new ResourceLocation("tacz:laser_peq6"));
        for (String conversion : List.of("fmj", "hp", "i", "he", "slug")) {
            raw.add(new ResourceLocation("tacz:ammo_mod_" + conversion));
        }
        raw.add(null);
        List<ResourceLocation> prepared = TaczAttachmentPool.prepare(raw);
        Set<String> preparedIds = new HashSet<>();
        for (ResourceLocation id : prepared) {
            preparedIds.add(id.toString());
        }
        check(preparedIds.equals(Set.of("tacz:sight_t1", "tacz:scope_acog_ta31",
                "tacz:laser_peq15", "tacz:grip_cqr",
                "tacz:extended_mag_3", "tacz:shotgun_extended_mag_2")),
                "pool excludes ammo conversions, unusable/built-in parts and null ids");
        for (int i = 1; i < prepared.size(); i++) {
            check(prepared.get(i - 1).compareTo(prepared.get(i)) <= 0, "pool is sorted");
        }

        AttachmentData packMagazine = new AttachmentData();
        packMagazine.addModifier("ads", null);
        check(!TaczAttachmentPool.hasAmmoModifiers(AttachmentType.EXTENDED_MAG, packMagazine),
                "ordinary magazine handling changes are allowed");
        for (String effect : List.of("damage", "armor_ignore", "pierce", "head_shot", "ammo_speed",
                "ignite", "explosion")) {
            AttachmentData conversion = new AttachmentData();
            conversion.addModifier(effect, null);
            check(TaczAttachmentPool.hasAmmoModifiers(AttachmentType.EXTENDED_MAG, conversion),
                    "magazine with ammo modifier is excluded: " + effect);
            check(!TaczAttachmentPool.hasAmmoModifiers(AttachmentType.MUZZLE, conversion),
                    "ammo modifier on another slot does not exclude the attachment: " + effect);
        }

        // A pack without attachments falls back instead of failing the roll.
        check(TaczAttachmentPool.prepare(List.of()).isEmpty(), "empty index stays empty");
        check(!TaczAttachmentPool.ids().isEmpty(), "pool always offers ids");

        // Ids are unique, so no attachment is rolled twice as often.
        Set<ResourceLocation> unique = new HashSet<>(TaczAttachmentPool.ids());
        check(unique.size() == TaczAttachmentPool.ids().size(), "pool has no duplicates");

        verifyLaserPeq15SlotIconOverride();

        System.out.println("TaczAttachmentPool OK: " + TaczAttachmentPool.ids().size()
                + " attachments available, fallback " + fallback.size());
    }

    /**
     * TaCZ 1.1.8 leaves hidden {@code laser_peq15} pointing at {@code grip_td}'s slot icon;
     * verify our client resource override supplies a dedicated PEQ-15 slot texture.
     */
    private static void verifyLaserPeq15SlotIconOverride() {
        String displayPath = "/assets/tacz/display/attachments/laser_peq15_display.json";
        JsonObject display;
        try (InputStream stream = TaczAttachmentPool.class.getResourceAsStream(displayPath)) {
            check(stream != null, "missing override display file: " + displayPath);
            display = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (Exception e) {
            throw new AssertionError("failed to read " + displayPath, e);
        }
        String slot = display.has("slot") ? display.get("slot").getAsString() : "";
        check("tacz:attachment/slot/laser_peq15_slot".equals(slot),
                "laser_peq15 display slot must use laser_peq15_slot instead of grip placeholder, got: " + slot);
        check("tacz:attachment/laser_peq15_geo".equals(display.get("model").getAsString()),
                "laser_peq15 display model mismatch");
        check("tacz:attachment/uv/laser_peq15".equals(display.get("texture").getAsString()),
                "laser_peq15 display texture mismatch");
        check(display.has("laser") && display.getAsJsonObject("laser").has("default_color"),
                "laser_peq15 display must preserve laser config");

        String iconPath = "/assets/tacz/textures/attachment/slot/laser_peq15_slot.png";
        try (InputStream stream = TaczAttachmentPool.class.getResourceAsStream(iconPath)) {
            check(stream != null, "missing PEQ-15 slot icon: " + iconPath);
            BufferedImage img = ImageIO.read(stream);
            check(img != null && img.getWidth() == 256 && img.getHeight() == 256,
                    "PEQ-15 slot icon must be a valid 256x256 PNG");
            boolean hasOpaque = false;
            boolean hasTransparent = false;
            for (int y = 0; y < img.getHeight() && !(hasOpaque && hasTransparent); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int alpha = (img.getRGB(x, y) >>> 24) & 0xFF;
                    if (alpha == 0) hasTransparent = true;
                    if (alpha > 200) hasOpaque = true;
                }
            }
            check(hasOpaque && hasTransparent, "PEQ-15 slot icon must be a transparent RGBA sprite");
        } catch (Exception e) {
            throw new AssertionError("failed to read " + iconPath, e);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
