package com.raidpack.hideout.client;

import com.raidpack.ExampleMod;
import com.raidpack.hideout.HideoutNeededSyncPacket;
import com.raidpack.hideout.HideoutProgression;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.Map;

/** Client cache of resources currently needed for the player's next hideout upgrades. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class HideoutNeededClient {
    private static volatile Map<String, List<HideoutProgression.NeededEntry>> byItem = Map.of();
    private static volatile boolean tier2Unlocked;

    private HideoutNeededClient() { }

    public static void accept(HideoutNeededSyncPacket packet) {
        byItem = HideoutProgression.indexByItem(packet.entries());
        tier2Unlocked = packet.tier2Unlocked();
    }

    public static boolean isTier2Unlocked() {
        return tier2Unlocked;
    }

    public static List<HideoutProgression.NeededEntry> needsFor(ItemStack stack) {
        if (stack == null || stack.isEmpty() || byItem.isEmpty()) return List.of();
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (id == null) return List.of();
        return byItem.getOrDefault(id.toString(), List.of());
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        byItem = Map.of();
        tier2Unlocked = false;
    }
}
