package com.example.examplemod.network;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.trade.ProjectYFenceMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.network.NetworkEvent;

import java.util.Locale;
import java.util.function.Supplier;

/** Client request to sell everything staged in the open fence menu. */
public record SellFenceItemsPacket() {
    public static void encode(SellFenceItemsPacket packet, FriendlyByteBuf buffer) {
    }

    public static SellFenceItemsPacket decode(FriendlyByteBuf buffer) {
        return new SellFenceItemsPacket();
    }

    public static void handle(SellFenceItemsPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (!(player.containerMenu instanceof ProjectYFenceMenu menu)
                        || !menu.stillValid(player)) {
                    return;
                }
                int payout = menu.sellAll(player);
                if (payout <= 0) {
                    return;
                }
                player.level().playSound(null, player.blockPosition(),
                        ExampleMod.LOOT_FOUND.get(), SoundSource.PLAYERS, 1.0F, 1.0F);
                String text = "Продано на "
                        + String.format(Locale.ROOT, "%,d", payout).replace(',', ' ')
                        + " ₽";
                ModNetworking.sendToPlayer(player, new ShowNotificationPacket(text));
            });
        }
        context.setPacketHandled(true);
    }
}
