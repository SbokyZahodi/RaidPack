package com.raidpack.hideout;

import com.raidpack.hideout.client.HideoutRadioClient;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Authoritative snapshot of the shelter radio station.
 *
 * <p>The server never pushes vanilla sound packets or pauses playback on raid
 * start: it only replicates station ownership, power state, broadcast clock
 * parameters, receiver position, and any explicit user action so the client can
 * run an autonomous local receiver whenever the player is within earshot.
 */
public record HideoutRadioPacket(
        boolean owned,
        boolean playing,
        long seed,
        long clockOffset,
        long serverOverworldTime,
        BlockPos receiverPos,
        byte action) {
    public static final byte ACTION_SYNC = 0;
    public static final byte ACTION_POWER_ON = 1;
    public static final byte ACTION_SKIP = 2;
    public static final byte ACTION_POWER_OFF = 3;

    public static void encode(HideoutRadioPacket p, FriendlyByteBuf b) {
        b.writeBoolean(p.owned);
        b.writeBoolean(p.playing);
        b.writeLong(p.seed);
        b.writeLong(p.clockOffset);
        b.writeLong(p.serverOverworldTime);
        b.writeBlockPos(p.receiverPos);
        b.writeByte(p.action);
    }

    public static HideoutRadioPacket decode(FriendlyByteBuf b) {
        return new HideoutRadioPacket(
                b.readBoolean(),
                b.readBoolean(),
                b.readLong(),
                b.readLong(),
                b.readLong(),
                b.readBlockPos(),
                b.readByte());
    }

    public static void handle(HideoutRadioPacket p, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> HideoutRadioClient.accept(p)));
        context.setPacketHandled(true);
    }
}
