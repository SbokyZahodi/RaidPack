package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.inventory.ProjectYPickupRelay;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.example.examplemod.pda.ProjectYReputation;
import com.example.examplemod.trade.ProjectYTradeCatalog;
import com.example.examplemod.trade.TraderTrade;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Client purchase request. The server is the source of truth: it re-checks
 * trader proximity, reputation, balance and item availability, then charges
 * roubles, hands over the stack and plays the trade sound for nearby players.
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
        if (!com.example.examplemod.trade.TraderTrade.MERCHANT_TRADER_ID.equals(traderId)) {
            deny(player, "Торгует только Цента.");
            return;
        }
        if (TraderTrade.findNearby(player, traderId).isEmpty()) {
            return;
        }
        ProjectYTradeCatalog.Offer offer = ProjectYTradeCatalog.byId(offerId);
        if (offer == null || !offer.isAvailable()) {
            return;
        }
        int traderIndex = ProjectYPdaCatalog.traderIndex(traderId);
        int reputation = traderIndex >= 0 ? ProjectYReputation.get(player, traderIndex) : 0;
        if (!offer.isUnlocked(reputation)) {
            deny(player, "Торговец " + traderId + ": нужна репутация " + offer.minReputation() + ".");
            return;
        }
        int balance = ProjectYCurrency.getRoubles(player);
        if (balance < offer.price()) {
            deny(player, "Не хватает рублей: нужно " + offer.price() + " ₽.");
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
        player.serverLevel().playSound(null, player.blockPosition(),
                SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.8F, 1.0F);
        ProjectYNotifications.notify(player, "Куплено: " + stack.getHoverName().getString()
                + " — " + offer.price() + " ₽.");
        ModNetworking.sendToPlayer(player, new SyncTraderPacket(traderId, reputation,
                ProjectYCurrency.getRoubles(player)));
    }

    private static void deny(ServerPlayer player, String reason) {
        player.serverLevel().playSound(null, player.blockPosition(),
                SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.8F, 1.0F);
        ProjectYNotifications.notify(player, reason);
    }
}
