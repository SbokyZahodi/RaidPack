package com.example.examplemod.hideout;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.extraction.HideoutDelivery;
import com.example.examplemod.hideout.compat.ZcraftHideoutCompat;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.ProjectYNotifications;
import com.example.examplemod.content.discovery.DiscoveryStashLoot;
import com.example.examplemod.decor.CrateCategory;
import com.example.examplemod.decor.DecorCrateStorage;
import com.example.examplemod.decor.RaidCrateLoot;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;
import java.util.List;
import java.util.UUID;

/**
 * One caught signal or one saved cache. Play time cannot accumulate a queue.
 * Radio noise announces readiness. Only a right click on the receiver accepts
 * the signal and freezes its cache; approaching the station cannot grant loot.
 */
public final class HideoutRadio {
    /** The receiver announces readiness only to its owner nearby: 16 blocks. */
    private static final int REACH_SQR = 16 * 16;
    private HideoutRadio() { }
    public static CompoundTag intel(ServerPlayer player) { return HideoutService.state(player).getCompound("RadioIntel"); }
    public static boolean pending(ServerPlayer player) { return !HideoutOrders.remaining(intel(player)).isEmpty(); }
    public static void restart(ServerPlayer player) {
        var state = HideoutService.state(player);
        state.putLong("RadioRemaining", HideoutRules.RADIO_MIN_COOLDOWN + player.getRandom().nextInt(HideoutRules.RADIO_COOLDOWN_RANGE + 1));
        state.putBoolean("RadioAnnounced", false);
        HideoutData.get(player.serverLevel()).setDirty();
    }
    public static void tick(ServerPlayer player) {
        var state = HideoutService.state(player);
        if (!state.getBoolean("radio") || !HideoutService.owns(player) || pending(player)) return;
        long remaining = state.getLong("RadioRemaining");
        if (remaining > 0) {
            state.putLong("RadioRemaining", HideoutRules.advanceRadio(remaining, 1, false));
            if (remaining == 1 || player.tickCount % 20 == 0) HideoutData.get(player.serverLevel()).setDirty();
        }
        var pos = HideoutLayout.site("radio").anchor();
        if (state.getLong("RadioRemaining") > 0 || state.getBoolean("RadioAnnounced")
                || AgropromRaid.isActive(player) || !HideoutService.applicable(player.serverLevel())
                || player.distanceToSqr(pos.getX() + .5, pos.getY(), pos.getZ() + .5) >= REACH_SQR) return;
        state.putBoolean("RadioAnnounced", true);
        HideoutData.get(player.serverLevel()).setDirty();
        player.serverLevel().playSound(null, pos, ExampleMod.RADIO_STATIC.get(), SoundSource.BLOCKS, 1F, 1F);
    }
    public static void receive(ServerPlayer player, BlockPos pos) {
        if (!HideoutService.access(player, "radio", pos) || !HideoutService.state(player).getBoolean("radio")) return;
        // The station's table is managed too, but accepting requires the receiver itself (or its proxy).
        if (HideoutLayout.equipment("radio").stream().noneMatch(part -> part.mount() == HideoutLayout.Mount.TABLE
                && (part.pos().equals(pos) || ZcraftHideoutCompat.proxyOf(player.serverLevel(), pos, part.pos())))) return;
        if (pending(player)) {
            syncMap(player);
            return;
        }
        var state = HideoutService.state(player);
        if (state.getLong("RadioRemaining") > 0) {
            return;
        }
        BlockPos location = HideoutDelivery.findRadioLocation(player.serverLevel());
        if (location == null) {
            return;
        }
        CompoundTag intel = new CompoundTag(); intel.putUUID("Id", UUID.randomUUID()); intel.putLong("Location", location.asLong());
        // The same medical crate contents and level-1 Agroprom stash rewards as a normal cache.
        ItemStackHandler loot = new ItemStackHandler(DecorCrateStorage.CRATE_SLOTS);
        RaidCrateLoot.fill(loot, player.getRandom(), CrateCategory.MEDICAL);
        DiscoveryStashLoot.addJackpot(loot, player.getRandom());
        ListTag items = new ListTag();
        for (int slot = 0; slot < loot.getSlots(); slot++) {
            if (!loot.getStackInSlot(slot).isEmpty()) items.add(loot.getStackInSlot(slot).save(new CompoundTag()));
        }
        intel.put("Items", items); state.put("RadioIntel", intel);
        state.putBoolean("RadioAnnounced", true); HideoutData.get(player.serverLevel()).setDirty();
        syncMap(player);
        ProjectYNotifications.event(player, com.example.examplemod.network.ShowNotificationPacket.Kind.MAP, "Координаты тайника получены");
    }
    /** Restore accepted intel independently of the temporary crate's raid lifecycle. */
    public static void syncMap(ServerPlayer player) {
        CompoundTag intel = intel(player);
        DeliveryMapPacket packet = pending(player) && intel.contains("Location")
                ? new DeliveryMapPacket(true, net.minecraft.world.level.Level.OVERWORLD.location().toString(),
                        BlockPos.of(intel.getLong("Location")), true)
                : DeliveryMapPacket.empty(true);
        ModNetworking.sendToPlayer(player, packet);
    }
    public static void saveRemaining(ServerPlayer player, List<ItemStack> stacks) {
        CompoundTag intel = intel(player); ListTag items = new ListTag();
        stacks.stream().filter(s -> !s.isEmpty()).forEach(s -> items.add(s.save(new CompoundTag())));
        intel.put("Items", items); HideoutData.get(player.serverLevel()).setDirty();
        if (items.isEmpty()) { HideoutService.state(player).remove("RadioIntel"); restart(player); }
    }
}
