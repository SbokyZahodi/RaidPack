package com.raidpack.network;

import com.raidpack.trade.FieldDialogue;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record FieldDialogueActionPacket(int entityId, String optionId) {
    public FieldDialogueActionPacket {
        optionId = optionId == null ? "" : optionId;
    }

    public static void encode(FieldDialogueActionPacket p, FriendlyByteBuf b) {
        b.writeVarInt(p.entityId());
        b.writeUtf(p.optionId(), 48);
    }

    public static FieldDialogueActionPacket decode(FriendlyByteBuf b) {
        return new FieldDialogueActionPacket(b.readVarInt(), b.readUtf(48));
    }

    public static void handle(FieldDialogueActionPacket p, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        var player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> FieldDialogue.choose(player, p.entityId(), p.optionId()));
        }
        context.setPacketHandled(true);
    }
}
