package com.raidpack.hideout;

import com.raidpack.hideout.client.HideoutNeededClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Synchronizes currently needed shelter upgrade resources and T2 route access for UI/hover cards. */
public record HideoutNeededSyncPacket(List<HideoutProgression.NeededEntry> entries, boolean tier2Unlocked) {
    private static final int MAX_ENTRIES = 64;

    public HideoutNeededSyncPacket(List<HideoutProgression.NeededEntry> entries) {
        this(entries, false);
    }

    public static void encode(HideoutNeededSyncPacket packet, FriendlyByteBuf buf) {
        int count = Math.min(MAX_ENTRIES, packet.entries.size());
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            var e = packet.entries.get(i);
            buf.writeUtf(e.itemId(), 128);
            buf.writeUtf(e.station(), 32);
            buf.writeVarInt(e.targetLevel());
            buf.writeVarInt(e.contributed());
            buf.writeVarInt(e.required());
        }
        buf.writeBoolean(packet.tier2Unlocked);
    }

    public static HideoutNeededSyncPacket decode(FriendlyByteBuf buf) {
        int count = Math.max(0, Math.min(MAX_ENTRIES, buf.readVarInt()));
        List<HideoutProgression.NeededEntry> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new HideoutProgression.NeededEntry(
                    buf.readUtf(128),
                    buf.readUtf(32),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt()));
        }
        boolean tier2Unlocked = buf.readableBytes() > 0 && buf.readBoolean();
        return new HideoutNeededSyncPacket(List.copyOf(list), tier2Unlocked);
    }

    public static void handle(HideoutNeededSyncPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> HideoutNeededClient.accept(packet)));
        context.setPacketHandled(true);
    }
}
