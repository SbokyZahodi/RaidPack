package com.example.examplemod.network;

import com.example.examplemod.client.TaskNotificationClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;
import net.minecraft.world.item.ItemStack;

/**
 * One-shot server signal for a field HUD card. Use it only for asynchronous
 * events with a consequence; see {@code _dev/docs/architecture/notification-guidelines.md}.
 */
public record ShowNotificationPacket(Kind kind, String text, String sender, ItemStack item, int amount) {
    private static final int MAX_TEXT_LENGTH = 4096;

    public enum Kind { MESSAGE, RADIO, CHECKPOINT, STASH, MAP, DELIVERY, WARNING, BACKPACK, PURCHASE }

    public ShowNotificationPacket(String text) {
        this(Kind.MESSAGE, text, "", ItemStack.EMPTY, 0);
    }

    public static void encode(ShowNotificationPacket packet, FriendlyByteBuf buffer) {
        buffer.writeEnum(packet.kind());
        buffer.writeUtf(packet.text(), MAX_TEXT_LENGTH);
        buffer.writeUtf(packet.sender(), MAX_TEXT_LENGTH);
        buffer.writeItem(packet.item());
        buffer.writeVarInt(packet.amount());
    }

    public static ShowNotificationPacket decode(FriendlyByteBuf buffer) {
        return new ShowNotificationPacket(buffer.readEnum(Kind.class), buffer.readUtf(MAX_TEXT_LENGTH),
                buffer.readUtf(MAX_TEXT_LENGTH), buffer.readItem(), buffer.readVarInt());
    }

    public static void handle(ShowNotificationPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> TaskNotificationClient.showEvent(packet.kind().name(),
                        packet.text(), packet.sender(), packet.item(), packet.amount())));
        context.setPacketHandled(true);
    }
}
