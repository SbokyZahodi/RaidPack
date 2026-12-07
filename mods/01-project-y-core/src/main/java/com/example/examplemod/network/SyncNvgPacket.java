package com.example.examplemod.network;

import com.example.examplemod.client.ProjectYNvgClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Pushes the owner's detached NVG equipment and active toggle to the client. */
public record SyncNvgPacket(ItemStack nvg, boolean enabled) {
    public static void encode(SyncNvgPacket packet, FriendlyByteBuf buffer) {
        buffer.writeItem(packet.nvg);
        buffer.writeBoolean(packet.enabled);
    }

    public static SyncNvgPacket decode(FriendlyByteBuf buffer) {
        return new SyncNvgPacket(buffer.readItem(), buffer.readBoolean());
    }

    public static void handle(SyncNvgPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ProjectYNvgClient.acceptSync(packet)));
        context.setPacketHandled(true);
    }
}
