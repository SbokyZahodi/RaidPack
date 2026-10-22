package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.discovery.RaidIntelData;
import com.example.examplemod.discovery.RaidIntelRules;
import com.example.examplemod.network.SyncRaidIntelPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.concurrent.CopyOnWriteArrayList;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class RaidIntelClient {
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static SyncRaidIntelPacket snapshot = SyncRaidIntelPacket.empty();

    private RaidIntelClient() { }

    public static SyncRaidIntelPacket snapshot() { return snapshot; }

    public static RaidIntelRules.Status status(ItemStack stack) {
        String id = RaidIntelData.cacheId(stack);
        String resolved = id.isBlank() ? "legacy" : id;
        var cache = snapshot.caches().stream().filter(view -> view.id().equals(resolved)).findFirst();
        return RaidIntelRules.status(RaidIntelData.session(stack),
                cache.isPresent() ? snapshot.session() : "", RaidIntelData.isRead(stack),
                cache.map(SyncRaidIntelPacket.CacheView::found).orElse(false));
    }

    public static void addListener(Runnable listener) { LISTENERS.addIfAbsent(listener); }

    public static void acceptSync(SyncRaidIntelPacket packet) {
        snapshot = packet;
        for (Runnable listener : LISTENERS) listener.run();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        acceptSync(SyncRaidIntelPacket.empty());
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        acceptSync(SyncRaidIntelPacket.empty());
    }
}
