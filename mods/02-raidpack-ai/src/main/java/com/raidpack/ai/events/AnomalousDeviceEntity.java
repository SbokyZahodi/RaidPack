package com.raidpack.ai.events;

import com.raidpack.extraction.AgropromRaid;
import com.raidpack.infection.*;
import com.raidpack.inventory.*;
import com.raidpack.world.RaidTier;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Event installation, sealed hazardous case, or an opened persistent six-slot loot case. */
public final class AnomalousDeviceEntity extends Entity implements Container {
    public static final int INSTALLATION = 0, UNSTABLE = 1, OPENED = 2, SCANNER = 3;
    private static final EntityDataAccessor<Integer> MODE = SynchedEntityData.defineId(AnomalousDeviceEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PROGRESS = SynchedEntityData.defineId(AnomalousDeviceEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> RUN_AT = SynchedEntityData.defineId(AnomalousDeviceEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Boolean> DESTROYED = SynchedEntityData.defineId(AnomalousDeviceEntity.class, EntityDataSerializers.BOOLEAN);
    private final NonNullList<ItemStack> items = NonNullList.withSize(AnomalousEventRules.CASE_SLOTS, ItemStack.EMPTY);
    /** Server-only cache so the wide background is not scanned every tick. */
    private final List<UUID> backgroundPlayers = new ArrayList<>();
    private long nextBackgroundScan;
    private UUID owner;
    private boolean raidBound;
    private RaidTier raidTier = RaidTier.SOUTH;
    public AnomalousDeviceEntity(EntityType<? extends AnomalousDeviceEntity> type, Level level) {
        super(type, level); setInvulnerable(true); setNoGravity(true);
    }
    @Override protected void defineSynchedData() {
        entityData.define(MODE, INSTALLATION); entityData.define(PROGRESS, 0);
        entityData.define(RUN_AT, 0L); entityData.define(DESTROYED, false);
    }
    public int mode() { return entityData.get(MODE); }
    @Override public boolean shouldRenderAtSqrDistance(double distance) {
        return mode() == INSTALLATION ? distance < 256D * 256D : super.shouldRenderAtSqrDistance(distance);
    }
    public int progress() { return entityData.get(PROGRESS); }
    public void configure(int mode) {
        entityData.set(MODE, mode);
        refreshDimensions();
    }
    public RaidTier raidTier() { return raidTier; }
    public void setRaidTier(RaidTier tier) { this.raidTier = tier == null ? RaidTier.SOUTH : tier; }
    public void progress(int value) { entityData.set(PROGRESS, value); }
    public void startPresentation() { entityData.set(RUN_AT, level().getGameTime()); }
    public boolean destroyed() { return entityData.get(DESTROYED); }
    public void markDestroyed() {
        entityData.set(DESTROYED, true);
        entityData.set(PROGRESS, 0);
        entityData.set(RUN_AT, 0L);
    }
    public boolean running() { return !destroyed() && entityData.get(RUN_AT) > 0 && progress() < 100; }
    public float runningAge(float partial) { return level().getGameTime() - entityData.get(RUN_AT) + partial; }
    @Override public EntityDimensions getDimensions(Pose pose) {
        if (mode() == INSTALLATION) return EntityDimensions.fixed(1.7F, 2.22F);
        if (mode() == SCANNER) return EntityDimensions.fixed(0.75F, 0.95F);
        return super.getDimensions(pose);
    }
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (MODE.equals(key)) refreshDimensions();
    }
    public void opened(ServerPlayer player, CompoundTag contents) {
        configure(OPENED); owner = player.getUUID(); raidBound = AgropromRaid.isActive(player);
        ContainerHelper.loadAllItems(contents, items);
    }
    @Override public void tick() {
        super.tick();
        if (level().isClientSide) return;
        if (mode() == UNSTABLE && progress() < 100) {
            tickUnstableRadiation();
        } else if (mode() == SCANNER) {
            tickScannerBeacon();
        } else if (mode() == OPENED) {
            if (isEmpty()) { discard(); return; }
            if (raidBound && level().getServer() != null) {
                var player = level().getServer().getPlayerList().getPlayer(owner);
                if (player != null && (!AgropromRaid.isActive(player) || player.level() != level())) discard();
            }
        }
    }
    private void tickScannerBeacon() {
        if (tickCount % 60 != 0) return;
        if (!(level() instanceof net.minecraft.server.level.ServerLevel serverLevel)) return;
        if (level().getNearestPlayer(this, 28.0D) == null) return;
        serverLevel.playSound(null, getX(), getY() + 0.65D, getZ(),
                RaidEventSounds.SCANNER_BEACON.get(), net.minecraft.sounds.SoundSource.AMBIENT, 0.36F, 1.0F);
    }

    /**
     * Close field dose every tick. The 48-block background list is refreshed
     * once per {@code BACKGROUND_INTERVAL}, then each cached player receives a
     * continuous fractional dose without a fresh wide scan. Passive clearance
     * does not erase the trace field while the player remains in it, and no HUD
     * notice is posted.
     */
    private void tickUnstableRadiation() {
        double strongSquared = (double) AnomalousEventRules.FIELD_RADIUS * AnomalousEventRules.FIELD_RADIUS;
        double backgroundSquared = (double) AnomalousEventRules.BACKGROUND_RADIUS * AnomalousEventRules.BACKGROUND_RADIUS;
        long gameTime = level().getGameTime();
        int closeDose = AnomalousEventRules.fieldDose(raidTier);
        InfectionTier closeTier = AnomalousEventRules.fieldTier(raidTier);
        int traceDose = AnomalousEventRules.backgroundDose(raidTier);
        InfectionTier traceTier = AnomalousEventRules.backgroundTier(raidTier);
        for (Player nearby : level().getEntitiesOfClass(Player.class,
                getBoundingBox().inflate(AnomalousEventRules.FIELD_RADIUS))) {
            if (nearby instanceof ServerPlayer player && player.isAlive() && !player.isCreative() && !player.isSpectator()
                    && player.distanceToSqr(this) <= strongSquared)
                PlayerInfections.addPerSecond(player, InfectionType.RADIATION, closeDose, closeTier);
        }
        if (gameTime >= nextBackgroundScan) {
            nextBackgroundScan = gameTime + AnomalousEventRules.BACKGROUND_INTERVAL;
            backgroundPlayers.clear();
            for (Player nearby : level().getEntitiesOfClass(Player.class,
                    getBoundingBox().inflate(AnomalousEventRules.BACKGROUND_RADIUS))) {
                if (!(nearby instanceof ServerPlayer player) || !player.isAlive() || player.isCreative()
                        || player.isSpectator()) continue;
                double distanceSquared = player.distanceToSqr(this);
                if (distanceSquared > strongSquared && distanceSquared <= backgroundSquared)
                    backgroundPlayers.add(player.getUUID());
            }
        }
        if (backgroundPlayers.isEmpty()) return;
        var server = level().getServer();
        if (server == null) return;
        for (UUID id : backgroundPlayers) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null || !player.isAlive() || player.isCreative() || player.isSpectator()
                    || player.level() != level()) continue;
            double distanceSquared = player.distanceToSqr(this);
            if (distanceSquared <= strongSquared || distanceSquared > backgroundSquared) continue;
            PlayerInfections.addContinuous(player, InfectionType.RADIATION,
                    traceDose, AnomalousEventRules.BACKGROUND_INTERVAL, traceTier);
        }
    }
    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer server) {
            if (mode() == OPENED) openLoot(server);
            else if (mode() == SCANNER) ScientistScanDirector.interactScanner(server, this);
            else RaidEventDirector.interactDevice(server, this);
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }
    @Override public InteractionResult interactAt(Player player, Vec3 hit, InteractionHand hand) { return interact(player, hand); }
    public void openLoot(ServerPlayer player) {
        if (mode() != OPENED || !stillValid(player)) return;
        int roubles = ProjectYCurrency.getRoubles(player);
        var layout = ProjectYInventoryLayout.loadFor(player);
        var armor = ProjectYArmorStorage.loadFor(player);
        var nvg = com.raidpack.inventory.ProjectYNvgStorage.loadFor(player);
        var weapons = ProjectYWeaponLoadout.loadFor(player);
        Component title = Component.translatable("g4.container.artifact_title");
        NetworkHooks.openScreen(player, new SimpleMenuProvider((id, inventory, viewer) ->
                ProjectYInventoryMenu.serverLoot(id, inventory, roubles, layout, armor, weapons, this,
                        blockPosition(), title, true, false, null, LootContainerKind.CRATE), title), buffer -> {
            buffer.writeVarInt(roubles);
            ProjectYInventoryLayout.write(layout, buffer);
            ProjectYArmorStorage.write(armor, buffer);
            com.raidpack.inventory.ProjectYNvgStorage.write(nvg, buffer);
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
        entityData.set(RUN_AT, tag.getLong("RunAt"));
        entityData.set(DESTROYED, tag.getBoolean("Destroyed"));
        if (tag.hasUUID("Owner")) owner = tag.getUUID("Owner");
        raidBound = tag.getBoolean("RaidBound");
        RaidTier loadedTier = tag.contains("RaidTier") ? RaidTier.byNumber(tag.getInt("RaidTier")) : null;
        raidTier = loadedTier == null ? RaidTier.SOUTH : loadedTier;
        ContainerHelper.loadAllItems(tag, items);
    }
    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Mode", mode()); tag.putInt("Progress", progress()); tag.putBoolean("RaidBound", raidBound);
        tag.putLong("RunAt", entityData.get(RUN_AT));
        tag.putBoolean("Destroyed", destroyed());
        tag.putInt("RaidTier", raidTier.number());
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
