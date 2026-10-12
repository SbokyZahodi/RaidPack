package com.example.examplemod.network;

import com.example.examplemod.client.BlowoutClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server snapshot of the global blowout (emission) event.
 *
 * <p>Sent per player (the shelter flag is personal) roughly once a second
 * while the event runs, plus immediately on every phase change. The phase
 * travels as a string id so Core never imports the zone director.</p>
 */
public record SyncBlowoutPacket(String phaseId, int secondsLeft, float intensity, float progress, boolean sheltered) {
    public static void encode(SyncBlowoutPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.phaseId(), 16);
        buffer.writeVarInt(Math.max(0, packet.secondsLeft()));
        buffer.writeFloat(Math.max(0.0F, Math.min(1.0F, packet.intensity())));
        buffer.writeFloat(Math.max(0.0F, Math.min(1.0F, packet.progress())));
        buffer.writeBoolean(packet.sheltered());
    }

    public static SyncBlowoutPacket decode(FriendlyByteBuf buffer) {
        String phaseId = buffer.readUtf(16);
        int secondsLeft = Math.max(0, buffer.readVarInt());
        float intensity = Math.max(0.0F, Math.min(1.0F, buffer.readFloat()));
        float progress = Math.max(0.0F, Math.min(1.0F, buffer.readFloat()));
        boolean sheltered = buffer.readBoolean();
        return new SyncBlowoutPacket(phaseId, secondsLeft, intensity, progress, sheltered);
    }

    public static void handle(SyncBlowoutPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> BlowoutClient.acceptSync(packet)));
        context.setPacketHandled(true);
    }
}
