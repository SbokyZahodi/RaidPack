package com.raidpack.ai.trade;

import net.minecraft.server.level.ServerPlayer;

/**
 * Synced posture, gaze-attention, and one-shot gesture contract shared by
 * stationary base NPCs ({@link TraderEntity} and {@link FenceEntity}).
 */
public interface BaseNpcState {
    BaseNpcBehavior.Role npcRole();

    boolean usesBaseNpcPosture();

    boolean hasHomeYaw();

    float getHomeYaw();

    void setHomeYaw(float yaw);

    int getAttentionPlayerId();

    void setAttentionPlayerId(int entityId);

    byte getAttentionMode();

    void setAttentionMode(byte mode);

    byte getIdleRoutine();

    void setIdleRoutine(byte routine);

    float getGlanceYaw();

    void setGlanceYaw(float yaw);

    byte getGestureType();

    int getGestureSeq();

    void triggerGesture(BaseNpcBehavior.Gesture gesture);

    int getTradingPlayerId();

    long getTradingUntilTick();

    void onPlayerOpenTrade(ServerPlayer player);

    void onPlayerDealCompleted(ServerPlayer player);

    void onPlayerCloseTrade(ServerPlayer player);
}
