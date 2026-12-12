package com.raidpack.builder;

import com.raidpack.ExampleMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
// import net.minecraftforge.fml.common.Mod; // временно отключено вместе с подпиской выше
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.network.*;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.*;
import java.util.function.Supplier;

/** Separate domain channel. Every action checks operator permissions and job ownership. */
// TEMPORARILY DISABLED (2026-12-09): строительный модуль отключён по просьбе пользователя.
// Раскомментировать две строки ниже и вернуть импорт Mod, чтобы включить обратно.
// @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class BuilderNetwork {
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(ExampleMod.MODID, "builder"), () -> "1", "1"::equals, "1"::equals);
    public record Row(int id, String title, String state, String detail, String location, int changes, long createdAt, long finishedAt) { }
    public record Action(String action, int id) { }
    public record Snapshot(List<Row> rows) { }
    private BuilderNetwork() { }
    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    @SubscribeEvent
    public static void setup(FMLCommonSetupEvent event) {
        CHANNEL.registerMessage(0, Action.class, (p,b) -> { b.writeUtf(p.action, 16); b.writeVarInt(p.id); },
                b -> new Action(b.readUtf(16), b.readVarInt()), BuilderNetwork::handleAction, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(1, Snapshot.class, BuilderNetwork::encode, BuilderNetwork::decode,
                BuilderNetwork::handleSnapshot, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }
    public static void action(String action, int id) { CHANNEL.sendToServer(new Action(action, id)); }
    static void send(ServerPlayer player, List<Row> rows) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Snapshot(rows));
    }
    private static String cut(String text, int limit) { return text.length() <= limit ? text : text.substring(0, limit); }
    private static void encode(Snapshot snapshot, FriendlyByteBuf b) {
        b.writeVarInt(snapshot.rows.size());
        for (Row row : snapshot.rows) {
            b.writeVarInt(row.id); b.writeUtf(cut(row.title, 4000), 4000); b.writeUtf(row.state, 16);
            b.writeUtf(cut(row.detail, 2000), 2000); b.writeUtf(cut(row.location, 256), 256);
            b.writeVarInt(row.changes); b.writeLong(row.createdAt); b.writeLong(row.finishedAt);
        }
    }
    private static Snapshot decode(FriendlyByteBuf b) {
        int count = b.readVarInt();
        if (count < 0 || count > 32) throw new IllegalArgumentException("Invalid builder history size");
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) rows.add(new Row(b.readVarInt(), b.readUtf(4000), b.readUtf(16), b.readUtf(2000),
                b.readUtf(256), b.readVarInt(), b.readLong(), b.readLong()));
        return new Snapshot(List.copyOf(rows));
    }
    private static void handleAction(Action packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player == null) return;
            if (!player.hasPermissions(2)) { send(player, List.of()); return; }
            try {
                switch (packet.action) {
                    case "refresh" -> BuilderService.sync(player);
                    case "apply" -> BuilderService.apply(player, packet.id);
                    case "cancel" -> BuilderService.cancel(player, packet.id);
                    case "undo" -> BuilderService.undo(player, packet.id);
                    default -> throw new IllegalArgumentException(tr("g3.builder.unknown_action"));
                }
            } catch (RuntimeException error) {
                player.sendSystemMessage(Component.literal("[AI Builder] " + error.getMessage()));
                BuilderService.sync(player);
            }
        });
        context.setPacketHandled(true);
    }
    private static void handleSnapshot(Snapshot packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.raidpack.builder.client.BuilderClient.receive(packet.rows)));
        context.setPacketHandled(true);
    }
}
