package com.example.examplemod.compat.tacz;

import com.example.examplemod.client.GlassItemIcons;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.resource.pojo.data.gun.GunRecoilKeyFrame;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/** Pure data checks; no Minecraft client or server is started. */
public final class GunHoverStatsTest {
    public static void main(String[] args) {
        check("6.5", GunHoverStats.number(6.5F));
        check("36", GunHoverStats.number(36.0F));
        check("0.08", GunHoverStats.number(0.08F));
        check("2.2", GunHoverStats.number(2.2F));
        check("1.33", GunHoverStats.number(1.3333F));
        check("—", GunHoverStats.number(Float.NaN));
        check("1.87 / 2.2", GunHoverStats.reloadText(1.87F, 2.2F)); // M4A1
        check("2.63", GunHoverStats.reloadText(2.63F, 2.63F));       // RPG-7
        check("2.5", GunHoverStats.reloadText(0.0F, 2.5F));
        check("", GunHoverStats.reloadText(0.0F, 0.0F));
        if (GunHoverStats.peak(null) != 0.0F) {
            throw new AssertionError("Missing recoil frames must not produce a stat");
        }
        checkFloat(5.5F, GunHoverStats.peak(frames(0.55F, -0.125F, 5.5F)));
        checkFloat(1.75F, GunHoverStats.peak(frames(-1.75F, 0.25F)));
        checkFloat(0.0F, GunHoverStats.peak(new GunRecoilKeyFrame[0]));
        checkGunAppearanceKey();
        System.out.println("Gun hover stats & appearance key checks passed (no Minecraft started).");
    }

    private static void checkGunAppearanceKey() {
        Map<AttachmentType, ResourceLocation> first = new EnumMap<>(AttachmentType.class);
        first.put(AttachmentType.SCOPE, ResourceLocation.tryBuild("tacz", "scope_acog_ta31"));
        Map<AttachmentType, ResourceLocation> second = new EnumMap<>(first);
        second.put(AttachmentType.MUZZLE, ResourceLocation.tryBuild("tacz", "muzzle_silencer_phantom_s1"));
        String base = "tacz:modern_kinetic_gun";
        ResourceLocation gun = ResourceLocation.tryParse("tacz:m4a1");
        ResourceLocation display = ResourceLocation.tryParse("tacz:m4a1_display");
        ResourceLocation otherDisplay = ResourceLocation.tryParse("tacz:other_display");
        ResourceLocation empty = ResourceLocation.tryBuild("tacz", "empty");
        String baseKey = GlassItemIcons.gunAppearanceKey(base, gun, display, type -> first.getOrDefault(type, empty));
        check(baseKey, GlassItemIcons.gunAppearanceKey(base, gun, display, type -> first.getOrDefault(type, empty)));
        String attachedKey = GlassItemIcons.gunAppearanceKey(base, gun, display, type -> second.getOrDefault(type, empty));
        if (baseKey.equals(attachedKey)) {
            throw new AssertionError("Attachment change must invalidate gun bounds key");
        }
        String skinKey = GlassItemIcons.gunAppearanceKey(base, gun, otherDisplay, type -> first.getOrDefault(type, empty));
        if (baseKey.equals(skinKey)) {
            throw new AssertionError("Display skin change must invalidate gun bounds key");
        }
    }

    private static GunRecoilKeyFrame[] frames(float... values) {
        GunRecoilKeyFrame[] frames = new GunRecoilKeyFrame[values.length];
        for (int i = 0; i < values.length; i++) {
            frames[i] = new GunRecoilKeyFrame();
            frames[i].setTime(i);
            frames[i].setValue(new float[]{values[i], values[i]});
        }
        return frames;
    }

    private static void check(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + ", got " + actual);
        }
    }

    private static void checkFloat(float expected, float actual) {
        if (Math.abs(expected - actual) > 0.0001F) {
            throw new AssertionError("expected " + expected + ", got " + actual);
        }
    }
}
