package com.raidpack.ai.trade;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * Base-dwelling fence (Скупщик): accepts extraction loot in exchange for
 * roubles. Same stationary invulnerable pattern as {@link TraderEntity},
 * but right-clicking opens the sell staging menu instead of a storefront.
 */
public final class FenceEntity extends PathfinderMob implements BaseNpcState {
    private static final String KEY_HOME_YAW = "project_y_home_yaw";
    private static final EntityDataAccessor<Float> DATA_HOME_YAW =
            SynchedEntityData.defineId(FenceEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_ATTENTION_PLAYER =
            SynchedEntityData.defineId(FenceEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> DATA_ATTENTION_MODE =
            SynchedEntityData.defineId(FenceEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_IDLE_ROUTINE =
            SynchedEntityData.defineId(FenceEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> DATA_GLANCE_YAW =
            SynchedEntityData.defineId(FenceEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Byte> DATA_GESTURE_TYPE =
            SynchedEntityData.defineId(FenceEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Integer> DATA_GESTURE_SEQ =
            SynchedEntityData.defineId(FenceEntity.class, EntityDataSerializers.INT);

    private int tradingPlayerId = -1;
    private long tradingUntilTick;

    public FenceEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        setCanPickUpLoot(false);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.0D);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(1, new BaseNpcPostureGoal(this));
        goalSelector.addGoal(2, new LookAtPlayerGoal(this, Player.class, 8.0F));
        goalSelector.addGoal(3, new RandomLookAroundGoal(this));
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !isAlive()) {
            return InteractionResult.PASS;
        }
        if (level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            FenceDirector.openFor(serverPlayer, this);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(DATA_HOME_YAW, Float.NaN);
        entityData.define(DATA_ATTENTION_PLAYER, -1);
        entityData.define(DATA_ATTENTION_MODE, BaseNpcBehavior.AttentionMode.IDLE.id);
        entityData.define(DATA_IDLE_ROUTINE, BaseNpcBehavior.IdleRoutine.RELAXED_RIGHT.id);
        entityData.define(DATA_GLANCE_YAW, 0.0F);
        entityData.define(DATA_GESTURE_TYPE, BaseNpcBehavior.Gesture.NONE.id);
        entityData.define(DATA_GESTURE_SEQ, 0);
    }

    @Override
    public BaseNpcBehavior.Role npcRole() {
        return BaseNpcBehavior.Role.FENCE;
    }

    @Override
    public boolean usesBaseNpcPosture() {
        return true;
    }

    @Override
    public boolean hasHomeYaw() {
        return !Float.isNaN(entityData.get(DATA_HOME_YAW));
    }

    @Override
    public float getHomeYaw() {
        float yaw = entityData.get(DATA_HOME_YAW);
        return Float.isNaN(yaw) ? Mth.wrapDegrees(getYRot()) : yaw;
    }

    @Override
    public void setHomeYaw(float yaw) {
        entityData.set(DATA_HOME_YAW, Mth.wrapDegrees(yaw));
    }

    @Override
    public int getAttentionPlayerId() {
        return entityData.get(DATA_ATTENTION_PLAYER);
    }

    @Override
    public void setAttentionPlayerId(int entityId) {
        entityData.set(DATA_ATTENTION_PLAYER, entityId);
    }

    @Override
    public byte getAttentionMode() {
        return entityData.get(DATA_ATTENTION_MODE);
    }

    @Override
    public void setAttentionMode(byte mode) {
        entityData.set(DATA_ATTENTION_MODE, mode);
    }

    @Override
    public byte getIdleRoutine() {
        return entityData.get(DATA_IDLE_ROUTINE);
    }

    @Override
    public void setIdleRoutine(byte routine) {
        entityData.set(DATA_IDLE_ROUTINE, routine);
    }

    @Override
    public float getGlanceYaw() {
        return entityData.get(DATA_GLANCE_YAW);
    }

    @Override
    public void setGlanceYaw(float yaw) {
        entityData.set(DATA_GLANCE_YAW, Mth.wrapDegrees(yaw));
    }

    @Override
    public byte getGestureType() {
        return entityData.get(DATA_GESTURE_TYPE);
    }

    @Override
    public int getGestureSeq() {
        return entityData.get(DATA_GESTURE_SEQ);
    }

    @Override
    public void triggerGesture(BaseNpcBehavior.Gesture gesture) {
        if (level().isClientSide || gesture == null || gesture == BaseNpcBehavior.Gesture.NONE) {
            return;
        }
        entityData.set(DATA_GESTURE_TYPE, gesture.id);
        entityData.set(DATA_GESTURE_SEQ, entityData.get(DATA_GESTURE_SEQ) + 1);
    }

    @Override
    public int getTradingPlayerId() {
        return tradingPlayerId;
    }

    @Override
    public long getTradingUntilTick() {
        return tradingUntilTick;
    }

    @Override
    public void onPlayerOpenTrade(ServerPlayer player) {
        if (level().isClientSide || player == null) {
            return;
        }
        tradingPlayerId = player.getId();
        tradingUntilTick = level().getGameTime() + 600L;
        triggerGesture(BaseNpcBehavior.Gesture.TRADE_OPEN);
    }

    @Override
    public void onPlayerDealCompleted(ServerPlayer player) {
        if (level().isClientSide || player == null) {
            return;
        }
        tradingPlayerId = player.getId();
        tradingUntilTick = level().getGameTime() + 200L;
        triggerGesture(BaseNpcBehavior.Gesture.DEAL_COMPLETE);
    }

    @Override
    public void onPlayerCloseTrade(ServerPlayer player) {
        if (player != null && player.getId() == tradingPlayerId) {
            tradingPlayerId = -1;
            tradingUntilTick = 0L;
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains(KEY_HOME_YAW)) {
            setHomeYaw(tag.getFloat(KEY_HOME_YAW));
        }
        // The fence survives reloads and never despawns or wanders off.
        setPersistenceRequired();
        setInvulnerable(true);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (hasHomeYaw()) {
            tag.putFloat(KEY_HOME_YAW, getHomeYaw());
        }
    }

    /** Applies the display name for a freshly spawned fence. */
    public void applyFenceName(String displayName) {
        setCustomName(Component.literal(displayName));
        setCustomNameVisible(true);
    }
}
