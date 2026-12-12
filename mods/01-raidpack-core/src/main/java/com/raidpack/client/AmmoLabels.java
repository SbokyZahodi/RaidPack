package com.raidpack.client;

import com.tacz.guns.api.TimelessAPI;
import net.minecraft.client.resources.language.I18n;
import com.tacz.guns.api.item.IAmmo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Compact caliber designations shared by inventory and trader cards. */
public final class AmmoLabels {
    private static String tr(String key, Object... args) { return I18n.get(key, args); }
    private AmmoLabels() { }

    public static String of(ItemStack stack) {
        IAmmo ammo = IAmmo.getIAmmoOrNull(stack);
        return ammo == null ? "" : of(ammo.getAmmoId(stack));
    }

    public static String of(ResourceLocation id) {
        return switch (id.toString()) {
            case "tacz:9mm" -> "9×19";
            case "tacz:45acp" -> ".45 ACP";
            case "tacz:22wmr" -> ".22 WMR";
            case "tacz:12g" -> "12×70";
            case "tacz:50ae" -> ".50 AE";
            case "tacz:357mag" -> ".357 MAG";
            case "tacz:556x45" -> "5.56×45";
            case "tacz:762x39" -> "7.62×39";
            case "tacz:57x28" -> "5.7×28";
            case "tacz:58x42" -> "5.8×42";
            case "tacz:308" -> ".308 WIN";
            case "tacz:792x57" -> tr("g1.ammo.mauser_792");
            case "tacz:30_06" -> ".30-06";
            case "tacz:45_70" -> ".45-70";
            case "tacz:500mag" -> ".500 MAG";
            case "tacz:338" -> ".338 LM";
            case "tacz:50bmg" -> ".50 BMG";
            default -> TimelessAPI.getClientAmmoIndex(id)
                    .map(index -> Component.translatable(index.getName()).getString()
                            .replaceAll("§[0-9A-FK-ORa-fk-or]", ""))
                    .filter(name -> !name.isBlank())
                    .orElse(id.getPath());
        };
    }
}
