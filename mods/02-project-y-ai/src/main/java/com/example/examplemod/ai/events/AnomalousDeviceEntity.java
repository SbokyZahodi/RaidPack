package com.example.examplemod.ai.events;

import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.infection.*;
import com.example.examplemod.inventory.*;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;
import java.util.UUID;

/** Event installation, sealed hazardous case, or an opened persistent six-slot loot case. */
public final class AnomalousDeviceEntity extends Entity implements Container {
    public static final int INSTALLATION = 0, UNSTABLE = 1, OPENED = 2;
    private static final EntityDataAccessor<Integer> MODE = SynchedEntityData.defineId(AnomalousDeviceEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PROGRESS = SynchedEntityData.defineId(AnomalousDeviceEntity.class, EntityDataSerializers.INT);
    private final NonNullList<ItemStack> items = NonNullList.withSize(AnomalousEventRules.CASE_SLOTS, ItemStack.EMPTY);
    private UUID owner;
    private boolean raidBound;
    public AnomalousDeviceEntity(EntityType<? extends AnomalousDeviceEntity> type, Level level) {
        super(type, level); setInvulnerable(true); setNoGravity(true);
    }
    @Override protected void defineSynchedData() { entityData.define(MODE, INSTALLATION); entityData.define(PROGRESS, 0); }
    public int mode() { return entityData.get(MODE); }
    public int progress() { return entityData.get(PROGRESS); }
    public void configure(int mode) { entityData.set(MODE, mode); }
    public void progress(int value) { entityData.set(PROGRESS, value); }
    public void opened(ServerPlayer player, CompoundTag contents) {
        configure(OPENED); owner = player.getUUID(); raidBound = AgropromRaid.isActive(player);
        ContainerHelper.loadAllItems(contents, items);
    }
    @Override public void tick() {
        super.tick();
        if (level().isClientSide) return;
        if (mode() == UNSTABLE && progress() < 100) {
            for (Player nearby : level().getEntitiesOfClass(Player.class, getBoundingBox().inflate(10))) {
                if (nearby instanceof ServerPlayer player && player.isAlive() && !player.isCreative() && !player.isSpectator()
                        && player.distanceToSqr(this) < 100)
                    PlayerInfections.addPerSecond(player, InfectionType.RADIATION, AnomalousEventRules.FIELD_DOSE, InfectionTier.TIER_2);
            }
        } else if (mode() == OPENED) {
            if (isEmpty()) { discard(); return; }
            if (raidBound && level().getServer() != null) {
                var player = level().getServer().getPlayerList().getPlayer(owner);
                if (player != null && (!AgropromRaid.isActive(player) || player.level() != level())) discard();
            }
        }
    }
    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer server) {
            if (mode() == OPENED) openLoot(server); else RaidEventDirector.interactDevice(server, this);
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }
    @Override public InteractionResult interactAt(Player player, Vec3 hit, InteractionHand hand) { return interact(player, hand); }
    public void openLoot(ServerPlayer player) {
        if (mode() != OPENED || !stillValid(player)) return;
        int roubles = ProjectYCurrency.getRoubles(player);
        var layout = ProjectYInventoryLayout.loadFor(player);
        var armor = ProjectYArmorStorage.loadFor(player);
        var weapons = ProjectYWeaponLoadout.loadFor(player);
        Component title = Component.literal("Контейнер с артефактами");
        NetworkHooks.openScreen(player, new SimpleMenuProvider((id, inventory, viewer) ->
                ProjectYInventoryMenu.serverLoot(id, inventory, roubles, layout, armor, weapons, this,
                        blockPosition(), title, true, false, null, LootContainerKind.CRATE), title), buffer -> {
            buffer.writeVarInt(roubles);
            ProjectYInventoryLayout.write(layout, buffer);
            ProjectYArmorStorage.write(armor, buffer);
            ProjectYWeaponLoadout.write(weapons, buffer);
            buffer.writeBoolean(true);
            buffer.writeVarInt(getContainerSize());
            buffer.writeBlockPos(blockPosition());
            buffer.writeComponent(title);
            ProjectYInventoryMenu.writeLootData(buffer, true, false, null, LootContainerKind.CRATE);
        });
    }
    @Override public boolean isPickable() { return true; }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        configure(tag.getInt("Mode")); progress(tag.getInt("Progress"));
        if (tag.hasUUID("Owner")) owner = tag.getUUID("Owner");
        raidBound = tag.getBoolean("RaidBound"); ContainerHelper.loadAllItems(tag, items);
    }
    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Mode", mode()); tag.putInt("Progress", progress()); tag.putBoolean("RaidBound", raidBound);
        if (owner != null) tag.putUUID("Owner", owner);
        ContainerHelper.saveAllItems(tag, items);
    }
    @Override public int getContainerSize() { return items.size(); }
    @Override public boolean isEmpty() { return items.stream().allMatch(ItemStack::isEmpty); }
    @Override public ItemStack getItem(int slot) { return items.get(slot); }
    @Override public ItemStack removeItem(int slot, int count) { return ContainerHelper.removeItem(items, slot, count); }
    @Override public ItemStack removeItemNoUpdate(int slot) { return ContainerHelper.takeItem(items, slot); }
    @Override public void setItem(int slot, ItemStack stack) { items.set(slot, stack); }
    @Override public void setChanged() { }
    @Override public boolean stillValid(Player player) {
        return isAlive() && player.isAlive() && player.level() == level() && player.distanceToSqr(this) <= 64
                && (owner == null || owner.equals(player.getUUID()));
    }
    @Override public boolean canPlaceItem(int slot, ItemStack stack) { return false; }
    @Override public void clearContent() { items.clear(); }
}
