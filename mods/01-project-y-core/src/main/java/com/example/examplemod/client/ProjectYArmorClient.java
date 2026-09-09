package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.SyncArmorPacket;
import com.example.examplemod.network.SyncRemoteArmorPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Client mirror of the detached Project Y armor cards. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class ProjectYArmorClient {
    private static ItemStack armor = ItemStack.EMPTY;
    /** Detached armor of other players, keyed by entity id. */
    private static final Map<Integer, ItemStack> REMOTE = new ConcurrentHashMap<>();

    private ProjectYArmorClient() {
    }

    public static void acceptSync(SyncArmorPacket packet) {
        armor = packet.armor().copy();
    }

    public static void acceptRemote(SyncRemoteArmorPacket packet) {
        if (packet.armor().isEmpty()) {
            REMOTE.remove(packet.entityId());
        } else {
            REMOTE.put(packet.entityId(), packet.armor().copy());
        }
    }

    public static ItemStack getArmor() {
        return armor;
    }

    /** Resolves the detached armor to render on any player entity. */
    public static ItemStack armorFor(Player player) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.player.getId() == player.getId()) {
            return armor;
        }
        ItemStack remote = REMOTE.get(player.getId());
        return remote == null ? ItemStack.EMPTY : remote;
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        armor = ItemStack.EMPTY;
        REMOTE.clear();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        armor = ItemStack.EMPTY;
        REMOTE.clear();
    }
}
