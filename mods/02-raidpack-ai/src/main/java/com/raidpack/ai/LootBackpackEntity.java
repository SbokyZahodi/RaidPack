package com.raidpack.ai;

import com.raidpack.ExampleMod;
import com.raidpack.inventory.LootContainerKind;
import com.raidpack.inventory.LootSearchHistory;
import com.raidpack.inventory.LootGridLayout;
import com.raidpack.inventory.ProjectYArmorStorage;
import com.raidpack.inventory.ProjectYCurrency;
import com.raidpack.inventory.ProjectYInventoryLayout;
import com.raidpack.inventory.ProjectYInventoryMenu;
import com.raidpack.inventory.ProjectYWeaponLoadout;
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
    private static final EntityDataAccessor<Boolean> AIRDROP_VISUAL =
            SynchedEntityData.defineId(LootBackpackEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> AIRDROP_LANDED_AT =
            SynchedEntityData.defineId(LootBackpackEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> AIRDROP_RELEASE_AT =
            SynchedEntityData.defineId(LootBackpackEntity.class, EntityDataSerializers.LONG);
    private static final int SLOT_COUNT = LootGridLayout.DEFAULT_CAPACITY;
    private static final int DESPAWN_TICKS = 10 * 60 * 20;
    private static final String KEY_LIFETIME = "project_y_lifetime";
    private static final String KEY_OWNER = "project_y_loot_owner";
    private static final String KEY_RAID = "project_y_loot_raid";
    private static final String KEY_QUEST = "project_y_loot_quest";
    private final net.minecraft.core.NonNullList<ItemStack> inventory = createInventory();
    private int lifetime;
    private UUID owner;
    private String raidId = "agroprom_demo";
    private String questId = "";

    private static net.minecraft.core.NonNullList<ItemStack> createInventory() {
        net.minecraft.core.NonNullList<ItemStack> list = net.minecraft.core.NonNullList.create();
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            list.add(ItemStack.EMPTY);
        }
        return list;
    }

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
        entityData.define(AIRDROP_VISUAL, false);
        entityData.define(AIRDROP_LANDED_AT, 0L);
        entityData.define(AIRDROP_RELEASE_AT, 0L);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && !isQuestBackpack() && !isAirdrop()) {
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
            if (isAirdrop()) setDeltaMovement(0, Math.max(-.18, getDeltaMovement().y), 0);
        }
        move(MoverType.SELF, getDeltaMovement());
        setDeltaMovement(getDeltaMovement().multiply(0.82D, onGround() ? -0.2D : 0.98D, 0.82D));
        if (!level().isClientSide && isAirdrop() && onGround() && entityData.get(AIRDROP_LANDED_AT) == 0) {
            entityData.set(AIRDROP_LANDED_AT, level().getGameTime());
            level().playSound(null, getX(), getY(), getZ(), com.raidpack.ai.events.RaidEventSounds.AIRDROP_LAND.get(),
                    net.minecraft.sounds.SoundSource.AMBIENT, 1, 1);
            level().playSound(null, getX(), getY() + 1, getZ(), com.raidpack.ai.events.RaidEventSounds.AIRDROP_FABRIC_SETTLE.get(),
                    net.minecraft.sounds.SoundSource.AMBIENT, .45F, 1);
        }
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
        if (isAirdrop() && (!onGround() || !com.raidpack.ai.events.RaidEventDirector.canLoot(this, player))) return;
        boolean alreadySearched = LootSearchHistory.isSearched(
                getPersistentData(), player.getUUID());
        int roubles = ProjectYCurrency.getRoubles(player);
        var layout = ProjectYInventoryLayout.loadFor(player);
        var armor = ProjectYArmorStorage.loadFor(player);
        var nvg = com.raidpack.inventory.ProjectYNvgStorage.loadFor(player);
        var weaponLoadout = ProjectYWeaponLoadout.loadFor(player);
        Component title = getCustomName() == null
                ? Component.translatable("g4.loot.backpack_title") : getCustomName();
        startOpen(player);
        if (isAirdrop() && alreadySearched) {
            com.raidpack.ai.events.RaidEventDirector.captureAirdrop(this, player);
        }

        MenuProvider provider = new SimpleMenuProvider(
                (containerId, inventory, menuPlayer) -> ProjectYInventoryMenu.serverLoot(
                        containerId, inventory, roubles, layout, armor, weaponLoadout,
                        this, blockPosition(), title, alreadySearched, false, null,
                        LootContainerKind.BACKPACK)
                        .whenLootSearchCompleted(() -> {
                            LootSearchHistory.markSearched(getPersistentData(), player.getUUID());
                            if (isAirdrop()) com.raidpack.ai.events.RaidEventDirector.captureAirdrop(this, player);
                        })
                        .whenLootTaken(stack -> {
                            if (isAirdrop()) com.raidpack.ai.events.RaidEventDirector.captureAirdrop(this, player);
                        }), title);
        NetworkHooks.openScreen(player, provider, buffer -> {
            buffer.writeVarInt(roubles);
            ProjectYInventoryLayout.write(layout, buffer);
            ProjectYArmorStorage.write(armor, buffer);
            com.raidpack.inventory.ProjectYNvgStorage.write(nvg, buffer);
            ProjectYWeaponLoadout.write(weaponLoadout, buffer);
            buffer.writeBoolean(true);
            buffer.writeVarInt(getContainerSize());
            buffer.writeBlockPos(blockPosition());
            buffer.writeComponent(title);
            ProjectYInventoryMenu.writeLootData(buffer, alreadySearched, false, null,
                    LootContainerKind.BACKPACK);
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

    public void setAirdrop() {
        while (inventory.size() < LootGridLayout.MAX_CAPACITY) inventory.add(ItemStack.EMPTY);
        entityData.set(AIRDROP_VISUAL, true); setInvulnerable(true);
        entityData.set(AIRDROP_RELEASE_AT, level().getGameTime());
        refreshDimensions();
    }
    public boolean isAirdrop() { return entityData.get(AIRDROP_VISUAL); }
    @Override public boolean shouldRenderAtSqrDistance(double distance) {
        return isAirdrop() ? distance < 512D * 512D : super.shouldRenderAtSqrDistance(distance);
    }
    @Override public net.minecraft.world.entity.EntityDimensions getDimensions(net.minecraft.world.entity.Pose pose) {
        return isAirdrop() ? net.minecraft.world.entity.EntityDimensions.fixed(1.58F, 1.09F) : super.getDimensions(pose);
    }
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (AIRDROP_VISUAL.equals(key)) refreshDimensions();
    }
    public float airdropAge(float partial) { return level().getGameTime() - entityData.get(AIRDROP_RELEASE_AT) + partial; }
    public float airdropLandedAge(float partial) {
        long landed = entityData.get(AIRDROP_LANDED_AT);
        return landed == 0 ? -1 : level().getGameTime() - landed + partial;
    }
    public float parachuteInflation(float partialTick) {
        return com.raidpack.ai.events.EventPresentation.canopy(airdropLandedAge(partialTick));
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
            setCustomName(Component.translatable("entity.raidpack.lost_backpack"));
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
        if (tag.getBoolean("project_y_airdrop")) setAirdrop();
        entityData.set(AIRDROP_LANDED_AT, tag.getLong("project_y_airdrop_landed_at"));
        if (isAirdrop()) {
            entityData.set(AIRDROP_RELEASE_AT, tag.contains("project_y_airdrop_release_at")
                    ? tag.getLong("project_y_airdrop_release_at") : level().getGameTime() - 300);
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
        if (isAirdrop()) tag.putBoolean("project_y_airdrop", true);
        if (isAirdrop()) tag.putLong("project_y_airdrop_landed_at", entityData.get(AIRDROP_LANDED_AT));
        if (isAirdrop()) {
            tag.putLong("project_y_airdrop_release_at", entityData.get(AIRDROP_RELEASE_AT));
        }
        if (!questId.isBlank()) {
            tag.putString(KEY_QUEST, questId);
        }
        ContainerHelper.saveAllItems(tag, inventory);
    }

    @Override
    public int getContainerSize() {
        return inventory.size();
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
        if (isAirdrop() && player instanceof ServerPlayer serverPlayer
                && !com.raidpack.ai.events.RaidEventDirector.canLoot(this, serverPlayer)) return false;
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
