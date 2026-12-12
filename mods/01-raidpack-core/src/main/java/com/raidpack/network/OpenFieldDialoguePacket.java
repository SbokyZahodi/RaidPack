package com.raidpack.network;

import com.raidpack.client.FieldDialogueScreen;
import com.raidpack.trade.FieldDialogue;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public record OpenFieldDialoguePacket(int entityId, String speaker, String role, String body,
                                      String status, boolean statusDanger,
                                      List<FieldDialogue.Option> options, boolean closing) {
    public OpenFieldDialoguePacket {
        speaker = speaker == null ? "" : speaker;
        role = role == null ? "" : role;
        body = body == null ? "" : body;
        status = status == null ? "" : status;
        options = FieldDialogue.sanitize(options);
    }

    public static OpenFieldDialoguePacket close(int entityId) {
        return new OpenFieldDialoguePacket(entityId, "", "", "", "", false, List.of(), true);
    }

    public static void encode(OpenFieldDialoguePacket p, FriendlyByteBuf b) {
        b.writeVarInt(p.entityId());
        b.writeUtf(p.speaker(), 64);
        b.writeUtf(p.role(), 96);
        b.writeUtf(p.body(), 1200);
        b.writeUtf(p.status(), 200);
        b.writeBoolean(p.statusDanger());
        b.writeBoolean(p.closing());
        b.writeVarInt(p.options().size());
        for (FieldDialogue.Option opt : p.options()) {
            b.writeUtf(opt.id(), 48);
            b.writeUtf(opt.label(), 220);
            b.writeBoolean(opt.enabled());
        }
    }

    public static OpenFieldDialoguePacket decode(FriendlyByteBuf b) {
        int entityId = b.readVarInt();
        String speaker = b.readUtf(64);
        String role = b.readUtf(96);
        String body = b.readUtf(1200);
        String status = b.readUtf(200);
        boolean statusDanger = b.readBoolean();
        boolean closing = b.readBoolean();
        int count = Math.max(0, Math.min(FieldDialogue.MAX_OPTIONS, b.readVarInt()));
        List<FieldDialogue.Option> options = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            options.add(new FieldDialogue.Option(b.readUtf(48), b.readUtf(220), b.readBoolean()));
        }
        return new OpenFieldDialoguePacket(entityId, speaker, role, body, status, statusDanger, options, closing);
    }

    public static void handle(OpenFieldDialoguePacket p, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> FieldDialogueScreen.accept(p)));
        context.setPacketHandled(true);
    }
}
