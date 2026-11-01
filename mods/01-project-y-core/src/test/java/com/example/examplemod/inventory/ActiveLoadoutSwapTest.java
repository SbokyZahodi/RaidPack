package com.example.examplemod.inventory;

import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.nbt.GunItemDataAccessor;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.ForgeRegistries;
import sun.misc.Unsafe;

/** Real loadout operations on inert memory fixtures; no game, world or UI is started. */
public final class ActiveLoadoutSwapTest {
    private static final String MARKER = "project_y_active_weapon";
    private static Item gunItem;

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        net.minecraft.core.registries.BuiltInRegistries.bootStrap();
        var itemRegistry = (net.minecraftforge.registries.ForgeRegistry<Item>) ForgeRegistries.ITEMS;
        itemRegistry.unfreeze();
        net.minecraftforge.registries.GameData.unfreezeData();
        gunItem = new TestGun();
        ForgeRegistries.ITEMS.register(new ResourceLocation("projecty_test", "gun"), gunItem);
        itemRegistry.freeze();
        net.minecraft.core.registries.BuiltInRegistries.ITEM.freeze();
        net.minecraftforge.registries.GameData.vanillaSnapshot();

        for (int slot = ProjectYWeaponLoadout.QUICK_SLOT_START;
             slot < ProjectYWeaponLoadout.SLOT_COUNT; slot++) {
            verifyRepeatedSwap(slot, stack(Items.APPLE, 2, "army_medkit"),
                    stack(Items.BREAD, 1, "ai_medkit"), stack(Items.CLOCK, 1, "watch"));
        }
        for (int slot = 0; slot < ProjectYWeaponLoadout.WEAPON_SLOT_COUNT; slot++) {
            verifyRepeatedSwap(slot, gun("colt", 7), gun("sks", 10), gun("ak", 23));
        }
        verifyMovedHandCell();
        verifyRejectedSwap();
        verifyMenuExchanges();
        verifyExactSplit();
        System.out.println("Active loadout swaps: all 9 slots, repeated swaps, exact counts/NBT, "
                + "token tracking, moved hand cell, persistence and rejection passed; no game launched.");
    }

    private static void verifyRepeatedSwap(int slot, ItemStack original,
                                           ItemStack first, ItemStack second) throws Exception {
        FixturePlayer player = fixture();
        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        loadout.setItem(slot, original);
        require(loadout.drawToMainHand(player, slot), "draw initial slot " + slot);
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        backpack.setItem(9, first.copy());
        backpack.setItem(50, second.copy());

        swapFromBackpack(player, loadout, slot, 9, original, first);
        swapFromBackpack(player, loadout, slot, 50, first, second);
        for (int repeat = 0; repeat < 10; repeat++) {
            ItemStack before = withoutMarker(backpack.getItem(0));
            ItemStack next = backpack.getItem(9).copy();
            swapFromBackpack(player, loadout, slot, 9, before, next);
        }
        require(total(backpack) == original.getCount() + first.getCount() + second.getCount(),
                "repeated swapping conserves all item counts in slot " + slot);
        require(loadout.getItem(slot).isEmpty(), "active card has no second stored copy");

        ProjectYWeaponLoadout reloaded = ProjectYWeaponLoadout.loadFor(player);
        require(reloaded.getActiveSlot() == slot && reloaded.isActiveWeaponAt(0),
                "saved active token still resolves after reload");
        ItemStack live = withoutMarker(backpack.getItem(0));
        require(ItemStack.matches(reloaded.takeForMenu(player, slot), live),
                "cursor pickup returns the exact live item");
        require(backpack.getItem(0).isEmpty() && reloaded.getActiveSlot() == -1,
                "cursor pickup clears the physical hand and tracking");
    }

    private static void swapFromBackpack(FixturePlayer player, ProjectYWeaponLoadout loadout,
                                         int slot, int sourceCell,
                                         ItemStack expectedDisplaced, ItemStack expectedLive) {
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        ItemStack incoming = backpack.getItem(sourceCell);
        ItemStack incomingBefore = incoming.copy();
        String oldToken = backpack.getItem(0).getOrCreateTag().getString(MARKER);
        ItemStack displaced = loadout.swapActiveForMenu(player, slot, incoming);
        require(ItemStack.matches(displaced, expectedDisplaced), "displaced item/count/NBT preserved");
        require(ItemStack.matches(incoming, incomingBefore), "loadout swap leaves source to menu caller");
        backpack.setItem(sourceCell, displaced); // Same ownership transfer as equipFromInventory.
        require(ItemStack.matches(withoutMarker(backpack.getItem(0)), expectedLive),
                "replacement must actually reach the physical hand, slot " + slot);
        require(loadout.isActiveWeaponAt(0), "new token locates the replacement");
        require(!oldToken.equals(backpack.getItem(0).getOrCreateTag().getString(MARKER)),
                "replacement has a new active token");
        require(!displaced.getOrCreateTag().contains(MARKER), "returned stack has no active marker");
    }

    private static void verifyMovedHandCell() throws Exception {
        FixturePlayer player = fixture();
        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        loadout.setItem(2, stack(Items.APPLE, 2, "original"));
        loadout.drawToMainHand(player, 2);
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        backpack.setItem(50, backpack.removeItemNoUpdate(0));
        ItemStack replacement = stack(Items.CLOCK, 1, "replacement");
        ItemStack displaced = loadout.swapActiveForMenu(player, 2, replacement);
        require(displaced.getCount() == 2 && backpack.getItem(0).isEmpty(), "moved source is not duplicated");
        require(ItemStack.matches(withoutMarker(backpack.getItem(50)), replacement), "swap follows token into extra storage");
        require(loadout.getActiveInventorySlot() == 50 && loadout.isActiveWeaponAt(50), "tracking follows resolved cell");
        require(ProjectYWeaponLoadout.loadFor(player).isActiveWeaponAt(50), "resolved cell persists");
    }

    private static void verifyRejectedSwap() throws Exception {
        FixturePlayer player = fixture();
        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        loadout.setItem(2, stack(Items.APPLE, 2, "original"));
        loadout.drawToMainHand(player, 2);
        ItemStack before = player.getInventory().getItem(0).copy();
        require(loadout.swapActiveForMenu(player, 0, gun("sks", 10)).isEmpty(), "inactive target rejects active swap");
        require(loadout.swapActiveForMenu(player, 2, new ItemStack(Items.IRON_CHESTPLATE)).isEmpty(), "quick slot rejects armor");
        require(loadout.swapActiveForMenu(player, 2, ItemStack.EMPTY).isEmpty(), "empty replacement is rejected");
        require(ItemStack.matches(before, player.getInventory().getItem(0)) && loadout.isActiveWeaponAt(0),
                "rejected operations preserve the live stack and token");
    }

    private static void verifyMenuExchanges() throws Exception {
        FixturePlayer player = fixture();
        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        ProjectYArmorStorage armor = ProjectYArmorStorage.loadFor(player);
        ProjectYInventoryMenu menu = menuFixture(player, loadout, backpack, armor);
        int primary = ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT;
        int secondary = ProjectYInventoryMenu.SECONDARY_WEAPON_SLOT;
        int quick = ProjectYInventoryMenu.QUICK_SLOT_START;
        ItemStack first = gun("first", 7);
        ItemStack second = gun("second", 23);
        loadout.setItem(0, first.copy());
        loadout.setItem(1, second.copy());
        require(menu.equipFromInventory(player, primary, secondary), "weapon cards exchange");
        require(ItemStack.matches(loadout.getItem(0), second)
                && ItemStack.matches(loadout.getItem(1), first), "weapon NBT exchanged intact");
        require(loadout.drawToMainHand(player, 0), "draw card before exchange");
        require(menu.equipFromInventory(player, primary, secondary), "drawn source exchanges");
        require(ItemStack.matches(withoutMarker(backpack.getItem(0)), first)
                && ItemStack.matches(loadout.getItem(1), second), "drawn source and target conserved");
        require(menu.equipFromInventory(player, secondary, primary), "drawn target exchanges");
        require(ItemStack.matches(withoutMarker(backpack.getItem(0)), second)
                && ItemStack.matches(loadout.getItem(1), first), "drawn target and source conserved");
        loadout.setItem(2, stack(Items.APPLE, 3, "quick"));
        require(!menu.equipFromInventory(player, primary, quick), "incompatible reverse exchange rejected");
        require(ItemStack.matches(withoutMarker(backpack.getItem(0)), second)
                && loadout.getItem(2).getCount() == 3, "rejection preserves both stacks");
        // Test the empty-backpack path with a drawn quick stack. Resolving a
        // gun's backpack footprint calls the external TaCZ runtime, which is
        // obfuscated in this standalone JVM; card-to-card guns above need no
        // weapon model registry or game runtime.
        require(loadout.drawToMainHand(player, 2), "draw quick stack for backpack transfer");
        ItemStack quickBefore = withoutMarker(backpack.getItem(0));
        require(menu.equipFromInventory(player, quick, 9), "drawn item moves to empty backpack");
        require(backpack.getItem(0).isEmpty() && ItemStack.matches(backpack.getItem(9), quickBefore)
                && loadout.getActiveSlot() == -1, "hand emptied without duplicate or marker");
        loadout.setItem(2, stack(Items.APPLE, 3, "quick"));
        require(menu.equipFromInventory(player, quick, quick + 1), "quick item moves to empty card");
        loadout.setItem(2, stack(Items.BREAD, 5, "other"));
        require(menu.equipFromInventory(player, quick, quick + 1), "quick stacks exchange");
        require(loadout.getItem(2).getCount() == 3 && loadout.getItem(3).getCount() == 5,
                "quick stack counts preserved");
        armor.setItem(0, new ItemStack(Items.IRON_CHESTPLATE));
        backpack.setItem(10, new ItemStack(Items.DIAMOND_CHESTPLATE));
        require(menu.equipFromInventory(player, 10, ProjectYInventoryMenu.ARMOR_SLOT), "armor replaced");
        require(armor.getArmor().is(Items.DIAMOND_CHESTPLATE)
                && backpack.getItem(10).is(Items.IRON_CHESTPLATE), "displaced armor returns to source");
        require(menu.equipFromInventory(player, ProjectYInventoryMenu.ARMOR_SLOT, 10), "reverse armor exchange");
        require(!menu.equipFromInventory(player, quick, ProjectYInventoryMenu.ARMOR_SLOT),
                "food cannot replace armor");
        System.out.println("Menu exchanges: armor, weapons, quick stacks, active source/target and rejection passed.");
    }

    private static void verifyExactSplit() throws Exception {
        ItemStack packetItem = stack(Items.APPLE, 1, "packet");
        var packet = new com.example.examplemod.network.SplitInventoryStackPacket(4, 9, 128, 300, packetItem);
        var buffer = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        com.example.examplemod.network.SplitInventoryStackPacket.encode(packet, buffer);
        var decoded = com.example.examplemod.network.SplitInventoryStackPacket.decode(buffer);
        require(decoded.containerId() == 4 && decoded.slot() == 9 && decoded.amount() == 128
                && decoded.expectedCount() == 300 && ItemStack.matches(packetItem, decoded.expected()),
                "large stack request preserves counts and item tags");
        buffer.release();
        FixturePlayer player = fixture();
        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        ProjectYInventoryMenu menu = menuFixture(player, loadout, backpack, ProjectYArmorStorage.loadFor(player));
        ItemStack source = stack(Items.APPLE, 17, "split");
        backpack.setItem(9, source);
        ItemStack expected = source.copy();
        expected.setCount(1);
        require(!menu.splitBackpackStack(player, 9, 0, 17, expected), "zero split rejected");
        require(!menu.splitBackpackStack(player, 9, 17, 17, expected), "whole stack split rejected");
        require(!menu.splitBackpackStack(player, 9, 4, 16, expected), "stale count rejected");
        require(!menu.splitBackpackStack(player, 9, 4, 17, new ItemStack(Items.BREAD)), "stale item rejected");
        require(menu.splitBackpackStack(player, 9, 4, 17, expected), "selected amount split");
        require(backpack.getItem(9).getCount() == 13 && menu.getCarried().getCount() == 4,
                "split conserves exact counts");
        require(ItemStack.isSameItemSameTags(expected, menu.getCarried()), "split preserves item tags");
        require(!menu.splitBackpackStack(player, 9, 1, 13, expected), "occupied cursor rejected");
        System.out.println("Exact backpack split: counts, tags, stale requests and occupied cursor passed.");
    }

    private static ProjectYInventoryMenu menuFixture(FixturePlayer player, ProjectYWeaponLoadout loadout,
                                                     ProjectYBackpackInventory backpack,
                                                     ProjectYArmorStorage armor) throws Exception {
        var unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        ProjectYInventoryMenu menu = (ProjectYInventoryMenu) ((Unsafe) unsafeField.get(null))
                .allocateInstance(ProjectYInventoryMenu.class);
        // Supply only container bookkeeping, with no registered menu, listeners,
        // networking, renderer or world. Actual slots and storage are exercised.
        Class<?> base = net.minecraft.world.inventory.AbstractContainerMenu.class;
        for (var field : base.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            if (field.getType() == net.minecraft.core.NonNullList.class) {
                field.set(menu, net.minecraft.core.NonNullList.create());
            } else if (field.getType() == java.util.List.class) {
                field.set(menu, new java.util.ArrayList<>());
            } else if (field.getType() == ItemStack.class) {
                field.set(menu, ItemStack.EMPTY);
            }
        }
        setMenuField(menu, "playerInventory", player.getInventory());
        setMenuField(menu, "backpack", backpack);
        setMenuField(menu, "armorStorage", armor);
        setMenuField(menu, "weaponLoadout", loadout);
        setMenuField(menu, "layout", java.util.Map.of());
        for (int slot = 0; slot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT; slot++) {
            menu.slots.add(new ProjectYInventoryMenu.BackpackSlot(backpack, slot));
        }
        var armorConstructor = Class.forName(ProjectYInventoryMenu.class.getName() + "$ArmorSlot")
                .getDeclaredConstructor(ProjectYArmorStorage.class);
        armorConstructor.setAccessible(true);
        menu.slots.add((net.minecraft.world.inventory.Slot) armorConstructor.newInstance(armor));
        var loadoutConstructor = Class.forName(ProjectYInventoryMenu.class.getName() + "$WeaponInventorySlot")
                .getDeclaredConstructor(ProjectYWeaponLoadout.class, int.class);
        loadoutConstructor.setAccessible(true);
        for (int slot = 0; slot < ProjectYWeaponLoadout.SLOT_COUNT; slot++) {
            menu.slots.add((net.minecraft.world.inventory.Slot) loadoutConstructor.newInstance(loadout, slot));
        }
        for (String name : java.util.List.of("lastSlots", "remoteSlots")) {
            var field = base.getDeclaredField(name);
            field.setAccessible(true);
            field.set(menu, net.minecraft.core.NonNullList.withSize(menu.slots.size(), ItemStack.EMPTY));
        }
        return menu;
    }

    private static void setMenuField(ProjectYInventoryMenu menu, String name, Object value) throws Exception {
        var field = ProjectYInventoryMenu.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(menu, value);
    }

    private static ItemStack stack(Item item, int count, String identity) {
        ItemStack stack = new ItemStack(item, count);
        stack.getOrCreateTag().putString("test_identity", identity);
        return stack;
    }

    private static ItemStack gun(String identity, int ammo) {
        ItemStack stack = stack(gunItem, 1, identity);
        stack.getOrCreateTag().putString("GunId", "tacz:" + identity);
        stack.getOrCreateTag().putInt("GunCurrentAmmoCount", ammo);
        CompoundTag attachment = new CompoundTag();
        attachment.putString("id", "test:scope_" + identity);
        stack.getOrCreateTag().put("attachments", attachment);
        return stack;
    }

    private static ItemStack withoutMarker(ItemStack stack) {
        ItemStack copy = stack.copy();
        if (copy.hasTag()) copy.getTag().remove(MARKER);
        return copy;
    }

    private static int total(ProjectYBackpackInventory backpack) {
        int total = 0;
        for (int cell = 0; cell < backpack.getContainerSize(); cell++) total += backpack.getItem(cell).getCount();
        return total;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static FixturePlayer fixture() throws Exception {
        // Skip entity/world constructors entirely: only inventory, NBT and the
        // logical-side flag are needed by these storage operations.
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Unsafe allocator = (Unsafe) field.get(null);
        FixturePlayer player = (FixturePlayer) allocator.allocateInstance(FixturePlayer.class);
        player.storage = new Inventory(player);
        player.data = new CompoundTag();
        player.data.put("project_y_weapon_loadout", new CompoundTag());
        player.data.getCompound("project_y_weapon_loadout").putInt("storage_version", 5);
        player.logicalSide = (Level) allocator.allocateInstance(ServerLevel.class);
        return player;
    }

    private static final class FixturePlayer extends Player {
        private Inventory storage;
        private CompoundTag data;
        private Level logicalSide;
        private FixturePlayer() { super(null, BlockPos.ZERO, 0, null); throw new AssertionError("inert fixture only"); }
        @Override public Inventory getInventory() { return storage; }
        @Override public CompoundTag getPersistentData() { return data; }
        @Override public Level level() { return logicalSide; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isCreative() { return false; }
    }

    /** Only the IGun identity matters here; weapon simulation is never invoked. */
    private static final class TestGun extends Item implements GunItemDataAccessor {
        private TestGun() { super(new Item.Properties().stacksTo(1)); }
        @Override public int getMaxLevel() { throw new AssertionError(); }
        @Override public int getLevel(int exp) { throw new AssertionError(); }
        @Override public int getExp(int level) { throw new AssertionError(); }
        @Override public void dropAllAmmo(Player player, ItemStack stack) { throw new AssertionError(); }
        @Override public boolean allowAttachment(ItemStack gun, ItemStack attachment) { throw new AssertionError(); }
        @Override public boolean allowAttachmentType(ItemStack gun, AttachmentType type) { throw new AssertionError(); }
        @Override public boolean useInventoryAmmo(ItemStack stack) { throw new AssertionError(); }
        @Override public boolean hasInventoryAmmo(LivingEntity entity, ItemStack stack, boolean check) { throw new AssertionError(); }
        @Override public int getRPM(ItemStack stack) { throw new AssertionError(); }
        @Override public boolean isCanCrawl(ItemStack stack) { throw new AssertionError(); }
    }
}
