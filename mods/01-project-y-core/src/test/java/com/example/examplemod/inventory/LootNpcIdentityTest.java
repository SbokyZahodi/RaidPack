package com.example.examplemod.inventory;

import com.example.examplemod.simulation.api.Faction;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

/** Offline compatibility checks for NPC labels appended to loot opening data. */
public final class LootNpcIdentityTest {
    public static void main(String[] args) {
        FriendlyByteBuf legacy = buffer();
        try {
            check(LootNpcIdentity.readOptional(legacy) == null, "Legacy container has no NPC labels");
            legacy.writeBoolean(false); // Existing corpse skinning flag.
            check(!legacy.readBoolean(), "Skinning flag stays separate from identity");
            check(LootNpcIdentity.readOptional(legacy) == null, "Old corpse tail stays readable");
        } finally {
            legacy.release();
        }

        FriendlyByteBuf ordinary = buffer();
        try {
            LootNpcIdentity.writeOptional(ordinary, null);
            check(LootNpcIdentity.readOptional(ordinary) == null && !ordinary.isReadable(),
                    "Ordinary containers carry no invented NPC labels");
        } finally {
            ordinary.release();
        }

        String[] ranks = {"", "Новичок", "Опытный", "Ветеран", "Мастер"};
        for (Faction faction : Faction.values()) {
            for (int tier = 0; tier < ranks.length; tier++) {
                LootNpcIdentity identity = new LootNpcIdentity(faction, ranks[tier], tier);
                FriendlyByteBuf data = buffer();
                try {
                    // Preserve both search modes before the appended identity.
                    data.writeBoolean(tier % 2 == 0);
                    LootNpcIdentity.writeOptional(data, identity);
                    check(data.readBoolean() == (tier % 2 == 0), "Search mode changed in transit");
                    check(identity.equals(LootNpcIdentity.readOptional(data)) && !data.isReadable(),
                            "Faction and Cyrillic rank must survive opening the menu: " + identity);
                } finally {
                    data.release();
                }
            }
        }
        System.out.println("Loot NPC identity: legacy tails, ordinary containers, factions and ranks passed; no game started.");
    }

    private static FriendlyByteBuf buffer() {
        return new FriendlyByteBuf(Unpooled.buffer());
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
