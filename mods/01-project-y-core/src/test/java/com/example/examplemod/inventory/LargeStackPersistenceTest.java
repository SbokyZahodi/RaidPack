package com.example.examplemod.inventory;

import com.example.examplemod.network.SyncBackpackExtraPacket;
import io.netty.buffer.Unpooled;
import java.io.*;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Real NBT, legacy migration and backpack packet roundtrips; no world or game launch. */
public final class LargeStackPersistenceTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        net.minecraft.core.registries.BuiltInRegistries.bootStrap();
        net.minecraftforge.registries.GameData.vanillaSnapshot();
        for (int count : new int[]{1, 44, 64, 127, 128, 129, 200, 255, 256, 299, 300}) {
            // Serialization is independent of the item's configured stack limit.
            // A vanilla item avoids loading TaCZ's client/rendering registries.
            ItemStack stack = new ItemStack(Items.STONE, count);
            stack.getOrCreateTag().putString("AmmoId", "tacz:545x39");
            CompoundTag saved = stack.save(new CompoundTag());
            require(saved.contains("Count", Tag.TAG_INT), "Count must be an integer");
            require(ItemStack.matches(stack, ItemStack.of(roundtrip(saved))), "NBT count/tag roundtrip: " + count);
            for (int slot : new int[]{0, 9, 35, 36, 50}) verifyStorage(stack, slot);
            verifyPacket(stack, true);
            verifyPacket(stack, false);
            verifyBackpackExtraPacket(stack);
        }
        for (int count : new int[]{1, 64, 127}) {
            CompoundTag legacy = new ItemStack(Items.STONE).save(new CompoundTag());
            legacy.putByte("Count", (byte) count);
            require(ItemStack.of(roundtrip(legacy)).getCount() == count, "Legacy byte count: " + count);
        }
        verifyMigration();
        System.out.println("Large stacks passed: 127/128/255/256/300 boundaries, vanilla and extra slots, NBT, legacy saves, mixed/empty packets and exact tags; no game started.");
    }

    private static void verifyStorage(ItemStack stack, int slot) throws Exception {
        Inventory vanilla = new Inventory(null);
        var extra = ProjectYBackpackInventory.createExtraStorage();
        var backpack = ProjectYBackpackInventory.forTest(vanilla, extra);
        backpack.setItem(slot, stack.copy());
        require(ItemStack.matches(stack, backpack.getItem(slot)), "Insertion truncated slot " + slot);
        CompoundTag root = new CompoundTag();
        root.put("Inventory", vanilla.save(new ListTag()));
        root.put("Extra", ProjectYBackpackInventory.writeExtra(extra));
        root = roundtrip(root);
        Inventory restoredVanilla = new Inventory(null);
        restoredVanilla.load(root.getList("Inventory", Tag.TAG_COMPOUND));
        var restoredExtra = ProjectYBackpackInventory.createExtraStorage();
        ProjectYBackpackInventory.readExtra(restoredExtra, root.getList("Extra", Tag.TAG_COMPOUND));
        var restored = ProjectYBackpackInventory.forTest(restoredVanilla, restoredExtra);
        require(ItemStack.matches(stack, restored.getItem(slot)), "Reload truncated slot " + slot + ", count " + stack.getCount());
        require(new net.minecraft.world.inventory.Slot(restored, slot, 0, 0).getMaxStackSize(stack) == 64,
                "Normal items still obey their own stack limit");
    }

    private static void verifyPacket(ItemStack stack, boolean shareTag) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeItemStack(stack, shareTag);
            buffer.writeItem(ItemStack.EMPTY);
            buffer.writeItem(new ItemStack(Items.APPLE, 3));
            buffer.writeInt(0x12345678);
            require(ItemStack.matches(stack, buffer.readItem()), "Packet count/tag roundtrip: " + stack.getCount());
            require(buffer.readItem().isEmpty(), "Empty packet stack");
            require(buffer.readItem().getCount() == 3, "Following packet stack");
            require(buffer.readInt() == 0x12345678 && !buffer.isReadable(), "Packet framing");
        } finally { buffer.release(); }
    }

    private static void verifyBackpackExtraPacket(ItemStack stack) {
        ItemStack[] stacks = new ItemStack[ProjectYBackpackInventory.BACKPACK_SLOTS];
        stacks[0] = ItemStack.EMPTY;
        stacks[49] = stack.copy();
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SyncBackpackExtraPacket.encode(new SyncBackpackExtraPacket(stacks), buffer);
            SyncBackpackExtraPacket decoded = SyncBackpackExtraPacket.decode(buffer);
            require(decoded.stacks().length == stacks.length, "Extra packet slot count");
            for (int slot = 0; slot < stacks.length; slot++) {
                ItemStack expected = stacks[slot];
                require(expected == null ? decoded.stacks()[slot] == null
                                : decoded.stacks()[slot] != null && ItemStack.matches(expected, decoded.stacks()[slot]),
                        "Backpack packet update at slot " + slot);
            }
            require(!buffer.isReadable(), "Extra packet framing");
        } finally { buffer.release(); }
    }

    private static void verifyMigration() throws IOException {
        Inventory vanilla = new Inventory(null);
        ItemStack held = new ItemStack(Items.CROSSBOW);
        held.getOrCreateTag().putString("project_y_active", "drawn");
        vanilla.setItem(0, held);
        vanilla.setItem(36, new ItemStack(Items.IRON_BOOTS));
        vanilla.setItem(40, new ItemStack(Items.SHIELD));
        ListTag legacy = new ListTag();
        for (int slot = 1; slot < 51; slot++) {
            ItemStack stack = new ItemStack(Items.STONE, 300);
            stack.getOrCreateTag().putInt("origin", slot);
            if (slot < 36) {
                vanilla.setItem(slot, stack);
            } else {
                CompoundTag entry = stack.save(new CompoundTag());
                entry.putInt("Slot", slot - 36);
                legacy.add(entry);
            }
        }
        CompoundTag data = new CompoundTag();
        data.put("project_y_backpack_extra", legacy);
        var storage = ProjectYBackpackInventory.createExtraStorage();
        data = roundtrip(data);
        ProjectYBackpackInventory.migrateLegacy(vanilla, storage, data);
        ProjectYBackpackInventory.migrateLegacy(vanilla, storage, data);
        var reloaded = ProjectYBackpackInventory.createExtraStorage();
        ProjectYBackpackInventory.migrateLegacy(vanilla, reloaded, roundtrip(data));
        for (int slot = 1; slot < 51; slot++) {
            ItemStack stack = reloaded.getItem(slot - 1);
            require(stack.getCount() == 300 && stack.getOrCreateTag().getInt("origin") == slot,
                    "Migration preserves the exact stack and logical slot " + slot);
            if (slot < 36) {
                require(vanilla.getItem(slot).isEmpty(), "Migration clears the original carried slot " + slot);
            }
        }
        require(vanilla.getItem(0) == held && vanilla.getItem(36).is(Items.IRON_BOOTS)
                && vanilla.getItem(40).is(Items.SHIELD), "Migration retains the live hand, armor and offhand");
        require(!data.contains("project_y_backpack_extra"), "Legacy list is removed from the updated save");
    }

    private static CompoundTag roundtrip(CompoundTag tag) throws IOException {
        var bytes = new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag, bytes);
        return NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()));
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
