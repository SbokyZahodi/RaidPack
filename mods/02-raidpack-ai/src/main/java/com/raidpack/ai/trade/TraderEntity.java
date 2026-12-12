package com.raidpack.ai.trade;

import com.raidpack.trade.FieldTrade;
import com.raidpack.trade.TraderTrade;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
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
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.entity.IEntityAdditionalSpawnData;

/**
 * Base-dwelling trader NPC.
 *
 * <p>The body is a full OFT Legacy suit rendered directly by
 * {@code TraderRenderer} — no player skin is involved. The suit id travels
 * with the Forge spawn packet, so the client always knows which costume to
 * draw.</p>
 */
public final class TraderEntity extends PathfinderMob implements IEntityAdditionalSpawnData, BaseNpcState {
    private static final String KEY_HOME_YAW = "project_y_home_yaw";
    private static final EntityDataAccessor<Float> DATA_HOME_YAW =
            SynchedEntityData.defineId(TraderEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_ATTENTION_PLAYER =
            SynchedEntityData.defineId(TraderEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> DATA_ATTENTION_MODE =
            SynchedEntityData.defineId(TraderEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_IDLE_ROUTINE =
            SynchedEntityData.defineId(TraderEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> DATA_GLANCE_YAW =
            SynchedEntityData.defineId(TraderEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Byte> DATA_GESTURE_TYPE =
            SynchedEntityData.defineId(TraderEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Integer> DATA_GESTURE_SEQ =
            SynchedEntityData.defineId(TraderEntity.class, EntityDataSerializers.INT);

    private int tradingPlayerId = -1;
    private long tradingUntilTick;

    public TraderEntity(EntityType<? extends PathfinderMob> type, Level level) {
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

    public void setTraderId(String traderId) {
        getPersistentData().putString(TraderTrade.KEY_TRADER_ID,
                traderId == null ? "" : traderId);
    }

    public String getTraderId() {
        return getPersistentData().getString(TraderTrade.KEY_TRADER_ID);
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }

    @Override
    public void writeSpawnData(net.minecraft.network.FriendlyByteBuf buffer) {
        buffer.writeUtf(getTraderId(), 32);
    }

    @Override
    public void readSpawnData(net.minecraft.network.FriendlyByteBuf buffer) {
        setTraderId(buffer.readUtf(32));
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !isAlive()) {
            return InteractionResult.PASS;
        }
        if (level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            TraderDirector.openFor(serverPlayer, this);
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
        entityData.define(DATA_IDLE_ROUTINE, BaseNpcBehavior.IdleRoutine.RELAXED_LEFT.id);
        entityData.define(DATA_GLANCE_YAW, 0.0F);
        entityData.define(DATA_GESTURE_TYPE, BaseNpcBehavior.Gesture.NONE.id);
        entityData.define(DATA_GESTURE_SEQ, 0);
    }

    @Override
    public BaseNpcBehavior.Role npcRole() {
        return BaseNpcBehavior.Role.TRADER;
    }

    @Override
    public boolean usesBaseNpcPosture() {
        String id = getTraderId();
        return !FieldTrade.isFieldTrader(id) && !id.startsWith("hub:");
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
        if (level().isClientSide || player == null || !usesBaseNpcPosture()) {
            return;
        }
        tradingPlayerId = player.getId();
        tradingUntilTick = level().getGameTime() + 260L;
        triggerGesture(BaseNpcBehavior.Gesture.TRADE_OPEN);
    }

    @Override
    public void onPlayerDealCompleted(ServerPlayer player) {
        if (level().isClientSide || player == null || !usesBaseNpcPosture()) {
            return;
        }
        tradingPlayerId = player.getId();
        tradingUntilTick = level().getGameTime() + 140L;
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
        if (tag.contains(TraderTrade.KEY_TRADER_ID)) {
            setTraderId(tag.getString(TraderTrade.KEY_TRADER_ID));
        }
        if (tag.contains(KEY_HOME_YAW)) {
            setHomeYaw(tag.getFloat(KEY_HOME_YAW));
        }
        // Base traders survive reloads and never despawn or wander off.
        setPersistenceRequired();
        setInvulnerable(!com.raidpack.trade.FieldTrade.isFieldTrader(getTraderId()));
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString(TraderTrade.KEY_TRADER_ID, getTraderId());
        if (hasHomeYaw()) {
            tag.putFloat(KEY_HOME_YAW, getHomeYaw());
        }
    }

    /** Applies the display name for a freshly spawned or normalized base trader. */
    public void applyTraderName(Component displayName) {
        setCustomName(displayName);
        setCustomNameVisible(true);
    }
}
