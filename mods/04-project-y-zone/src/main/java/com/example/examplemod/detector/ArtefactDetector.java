package com.example.examplemod.detector;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.ArtefactContent;
import com.example.examplemod.content.ArtefactDetectorContent;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.network.ModNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.Map;
import java.util.WeakHashMap;

/** Hand-held, server-authoritative Pisklya: only loose artefacts in this dimension. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ArtefactDetector {
    private static final Map<ServerPlayer, Long> LAST_BEEP = new WeakHashMap<>();
    private static final Map<ServerPlayer, Boolean> CONTACT = new WeakHashMap<>();

    private ArtefactDetector() { }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || player.tickCount % ArtefactDetectorSignal.SCAN_TICKS != 0) {
            return;
        }
        if (!player.isAlive() || player.isSpectator() || !isDetectorDrawn(player)) {
            LAST_BEEP.remove(player);
            syncContact(player, false);
            return;
        }

        double nearestSquared = Double.POSITIVE_INFINITY;
        AABB search = new AABB(player.position(), player.position()).inflate(ArtefactDetectorSignal.RANGE);
        for (ItemEntity entity : player.serverLevel().getEntitiesOfClass(ItemEntity.class, search,
                item -> item.isAlive() && isArtefact(item.getItem()))) {
            nearestSquared = Math.min(nearestSquared, player.distanceToSqr(entity));
        }
        int interval = ArtefactDetectorSignal.intervalTicks(nearestSquared);
        syncContact(player, interval > 0);
        if (interval == 0) {
            LAST_BEEP.remove(player);
            return;
        }
        long now = player.serverLevel().getGameTime();
        if (ArtefactDetectorSignal.shouldBeep(now, LAST_BEEP.get(player), interval)) {
            // ServerPlayer sends this cue only to the device owner via vanilla S2C sound.
            player.playNotifySound(SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.35F, 1.6F);
            LAST_BEEP.put(player, now);
            // One lamp blink per beep, for the holder and every observer.
            ModNetworking.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                    new DetectorFlashPacket(player.getId()));
        }
    }

    private static void syncContact(ServerPlayer player, boolean contact) {
        if (CONTACT.containsKey(player) == contact) return;
        if (contact) CONTACT.put(player, true);
        else CONTACT.remove(player);
        ModNetworking.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new DetectorContactPacket(player.getId(), contact));
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer observer
                && event.getTarget() instanceof ServerPlayer owner && CONTACT.containsKey(owner)) {
            ModNetworking.sendToPlayer(observer, new DetectorContactPacket(owner.getId(), true));
        }
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        // The client has a new world and discards old contacts. Force a fresh scan/sync.
        if (event.getEntity() instanceof ServerPlayer player) {
            CONTACT.remove(player);
            LAST_BEEP.remove(player);
        }
    }

    private static boolean isDetectorDrawn(ServerPlayer player) {
        if (!player.getMainHandItem().is(ArtefactDetectorContent.OTKLIK.get())) {
            return false;
        }
        ProjectYWeaponLoadout loadout = player.containerMenu instanceof ProjectYInventoryMenu menu
                ? menu.getWeaponLoadout() : ProjectYWeaponLoadout.loadFor(player);
        return loadout.getActiveSlot() >= ProjectYWeaponLoadout.QUICK_SLOT_START
                && loadout.isActiveWeaponAt(player.getInventory().selected);
    }

    private static boolean isArtefact(ItemStack stack) {
        for (ArtefactContent.Entry entry : ArtefactContent.entries()) {
            if (stack.is(entry.item().get())) {
                return true;
            }
        }
        return false;
    }
}
