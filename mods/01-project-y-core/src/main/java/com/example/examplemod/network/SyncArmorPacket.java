package com.example.examplemod.network;

import com.example.examplemod.client.ProjectYArmorClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server push of the detached armor card for field rendering. */
public record SyncArmorPacket(ItemStack armor) {
    public static void encode(SyncArmorPacket packet, FriendlyByteBuf buffer) {
        buffer.writeItem(packet.armor);
    }

    public static SyncArmorPacket decode(FriendlyByteBuf buffer) {
        return new SyncArmorPacket(buffer.readItem());
    }

    public static void handle(SyncArmorPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> ProjectYArmorClient.acceptSync(packet)));
        context.setPacketHandled(true);
    }
}
