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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Hand-held, server-authoritative artefact detectors: only loose artefacts in this dimension. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ArtefactDetector {
    private static final Map<ServerPlayer, Long> LAST_BEEP = new WeakHashMap<>();
    private static final Map<ServerPlayer, Boolean> CONTACT = new WeakHashMap<>();
    private static final Map<ServerPlayer, Boolean> RADAR_HAD_TARGETS = new WeakHashMap<>();

    private ArtefactDetector() { }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || player.tickCount % ArtefactDetectorSignal.SCAN_TICKS != 0) {
            return;
        }
        if (!player.isAlive() || player.isSpectator() || !isQuickSlotActive(player)) {
            clearPlayer(player);
            return;
        }
        ItemStack main = player.getMainHandItem();
        if (main.is(ArtefactDetectorContent.OTKLIK.get())) {
            clearRadarTargets(player);
            tickOtklik(player);
        } else if (main.is(ArtefactDetectorContent.RADAR.get())) {
            tickRadar(player);
        } else {
            clearPlayer(player);
        }
    }

    private static void clearPlayer(ServerPlayer player) {
        LAST_BEEP.remove(player);
        syncContact(player, false);
        clearRadarTargets(player);
    }

    private static void clearRadarTargets(ServerPlayer player) {
        if (Boolean.TRUE.equals(RADAR_HAD_TARGETS.remove(player))) {
            ModNetworking.sendToPlayer(player, new RadarContactsPacket(List.of()));
        }
    }

    private static void tickOtklik(ServerPlayer player) {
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

    private record FoundArtefact(RadarContactsPacket.Target target, double distSq) { }

    private static void tickRadar(ServerPlayer player) {
        AABB search = new AABB(player.position(), player.position()).inflate(RadarSignal.RANGE);
        List<FoundArtefact> found = new ArrayList<>();
        double nearestSq = Double.POSITIVE_INFINITY;
        int nearestTier = 0;

        for (ItemEntity entity : player.serverLevel().getEntitiesOfClass(ItemEntity.class, search,
                item -> item.isAlive() && artefactTier(item.getItem()) >= 0)) {
            double distSq = player.distanceToSqr(entity);
            if (distSq > RadarSignal.RANGE * RadarSignal.RANGE) continue;
            byte tier = (byte) artefactTier(entity.getItem());
            found.add(new FoundArtefact(new RadarContactsPacket.Target(
                    (float) entity.getX(), (float) entity.getY(), (float) entity.getZ(), tier), distSq));
            if (distSq < nearestSq) {
                nearestSq = distSq;
                nearestTier = tier;
            }
        }

        if (found.isEmpty()) {
            clearRadarTargets(player);
        } else {
            found.sort(Comparator.comparingDouble(FoundArtefact::distSq));
            int limit = Math.min(RadarSignal.MAX_TARGETS, found.size());
            List<RadarContactsPacket.Target> payload = new ArrayList<>(limit);
            for (int i = 0; i < limit; i++) payload.add(found.get(i).target());
            RADAR_HAD_TARGETS.put(player, true);
            ModNetworking.sendToPlayer(player, new RadarContactsPacket(payload));
        }

        int interval = RadarSignal.intervalTicks(nearestSq);
        syncContact(player, interval > 0);
        if (interval == 0) {
            LAST_BEEP.remove(player);
            return;
        }
        long now = player.serverLevel().getGameTime();
        if (RadarSignal.shouldBeep(now, LAST_BEEP.get(player), interval)) {
            var sound = RadarSignal.isRareTier(nearestTier)
                    ? ArtefactDetectorContent.RADAR_PING_RARE.get()
                    : ArtefactDetectorContent.RADAR_PING.get();
            player.playNotifySound(sound, SoundSource.PLAYERS, 0.38F, 1.0F);
            LAST_BEEP.put(player, now);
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
            RADAR_HAD_TARGETS.remove(player);
        }
    }

    private static boolean isQuickSlotActive(ServerPlayer player) {
        ProjectYWeaponLoadout loadout = player.containerMenu instanceof ProjectYInventoryMenu menu
                ? menu.getWeaponLoadout() : ProjectYWeaponLoadout.loadFor(player);
        return loadout.getActiveSlot() >= ProjectYWeaponLoadout.WEAPON_SLOT_COUNT
                && loadout.isActiveWeaponAt(player.getInventory().selected);
    }

    private static boolean isArtefact(ItemStack stack) {
        return artefactTier(stack) >= 0;
    }

    private static int artefactTier(ItemStack stack) {
        for (ArtefactContent.Entry entry : ArtefactContent.entries()) {
            if (stack.is(entry.item().get())) {
                return entry.definition().rarity().ordinal();
            }
        }
        return -1;
    }
}
