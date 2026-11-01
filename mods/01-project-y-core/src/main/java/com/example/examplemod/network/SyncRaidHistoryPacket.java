package com.example.examplemod.network;

import com.example.examplemod.pda.ProjectYRaidHistory;
import com.example.examplemod.pda.RaidArchiveStats;
import com.example.examplemod.pda.RaidHistoryEntry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Read-only raid archive snapshot: the newest reports plus the lifetime totals
 * that outlive them. Entries use the same bounded NBT form as the save data.
 */
public record SyncRaidHistoryPacket(List<RaidHistoryEntry> entries, RaidArchiveStats totals) {
    public SyncRaidHistoryPacket {
        entries = List.copyOf(entries);
        totals = totals == null ? RaidArchiveStats.EMPTY : totals;
    }

    public static void encode(SyncRaidHistoryPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.entries().size());
        for (RaidHistoryEntry entry : packet.entries()) {
            buffer.writeNbt(entry.save());
        }
        buffer.writeNbt(packet.totals().save());
    }

    public static SyncRaidHistoryPacket decode(FriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > ProjectYRaidHistory.MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid raid archive length");
        }
        List<RaidHistoryEntry> entries = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            CompoundTag tag = buffer.readNbt();
            RaidHistoryEntry entry = tag == null ? null : RaidHistoryEntry.load(tag);
            if (entry != null) {
                entries.add(entry);
            }
        }
        CompoundTag totals = buffer.readNbt();
        return new SyncRaidHistoryPacket(entries, RaidArchiveStats.load(totals));
    }

    public static void handle(SyncRaidHistoryPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.example.examplemod.client.RaidHistoryClient.accept(
                        packet.entries(), packet.totals())));
        context.setPacketHandled(true);
    }
}
