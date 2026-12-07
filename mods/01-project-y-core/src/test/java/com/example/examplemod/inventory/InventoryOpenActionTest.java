package com.example.examplemod.inventory;

import com.example.examplemod.network.UseInventoryConsumablePacket;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.ForgeRegistries;
import sun.misc.Unsafe;

/** Real menu dispatch, wire format and persistent storage on inert fixtures. No world is started. */
public final class InventoryOpenActionTest {
    private static Unsafe memory;
    private static Openable caseItem;
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        var boot = Bootstrap.class.getDeclaredField("isBootstrapped");
        boot.setAccessible(true); boot.setBoolean(null, true);
        net.minecraft.core.registries.BuiltInRegistries.bootStrap();
        var registry = (net.minecraftforge.registries.ForgeRegistry<Item>) ForgeRegistries.ITEMS;
        registry.unfreeze(); net.minecraftforge.registries.GameData.unfreezeData();
        caseItem = new Openable();
        ForgeRegistries.ITEMS.register(new ResourceLocation("projecty_test", "sealed_case"), caseItem);
        registry.freeze(); net.minecraft.core.registries.BuiltInRegistries.ITEM.freeze();
        net.minecraftforge.registries.GameData.vanillaSnapshot();
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true); memory = (Unsafe) field.get(null);
        for (int slot = 0; slot < ProjectYInventoryMenu.MENU_SLOT_COUNT; slot++) {
            var bytes = new FriendlyByteBuf(Unpooled.buffer());
            new ServerboundContainerButtonClickPacket(7, ProjectYInventoryMenu.OPEN_ITEM_BUTTON + slot).write(bytes);
            var decoded = new ServerboundContainerButtonClickPacket(bytes);
            require(decoded.getButtonId() == ProjectYInventoryMenu.OPEN_ITEM_BUTTON + slot, "button survives signed-byte wire format");
            bytes.release();
        }
        for (int slot : new int[]{9, 50, ProjectYInventoryMenu.HAND_SLOT, ProjectYInventoryMenu.QUICK_SLOT_START}) verify(slot, false);
        verify(ProjectYInventoryMenu.HAND_SLOT, true);
        verify(ProjectYInventoryMenu.QUICK_SLOT_START, true);
        var useBytes = new FriendlyByteBuf(Unpooled.buffer());
        UseInventoryConsumablePacket.encode(new UseInventoryConsumablePacket(7, 44), useBytes);
        var decodedUse = UseInventoryConsumablePacket.decode(useBytes);
        require(decodedUse.containerId() == 7 && decodedUse.menuSlot() == 44,
                "consumable packet survives the wire");
        useBytes.release();
        verifyConsumableGuards();
        System.out.println("Inventory opening: backpack, extra cell, quick slot, active hand, exact NBT, rejection, replay and byte packet passed; consumable use guards and wire format passed; no game started.");
    }

    private static void verify(int index, boolean drawn) throws Exception {
        FixturePlayer player = (FixturePlayer) memory.allocateInstance(FixturePlayer.class);
        player.alive = true;
        player.storage = new Inventory(player); player.data = new CompoundTag();
        player.data.put("project_y_weapon_loadout", new CompoundTag());
        player.data.getCompound("project_y_weapon_loadout").putInt("storage_version", 6);
        player.side = (Level) memory.allocateInstance(ServerLevel.class);
        var backpack = ProjectYBackpackInventory.of(player);
        var loadout = ProjectYWeaponLoadout.loadFor(player);
        ItemStack sealed = new ItemStack(caseItem);
        sealed.getOrCreateTag().putString("sealed_identity", "pre-rolled-017");
        if (index < ProjectYInventoryMenu.PLAYER_SLOT_COUNT) backpack.setItem(index, sealed);
        else loadout.setItem(index - ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT, sealed);
        if (drawn) {
            // Exercise storage movement without the public wrapper's real network connection.
            var draw = ProjectYWeaponLoadout.class.getDeclaredMethod("drawToMainHandInternal",
                    net.minecraft.world.entity.player.Player.class, int.class);
            draw.setAccessible(true);
            require((boolean) draw.invoke(loadout, player, index - ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT), "draw case");
        }
        backpack.setItem(8, new ItemStack(Items.STONE));
        var menu = menu(player, backpack, loadout); player.containerMenu = menu;
        int button = ProjectYInventoryMenu.OPEN_ITEM_BUTTON + index;
        int before = caseItem.calls;
        menu.setCarried(new ItemStack(Items.APPLE));
        require(!menu.clickMenuButton(player, button) && caseItem.calls == before, "occupied cursor rejects opening");
        menu.setCarried(ItemStack.EMPTY);
        require(!menu.clickMenuButton(player, ProjectYInventoryMenu.OPEN_ITEM_BUTTON + 8), "ordinary item cannot open a container");
        require(!menu.clickMenuButton(player, -1) && !menu.clickMenuButton(player, ProjectYInventoryMenu.MENU_SLOT_COUNT), "invalid and loot slots reject opening");
        player.alive = false;
        require(!menu.clickMenuButton(player, button), "dead player rejects opening"); player.alive = true;
        player.spectator = true;
        require(!menu.clickMenuButton(player, button), "spectator rejects opening"); player.spectator = false;
        caseItem.allow = false;
        require(menu.clickMenuButton(player, button), "owned case reaches its server policy");
        require(!menu.inventoryActionError().getString().isEmpty(), "denial stays in menu state");
        require(caseItem.lastIdentity.equals("pre-rolled-017"), "server resolves the exact sealed NBT");
        caseItem.allow = true;
        require(menu.clickMenuButton(player, button), "owned case opens");
        require(!menu.clickMenuButton(player, button), "old menu cannot repeat reward");
        int backingIndex = drawn ? loadout.getActiveInventorySlot() : index;
        if (backingIndex < ProjectYInventoryMenu.PLAYER_SLOT_COUNT)
            require(backpack.getItem(backingIndex).isEmpty(), "source consumed once");
        else require(ProjectYWeaponLoadout.loadFor(player).getItem(index-ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT).isEmpty(), "quick slot consumption persists");
    }

    private static void verifyConsumableGuards() throws Exception {
        FixturePlayer player = (FixturePlayer) memory.allocateInstance(FixturePlayer.class);
        player.alive = true;
        player.storage = new Inventory(player); player.data = new CompoundTag();
        player.data.put("project_y_weapon_loadout", new CompoundTag());
        player.data.getCompound("project_y_weapon_loadout").putInt("storage_version", 6);
        player.side = (Level) memory.allocateInstance(ServerLevel.class);
        var backpack = ProjectYBackpackInventory.of(player);
        var loadout = ProjectYWeaponLoadout.loadFor(player);
        backpack.setItem(9, new ItemStack(Items.STONE));
        var menu = menu(player, backpack, loadout); player.containerMenu = menu;
        require(!menu.useConsumableFromSlot(player, -1), "negative slot rejects use");
        require(!menu.useConsumableFromSlot(player, ProjectYInventoryMenu.PLAYER_SLOT_COUNT),
                "out-of-range slot rejects use");
        require(!menu.useConsumableFromSlot(player, 9), "ordinary item cannot be used");
        require(!ProjectYInventoryMenu.isConsumable(ItemStack.EMPTY), "empty stack is not consumable");
        require(ProjectYInventoryMenu.isConsumable(new ItemStack(Items.APPLE)), "edible stack is consumable");
    }

    private static ProjectYInventoryMenu menu(FixturePlayer player, ProjectYBackpackInventory backpack,
                                               ProjectYWeaponLoadout loadout) throws Exception {
        var menu = (ProjectYInventoryMenu) memory.allocateInstance(ProjectYInventoryMenu.class);
        for (var f : AbstractContainerMenu.class.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            if (f.getType() == NonNullList.class) f.set(menu, NonNullList.create());
            else if (f.getType() == java.util.List.class) f.set(menu, new java.util.ArrayList<>());
            else if (f.getType() == ItemStack.class) f.set(menu, ItemStack.EMPTY);
        }
        for (var entry : java.util.Map.of("playerInventory", player.storage, "backpack", backpack,
                "weaponLoadout", loadout, "layout", ProjectYInventoryLayout.loadFor(player)).entrySet()) {
            var f = ProjectYInventoryMenu.class.getDeclaredField(entry.getKey());
            f.setAccessible(true); f.set(menu, entry.getValue());
        }
        for (int i = 0; i < ProjectYInventoryMenu.PLAYER_SLOT_COUNT; i++) menu.slots.add(new Slot(backpack, i, 0, 0));
        menu.slots.add(new Slot(new SimpleContainer(1), 0, 0, 0));
        menu.slots.add(new Slot(new SimpleContainer(1), 0, 0, 0));
        for (int i = 0; i < ProjectYWeaponLoadout.SLOT_COUNT; i++) menu.slots.add(new Slot(loadout, i, 0, 0));
        for (String name : java.util.List.of("lastSlots", "remoteSlots")) {
            var f = AbstractContainerMenu.class.getDeclaredField(name); f.setAccessible(true);
            f.set(menu, NonNullList.withSize(menu.slots.size(), ItemStack.EMPTY));
        }
        return menu;
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static final class Openable extends Item implements InventoryOpenableItem {
        private boolean allow; private int calls; private String lastIdentity;
        private Openable() { super(new Properties().stacksTo(1)); }
        @Override public Result openFromInventory(ServerPlayer player, ItemStack source) {
            calls++; lastIdentity = source.getOrCreateTag().getString("sealed_identity");
            if (!allow) return Result.HIDEOUT_REQUIRED;
            source.shrink(1);
            for (var slot : player.containerMenu.slots) if (slot.getItem() == source) slot.setChanged();
            player.containerMenu = null; // The production item replaces this menu with its loot screen.
            return Result.OPENED;
        }
    }
    private static final class FixturePlayer extends ServerPlayer {
        private Inventory storage; private CompoundTag data; private Level side; private boolean alive = true, spectator;
        private FixturePlayer() { super(null, null, null); throw new AssertionError("inert fixture only"); }
        @Override public Inventory getInventory() { return storage; }
        @Override public CompoundTag getPersistentData() { return data; }
        @Override public Level level() { return side; }
        @Override public boolean isAlive() { return alive; }
        @Override public boolean isSpectator() { return spectator; }
    }
}
