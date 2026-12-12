package com.raidpack.network;

import com.raidpack.achievement.AchievementCatalog;
import com.raidpack.achievement.AchievementState;
import com.raidpack.client.AchievementClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/** Full read-only snapshot of a character's achievement progress for the PDA. */
public record SyncAchievementsPacket(Map<String, AchievementState.Entry> entries, int extractionStreak) {
    private static final int MAX_ENTRIES = 128;

    public SyncAchievementsPacket {
        entries = entries == null ? Map.of() : Map.copyOf(entries);
        extractionStreak = Math.max(0, extractionStreak);
    }

    public static SyncAchievementsPacket fromState(AchievementState state) {
        return new SyncAchievementsPacket(state.entries(), state.extractionStreak());
    }

    public static void encode(SyncAchievementsPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.extractionStreak());
        buffer.writeVarInt(packet.entries().size());
        for (Map.Entry<String, AchievementState.Entry> row : packet.entries().entrySet()) {
            buffer.writeUtf(row.getKey(), 64);
            buffer.writeVarInt(row.getValue().progress());
            buffer.writeVarInt(row.getValue().unlockedTier());
            buffer.writeVarLong(row.getValue().unlockedAtMillis());
        }
    }

    public static SyncAchievementsPacket decode(FriendlyByteBuf buffer) {
        int streak = Math.max(0, buffer.readVarInt());
        int count = Math.max(0, Math.min(MAX_ENTRIES, buffer.readVarInt()));
        Map<String, AchievementState.Entry> map = new LinkedHashMap<>(count);
        for (int i = 0; i < count; i++) {
            String id = buffer.readUtf(64);
            int progress = Math.max(0, buffer.readVarInt());
            int tier = Math.max(0, buffer.readVarInt());
            long unlockedAt = Math.max(0L, buffer.readVarLong());
            if (AchievementCatalog.find(id) != null) {
                map.put(id, new AchievementState.Entry(progress, tier, unlockedAt));
            }
        }
        return new SyncAchievementsPacket(map, streak);
    }

    public static void handle(SyncAchievementsPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> AchievementClient.accept(packet.entries(), packet.extractionStreak())));
        context.setPacketHandled(true);
    }
}
