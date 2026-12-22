package com.raidpack.compat.tacz;

import com.raidpack.client.AmmoLabels;
import com.raidpack.client.GlassHoverCard;
import com.raidpack.client.GlassTheme;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.pojo.data.attachment.AttachmentData;
import com.tacz.guns.resource.pojo.data.gun.BulletData;
import com.tacz.guns.resource.pojo.data.gun.ExtraDamage;
import com.tacz.guns.resource.pojo.data.gun.FeedType;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.resource.pojo.data.gun.GunRecoil;
import com.tacz.guns.resource.pojo.data.gun.GunRecoilKeyFrame;
import com.tacz.guns.resource.pojo.data.gun.GunReloadData;
import com.tacz.guns.resource.pojo.data.gun.GunReloadTime;
import com.tacz.guns.resource.pojo.data.gun.InaccuracyType;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Weapon specification rows for {@link GlassHoverCard}.
 *
 * <p>Values come from the active pack's gun data, so a card compares guns by
 * the numbers the game actually fires with. Attachment modifiers are not
 * applied here: the rows describe the base gun, while every installed part
 * keeps its own effect rows.</p>
 */
public final class GunHoverStats {
    private GunHoverStats() {
    }

    /** Pack-defined weapon class for the card label: Винтовка, Пистолет, Дробовик. */
    public static String categoryOf(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null || gun.getGunId(stack) == null) {
            return "";
        }
        return TimelessAPI.getCommonGunIndex(gun.getGunId(stack))
                .map(CommonGunIndex::getType)
                .filter(type -> type != null && !type.isBlank())
                .map(type -> "tacz.type." + type + ".name")
                .filter(I18n::exists)
                .map(key -> Component.translatable(key).getString())
                .orElse("");
    }

    public static void addRows(ItemStack stack, List<GlassHoverCard.Row> rows) {        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null || gun.getGunId(stack) == null) {
            return;
        }
        TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).ifPresent(index -> {
            GunData data = index.getGunData();
            if (data == null) {
                return;
            }
            ResourceLocation ammoId = data.getAmmoId();
            String caliber = ammoId == null ? "" : AmmoLabels.of(ammoId);
            if (!caliber.isBlank()) {
                rows.add(GlassHoverCard.row("ui.raidpack.hover.caliber",
                        caliber, GlassTheme.MUTED));
            }
            addDamage(index.getType(), ammoId, index.getBulletData(), rows);
            addHandling(index.getType(), data, gun, stack, rows);
        });
    }

    private static void addDamage(String gunType, ResourceLocation ammoId, BulletData bullet,
                                  List<GlassHoverCard.Row> rows) {
        if (bullet == null) {
            return;
        }
        int pellets = bullet.getBulletAmount();
        String damage = number(bullet.getDamageAmount());
        rows.add(GlassHoverCard.row("ui.raidpack.hover.damage",
                pellets > 1 ? damage + " × " + pellets : damage, GlassTheme.TEXT));
        ExtraDamage extra = bullet.getExtraDamage();
        if (extra != null && extra.getHeadShotMultiplier() > 0) {
            rows.add(GlassHoverCard.row("ui.raidpack.hover.head_damage",
                    "×" + number(extra.getHeadShotMultiplier()), GlassTheme.TEXT));
        }
        float penetration = TaczWeaponBalance.armorPenetration(ammoId);
        if (penetration > 0.0F) {
            rows.add(GlassHoverCard.row("ui.raidpack.hover.armor_penetration",
                    Math.round(penetration * 100.0F) + "%", GlassTheme.TEXT));
        }
        if (TaczWeaponBalance.isShotgunWeapon(gunType, ammoId)) {
            rows.add(GlassHoverCard.row("ui.raidpack.hover.mutant_damage",
                    "×" + number(TaczWeaponBalance.SHOTGUN_MUTANT_DAMAGE_MULTIPLIER), GlassTheme.TEXT));
        }
    }

    private static void addHandling(String gunType, GunData data, IGun gun, ItemStack stack,
                                    List<GlassHoverCard.Row> rows) {
        int rpm = data.getRoundsPerMinute();
        if (rpm > 0) {
            rows.add(GlassHoverCard.row("ui.raidpack.hover.fire_rate",
                    Component.translatable("ui.raidpack.hover.per_minute", rpm).getString(),
                    GlassTheme.TEXT));
        }
        String modes = fireModes(UniqueWeapons.fireModes(data.getFireModeSet(), stack));
        if (!modes.isBlank()) {
            rows.add(GlassHoverCard.row("ui.raidpack.hover.fire_modes", modes, GlassTheme.TEXT));
        }
        int capacity = capacity(data, gun, stack);
        if (capacity > 0) {
            rows.add(GlassHoverCard.row("ui.raidpack.hover.magazine",
                    Integer.toString(capacity), GlassTheme.TEXT));
        }
        String reload = reloadSeconds(gunType, data);
        if (!reload.isBlank()) {
            rows.add(GlassHoverCard.row("ui.raidpack.hover.reload",
                    Component.translatable("ui.raidpack.hover.seconds", reload).getString(),
                    GlassTheme.TEXT));
        }
        float stand = data.getInaccuracy(InaccuracyType.STAND);
        if (stand > 0) {
            rows.add(GlassHoverCard.row("ui.raidpack.hover.spread",
                    number(stand) + "°", GlassTheme.TEXT));
        }
        float aim = data.getInaccuracy(InaccuracyType.AIM);
        if (aim > 0) {
            rows.add(GlassHoverCard.row("ui.raidpack.hover.spread_aim",
                    number(aim) + "°", GlassTheme.TEXT));
        }
        addRecoil(data.getRecoil(), rows);
    }

    private static void addRecoil(GunRecoil recoil, List<GlassHoverCard.Row> rows) {
        if (recoil == null) {
            return;
        }
        float vertical = peak(recoil.getPitch());
        float horizontal = peak(recoil.getYaw());
        if (vertical <= 0 && horizontal <= 0) {
            return;
        }
        String value = vertical > 0 && horizontal > 0
                ? number(vertical) + "° / " + number(horizontal) + "°"
                : number(Math.max(vertical, horizontal)) + "°";
        rows.add(GlassHoverCard.row("ui.raidpack.hover.recoil", value, GlassTheme.TEXT));
    }

    private static String fireModes(List<FireMode> modes) {
        if (modes == null || modes.isEmpty()) {
            return "";
        }
        List<String> names = new ArrayList<>();
        for (FireMode mode : modes) {
            if (mode == null || mode == FireMode.UNKNOWN) {
                continue;
            }
            names.add(Component.translatable("ui.raidpack.hover.fire_mode."
                    + mode.name().toLowerCase(Locale.ROOT)).getString());
        }
        return String.join(" / ", names);
    }

    /** Extended magazines raise the capacity, so the card shows the installed one. */
    private static int capacity(GunData data, IGun gun, ItemStack stack) {
        int base = data.getAmmoAmount();
        if (base <= 0) {
            return 0;
        }
        int level = extendedMagLevel(data, gun, stack);
        int[] extended = data.getExtendedMagAmmoAmount();
        if (level > 0 && extended != null && level <= extended.length) {
            return extended[level - 1];
        }
        return base;
    }

    /** Mirrors TaCZ's own lookup so the card matches the magazine the gun loads. */
    private static int extendedMagLevel(GunData data, IGun gun, ItemStack stack) {
        ResourceLocation id = gun.getAttachmentId(stack, AttachmentType.EXTENDED_MAG);
        if (id == null || DefaultAssets.isEmptyAttachmentId(id)) {
            return 0;
        }
        AttachmentData exclusive = data.getExclusiveAttachments() == null
                ? null : data.getExclusiveAttachments().get(id);
        if (exclusive != null) {
            return Math.min(3, Math.max(0, exclusive.getExtendedMagLevel()));
        }
        return TimelessAPI.getCommonAttachmentIndex(id)
                .map(index -> index.getData())
                .map(attachment -> attachment == null ? 0 : attachment.getExtendedMagLevel())
                .orElse(0);
    }

    private static String reloadSeconds(String gunType, GunData data) {
        GunReloadData reload = data.getReloadData();
        if (reload == null || reload.getType() != FeedType.MAGAZINE) {
            return "";
        }
        // Shotgun reloads run one shell at a time through pack scripts, so the
        // raw cooldown is a single step rather than the whole reload.
        if ("shotgun".equals(gunType)) {
            return "";
        }
        GunReloadTime cooldown = reload.getCooldown();
        if (cooldown == null) {
            return "";
        }
        return reloadText(cooldown.getTacticalTime(), cooldown.getEmptyTime());
    }

    /** Tactical and empty reloads differ on most guns; equal times collapse to one value. */
    static String reloadText(float tactical, float empty) {
        if (tactical <= 0 && empty <= 0) {
            return "";
        }
        if (tactical > 0 && empty > 0 && Math.abs(empty - tactical) >= 0.05F) {
            return number(tactical) + " / " + number(empty);
        }
        return number(Math.max(tactical, empty));
    }

    static float peak(GunRecoilKeyFrame[] frames) {
        if (frames == null) {
            return 0;
        }
        float peak = 0;
        for (GunRecoilKeyFrame frame : frames) {
            float[] values = frame == null ? null : frame.getValue();
            if (values == null) {
                continue;
            }
            for (float value : values) {
                if (Float.isFinite(value)) {
                    peak = Math.max(peak, Math.abs(value));
                }
            }
        }
        return peak;
    }

    /** Up to two decimals without trailing zeros: 36, 6.5, 0.08. */
    static String number(float value) {
        if (!Float.isFinite(value)) {
            return "—";
        }
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
    }
}
