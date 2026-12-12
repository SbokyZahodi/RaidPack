package com.raidpack.network;

import com.raidpack.inventory.ProjectYCurrency;
import com.raidpack.inventory.ProjectYPickupRelay;
import com.raidpack.pda.ProjectYRating;
import com.raidpack.trade.ProjectYTradeCatalog;
import com.raidpack.trade.TraderTrade;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * Client purchase request. The server is the source of truth: it re-checks
 * trader proximity, rating, balance and item availability, then charges
 * roubles, hands over the stack and notifies the buyer.
 */
public record BuyTraderOfferPacket(String traderId, String offerId) {
    private static final int MAX_ID_LENGTH = 64;

    public static void encode(BuyTraderOfferPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.traderId(), MAX_ID_LENGTH);
        buffer.writeUtf(packet.offerId(), MAX_ID_LENGTH);
    }

    public static BuyTraderOfferPacket decode(FriendlyByteBuf buffer) {
        return new BuyTraderOfferPacket(buffer.readUtf(MAX_ID_LENGTH),
                buffer.readUtf(MAX_ID_LENGTH));
    }

    public static void handle(BuyTraderOfferPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> buy(player, packet.traderId(), packet.offerId()));
        }
        context.setPacketHandled(true);
    }

    private static void buy(ServerPlayer player, String traderId, String offerId) {
        if (com.raidpack.trade.FieldTrade.isFieldTrader(traderId)) {
            com.raidpack.trade.FieldTrade.buy(player, traderId, offerId);
            return;
        }
        if (!TraderTrade.isMerchantTrader(traderId)) {
            return;
        }
        Optional<Entity> trader = TraderTrade.findNearby(player, traderId);
        if (trader.isEmpty()) {
            return;
        }
        ProjectYTradeCatalog.Offer offer = ProjectYTradeCatalog.byId(offerId);
        if (offer == null || !offer.isAvailable()) {
            return;
        }
        int rating = ProjectYRating.get(player);
        if (!offer.isUnlocked(rating)) {
            ModNetworking.sendToPlayer(player, new SyncTraderPacket(traderId, rating,
                    ProjectYCurrency.getRoubles(player)));
            return;
        }
        int balance = ProjectYCurrency.getRoubles(player);
        if (balance < offer.price()) {
            return;
        }
        ItemStack stack = offer.createStack();
        if (stack.isEmpty()) {
            return;
        }
        ProjectYCurrency.addRoubles(player, -offer.price());
        ItemStack handed = stack.copy();
        ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), handed);
        if (!remainder.isEmpty()) {
            player.drop(remainder, false);
        }
        ModNetworking.sendToPlayer(player, new SyncTraderPacket(traderId, rating,
                ProjectYCurrency.getRoubles(player)));
        TraderTrade.notifyTraderDeal(player, trader.get());
    }
}
