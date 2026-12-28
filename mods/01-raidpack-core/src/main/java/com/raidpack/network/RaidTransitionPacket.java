package com.raidpack.network;

import com.raidpack.client.RaidTransitionClient;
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
public record RaidTransitionPacket(int phase, String titleKey, String subtitleKey,
                                   String modifierId, String soundId, boolean playArrivalCue) {
    public static final int PHASE_FADE_OUT = 0;
    public static final int PHASE_ARRIVED = 1;
    public static final int PHASE_CANCEL = 2;
    public static final int PHASE_CUE = 3;

    private static final int MAX_KEY_LENGTH = 128;

    public static RaidTransitionPacket fadeOut() {
        return fadeOut("");
    }

    public static RaidTransitionPacket fadeOut(String soundId) {
        return new RaidTransitionPacket(PHASE_FADE_OUT, "", "", "", safe(soundId), true);
    }

    /** Plays a non-positional stereo transition cue (e.g. bulkhead sealing during blackout) without changing fade stage. */
    public static RaidTransitionPacket cue(String soundId) {
        return new RaidTransitionPacket(PHASE_CUE, "", "", "", safe(soundId), true);
    }

    public static RaidTransitionPacket arrived(String titleKey, String subtitleKey, String modifierId) {
        return arrived(titleKey, subtitleKey, modifierId, true);
    }

    public static RaidTransitionPacket arrived(String titleKey, String subtitleKey, String modifierId,
                                               boolean playArrivalCue) {
        return new RaidTransitionPacket(PHASE_ARRIVED,
                safe(titleKey),
                safe(subtitleKey),
                safe(modifierId),
                "",
                playArrivalCue);
    }

    /** Fades back in cleanly without a title card or arrival stinger, letting any active transition cue finish. */
    public static RaidTransitionPacket arrivedSilent() {
        return arrived("", "", "", false);
    }

    public static RaidTransitionPacket cancel() {
        return new RaidTransitionPacket(PHASE_CANCEL, "", "", "", "", false);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    public static void encode(RaidTransitionPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.phase());
        buffer.writeUtf(packet.titleKey(), MAX_KEY_LENGTH);
        buffer.writeUtf(packet.subtitleKey(), MAX_KEY_LENGTH);
        buffer.writeUtf(packet.modifierId(), MAX_KEY_LENGTH);
        buffer.writeUtf(packet.soundId(), MAX_KEY_LENGTH);
        buffer.writeBoolean(packet.playArrivalCue());
    }

    public static RaidTransitionPacket decode(FriendlyByteBuf buffer) {
        int phase = buffer.readVarInt();
        String titleKey = buffer.readUtf(MAX_KEY_LENGTH);
        String subtitleKey = buffer.readUtf(MAX_KEY_LENGTH);
        String modifierId = buffer.readUtf(MAX_KEY_LENGTH);
        String soundId = buffer.readUtf(MAX_KEY_LENGTH);
        boolean playArrivalCue = buffer.readBoolean();
        return new RaidTransitionPacket(phase, titleKey, subtitleKey, modifierId, soundId, playArrivalCue);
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
            RaidTransitionClient.onArrived(
                    packet.titleKey(), packet.subtitleKey(), packet.modifierId(), packet.playArrivalCue());
        } else if (packet.phase() == PHASE_CANCEL) {
            RaidTransitionClient.onCancel();
        } else if (packet.phase() == PHASE_CUE) {
            RaidTransitionClient.onTransitionCue(packet.soundId());
        } else {
            RaidTransitionClient.onFadeOut(packet.soundId());
        }
    }
}
