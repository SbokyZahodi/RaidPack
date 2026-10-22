package com.example.examplemod.network;

import com.example.examplemod.client.RaidIntelClient;
import com.example.examplemod.discovery.StashLootRules;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;
import java.util.ArrayList;
import java.util.List;

/** Only the disclosed search area travels to the client, never the actual cache position. */
public record SyncRaidIntelPacket(String session, String dimension, List<CacheView> caches) {
    public record CacheView(String id, int x, int z, int radius, boolean found, int level) { }

    public SyncRaidIntelPacket {
        caches = List.copyOf(caches);
        if (caches.size() > StashLootRules.MAX_STASHES) {
            throw new IllegalArgumentException("Too many raid stash views");
        }
    }

    public static SyncRaidIntelPacket empty() {
        return new SyncRaidIntelPacket("", "", List.of());
    }

    public static void encode(SyncRaidIntelPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.session(), 36);
        buffer.writeUtf(packet.dimension(), 128);
        buffer.writeVarInt(packet.caches().size());
        for (CacheView cache : packet.caches()) {
            buffer.writeUtf(cache.id(), 36);
            buffer.writeInt(cache.x());
            buffer.writeInt(cache.z());
            buffer.writeVarInt(cache.radius());
            buffer.writeBoolean(cache.found());
            buffer.writeVarInt(cache.level());
        }
    }

    public static SyncRaidIntelPacket decode(FriendlyByteBuf buffer) {
        String session = buffer.readUtf(36);
        String dimension = buffer.readUtf(128);
        int count = buffer.readVarInt();
        if (count < 0 || count > StashLootRules.MAX_STASHES) {
            throw new IllegalArgumentException("Invalid raid stash count");
        }
        List<CacheView> caches = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            caches.add(new CacheView(buffer.readUtf(36), buffer.readInt(), buffer.readInt(),
                    Math.min(40, Math.max(0, buffer.readVarInt())), buffer.readBoolean(),
                    Math.max(1, buffer.readVarInt())));
        }
        return new SyncRaidIntelPacket(session, dimension, caches);
    }

    public static void handle(SyncRaidIntelPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> RaidIntelClient.acceptSync(packet)));
        context.setPacketHandled(true);
    }
}
