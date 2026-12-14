package com.raidpack.hideout;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server-to-client trigger for the hideout login sofa cutscene.
 *
 * <p>{@code drawLoadoutSlot}:
 * {@code -2} = no weapon to draw (stand up empty-handed);
 * {@code -1} = weapon is already in main hand (hide during rise, then play TaCZ draw + inspect);
 * {@code >= 0} = draw this Project Y weapon loadout slot (primary/secondary) after rising, then inspect.</p>
 */
public record StartHideoutIntroPacket(
        BlockPos sofaPos,
        float facingYaw,
        double standX,
        double standY,
        double standZ,
        int drawLoadoutSlot) {

    public static final int NO_WEAPON = -2;
    public static final int WEAPON_IN_HAND = -1;

    public static void encode(StartHideoutIntroPacket packet, FriendlyByteBuf buf) {
        buf.writeBlockPos(packet.sofaPos);
        buf.writeFloat(packet.facingYaw);
        buf.writeDouble(packet.standX);
        buf.writeDouble(packet.standY);
        buf.writeDouble(packet.standZ);
        buf.writeByte(packet.drawLoadoutSlot);
    }

    public static StartHideoutIntroPacket decode(FriendlyByteBuf buf) {
        return new StartHideoutIntroPacket(
                buf.readBlockPos(),
                buf.readFloat(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readByte());
    }

    public static void handle(StartHideoutIntroPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context ctx = contextSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.raidpack.hideout.client.HideoutIntroClient.start(packet)));
        ctx.setPacketHandled(true);
    }
}
