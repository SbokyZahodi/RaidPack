package com.example.examplemod.inventory;

import com.example.examplemod.ExampleMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.ref.WeakReference;

/** Project Y's carried storage, with slot zero delegating to the real hand. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ProjectYBackpackInventory implements Container {
    public static final int HAND_SLOT = 0;
    public static final int BACKPACK_SLOTS = 50;
    public static final int SLOT_COUNT = BACKPACK_SLOTS + 1;
    private static final int LEGACY_VANILLA_SLOTS = 36;
    private static final String LEGACY_DATA_KEY = "project_y_backpack_extra";
    private static final String DATA_KEY = "project_y_backpack";
    private static final WeakIdentityCache<Player, SimpleContainer> STORAGE = new WeakIdentityCache<>();
    /**
     * Client mirror of the backpack. TaCZ checks ammunition on both sides
     * before it sends a reload request, so the client must know what the
     * server keeps outside the vanilla item handler.
     */
    private static final ItemStack[] CLIENT_EXTRA = emptyExtra();
    public final Player player;
    private final Container vanilla;
    private final Container extra;

    private ProjectYBackpackInventory(Player player, Container vanilla, Container extra) {
        this.player = player;
        this.vanilla = vanilla;
        this.extra = extra;
    }

    public static ProjectYBackpackInventory of(Player player) {
        SimpleContainer extra = STORAGE.getOrCreate(player, currentPlayer -> {
            if (currentPlayer.level().isClientSide) {
                return createClientExtra();
            }
            SimpleContainer created = createExtraStorage();
            CompoundTag data = currentPlayer.getPersistentData();
            migrateLegacy(currentPlayer.getInventory(), created, data);
            WeakReference<Player> owner = new WeakReference<>(currentPlayer);
            created.addListener(container -> {
                Player current = owner.get();
                if (current != null && !current.level().isClientSide) {
                    current.getPersistentData().put(DATA_KEY, writeExtra(container));
                }
            });
            return created;
        });
        return new ProjectYBackpackInventory(player, player.getInventory(), extra);
    }

    private static ItemStack[] emptyExtra() {
        ItemStack[] stacks = new ItemStack[BACKPACK_SLOTS];
        java.util.Arrays.fill(stacks, ItemStack.EMPTY);
        return stacks;
    }

    private static SimpleContainer createClientExtra() {
        SimpleContainer created = createExtraStorage();
        for (int slot = 0; slot < BACKPACK_SLOTS; slot++) {
            created.setItem(slot, CLIENT_EXTRA[slot].copy());
        }
        return created;
    }

    /** Applies the changed cells in the server mirror on the client. */
    public static void applyClientExtra(Player player, ItemStack[] stacks) {
        if (player == null || !player.level().isClientSide) {
            return;
        }
        SimpleContainer extra = STORAGE.getOrCreate(player, ignored -> createClientExtra());
        for (int slot = 0; slot < BACKPACK_SLOTS; slot++) {
            if (stacks[slot] != null) {
                CLIENT_EXTRA[slot] = stacks[slot].copy();
                extra.setItem(slot, stacks[slot]);
            }
        }
    }

    /** Drops the previous session's mirror before the next login sync. */
    public static void clearClientExtra() {
        java.util.Arrays.fill(CLIENT_EXTRA, ItemStack.EMPTY);
    }

    static ProjectYBackpackInventory forTest(Container vanilla, Container extra) {
        return new ProjectYBackpackInventory(null, vanilla, extra);
    }

    static SimpleContainer createExtraStorage() {
        return new SimpleContainer(BACKPACK_SLOTS) {
            @Override public int getMaxStackSize() { return Integer.MAX_VALUE; }
        };
    }

    static ListTag writeExtra(Container extra) {
        ListTag saved = new ListTag();
        for (int slot = 0; slot < BACKPACK_SLOTS; slot++) {
            if (!extra.getItem(slot).isEmpty()) {
                CompoundTag item = extra.getItem(slot).save(new CompoundTag());
                item.putInt("Slot", slot);
                saved.add(item);
            }
        }
        return saved;
    }

    static void readExtra(Container extra, ListTag saved) {
        extra.clearContent();
        for (int index = 0; index < saved.size(); index++) {
            CompoundTag item = saved.getCompound(index);
            int slot = item.getInt("Slot");
            if (slot >= 0 && slot < BACKPACK_SLOTS) extra.setItem(slot, ItemStack.of(item));
        }
    }

    /** Keeps logical indices 1–50 stable for placement, equipment tokens and saved menus. */
    static void migrateLegacy(Container vanilla, Container extra, CompoundTag data) {
        if (data.contains(DATA_KEY, Tag.TAG_LIST)) {
            readExtra(extra, data.getList(DATA_KEY, Tag.TAG_COMPOUND));
            return;
        }
        for (int slot = 1; slot < LEGACY_VANILLA_SLOTS; slot++) {
            extra.setItem(slot - 1, vanilla.getItem(slot));
        }
        ListTag legacy = data.getList(LEGACY_DATA_KEY, Tag.TAG_COMPOUND);
        for (int entry = 0; entry < legacy.size(); entry++) {
            CompoundTag item = legacy.getCompound(entry);
            int slot = item.getInt("Slot") + LEGACY_VANILLA_SLOTS - 1;
            if (slot >= LEGACY_VANILLA_SLOTS - 1 && slot < BACKPACK_SLOTS) {
                extra.setItem(slot, ItemStack.of(item));
            }
        }
        ListTag saved = writeExtra(extra);
        for (int slot = 1; slot < LEGACY_VANILLA_SLOTS; slot++) {
            vanilla.setItem(slot, ItemStack.EMPTY);
        }
        data.put(DATA_KEY, saved);
        data.remove(LEGACY_DATA_KEY);
    }

    private Container backing(int slot) { return slot == HAND_SLOT ? vanilla : extra; }
    private int index(int slot) { return slot == HAND_SLOT ? HAND_SLOT : slot - 1; }
    private boolean valid(int slot) { return slot >= 0 && slot < SLOT_COUNT; }
    @Override public int getContainerSize() { return SLOT_COUNT; }
    // Item/slot insertion still applies each item's limit; storage must not
    // silently truncate a valid TaCZ stack to 64 when it is moved or reloaded.
    @Override public int getMaxStackSize() { return Integer.MAX_VALUE; }
    @Override public boolean isEmpty() {
        for (int slot = 0; slot < SLOT_COUNT; slot++) if (!getItem(slot).isEmpty()) return false;
        return true;
    }
    @Override public ItemStack getItem(int slot) {
        return valid(slot) ? backing(slot).getItem(index(slot)) : ItemStack.EMPTY;
    }
    // Extraction splits the raw stack like vanilla does, but the raid mark must
    // be divided proportionally: taking half of a mixed loot/own stack may not
    // duplicate the marked units on both halves.
    @Override public ItemStack removeItem(int slot, int amount) {
        if (!valid(slot)) return ItemStack.EMPTY;
        ItemStack source = backing(slot).getItem(index(slot));
        ItemStack removed = RaidLootTracker.split(source, amount);
        if (!removed.isEmpty()) {
            if (source.isEmpty()) backing(slot).setItem(index(slot), ItemStack.EMPTY);
            backing(slot).setChanged();
        }
        return removed;
    }
    @Override public ItemStack removeItemNoUpdate(int slot) {
        if (!valid(slot)) return ItemStack.EMPTY;
        ItemStack removed = backing(slot).removeItemNoUpdate(index(slot));
        backing(slot).setChanged();
        return removed;
    }
    @Override public void setItem(int slot, ItemStack stack) {
        if (valid(slot)) backing(slot).setItem(index(slot), stack);
    }
    @Override public void setChanged() { vanilla.setChanged(); extra.setChanged(); }
    @Override public boolean stillValid(Player other) { return player == null || player == other; }
    @Override public void clearContent() {
        for (int slot = 0; slot < SLOT_COUNT; slot++) setItem(slot, ItemStack.EMPTY);
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag source = event.getOriginal().getPersistentData();
        CompoundTag target = event.getEntity().getPersistentData();
        if (!event.isWasDeath() || event.getOriginal().level().getGameRules()
                .getBoolean(GameRules.RULE_KEEPINVENTORY)) {
            if (source.contains(DATA_KEY, Tag.TAG_LIST)) {
                target.put(DATA_KEY, source.getList(DATA_KEY, Tag.TAG_COMPOUND).copy());
            } else if (source.contains(LEGACY_DATA_KEY, Tag.TAG_LIST)) {
                target.put(LEGACY_DATA_KEY, source.getList(LEGACY_DATA_KEY, Tag.TAG_COMPOUND).copy());
            }
        } else {
            target.put(DATA_KEY, new ListTag());
            target.remove(LEGACY_DATA_KEY);
        }
        STORAGE.remove(event.getOriginal());
        STORAGE.remove(event.getEntity());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        STORAGE.remove(event.getEntity());
    }

    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Player player) || player.level().isClientSide
                || player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) return;
        Container backpack = of(player);
        for (int slot = 1; slot < SLOT_COUNT; slot++) {
            // ProjectYDeathDrops discards the vanilla drops (including the hand).
            backpack.setItem(slot, ItemStack.EMPTY);
        }
        backpack.setChanged();
    }
}
