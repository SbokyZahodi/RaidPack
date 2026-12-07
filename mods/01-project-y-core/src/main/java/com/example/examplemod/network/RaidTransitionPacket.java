package com.example.examplemod.network;

import com.example.examplemod.client.RaidTransitionClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server-authoritative raid transition cinematics (S2C, one-shot).
 *
 * <p>The server owns the raid lifecycle, so it also drives the entry fade:
 * {@link #PHASE_FADE_OUT} tells the client to fade to full black before the
 * teleport, {@link #PHASE_ARRIVED} tells it to fade back in and show the map
 * title for a while, {@link #PHASE_CANCEL} aborts a pending fade without any
 * title (e.g. the raid was aborted while the screen was still dark).</p>
 *
 * <p>Title, subtitle and modifier id travel as keys/ids so every client renders
 * them in its own language.</p>
 */
public record RaidTransitionPacket(int phase, String titleKey, String subtitleKey, String modifierId) {
    public static final int PHASE_FADE_OUT = 0;
    public static final int PHASE_ARRIVED = 1;
    public static final int PHASE_CANCEL = 2;

    private static final int MAX_KEY_LENGTH = 128;

    public static RaidTransitionPacket fadeOut() {
        return new RaidTransitionPacket(PHASE_FADE_OUT, "", "", "");
    }

    public static RaidTransitionPacket arrived(String titleKey, String subtitleKey, String modifierId) {
        return new RaidTransitionPacket(PHASE_ARRIVED,
                titleKey == null ? "" : titleKey,
                subtitleKey == null ? "" : subtitleKey,
                modifierId == null ? "" : modifierId);
    }

    public static RaidTransitionPacket cancel() {
        return new RaidTransitionPacket(PHASE_CANCEL, "", "", "");
    }

    public static void encode(RaidTransitionPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.phase());
        buffer.writeUtf(packet.titleKey(), MAX_KEY_LENGTH);
        buffer.writeUtf(packet.subtitleKey(), MAX_KEY_LENGTH);
        buffer.writeUtf(packet.modifierId(), MAX_KEY_LENGTH);
    }

    public static RaidTransitionPacket decode(FriendlyByteBuf buffer) {
        int phase = buffer.readVarInt();
        String titleKey = buffer.readUtf(MAX_KEY_LENGTH);
        String subtitleKey = buffer.readUtf(MAX_KEY_LENGTH);
        String modifierId = buffer.readUtf(MAX_KEY_LENGTH);
        return new RaidTransitionPacket(phase, titleKey, subtitleKey, modifierId);
    }

    public static void handle(RaidTransitionPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> handleClient(packet)));
        context.setPacketHandled(true);
    }

    private static void handleClient(RaidTransitionPacket packet) {
        if (packet.phase() == PHASE_ARRIVED) {
            RaidTransitionClient.onArrived(packet.titleKey(), packet.subtitleKey(), packet.modifierId());
        } else if (packet.phase() == PHASE_CANCEL) {
            RaidTransitionClient.onCancel();
        } else {
            RaidTransitionClient.onFadeOut();
        }
    }
}
