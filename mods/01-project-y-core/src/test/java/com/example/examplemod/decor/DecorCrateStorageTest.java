package com.example.examplemod.decor;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import java.io.*;

/** Saved inventory migration checks without loading ItemStack or game registries. */
public final class DecorCrateStorageTest {
    public static void main(String[] args) throws IOException {
        CompoundTag original = new CompoundTag();
        original.putInt("Size", 27);
        ListTag stacks = new ListTag();
        stacks.add(stack(0, "minecraft:stone", 64));
        stacks.add(stack(26, "tacz:ammo", 43));
        original.put("Items", stacks);

        CompoundTag expanded = DecorCrateStorage.migrateItems(original);
        require(expanded.getInt("Size") == 30, "legacy NBT must expose the three additional slots");
        require(original.getInt("Size") == 27, "migration must not mutate the source NBT");
        require(expanded.getList("Items", Tag.TAG_COMPOUND).equals(stacks),
                "all item indices, counts and custom tags must remain intact");
        require(DecorCrateStorage.migrateItems(expanded).equals(expanded), "migration must be idempotent");

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.write(expanded, new DataOutputStream(bytes));
        CompoundTag reloaded = NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        require(reloaded.equals(expanded), "expanded capacity and item payloads survive serialized save/load");
        CompoundTag larger = original.copy();
        larger.putInt("Size", 54);
        require(DecorCrateStorage.migrateItems(larger).getInt("Size") == 54, "larger inventories must not be truncated");
        System.out.println("Decor crate NBT migration: capacity, item preservation and save/load passed (no game started).");
    }

    private static CompoundTag stack(int slot, String id, int count) {
        CompoundTag stack = new CompoundTag();
        stack.putInt("Slot", slot);
        stack.putString("id", id);
        stack.putByte("Count", (byte) count);
        CompoundTag payload = new CompoundTag();
        payload.putString("AmmoId", "tacz:50ae");
        payload.putString("project_y_origin", "shelter");
        stack.put("tag", payload);
        return stack;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
