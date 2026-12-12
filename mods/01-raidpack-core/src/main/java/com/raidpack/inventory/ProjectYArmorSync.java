package com.raidpack.inventory;

import com.raidpack.ExampleMod;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.SyncArmorPacket;
import com.raidpack.network.SyncRemoteArmorPacket;
import net.minecraftforge.network.PacketDistributor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEquipmentChangeEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Keeps vanilla armor compartments empty. Damage protection is NOT a
 * vanilla armor parameter: the per-suit split lives in
 * {@code ArmorProtectionEvents}, and the classic armor bar stays empty.
 * The equipment card is the only armor source; anything equipped through
 * vanilla paths is parked back into the backpack.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ProjectYArmorSync {
    private static final EquipmentSlot[] VANILLA_ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST,
            EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private static final Map<UUID, ItemStack> LAST_KNOWN = new HashMap<>();
    /** Vanilla equip is a rare manual action; checking it every tick is waste. */
    private static final int VANILLA_CHECK_PERIOD_TICKS = 10;
    private static int tickCounter = 0;
    /** Guards the equip-event rerouting against its own setItemSlot echo. */
    private static boolean handlingEquipEvent = false;

    private ProjectYArmorSync() {
    }

    public static void syncPlayer(ServerPlayer player) {
        ItemStack current = ProjectYArmorStorage.loadFor(player).getArmor().copy();
        ModNetworking.sendToPlayer(player, new SyncArmorPacket(current.copy()));
        broadcastRemote(player, current);
        LAST_KNOWN.put(player.getUUID(), current.copy());
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            LAST_KNOWN.put(player.getUUID(), ItemStack.EMPTY.copy());
            syncPlayer(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_KNOWN.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        tickCounter++;
        boolean checkVanilla = tickCounter % VANILLA_CHECK_PERIOD_TICKS == 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (checkVanilla) {
                parkVanillaArmor(player);
            }
            // Single NBT read per player per tick; packets
            // only fire when the detached stack actually changed.
            ItemStack current = ProjectYArmorStorage.loadFor(player).getArmor().copy();
            ItemStack last = LAST_KNOWN.get(player.getUUID());
            if (last == null || !ItemStack.matches(last, current)) {
                ModNetworking.sendToPlayer(player, new SyncArmorPacket(current.copy()));
                broadcastRemote(player, current);
                LAST_KNOWN.put(player.getUUID(), current.copy());
            }
        }
    }

    /**
     * Routes vanilla equips (right-click armor, vanilla screen, commands)
     * straight into the detached card. Without this, a right-clicked suit
     * lands in the vanilla chest slot and the periodic guard can only park
     * it into the backpack, never into the equipment card.
     */
    @SubscribeEvent
    public static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (handlingEquipEvent
                || event.getSlot() != EquipmentSlot.CHEST
                || !(event.getEntity() instanceof ServerPlayer player)
                || player.level().isClientSide) {
            return;
        }
        ItemStack worn = event.getTo();
        if (worn.isEmpty() || !ProjectYArmorStorage.isChestArmor(worn)) {
            return;
        }
        handlingEquipEvent = true;
        try {
            ProjectYArmorStorage storage = ProjectYArmorStorage.loadFor(player);
            ItemStack previous = storage.getArmor().copy();
            storage.setItem(ProjectYArmorStorage.SLOT, worn.copy());
            // The displaced card armor (if any) takes the vanilla slot; the
            // periodic guard parks it into the backpack from there.
            player.setItemSlot(EquipmentSlot.CHEST, previous);
            player.getInventory().setChanged();
            syncPlayer(player);
        } finally {
            handlingEquipEvent = false;
        }
    }

    /** Pushes the owner's armor to every client so remote bodies render. */
    private static void broadcastRemote(ServerPlayer player, ItemStack armor) {
        ModNetworking.CHANNEL.send(PacketDistributor.ALL.noArg(),
                new SyncRemoteArmorPacket(player.getId(), armor.copy()));
    }

    /** Freshly tracking clients need the current card, not just future changes. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer tracker
                && event.getTarget() instanceof ServerPlayer tracked) {
            ItemStack armor = ProjectYArmorStorage.loadFor(tracked).getArmor().copy();
            ModNetworking.sendToPlayer(tracker,
                    new SyncRemoteArmorPacket(tracked.getId(), armor));
        }
    }

    private static void parkVanillaArmor(ServerPlayer player) {
        boolean changed = false;
        for (EquipmentSlot slot : VANILLA_ARMOR_SLOTS) {
            ItemStack worn = player.getItemBySlot(slot);
            if (worn.isEmpty()) {
                continue;
            }
            int target = findEmptyBackpackSlot(player);
            if (target < 0) {
                continue;
            }
            ProjectYBackpackInventory.of(player).setItem(target, worn.copy());
            player.setItemSlot(slot, ItemStack.EMPTY);
            changed = true;
        }
        if (changed) {
            player.getInventory().setChanged();
        }
    }

    private static int findEmptyBackpackSlot(ServerPlayer player) {
        ProjectYBackpackInventory inventory = ProjectYBackpackInventory.of(player);
        int active = ProjectYWeaponLoadout.loadFor(player).getActiveInventorySlot();
        for (int slot = Inventory.getSelectionSize(); slot < ProjectYBackpackInventory.SLOT_COUNT; slot++) {
            if (slot != active && inventory.getItem(slot).isEmpty()) {
                return slot;
            }
        }
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            if (slot != player.getInventory().selected && slot != active && inventory.getItem(slot).isEmpty()) {
                return slot;
            }
        }
        return -1;
    }
}
