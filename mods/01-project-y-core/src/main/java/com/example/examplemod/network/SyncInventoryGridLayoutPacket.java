package com.example.examplemod.network;

import com.example.examplemod.client.ProjectYInventoryScreen;
import com.example.examplemod.client.ProjectYFenceScreen;
import com.example.examplemod.inventory.ProjectYInventoryLayout;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.Map;
import java.util.function.Supplier;

/** Server response containing the authoritative grid placement map. */
public record SyncInventoryGridLayoutPacket(int containerId, Map<Integer, ProjectYInventoryLayout.Placement> layout) {
    public static void encode(SyncInventoryGridLayoutPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.containerId);
        ProjectYInventoryLayout.write(packet.layout, buffer);
    }

    public static SyncInventoryGridLayoutPacket decode(FriendlyByteBuf buffer) {
        return new SyncInventoryGridLayoutPacket(buffer.readVarInt(), ProjectYInventoryLayout.read(buffer));
    }

    public static void handle(SyncInventoryGridLayoutPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> {
                    ProjectYInventoryScreen.applyServerLayout(packet.containerId, packet.layout);
                    ProjectYFenceScreen.applyServerLayout(packet.containerId, packet.layout);
                }));
        context.setPacketHandled(true);
    }
}
