package com.example.examplemod.ai.trade;

import com.example.examplemod.trade.TraderTrade;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerPlayer;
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
public final class TraderEntity extends PathfinderMob implements IEntityAdditionalSpawnData {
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
        goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 8.0F));
        goalSelector.addGoal(2, new RandomLookAroundGoal(this));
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
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains(TraderTrade.KEY_TRADER_ID)) {
            setTraderId(tag.getString(TraderTrade.KEY_TRADER_ID));
        }
        // Base traders survive reloads and never despawn or wander off.
        setPersistenceRequired();
        setInvulnerable(!com.example.examplemod.trade.FieldTrade.isFieldTrader(getTraderId()));
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString(TraderTrade.KEY_TRADER_ID, getTraderId());
    }

    /** Applies the display name for a freshly spawned or normalized base trader. */
    public void applyTraderName(Component displayName) {
        setCustomName(displayName);
        setCustomNameVisible(true);
    }
}
