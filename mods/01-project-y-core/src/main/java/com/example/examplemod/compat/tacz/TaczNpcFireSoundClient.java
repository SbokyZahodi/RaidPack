package com.example.examplemod.compat.tacz;

import com.example.examplemod.ExampleMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.sound.SoundManager;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

/**
 * Makes raid NPC gunfire audible. TaCZ plays a quiet {@code shoot_3p} sample
 * for other entities; on AutoGunOperator that often reads as silence next to
 * the player's own first-person shot. Replaying the punchier {@code shoot}
 * sample at the NPC's world position restores the threat of incoming fire.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class TaczNpcFireSoundClient {
    private static final double MAX_DISTANCE_SQR = 96.0D * 96.0D;

    private TaczNpcFireSoundClient() {
    }

    @SubscribeEvent
    public static void onGunFire(GunFireEvent event) {
        if (event.getLogicalSide() != LogicalSide.CLIENT) {
            return;
        }
        LivingEntity shooter = event.getShooter();
        if (!(shooter instanceof AutoGunOperator) || !shooter.isAlive()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        if (minecraft.player.distanceToSqr(shooter) > MAX_DISTANCE_SQR) {
            return;
        }
        ItemStack stack = event.getGunItemStack();
        if (stack == null || stack.isEmpty()) {
            return;
        }
        try {
            IGun gun = IGun.getIGunOrNull(stack);
            if (gun == null) {
                return;
            }
            TimelessAPI.getGunDisplay(stack).ifPresent(display -> {
                if (display.getSounds(SoundManager.SHOOT_SOUND) == null
                        && display.getSounds(SoundManager.SHOOT_3P_SOUND) == null) {
                    return;
                }
                TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).ifPresent(index ->
                        SoundPlayManager.playShootSound(shooter, display, index.getGunData()));
            });
        } catch (LinkageError | RuntimeException ignored) {
            // TaCZ API drift must never break the client tick.
        }
    }
}
