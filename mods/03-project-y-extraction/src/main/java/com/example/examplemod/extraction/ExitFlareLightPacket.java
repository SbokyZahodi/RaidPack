package com.example.examplemod.extraction;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

/** Personal light sources and flare stick blocks selected by the server alongside the exit particles. */
public record ExitFlareLightPacket(ResourceLocation dimension, List<BlockPos> sources, List<BlockPos> sticks) {
    public static final int MAX_SOURCES = 2;

    public ExitFlareLightPacket {
        sources = List.copyOf(sources);
        sticks = List.copyOf(sticks);
        if (sources.size() > MAX_SOURCES || sticks.size() > MAX_SOURCES) {
            throw new IllegalArgumentException("Too many flare signals");
        }
    }

    public static void encode(ExitFlareLightPacket packet, FriendlyByteBuf buffer) {
        buffer.writeResourceLocation(packet.dimension());
        buffer.writeCollection(packet.sources(), FriendlyByteBuf::writeBlockPos);
        buffer.writeCollection(packet.sticks(), FriendlyByteBuf::writeBlockPos);
    }

    public static ExitFlareLightPacket decode(FriendlyByteBuf buffer) {
        ResourceLocation dimension = buffer.readResourceLocation();
        int count = buffer.readVarInt();
        if (count < 0 || count > MAX_SOURCES) throw new IllegalArgumentException("Invalid flare light count");
        var sources = new java.util.ArrayList<BlockPos>(count);
        for (int index = 0; index < count; index++) sources.add(buffer.readBlockPos());
        int stickCount = buffer.readVarInt();
        if (stickCount < 0 || stickCount > MAX_SOURCES) throw new IllegalArgumentException("Invalid flare stick count");
        var sticks = new java.util.ArrayList<BlockPos>(stickCount);
        for (int index = 0; index < stickCount; index++) sticks.add(buffer.readBlockPos());
        return new ExitFlareLightPacket(dimension, sources, sticks);
    }

    public static void handle(ExitFlareLightPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ExitFlareLightClient.accept(packet)));
        context.setPacketHandled(true);
    }
}
