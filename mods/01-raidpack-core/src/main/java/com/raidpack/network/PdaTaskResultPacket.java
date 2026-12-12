package com.raidpack.network;

import com.raidpack.client.PdaClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** Action errors stay in the open PDA; accepting, handing in and rerolling never create HUD spam. */
public record PdaTaskResultPacket(Component message) {
    public static void encode(PdaTaskResultPacket packet, FriendlyByteBuf buffer) {
        buffer.writeComponent(packet.message());
    }
    public static PdaTaskResultPacket decode(FriendlyByteBuf buffer) {
        return new PdaTaskResultPacket(buffer.readComponent());
    }
    public static void handle(PdaTaskResultPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> PdaClient.acceptTaskResult(packet.message())));
        context.setPacketHandled(true);
    }
}
