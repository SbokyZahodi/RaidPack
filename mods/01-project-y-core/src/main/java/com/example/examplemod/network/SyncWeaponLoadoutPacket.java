package com.example.examplemod.network;

import com.example.examplemod.client.WeaponHudClient;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server push of the Project Y active slots (weapons plus quick slots) plus
 * the drawn-item tracking, so the field HUD can show the loadout without
 * opening the inventory menu.
 */
public record SyncWeaponLoadoutPacket(ItemStack[] stored, int activeSlot,
                                      int activeInventorySlot) {
    public static void encode(SyncWeaponLoadoutPacket packet, FriendlyByteBuf buffer) {
        buffer.writeByte(packet.stored.length);
        for (ItemStack stack : packet.stored) {
            buffer.writeItem(stack);
        }
        buffer.writeByte(packet.activeSlot);
        buffer.writeByte(packet.activeInventorySlot);
    }

    public static SyncWeaponLoadoutPacket decode(FriendlyByteBuf buffer) {
        int count = buffer.readUnsignedByte();
        ItemStack[] stored = new ItemStack[ProjectYWeaponLoadout.SLOT_COUNT];
        for (int slot = 0; slot < stored.length; slot++) {
            stored[slot] = slot < count ? buffer.readItem() : ItemStack.EMPTY;
        }
        return new SyncWeaponLoadoutPacket(stored,
                buffer.readByte(), buffer.readByte());
    }

    public ItemStack storedStack(int slot) {
        return slot >= 0 && slot < stored.length ? stored[slot] : ItemStack.EMPTY;
    }

    public static void handle(SyncWeaponLoadoutPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> WeaponHudClient.acceptSync(packet)));
        context.setPacketHandled(true);
    }
}
