package com.example.examplemod.inventory;

import com.example.examplemod.decor.DecorCrateStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/** Search interruption and persistence checks without starting a world or client. */
public final class LootSearchSessionTest {
    public static void main(String[] args) throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        var bootstrapped = net.minecraft.server.Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        net.minecraft.core.registries.BuiltInRegistries.bootStrap();
        net.minecraftforge.registries.GameData.vanillaSnapshot();
        UUID player = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        CompoundTag history = new CompoundTag();
        require(!LootSearchHistory.isSearched(history, player), "first open requires searching");
        require(history.isEmpty(), "opening must not persist completion");

        int[] commits = {0};
        LootSearchSession interrupted = new LootSearchSession(100, LootContainerKind.CRATE, 6, () -> {
            commits[0]++;
            LootSearchHistory.markSearched(history, player);
        });
        require(!interrupted.complete(101), "premature completion is rejected");
        interrupted.cancel();
        require(!interrupted.complete(500), "cancelled session rejects even delayed completion messages");
        require(!LootSearchHistory.isSearched(history, player), "interruption leaves history unfinished");
        // A later opening gets its own start time.
        LootSearchSession reopened = new LootSearchSession(200, LootContainerKind.CRATE, 6, () -> {
            commits[0]++;
            LootSearchHistory.markSearched(history, player);
        });
        int duration = LootSearchSession.durationTicks(LootContainerKind.CRATE, 6);
        require(!reopened.complete(200 + duration - 1), "old elapsed time cannot complete a reopened search");
        require(reopened.complete(200 + duration), "full uninterrupted search completes");
        require(!reopened.complete(300) && commits[0] == 1, "completion is idempotent");
        require(LootSearchHistory.isSearched(history.copy(), player), "completion persists in NBT");
        require(!LootSearchHistory.isSearched(history, other), "history belongs to the searching player");

        require(LootSearchSession.durationTicks(LootContainerKind.CRATE, 0) == 10,
                "empty crate completes after the short beat");
        require(LootSearchSession.durationTicks(LootContainerKind.CRATE, 1) == 23,
                "crate profile length");
        require(LootSearchSession.durationTicks(LootContainerKind.BACKPACK, 1) == 25,
                "backpack profile length");
        require(LootSearchSession.durationTicks(LootContainerKind.BODY, 1) == 33,
                "body profile length");
        require(LootSearchSession.durationTicks(LootContainerKind.SAFE, 1) == 36,
                "safe profile length");
        require(LootSearchSession.durationTicks(LootContainerKind.MUTANT, 1) == 44,
                "mutant profile length");
        require(LootSearchSession.durationTicks(null, 1) == 23,
                "missing profile data falls back to a crate");
        for (LootContainerKind kind : LootContainerKind.values()) {
            require(LootContainerKind.fromWire(kind.wireId()) == kind,
                    "wire id survives menu transfer: " + kind);
        }
        require(LootContainerKind.derive(true, null) == LootContainerKind.MUTANT,
                "skinning legacy data opens as a mutant");
        require(LootContainerKind.derive(false, null) == LootContainerKind.CRATE,
                "ordinary legacy data opens as a crate");
        require(LootContainerKind.derive(false,
                        new LootNpcIdentity(com.example.examplemod.simulation.api.Faction.STALKER, "", 0))
                        == LootContainerKind.BODY,
                "an NPC identity opens as a body");

        DecorCrateStorage storage = new DecorCrateStorage();
        BlockPos pos = new BlockPos(1, 2, 3);
        require(!storage.isSearched(pos, player) && !storage.hasHistory(pos), "untouched crate");
        storage.getOrCreate(pos, DecorCrateStorage.CRATE_SLOTS);
        storage.markOpened(pos);
        require(storage.hasHistory(pos), "interrupted empty crate must not regenerate loot");
        require(!storage.isSearched(pos, player), "opening a crate does not finish its search");
        storage = DecorCrateStorage.load(storage.save(new CompoundTag()));
        require(storage.hasHistory(pos) && !storage.isSearched(pos, player),
                "interruption survives save/load without rerolling or completing the search");
        storage.markSearched(pos, player);
        storage = DecorCrateStorage.load(storage.save(new CompoundTag()));
        require(storage.isSearched(pos, player) && !storage.isSearched(pos, other), "crate completion is per player");
        storage.clearSearchHistory(pos);
        require(!storage.hasHistory(pos) && !storage.isSearched(pos, player), "new raid resets both states");
        System.out.println("Loot search: interruption, restart, server timing, one-shot completion, per-player history and no loot reroll passed; no game started.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
