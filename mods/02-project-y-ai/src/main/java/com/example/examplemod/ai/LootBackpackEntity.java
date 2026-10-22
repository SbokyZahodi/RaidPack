package com.example.examplemod.ai;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.LootSearchHistory;
import com.example.examplemod.inventory.LootGridLayout;
import com.example.examplemod.inventory.ProjectYArmorStorage;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.inventory.ProjectYInventoryLayout;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

import java.util.UUID;

/** A persistent, interactable loot bag dropped by a raid NPC. */
public final class LootBackpackEntity extends Entity implements Container {
    private static final EntityDataAccessor<Boolean> STASH_RAID_VISUAL =
            SynchedEntityData.defineId(LootBackpackEntity.class, EntityDataSerializers.BOOLEAN);
    private static final int SLOT_COUNT = LootGridLayout.DEFAULT_CAPACITY;
    private static final int DESPAWN_TICKS = 10 * 60 * 20;
    private static final String KEY_LIFETIME = "project_y_lifetime";
    private static final String KEY_OWNER = "project_y_loot_owner";
    private static final String KEY_RAID = "project_y_loot_raid";
    private static final String KEY_QUEST = "project_y_loot_quest";
    private final net.minecraft.core.NonNullList<ItemStack> inventory =
            net.minecraft.core.NonNullList.withSize(SLOT_COUNT, ItemStack.EMPTY);
    private int lifetime;
    private UUID owner;
    private String raidId = "agroprom_demo";
    private String questId = "";

    public LootBackpackEntity(EntityType<? extends LootBackpackEntity> type, Level level) {
        super(type, level);
        noPhysics = false;
        setYRot(level.random.nextFloat() * 360.0F);
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(STASH_RAID_VISUAL, false);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && !isQuestBackpack()) {
            // Quest stashes are owned by the quest director: they stay
            // lootable for the whole raid and are removed by the raid-end
            // cleanup, never by the short NPC-bag timer.
            lifetime++;
            if (lifetime >= DESPAWN_TICKS) {
                discard();
                return;
            }
        }

        if (!onGround() && !isNoGravity()) {
            setDeltaMovement(getDeltaMovement().add(0.0D, -0.04D, 0.0D));
        }
        move(MoverType.SELF, getDeltaMovement());
        setDeltaMovement(getDeltaMovement().multiply(0.82D, onGround() ? -0.2D : 0.98D, 0.82D));
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            openScreenFor(serverPlayer);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    public void openScreenFor(ServerPlayer player) {
        boolean alreadySearched = LootSearchHistory.checkAndMark(
                getPersistentData(), player.getUUID());
        int roubles = ProjectYCurrency.getRoubles(player);
        var layout = ProjectYInventoryLayout.loadFor(player);
        var armor = ProjectYArmorStorage.loadFor(player);
        var weaponLoadout = ProjectYWeaponLoadout.loadFor(player);
        Component title = getCustomName() == null
                ? Component.literal("Рюкзак с добычей") : getCustomName();
        startOpen(player);

        MenuProvider provider = new SimpleMenuProvider(
                (containerId, inventory, menuPlayer) -> ProjectYInventoryMenu.serverLoot(
                        containerId, inventory, roubles, layout, armor, weaponLoadout,
                        this, blockPosition(), title, alreadySearched), title);
        NetworkHooks.openScreen(player, provider, buffer -> {
            buffer.writeVarInt(roubles);
            ProjectYInventoryLayout.write(layout, buffer);
            ProjectYArmorStorage.write(armor, buffer);
            ProjectYWeaponLoadout.write(weaponLoadout, buffer);
            buffer.writeBoolean(true);
            buffer.writeVarInt(getContainerSize());
            buffer.writeBlockPos(blockPosition());
            buffer.writeComponent(title);
            buffer.writeBoolean(alreadySearched);
        });
    }

    @Override
    public InteractionResult interactAt(Player player, Vec3 hit, InteractionHand hand) {
        return interact(player, hand);
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public float getPickRadius() {
        return 0.35F;
    }

    public void setLootOwner(UUID owner) {
        this.owner = owner;
    }

    public void setRaidId(String raidId) {
        this.raidId = raidId == null || raidId.isBlank() ? "agroprom_demo" : raidId;
    }

    public void setQuestId(String questId) {
        this.questId = questId == null ? "" : questId;
        // Stash quests carry unique board-offer IDs as well as legacy template IDs.
        // All quest containers of this entity type use the black ZCraft backpack.
        entityData.set(STASH_RAID_VISUAL, isQuestBackpack());
    }

    /** Client-visible model selector; questId itself is server-only. */
    public boolean usesStashRaidVisual() {
        return entityData.get(STASH_RAID_VISUAL);
    }

    public UUID getLootOwner() {
        return owner;
    }

    public String getRaidId() {
        return raidId;
    }

    public String getQuestId() {
        return questId;
    }

    /** This entity is reserved for quest/world containers; NPC deaths use corpses. */
    public boolean isQuestBackpack() {
        return questId != null && !questId.isBlank();
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        Component customName = getCustomName();
        if (customName != null && "ТАЙНИК // СХРОН".equals(customName.getString())) {
            setCustomName(Component.translatable("entity.examplemod.lost_backpack"));
        }
        lifetime = tag.getInt(KEY_LIFETIME);
        if (tag.hasUUID(KEY_OWNER)) {
            owner = tag.getUUID(KEY_OWNER);
        }
        if (tag.contains(KEY_RAID)) {
            raidId = tag.getString(KEY_RAID);
        }
        if (tag.contains(KEY_QUEST)) {
            setQuestId(tag.getString(KEY_QUEST));
        }
        if (tag.contains("Items")) {
            ContainerHelper.loadAllItems(tag, inventory);
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt(KEY_LIFETIME, lifetime);
        if (owner != null) {
            tag.putUUID(KEY_OWNER, owner);
        }
        tag.putString(KEY_RAID, raidId);
        if (!questId.isBlank()) {
            tag.putString(KEY_QUEST, questId);
        }
        ContainerHelper.saveAllItems(tag, inventory);
    }

    @Override
    public int getContainerSize() {
        return SLOT_COUNT;
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack stack : inventory) {
            if (!stack.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot >= 0 && slot < inventory.size() ? inventory.get(slot) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (slot < 0 || slot >= inventory.size()) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = ContainerHelper.removeItem(inventory, slot, amount);
        if (!removed.isEmpty()) {
            setChanged();
        }
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (slot < 0 || slot >= inventory.size()) {
            return ItemStack.EMPTY;
        }
        return ContainerHelper.takeItem(inventory, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot < 0 || slot >= inventory.size()) {
            return;
        }
        inventory.set(slot, stack);
        if (stack.getCount() > getMaxStackSize()) {
            stack.setCount(getMaxStackSize());
        }
        setChanged();
    }

    @Override
    public void setChanged() {
    }

    @Override
    public boolean stillValid(Player player) {
        return isAlive() && player.distanceToSqr(position()) <= 64.0D;
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return slot >= 0 && slot < inventory.size();
    }

    @Override
    public void clearContent() {
        inventory.clear();
    }
}
