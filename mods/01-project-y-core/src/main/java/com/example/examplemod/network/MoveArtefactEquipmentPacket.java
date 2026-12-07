package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYInventoryMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server-authoritative move between one backpack slot and one chamber of the
 * equipped artefact container.
 *
 * <p>{@code backpackSlot == -1} takes the chamber stack into the backpack;
 * any other slot swaps it with the backpack stack in that slot.</p>
 */
public record MoveArtefactEquipmentPacket(int backpackSlot, int chamber) {
    public static void encode(MoveArtefactEquipmentPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.backpackSlot);
        buffer.writeVarInt(packet.chamber);
    }

    public static MoveArtefactEquipmentPacket decode(FriendlyByteBuf buffer) {
        return new MoveArtefactEquipmentPacket(buffer.readVarInt(), buffer.readVarInt());
    }

    public static void handle(MoveArtefactEquipmentPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (!(player.containerMenu instanceof ProjectYInventoryMenu menu)
                        || !menu.stillValid(player)) {
                    return;
                }
                menu.moveArtefact(packet.chamber(), packet.backpackSlot());
                menu.broadcastChanges();
            });
        }
        context.setPacketHandled(true);
    }
}
