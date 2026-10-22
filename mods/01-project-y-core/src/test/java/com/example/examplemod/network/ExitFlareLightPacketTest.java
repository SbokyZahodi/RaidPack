package com.example.examplemod.network;

import com.example.examplemod.extraction.ExitFlareLightPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Offline checks for personal exit positions, dimension isolation and bounded decoding. */
public final class ExitFlareLightPacketTest {
    public static void main(String[] args) {
        ResourceLocation dimension = new ResourceLocation("minecraft", "overworld");
        List<BlockPos> positions = List.of(new BlockPos(-5159, 72, 2458), new BlockPos(17, -60, -31));
        List<BlockPos> sticks = List.of(new BlockPos(-5159, 71, 2458), new BlockPos(17, -61, -31));
        for (int count = 0; count <= ExitFlareLightPacket.MAX_SOURCES; count++) {
            var packet = new ExitFlareLightPacket(dimension, positions.subList(0, count), sticks.subList(0, count));
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                ExitFlareLightPacket.encode(packet, buffer);
                if (!packet.equals(ExitFlareLightPacket.decode(buffer)) || buffer.isReadable()) {
                    throw new AssertionError("Flare positions or dimension changed in transit");
                }
            } finally {
                buffer.release();
            }
        }
        var mutable = new ArrayList<>(positions);
        var mutableSticks = new ArrayList<>(sticks);
        var snapshot = new ExitFlareLightPacket(dimension, mutable, mutableSticks);
        mutable.clear();
        mutableSticks.clear();
        if (!snapshot.sources().equals(positions)) throw new AssertionError("Snapshot list is mutable");
        if (!snapshot.sticks().equals(sticks)) throw new AssertionError("Snapshot stick list is mutable");
        for (int count : new int[]{-1, 3, Integer.MAX_VALUE}) {
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                buffer.writeResourceLocation(dimension);
                buffer.writeVarInt(count);
                try {
                    ExitFlareLightPacket.decode(buffer);
                    throw new AssertionError("Unbounded flare light count accepted: " + count);
                } catch (IllegalArgumentException expected) {
                    // Reject malformed counts before allocating or reading position data.
                }
            } finally {
                buffer.release();
            }
        }
        for (int count : new int[]{-1, 3, Integer.MAX_VALUE}) {
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                buffer.writeResourceLocation(dimension);
                buffer.writeVarInt(0);
                buffer.writeVarInt(count);
                try {
                    ExitFlareLightPacket.decode(buffer);
                    throw new AssertionError("Unbounded flare stick count accepted: " + count);
                } catch (IllegalArgumentException expected) {
                    // Reject malformed counts before allocating or reading position data.
                }
            } finally {
                buffer.release();
            }
        }
        System.out.println("Personal flare packet: positions, empty snapshot, dimension and count bounds passed; no game started.");
    }
}
