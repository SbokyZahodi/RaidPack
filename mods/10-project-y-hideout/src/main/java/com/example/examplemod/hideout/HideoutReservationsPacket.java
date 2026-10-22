package com.example.examplemod.hideout;

import com.example.examplemod.hideout.client.HideoutClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** Static layout is shared; only the authoritative world's reservation availability is synchronized. */
public record HideoutReservationsPacket(boolean active) {
    public static void encode(HideoutReservationsPacket p, FriendlyByteBuf b) { b.writeBoolean(p.active); }
    public static HideoutReservationsPacket decode(FriendlyByteBuf b) { return new HideoutReservationsPacket(b.readBoolean()); }
    public static void handle(HideoutReservationsPacket p, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> HideoutClient.reservations(p.active)));
        context.setPacketHandled(true);
    }
}
