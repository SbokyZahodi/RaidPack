package com.raidpack.ai.corpse;

import com.raidpack.inventory.LootContainerKind;
import com.raidpack.inventory.LootSearchHistory;
import com.raidpack.inventory.LootGridLayout;
import com.raidpack.inventory.LootNpcIdentity;
import com.raidpack.inventory.ProjectYArmorStorage;
import com.raidpack.inventory.ProjectYCurrency;
import com.raidpack.inventory.ProjectYInventoryLayout;
import com.raidpack.inventory.ProjectYInventoryMenu;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.entity.IEntityAdditionalSpawnData;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3f;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Server-authoritative corpse: one entity is both the dead body and the loot
 * container.
 *
 * <p>On death the victim is removed instantly (no 20-tick vanilla fall) and a
 * corpse spawns in its place with the kill impulse as initial velocity. Mutants
 * and humanoids use an articulated server skeleton. Loot lives inside the corpse itself, so
 * no separate backpack entity is spawned for NPC/mutant deaths.</p>
 *
 * <p>Corpses persist until the raid ends (long lifetime + cleanup on raid
 * finish); they are never saved.</p>
 */
public abstract class CorpseEntity extends Mob implements IEntityAdditionalSpawnData, Container {
    private static final EntityDataAccessor<CompoundTag> DATA_POSE =
            SynchedEntityData.defineId(CorpseEntity.class,
                    EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Boolean> DATA_SETTLED =
            SynchedEntityData.defineId(CorpseEntity.class,
                    EntityDataSerializers.BOOLEAN);
    private static final Map<VoxelShape, List<AABB>> SHAPE_BOX_CACHE = new IdentityHashMap<>();
    private static final int MAX_CACHED_SHAPES = 1024;
    private static final int MAX_DETAIL_BOXES = 32;
    private CorpseRig rig;
    private CorpsePose previousPose, currentPose, renderPose;
    private double originX, originY, originZ;
    private int poseTick;
    private int poseSeq;
    private int lastReceivedSeq = -1;
    private AABB corpseBounds;
    private List<CorpseRig.Box> lastTerrain = List.of();
    private boolean reservedLoot;
    private BiConsumer<ServerPlayer, ItemStack> lootTaken;
    protected static final int LOOT_SLOTS = LootGridLayout.DEFAULT_CAPACITY;

    protected final NonNullList<ItemStack> loot =
            NonNullList.withSize(LOOT_SLOTS, ItemStack.EMPTY);

    protected CorpseEntity(EntityType<? extends CorpseEntity> type, Level level) {
        super(type, level);
        setNoAi(true);
        setSilent(true);
        setNoGravity(true);
        setPersistenceRequired();
        noPhysics = false;
    }

    /** Stable presentation key, e.g. {@code mutant:boar} or {@code npc}. */
    public abstract String corpseKind();

    /** Physics/render skeleton shared by the server solver and the client renderer. */
    public abstract CorpseSkeleton corpseSkeleton();

    /** Scale that maps the authored skeleton into world blocks. */
    public abstract float corpseScale();

    /** Kill impulse in blocks per tick; becomes the initial server velocity. */
    public void launch(Vec3 impulse) {
        originX = getX(); originY = getY(); originZ = getZ();
        CorpseSkeleton skeleton = corpseSkeleton();
        // Minecraft yaw is clockwise; JOML rotationY is counter-clockwise.
        // Mutants already use -bodyYaw, NPCs must match or the body spawns
        // facing away from the victim and the fling pushes it backwards
        // into whatever was behind the victim.
        float yaw = -getYRot();
        rig = createRig((float) Math.toRadians(yaw),
                new Vector3f((float) impulse.x, (float) impulse.y, (float) impulse.z).mul(20));
        currentPose = new CorpsePose(skeleton.bones.length);
        poseSeq = 0;
        syncSettledState();
        updatePhysicsBounds();
        publishPose();
    }

    /** Advance the usual collapse before adding a body that was dead on arrival. */
    public void settleBeforeSpawn() {
        for (int tick = 0; tick < 60 && !rig.asleep(); tick++) advancePhysics();
        syncSettledState();
        publishPose();
    }

    /** Initial velocities use solver units (metres/second); clients only receive poses. */
    protected CorpseRig createRig(float yaw, Vector3f velocity) {
        return new CorpseRig(corpseSkeleton(), corpseScale(), yaw, velocity);
    }

    @Override
    public void tick() {
        if (!level().isClientSide && tickCount >= CorpseBalance.LIFETIME_TICKS) {
            discard();
            return;
        }
        super.tick();
        if (!level().isClientSide && rig != null) {
            boolean wasAsleep = rig.asleep();
            // A settled corpse costs nothing: skip the block scan entirely until a
            // periodic re-check (block edits nearby must still wake it). Scanning
            // 64 settled corpses every tick was a permanent server drain.
            if (wasAsleep && tickCount % 20 != 0) {
                if (corpseBounds != null) setBoundingBox(corpseBounds);
                return;
            }
            if (advancePhysics()) publishPose();
            syncSettledState();
        }
        if (corpseBounds != null) setBoundingBox(corpseBounds);
    }

    private void syncSettledState() {
        boolean settled = rig != null && rig.settled();
        noPhysics = settled;
        if (entityData.get(DATA_SETTLED) != settled) {
            entityData.set(DATA_SETTLED, settled);
        }
    }

    /** True once the articulated ragdoll has come to rest on terrain and becomes pass-through. */
    public boolean isSettled() {
        return !level().isClientSide && rig != null ? rig.settled() : entityData.get(DATA_SETTLED);
    }

    private boolean advancePhysics() {
        List<CorpseRig.Box> terrain = new ArrayList<>();
        // Corners are swept between substeps, so only nearby terrain is needed.
        collectTerrainBoxes(corpseBounds.inflate(0.35), terrain);
        terrain = CorpseRig.mergeTerrain(terrain);
        if (rig.asleep() && !terrain.equals(lastTerrain)) rig.wake();
        lastTerrain = terrain;
        if (rig.asleep()) return false;
        rig.tick(terrain);
        updatePhysicsBounds();
        return true;
    }

    private void collectTerrainBoxes(AABB scan, List<CorpseRig.Box> terrain) {
        Level level = level();
        int minX = Mth.floor(scan.minX - 1.0E-7D) - 1;
        int maxX = Mth.floor(scan.maxX + 1.0E-7D) + 1;
        int minY = Math.max(level.getMinBuildHeight(), Mth.floor(scan.minY - 1.0E-7D) - 1);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, Mth.floor(scan.maxY + 1.0E-7D) + 1);
        int minZ = Mth.floor(scan.minZ - 1.0E-7D) - 1;
        int maxZ = Mth.floor(scan.maxZ + 1.0E-7D) + 1;
        CollisionContext context = CollisionContext.of(this);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                if (!level.hasChunk(bx >> 4, bz >> 4)) continue;
                for (int by = minY; by <= maxY; by++) {
                    cursor.set(bx, by, bz);
                    BlockState state = level.getBlockState(cursor);
                    if (state.isAir()) continue;
                    VoxelShape shape = state.getCollisionShape(level, cursor, context);
                    if (shape.isEmpty()) continue;
                    if (shape == Shapes.block()) {
                        if (bx < scan.maxX && bx + 1.0D > scan.minX
                                && by < scan.maxY && by + 1.0D > scan.minY
                                && bz < scan.maxZ && bz + 1.0D > scan.minZ) {
                            addTerrainBox(terrain, bx, by, bz, bx + 1.0D, by + 1.0D, bz + 1.0D);
                        }
                        continue;
                    }
                    AABB bounds = shape.bounds();
                    double bMinX = bounds.minX + bx, bMinY = bounds.minY + by, bMinZ = bounds.minZ + bz;
                    double bMaxX = bounds.maxX + bx, bMaxY = bounds.maxY + by, bMaxZ = bounds.maxZ + bz;
                    if (bMaxX <= scan.minX || bMinX >= scan.maxX
                            || bMaxY <= scan.minY || bMinY >= scan.maxY
                            || bMaxZ <= scan.minZ || bMinZ >= scan.maxZ) {
                        continue;
                    }
                    if (isCoarseCollisionBlock(state)) {
                        addTerrainBox(terrain, bMinX, bMinY, bMinZ, bMaxX, bMaxY, bMaxZ);
                        continue;
                    }
                    List<AABB> boxes;
                    synchronized (SHAPE_BOX_CACHE) {
                        if (SHAPE_BOX_CACHE.size() > MAX_CACHED_SHAPES) SHAPE_BOX_CACHE.clear();
                        boxes = SHAPE_BOX_CACHE.computeIfAbsent(shape, VoxelShape::toAabbs);
                    }
                    if (boxes.size() > MAX_DETAIL_BOXES) {
                        addTerrainBox(terrain, bMinX, bMinY, bMinZ, bMaxX, bMaxY, bMaxZ);
                        continue;
                    }
                    for (AABB box : boxes) {
                        double x0 = box.minX + bx, y0 = box.minY + by, z0 = box.minZ + bz;
                        double x1 = box.maxX + bx, y1 = box.maxY + by, z1 = box.maxZ + bz;
                        if (x1 > scan.minX && x0 < scan.maxX
                                && y1 > scan.minY && y0 < scan.maxY
                                && z1 > scan.minZ && z0 < scan.maxZ) {
                            addTerrainBox(terrain, x0, y0, z0, x1, y1, z1);
                        }
                    }
                }
            }
        }
    }

    private void addTerrainBox(List<CorpseRig.Box> terrain,
                               double minX, double minY, double minZ,
                               double maxX, double maxY, double maxZ) {
        terrain.add(new CorpseRig.Box(
                (float) (minX - originX), (float) (minY - originY), (float) (minZ - originZ),
                (float) (maxX - originX), (float) (maxY - originY), (float) (maxZ - originZ)));
    }

    /** Decorative full-mode props can carry multi-million-cell BitSet voxel shapes; use their AABB bounds. */
    private static boolean isCoarseCollisionBlock(BlockState state) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        return id != null && "zcraft_decorations".equals(id.getNamespace());
    }

    @Override
    public void travel(Vec3 input) {
        // The articulated mutant solver owns translation, gravity and contacts.
        if (rig != null) setDeltaMovement(Vec3.ZERO);
    }

    @Override protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(DATA_POSE, new CompoundTag());
        entityData.define(DATA_SETTLED, false);
    }

    private void updatePhysicsBounds() {
        Vector3f point = new Vector3f();
        double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
        double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        for (var body : rig.bodies) {
            if (body == null) continue;
            for (int corner = 0; corner < 8; corner++) {
                point.set((corner & 1) == 0 ? -body.half.x : body.half.x,
                        (corner & 2) == 0 ? -body.half.y : body.half.y,
                        (corner & 4) == 0 ? -body.half.z : body.half.z).rotate(body.rotation).add(body.position);
                minX = Math.min(minX, point.x); minY = Math.min(minY, point.y); minZ = Math.min(minZ, point.z);
                maxX = Math.max(maxX, point.x); maxY = Math.max(maxY, point.y); maxZ = Math.max(maxZ, point.z);
            }
        }
        corpseBounds = new AABB(originX + minX, originY + minY, originZ + minZ,
                originX + maxX, originY + maxY, originZ + maxZ);
        setPos((corpseBounds.minX + corpseBounds.maxX) * .5, corpseBounds.minY,
                (corpseBounds.minZ + corpseBounds.maxZ) * .5);
        setBoundingBox(corpseBounds);
    }

    private void publishPose() {
        rig.pose(currentPose.positions, currentPose.rotations);
        CompoundTag tag = new CompoundTag();
        tag.putInt("seq", poseSeq++);
        tag.putDouble("x", originX); tag.putDouble("y", originY); tag.putDouble("z", originZ);
        tag.putIntArray("bones", currentPose.encode());
        tag.putDouble("minX", corpseBounds.minX); tag.putDouble("minY", corpseBounds.minY); tag.putDouble("minZ", corpseBounds.minZ);
        tag.putDouble("maxX", corpseBounds.maxX); tag.putDouble("maxY", corpseBounds.maxY); tag.putDouble("maxZ", corpseBounds.maxZ);
        entityData.set(DATA_POSE, tag);
    }

    /**
     * Embeds the initial skeleton pose in the Forge entity spawn packet so clients
     * render frame 0 immediately on arrival, with zero invisible gap frames while
     * waiting for the first SynchedEntityData update.
     */
    protected final void writeInitialPose(FriendlyByteBuf buffer) {
        if (currentPose == null || corpseBounds == null) {
            buffer.writeBoolean(false);
            return;
        }
        buffer.writeBoolean(true);
        buffer.writeVarInt(Math.max(0, poseSeq - 1));
        buffer.writeDouble(originX);
        buffer.writeDouble(originY);
        buffer.writeDouble(originZ);
        buffer.writeDouble(corpseBounds.minX);
        buffer.writeDouble(corpseBounds.minY);
        buffer.writeDouble(corpseBounds.minZ);
        buffer.writeDouble(corpseBounds.maxX);
        buffer.writeDouble(corpseBounds.maxY);
        buffer.writeDouble(corpseBounds.maxZ);
        buffer.writeBoolean(rig != null && rig.settled());
        buffer.writeVarIntArray(currentPose.encode());
    }

    protected final void readInitialPose(FriendlyByteBuf buffer) {
        if (!buffer.readBoolean()) {
            return;
        }
        int seq = buffer.readVarInt();
        originX = buffer.readDouble();
        originY = buffer.readDouble();
        originZ = buffer.readDouble();
        corpseBounds = new AABB(
                buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        boolean settled = buffer.readBoolean();
        CorpsePose incoming = CorpsePose.decode(buffer.readVarIntArray());
        currentPose = incoming;
        previousPose = new CorpsePose(incoming.positions.length);
        previousPose.copyFrom(incoming);
        renderPose = new CorpsePose(incoming.positions.length);
        renderPose.copyFrom(incoming);
        poseTick = tickCount;
        lastReceivedSeq = seq;
        entityData.set(DATA_SETTLED, settled);
        noPhysics = settled;
        setBoundingBox(corpseBounds);
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DATA_SETTLED.equals(key)) {
            noPhysics = entityData.get(DATA_SETTLED);
            return;
        }
        if (!DATA_POSE.equals(key) || !level().isClientSide) return;
        CompoundTag tag = entityData.get(DATA_POSE);
        if (!tag.contains("bones")) return;
        int seq = tag.contains("seq") ? tag.getInt("seq") : lastReceivedSeq + 1;
        if (currentPose != null && seq <= lastReceivedSeq) {
            return;
        }
        CorpsePose incoming = CorpsePose.decode(tag.getIntArray("bones"));
        if (currentPose == null || currentPose.positions.length != incoming.positions.length) {
            previousPose = new CorpsePose(incoming.positions.length);
            previousPose.copyFrom(incoming);
            renderPose = new CorpsePose(incoming.positions.length);
            renderPose.copyFrom(incoming);
        } else {
            previousPose.copyFrom(currentPose);
        }
        currentPose = incoming;
        poseTick = tickCount;
        lastReceivedSeq = seq;
        originX = tag.getDouble("x"); originY = tag.getDouble("y"); originZ = tag.getDouble("z");
        corpseBounds = new AABB(tag.getDouble("minX"), tag.getDouble("minY"), tag.getDouble("minZ"),
                tag.getDouble("maxX"), tag.getDouble("maxY"), tag.getDouble("maxZ"));
        setBoundingBox(corpseBounds);
    }

    public CorpsePose interpolatedPose(float partial) {
        if (currentPose == null) return null;
        if (previousPose == null) return currentPose;
        // Server publishes every tick while the body moves, so frames are one tick
        // apart. Interpolating over the old two-tick window held each pose twice as
        // long and the fall looked like a slideshow.
        renderPose.interpolate(previousPose, currentPose, tickCount - poseTick + partial);
        return renderPose;
    }

    public Vec3 renderOrigin(float partial) {
        return new Vec3(originX - net.minecraft.util.Mth.lerp(partial, xOld, getX()),
                originY - net.minecraft.util.Mth.lerp(partial, yOld, getY()),
                originZ - net.minecraft.util.Mth.lerp(partial, zOld, getZ()));
    }

    // ---- Loot container interaction (same screen as backpacks/caches) ----

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            interact(serverPlayer);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    /**
     * Server-side right-click behaviour. Mutants override this to cut their
     * parts straight into the inventory; every other corpse opens the loot
     * screen.
     */
    protected void interact(ServerPlayer player) {
        openScreenFor(player);
    }

    public void openScreenFor(ServerPlayer player) {
        boolean alreadySearched = LootSearchHistory.isSearched(
                getPersistentData(), player.getUUID());
        int roubles = ProjectYCurrency.getRoubles(player);
        var layout = ProjectYInventoryLayout.loadFor(player);
        var armor = ProjectYArmorStorage.loadFor(player);
        var nvg = com.raidpack.inventory.ProjectYNvgStorage.loadFor(player);
        var weaponLoadout = ProjectYWeaponLoadout.loadFor(player);
        Component title = getCustomName() == null
                ? Component.translatable("g4.corpse.remains") : getCustomName();
        startOpen(player);
        boolean skinning = this instanceof MutantCorpseEntity;
        LootNpcIdentity identity = lootNpcIdentity();
        LootContainerKind kind = skinning ? LootContainerKind.MUTANT : LootContainerKind.BODY;

        MenuProvider provider = new SimpleMenuProvider((containerId, inventory, menuPlayer) -> {
            ProjectYInventoryMenu menu = ProjectYInventoryMenu.serverLoot(
                    containerId, inventory, roubles, layout, armor, weaponLoadout,
                    this, blockPosition(), title, alreadySearched, skinning, identity, kind)
                    .whenLootSearchCompleted(() -> LootSearchHistory.markSearched(
                            getPersistentData(), player.getUUID()));
            if (lootTaken != null) menu.whenLootTaken(stack -> lootTaken.accept(player, stack));
            return menu;
        }, title);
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
            ProjectYInventoryMenu.writeLootData(buffer, alreadySearched, skinning, identity, kind);
        });
    }

    protected LootNpcIdentity lootNpcIdentity() {
        return null;
    }

    public void whenLootTaken(BiConsumer<ServerPlayer, ItemStack> onTaken) {
        lootTaken = onTaken;
    }

    /** Encounter supplies stay on the body until a player searches it. */
    public void reserveLoot() {
        reservedLoot = true;
    }

    public boolean hasReservedLoot() {
        return reservedLoot;
    }

    // ---- Container ----

    @Override
    public int getContainerSize() {
        return LOOT_SLOTS;
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack stack : loot) {
            if (!stack.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot >= 0 && slot < loot.size() ? loot.get(slot) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (slot < 0 || slot >= loot.size()) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = ContainerHelper.removeItem(loot, slot, amount);
        if (!removed.isEmpty()) {
            setChanged();
        }
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (slot < 0 || slot >= loot.size()) {
            return ItemStack.EMPTY;
        }
        return ContainerHelper.takeItem(loot, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot < 0 || slot >= loot.size()) {
            return;
        }
        loot.set(slot, stack);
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
        return false;
    }

    @Override
    public void clearContent() {
        loot.clear();
    }

    /** First-fit placement used by loot tables; merges with matching stacks first. */
    public ItemStack addLoot(ItemStack stack) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack remainder = stack.copy();
        for (int slot = 0; slot < getContainerSize() && !remainder.isEmpty(); slot++) {
            ItemStack existing = getItem(slot);
            if (existing.isEmpty() || !ItemStack.isSameItemSameTags(existing, remainder)) {
                continue;
            }
            int space = Math.min(existing.getMaxStackSize(), getMaxStackSize()) - existing.getCount();
            if (space <= 0) {
                continue;
            }
            int moved = Math.min(space, remainder.getCount());
            existing.grow(moved);
            remainder.shrink(moved);
        }
        for (int slot = 0; slot < getContainerSize() && !remainder.isEmpty(); slot++) {
            if (!getItem(slot).isEmpty()) {
                continue;
            }
            int place = Math.min(remainder.getCount(),
                    Math.min(remainder.getMaxStackSize(), getMaxStackSize()));
            ItemStack placed = remainder.copy();
            placed.setCount(place);
            setItem(slot, placed);
            remainder.shrink(place);
        }
        setChanged();
        return remainder;
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Loot")) {
            ContainerHelper.loadAllItems(tag.getCompound("Loot"), loot);
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        CompoundTag lootTag = new CompoundTag();
        ContainerHelper.saveAllItems(lootTag, loot);
        tag.put("Loot", lootTag);
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return true;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void pushEntities() {
        if (isSettled()) {
            return;
        }
        super.pushEntities();
    }

    @Override
    protected void doPush(Entity entity) {
        if (isSettled()) {
            return;
        }
        super.doPush(entity);
    }

    @Override
    public void push(Entity entity) {
        if (isSettled()) {
            return;
        }
        super.push(entity);
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public float getPickRadius() {
        return 0.6F;
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public boolean canCollideWith(Entity entity) {
        return false;
    }

    @Override
    public boolean canBeHitByProjectile() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        // Flat resting AABBs are short, so vanilla's size*64 cutoff hides corpses at ~40-55m.
        return distance < 160.0D * 160.0D;
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
