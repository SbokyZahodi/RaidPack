package com.example.examplemod.ai.compat.tacznpcs;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.compat.tacz.GunfireAcoustics;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.OfflineGunfirePacket;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.item.IGun;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

/** Carries real NPC shots to listeners without requiring the shooter to be tracked client-side. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class NpcGunfireSoundEvents {
    private static final double HEARING_DISTANCE_SQR = (double) GunfireAcoustics.HEARING_DISTANCE
            * GunfireAcoustics.HEARING_DISTANCE;

    private NpcGunfireSoundEvents() {}

    @SubscribeEvent
    public static void onGunFire(GunFireEvent event) {
        if (event.getLogicalSide() != LogicalSide.SERVER
                || !(event.getShooter() instanceof AutoGunOperator npc) || !npc.isAlive()
                || !(npc.level() instanceof ServerLevel level)) return;
        var weapon = event.getGunItemStack();
        if (weapon == null || weapon.isEmpty()) return;
        IGun gun = IGun.getIGunOrNull(weapon);
        if (gun == null) return;
        var packet = new OfflineGunfirePacket(level.dimension().location().toString(),
                gun.getGunId(weapon).toString(), npc.getX(), npc.getY() + 1, npc.getZ(), level.random.nextLong());
        for (var player : level.players()) {
            double distance = player.distanceToSqr(npc);
            if (distance < HEARING_DISTANCE_SQR)
                ModNetworking.sendToPlayer(player, packet);
        }
    }
}
