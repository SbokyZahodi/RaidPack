package com.example.examplemod.network;

import com.example.examplemod.client.TaskNotificationClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * One-shot server signal for a task completion field notification.
 * The title travels as a localization key so board offers (which have no
 * static quest id) resolve the same template titles as legacy quests.
 * Reward items travel as trader-catalog ids; names resolve client-side so
 * they never degrade to raw translation keys.
 */
public record SyncTaskNotificationPacket(String titleKey, int reputationDelta, int moneyDelta,
                                         List<SyncPdaReputationPacket.ItemView> items) {
    private static final int MAX_ITEMS = 8;

    public SyncTaskNotificationPacket(String titleKey, int reputationDelta, int moneyDelta) {
        this(titleKey, reputationDelta, moneyDelta, List.of());
    }

    public static void encode(SyncTaskNotificationPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.titleKey(), 96);
        buffer.writeVarInt(packet.reputationDelta());
        buffer.writeVarInt(packet.moneyDelta());
        List<SyncPdaReputationPacket.ItemView> safe =
                packet.items() == null ? List.of() : packet.items();
        int count = Math.min(MAX_ITEMS, safe.size());
        buffer.writeVarInt(count);
        for (int index = 0; index < count; index++) {
            SyncPdaReputationPacket.ItemView item = safe.get(index);
            buffer.writeUtf(item.catalogId(), 64);
            buffer.writeVarInt(Math.max(1, item.count()));
        }
    }

    public static SyncTaskNotificationPacket decode(FriendlyByteBuf buffer) {
        String titleKey = buffer.readUtf(96);
        int reputationDelta = buffer.readVarInt();
        int moneyDelta = buffer.readVarInt();
        int count = Math.min(MAX_ITEMS, Math.max(0, buffer.readVarInt()));
        List<SyncPdaReputationPacket.ItemView> items = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            items.add(new SyncPdaReputationPacket.ItemView(buffer.readUtf(64),
                    Math.max(1, buffer.readVarInt())));
        }
        return new SyncTaskNotificationPacket(titleKey, reputationDelta, moneyDelta,
                List.copyOf(items));
    }

    public static void handle(SyncTaskNotificationPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> TaskNotificationClient.showTaskCompleted(
                        packet.titleKey(), packet.reputationDelta(), packet.moneyDelta(),
                        packet.items())));
        context.setPacketHandled(true);
    }
}
