package com.raidpack.hideout;

import com.raidpack.hideout.client.HideoutRadioClient;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Authoritative snapshot of the shelter radio station, including station level
 * (for range/volume scaling) and unlocked track bitmask (starter tracks plus
 * any cassettes found in the Zone and loaded into the receiver).
 */
public record HideoutRadioPacket(
        boolean owned,
        boolean playing,
        int radioLevel,
        int unlockedMask,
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
        b.writeVarInt(p.radioLevel);
        b.writeVarInt(p.unlockedMask);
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
                b.readVarInt(),
                b.readVarInt(),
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
