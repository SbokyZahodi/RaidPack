package com.example.examplemod.hideout;

import com.example.examplemod.hideout.client.HideoutClient;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

public record HideoutSnapshotPacket(UUID session, int revision, String kind, BlockPos pos,
        int roubles, boolean kitchen, boolean laptop, long kitchenRemaining,
        String kitchenError, String laptopError, List<ItemStack> order, String message,
        boolean includeCatalog, List<Offer> catalog, CompoundTag details, List<HideoutWorkshop.Armor> armors) {
    public record Offer(String id, String category, int price, ItemStack stack) { }
    public static void encode(HideoutSnapshotPacket p, FriendlyByteBuf b) {
        b.writeUUID(p.session); b.writeVarInt(p.revision); b.writeUtf(p.kind, 32); b.writeBlockPos(p.pos);
        b.writeVarInt(p.roubles); b.writeBoolean(p.kitchen); b.writeBoolean(p.laptop); b.writeVarLong(p.kitchenRemaining);
        b.writeUtf(p.kitchenError, 256); b.writeUtf(p.laptopError, 256);
        b.writeVarInt(p.order.size()); for (ItemStack stack : p.order) b.writeItem(stack);
        b.writeUtf(p.message, 256); b.writeBoolean(p.includeCatalog);
        b.writeVarInt(p.catalog.size());
        for (Offer offer : p.catalog) { b.writeUtf(offer.id, 64); b.writeUtf(offer.category, 32); b.writeVarInt(offer.price); b.writeItem(offer.stack); }
        b.writeNbt(p.details); b.writeVarInt(p.armors.size());
        for (var armor : p.armors) { b.writeVarInt(armor.slot()); b.writeItem(armor.stack()); }
    }
    public static HideoutSnapshotPacket decode(FriendlyByteBuf b) {
        UUID session = b.readUUID(); int revision = b.readVarInt(); String kind = b.readUtf(32); BlockPos pos = b.readBlockPos();
        int roubles = b.readVarInt(); boolean kitchen = b.readBoolean(), laptop = b.readBoolean(); long remaining = b.readVarLong();
        String kitchenError = b.readUtf(256), laptopError = b.readUtf(256);
        int count = bounded(b.readVarInt(), 2); List<ItemStack> order = new ArrayList<>();
        for (int i = 0; i < count; i++) order.add(b.readItem());
        String message = b.readUtf(256); boolean include = b.readBoolean();
        count = bounded(b.readVarInt(), 512); List<Offer> offers = new ArrayList<>();
        for (int i = 0; i < count; i++) offers.add(new Offer(b.readUtf(64), b.readUtf(32), b.readVarInt(), b.readItem()));
        CompoundTag details = b.readNbt();
        count = bounded(b.readVarInt(), 52); List<HideoutWorkshop.Armor> armors = new ArrayList<>();
        for (int i = 0; i < count; i++) armors.add(new HideoutWorkshop.Armor(b.readVarInt(), b.readItem()));
        return new HideoutSnapshotPacket(session, revision, kind, pos, roubles, kitchen, laptop, remaining,
                kitchenError, laptopError, List.copyOf(order), message, include, List.copyOf(offers),
                details == null ? new CompoundTag() : details, List.copyOf(armors));
    }
    static int bounded(int value, int maximum) {
        if (value < 0 || value > maximum) throw new IllegalArgumentException("Oversized hideout packet");
        return value;
    }
    public static void handle(HideoutSnapshotPacket p, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> HideoutClient.accept(p)));
        context.setPacketHandled(true);
    }
}
