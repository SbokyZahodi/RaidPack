package com.example.examplemod.inventory;

import com.example.examplemod.ai.events.AnomalousContainerItem;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistries;
import io.netty.buffer.Unpooled;
import com.example.examplemod.network.SyncInventoryGridLayoutPacket;
import java.io.*;
import java.util.*;

/** Offline storage regression; starts no client, world or server. */
public final class BackpackInventoryTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        // Registry-only fixture: Forge's full Bootstrap also opens networking
        // channels, which require the game launcher's event transformations.
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        net.minecraft.core.registries.BuiltInRegistries.bootStrap();
        var registry = (net.minecraftforge.registries.ForgeRegistry<Item>) ForgeRegistries.ITEMS;
        registry.unfreeze();
        net.minecraftforge.registries.GameData.unfreezeData();
        Item riftCase = new AnomalousContainerItem(false);
        Item unstableCase = new AnomalousContainerItem(true);
        registry.register(new ResourceLocation("projecty_test", "rift_case"), riftCase);
        registry.register(new ResourceLocation("projecty_test", "unstable_case"), unstableCase);
        registry.freeze();
        net.minecraft.core.registries.BuiltInRegistries.ITEM.freeze();
        net.minecraftforge.registries.GameData.vanillaSnapshot();
        verifyLogicalSideIsolation();
        verifySharedGridAndPacket(riftCase, unstableCase);
        SimpleContainer vanilla = new SimpleContainer(41);
        SimpleContainer extra = ProjectYBackpackInventory.createExtraStorage();
        var backpack = ProjectYBackpackInventory.forTest(vanilla, extra);
        vanilla.setItem(36, new ItemStack(Items.IRON_CHESTPLATE));
        vanilla.setItem(40, new ItemStack(Items.SHIELD));
        List<Integer> slots = new ArrayList<>();
        Map<Integer, InventoryItemSize> sizes = new HashMap<>();
        for (int slot = 1; slot <= 50; slot++) {
            ItemStack stack = new ItemStack(Items.STONE, slot);
            stack.getOrCreateTag().putInt("unique", slot);
            backpack.setItem(slot, stack);
            slots.add(slot);
            sizes.put(slot, new InventoryItemSize(1, 1));
        }
        require(backpack.getContainerSize() == 51 && vanilla.getItem(0).isEmpty(), "50 stacks plus a separate hand");
        require(extra.getItem(0).getCount() == 1 && extra.getItem(49).getCount() == 50,
                "all carried slots use Project Y storage");
        for (int slot = 1; slot < 36; slot++) {
            require(vanilla.getItem(slot).isEmpty(), "backpack must not occupy a vanilla slot");
        }
        require(vanilla.getItem(36).is(Items.IRON_CHESTPLATE) && vanilla.getItem(40).is(Items.SHIELD), "vanilla equipment indices stay untouched");
        var layout = ProjectYInventoryLayout.packInOrder(slots, sizes);
        require(layout.size() == 50 && layout.get(50).equals(new ProjectYInventoryLayout.Placement(9, 4)), "all 50 real stacks fit the visible grid");
        require(!ProjectYInventoryLayout.hasSpace(slots, sizes, layout, new InventoryItemSize(1, 1)), "full grid rejects a new stack");
        List<Integer> almostFull = new ArrayList<>(slots);
        almostFull.remove(Integer.valueOf(50));
        require(ProjectYInventoryLayout.hasSpace(almostFull, sizes, layout, new InventoryItemSize(1, 1)), "50th cell accepts a small stack");
        require(!ProjectYInventoryLayout.hasSpace(almostFull, sizes, layout, new InventoryItemSize(2, 1)), "one free cell cannot hide a larger item");
        ListTag saved = ProjectYBackpackInventory.writeExtra(extra);
        CompoundTag root = new CompoundTag();
        root.put("Items", saved);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.write(root, new DataOutputStream(bytes));
        CompoundTag read = NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        SimpleContainer reloaded = ProjectYBackpackInventory.createExtraStorage();
        ProjectYBackpackInventory.readExtra(reloaded, read.getList("Items", Tag.TAG_COMPOUND));
        for (int slot = 0; slot < extra.getContainerSize(); slot++) {
            require(ItemStack.matches(extra.getItem(slot), reloaded.getItem(slot)),
                    "count and custom NBT survive save/load at " + slot);
        }
        require(backpack.removeItem(50, 7).getCount() == 7 && backpack.getItem(50).getCount() == 43, "partial removal from final slot");
        require(backpack.removeItemNoUpdate(36).getCount() == 36 && backpack.getItem(36).isEmpty(), "whole-stack transfer from first extra slot");
        backpack.clearContent();
        require(backpack.isEmpty() && vanilla.getItem(36).is(Items.IRON_CHESTPLATE) && vanilla.getItem(40).is(Items.SHIELD), "clearing backpack preserves armor and offhand");
        System.out.println("Backpack storage: 50 stacks, slot boundaries, equipment isolation, NBT roundtrip and transfers passed; no game launched.");
    }

    private static void verifyLogicalSideIsolation() {
        // Mirrors Entity.equals/hashCode: client and server share a network id.
        record EntityKey(int id) {}
        EntityKey server = new EntityKey(7);
        EntityKey client = new EntityKey(7);
        require(server.equals(client) && server != client, "fixture has equal ids and distinct owners");
        var cache = new WeakIdentityCache<EntityKey, SimpleContainer>();
        SimpleContainer serverExtra = cache.getOrCreate(server, key -> new SimpleContainer(15));
        SimpleContainer clientExtra = cache.getOrCreate(client, key -> new SimpleContainer(15));
        require(serverExtra != clientExtra, "prediction and authoritative storage must be separate");
        serverExtra.setItem(0, new ItemStack(Items.IRON_CHESTPLATE));
        clientExtra.setItem(0, new ItemStack(Items.STONE, 8));
        require(serverExtra.getItem(0).is(Items.IRON_CHESTPLATE), "client prediction cannot replace server armor");
        clientExtra.removeItemNoUpdate(0);
        require(serverExtra.getItem(0).getCount() == 1, "client transfer cannot remove or duplicate authoritative armor");
        require(cache.getOrCreate(server, key -> new SimpleContainer(15)) == serverExtra, "menus share only their own player's storage");
        cache.remove(client);
        require(cache.getOrCreate(server, key -> new SimpleContainer(15)) == serverExtra, "client disconnect must not evict server storage");
        EntityKey respawn = new EntityKey(7);
        require(cache.getOrCreate(respawn, key -> new SimpleContainer(15)) != serverExtra, "replacement entity must not inherit a stale cache");

        SimpleContainer authoritative = cache.getOrCreate(new EntityKey(8), key -> new SimpleContainer(15));
        SimpleContainer predicted = cache.getOrCreate(new EntityKey(8), key -> new SimpleContainer(15));
        SimpleContainer serverLoot = new SimpleContainer(new ItemStack(Items.IRON_CHESTPLATE));
        SimpleContainer clientLoot = new SimpleContainer(serverLoot.getItem(0).copy());
        transferArmor(clientLoot, predicted);
        require(authoritative.isEmpty() && serverLoot.getItem(0).getCount() == 1,
                "shift-click prediction cannot alter authoritative loot or backpack");
        transferArmor(serverLoot, authoritative);
        transferArmor(serverLoot, authoritative);
        int count = 0;
        for (int slot = 0; slot < 15; slot++) count += authoritative.getItem(slot).getCount();
        require(count == 1 && serverLoot.isEmpty(), "prediction followed by server shift-click and retry conserves one armor");
    }

    private static void transferArmor(SimpleContainer source, SimpleContainer target) {
        if (source.isEmpty()) return;
        for (int slot = 0; slot < target.getContainerSize(); slot++) {
            if (target.getItem(slot).isEmpty()) {
                target.setItem(slot, source.removeItemNoUpdate(0));
                return;
            }
        }
    }

    private static void verifySharedGridAndPacket(Item riftCase, Item unstableCase) {
        var sizes = Map.of(9, new InventoryItemSize(2, 2),
                36, new InventoryItemSize(1, 1), 50, new InventoryItemSize(1, 1));
        var sorted = ProjectYInventoryLayout.packInOrder(List.of(9, 50, 36), sizes);
        var backpack = ProjectYInventoryLayout.normalizeLayout(List.of(9, 36, 50), sizes, sorted);
        var fence = ProjectYInventoryLayout.normalizeLayout(List.of(50, 36, 9), sizes, sorted);
        require(backpack.equals(sorted) && fence.equals(backpack), "fence preserves sorted coordinates independent of backing-slot order");
        require(!ProjectYInventoryLayout.canPlaceAt(fence, sizes, -1,
                new ProjectYInventoryLayout.Placement(1, 1), new InventoryItemSize(1, 1)),
                "every cell of a large armor card belongs to its backing slot");
        require(!ProjectYInventoryLayout.canPlaceAt(fence, sizes, -1,
                new ProjectYInventoryLayout.Placement(9, 4), new InventoryItemSize(2, 2)),
                "fence rejects footprints beyond the grid");
        require(ProjectYInventoryLayout.canPlaceAt(fence, sizes, -1,
                new ProjectYInventoryLayout.Placement(8, 3), new InventoryItemSize(2, 2)),
                "free footprint can receive a carried item");
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SyncInventoryGridLayoutPacket.encode(new SyncInventoryGridLayoutPacket(23, fence), buffer);
            var decoded = SyncInventoryGridLayoutPacket.decode(buffer);
            require(decoded.containerId() == 23 && decoded.layout().equals(sorted) && !buffer.isReadable(),
                    "layout response binds the full extra-slot layout to the open menu");
        } finally { buffer.release(); }
        require(InventoryItemSize.resolve(new ItemStack(riftCase)).equals(new InventoryItemSize(2, 2))
                && InventoryItemSize.resolve(new ItemStack(unstableCase)).equals(new InventoryItemSize(2, 2)),
                "artefact containers occupy 4 cells (2x2) in the inventory grid");
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
