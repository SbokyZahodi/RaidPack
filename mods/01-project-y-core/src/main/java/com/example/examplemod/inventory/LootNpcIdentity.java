package com.example.examplemod.inventory;

import com.example.examplemod.simulation.api.Faction;
import net.minecraft.network.FriendlyByteBuf;

import java.util.Objects;

/** Server-owned NPC labels accompanying the loot menu's faction and rank. */
public record LootNpcIdentity(Faction faction, String rankTitle, int rankTier) {
    public LootNpcIdentity {
        Objects.requireNonNull(faction, "faction");
        rankTitle = Objects.requireNonNull(rankTitle, "rankTitle").trim();
        if (rankTitle.length() > 64 || rankTier < 0 || rankTier > 4) {
            throw new IllegalArgumentException("Invalid NPC rank presentation");
        }
    }

    /** Missing tails belong to ordinary containers or older menu open data. */
    public static LootNpcIdentity readOptional(FriendlyByteBuf buffer) {
        if (!buffer.isReadable() || !buffer.readBoolean()) return null;
        return new LootNpcIdentity(Faction.parse(buffer.readUtf(32)),
                buffer.readUtf(64), buffer.readVarInt());
    }

    public static void writeOptional(FriendlyByteBuf buffer, LootNpcIdentity identity) {
        buffer.writeBoolean(identity != null);
        if (identity == null) return;
        buffer.writeUtf(identity.faction.id(), 32);
        buffer.writeUtf(identity.rankTitle, 64);
        buffer.writeVarInt(identity.rankTier);
    }
}
