package com.example.examplemod.compat.tacz;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.client.watch.WatchClient;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.event.common.GunReloadEvent;
import com.tacz.guns.api.event.common.GunMeleeEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.tacz.guns.client.input.AimKey;
import com.tacz.guns.client.input.ShootKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** TaCZ input checks stay at the integration boundary, including separately rebound gun buttons. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class WatchGunCompat {
    private WatchGunCompat() { }

    public static boolean busy(LocalPlayer player) {
        if (!(player.getInventory().getSelected().getItem() instanceof IGun)) return false;
        var operator = IClientPlayerGunOperator.fromLocalPlayer(player);
        var synced = IGunOperator.fromLivingEntity(player);
        return ShootKey.SHOOT_KEY.isDown() || AimKey.AIM_KEY.isDown() || operator.isAim()
                || operator.getDataHolder().clientStateLock || synced.getSynIsBolting()
                || synced.getSynReloadState().getCountDown() > 0;
    }

    /** True when the main hand holds a TaCZ gun: its model draws both hands, so the scene lowers it whole. */
    public static boolean holdsFirstPersonGun(LocalPlayer player) {
        return IGun.getIGunOrNull(player.getMainHandItem()) != null;
    }

    @SubscribeEvent public static void reload(GunReloadEvent event) {
        if (event.getEntity() == Minecraft.getInstance().player) WatchClient.interrupt();
    }
    @SubscribeEvent public static void shoot(GunShootEvent event) {
        if (event.getShooter() == Minecraft.getInstance().player) WatchClient.interrupt();
    }
    @SubscribeEvent public static void melee(GunMeleeEvent event) {
        if (event.getShooter() == Minecraft.getInstance().player) WatchClient.interrupt();
    }
}
