package com.example.examplemod.network;

import com.example.examplemod.client.TraderClient;
import com.example.examplemod.trade.FieldTrade;
import com.example.examplemod.trade.ProjectYTradeCatalog;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Complete finite stock snapshot; refreshes the same screen after a purchase. */
public record OpenFieldTradePacket(String traderId, int roubles, List<FieldTrade.Entry> offers) {
    public OpenFieldTradePacket { offers = List.copyOf(offers); }
    public static void encode(OpenFieldTradePacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.traderId, 32);
        buffer.writeVarInt(packet.roubles);
        buffer.writeVarInt(packet.offers.size());
        for (var offer : packet.offers) {
            buffer.writeUtf(offer.id(), 64);
            buffer.writeItem(offer.stack());
            buffer.writeVarInt(offer.price());
            buffer.writeVarInt(offer.stock());
            buffer.writeEnum(offer.category());
            buffer.writeEnum(offer.sub());
        }
    }
    public static OpenFieldTradePacket decode(FriendlyByteBuf buffer) {
        String trader = buffer.readUtf(32);
        int balance = buffer.readVarInt(), count = buffer.readVarInt();
        if (count < 0 || count > FieldTrade.MAX_OFFERS) throw new IllegalArgumentException("Field stock too large");
        List<FieldTrade.Entry> offers = new ArrayList<>(count);
        for (int i = 0; i < count; i++) offers.add(new FieldTrade.Entry(buffer.readUtf(64),
                buffer.readItem(), buffer.readVarInt(), buffer.readVarInt(),
                buffer.readEnum(ProjectYTradeCatalog.Category.class), buffer.readEnum(ProjectYTradeCatalog.Sub.class)));
        return new OpenFieldTradePacket(trader, balance, offers);
    }
    public static void handle(OpenFieldTradePacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> TraderClient.openField(packet.traderId, packet.roubles, packet.offers)));
        context.setPacketHandled(true);
    }
}
