package com.raidpack.decor;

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
        require(expanded.getInt("Size") == 27, "legacy size survives until typed access");
        require(original.getInt("Size") == 27, "migration must not mutate the source NBT");
        require(expanded.getList("Items", Tag.TAG_COMPOUND).equals(stacks),
                "all item indices, counts and custom tags must remain intact");
        require(DecorCrateStorage.migrateItems(expanded).equals(expanded), "migration must be idempotent");

        CompoundTag small = original.copy();
        small.putInt("Size", 18);
        small.put("Items", new ListTag());
        require(DecorCrateStorage.migrateItems(small).getInt("Size") == 18, "small capacity persists");
        ByteArrayOutputStream smallBytes = new ByteArrayOutputStream();
        NbtIo.write(small, new DataOutputStream(smallBytes));
        require(NbtIo.read(new DataInputStream(new ByteArrayInputStream(smallBytes.toByteArray()))).equals(small),
                "small capacity survives NBT roundtrip");
        require(DecorCrateStorage.resolvedSize(27, 30, false) == 30, "old crates grow");
        require(DecorCrateStorage.resolvedSize(30, 18, true) == 18, "empty crates shrink");
        require(DecorCrateStorage.resolvedSize(30, 18, false) == 30, "occupied crates never shrink");
        CompoundTag misplaced = original.copy();
        misplaced.putInt("Size", 18);
        require(DecorCrateStorage.migrateItems(misplaced).getInt("Size") == 27, "highest item index protected");
        require(CrateCapacity.forId("other:sfz_bingxiang") == 30, "namespace must match");
        require(CrateCapacity.forId("zcraft_decorations:sfz_lengdongcang") == 72, "freezer capacity");

        CompoundTag unusual = original.copy();
        unusual.putInt("Size", 5000);
        require(DecorCrateStorage.migrateItems(unusual).getInt("Size") == 5000, "positive saved size preserved");
        CompoundTag badSlot = small.copy();
        ListTag invalidEntries = new ListTag();
        CompoundTag invalid = stack(com.raidpack.inventory.LootGridLayout.MAX_CAPACITY - 1, "minecraft:stone", 1);
        invalid.putString("Slot", Integer.toString(com.raidpack.inventory.LootGridLayout.MAX_CAPACITY - 1));
        invalidEntries.add(invalid);
        invalidEntries.add(stack(com.raidpack.inventory.LootGridLayout.MAX_CAPACITY, "minecraft:stone", 1));
        badSlot.put("Items", invalidEntries);
        require(DecorCrateStorage.migrateItems(badSlot).getInt("Size") == 18, "invalid and unsupported indices ignored");
        require(DecorCrateStorage.migrateItems(badSlot).getList("Items", Tag.TAG_COMPOUND).equals(invalidEntries),
                "unsupported payload remains intact");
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
