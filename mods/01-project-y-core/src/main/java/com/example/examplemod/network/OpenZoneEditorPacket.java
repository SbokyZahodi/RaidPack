package com.example.examplemod.network;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.client.ZoneEditorClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.fml.DistExecutor;

import java.util.function.Supplier;

/** Server-to-client request to open the editor screen. */
public record OpenZoneEditorPacket() {
    public static void encode(OpenZoneEditorPacket packet, FriendlyByteBuf buffer) {
    }

    public static OpenZoneEditorPacket decode(FriendlyByteBuf buffer) {
        return new OpenZoneEditorPacket();
    }

    public static void handle(OpenZoneEditorPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ZoneEditorClient.open()));
        context.setPacketHandled(true);
    }
}
