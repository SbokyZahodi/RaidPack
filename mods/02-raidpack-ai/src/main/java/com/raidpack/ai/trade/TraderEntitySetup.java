package com.raidpack.ai.trade;

import com.raidpack.ExampleMod;
import com.raidpack.trade.TraderTrade;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

/** MOD-bus setup for AI-domain entities that need attribute suppliers. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class TraderEntitySetup {
    private TraderEntitySetup() {
    }

    @SubscribeEvent
    public static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(ExampleMod.TRADER.get(), TraderEntity.createAttributes().build());
        event.put(ExampleMod.FENCE.get(),
                com.raidpack.ai.trade.FenceEntity.createAttributes().build());
        event.put(ExampleMod.INFORMANT.get(), InformantEntity.createAttributes().build());
    }

    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        TraderTrade.installReactionHooks(
                (player, entity) -> {
                    if (entity instanceof TraderEntity trader) {
                        trader.onPlayerDealCompleted(player);
                    }
                },
                (player, fencePos) -> findFenceAt(player, fencePos, true),
                (player, fencePos) -> findFenceAt(player, fencePos, false));
    }

    private static void findFenceAt(ServerPlayer player, Vec3 fencePos, boolean dealCompleted) {
        AABB box = AABB.ofSize(fencePos, 3.0D, 3.0D, 3.0D);
        FenceEntity nearest = null;
        double bestDist = Double.MAX_VALUE;
        for (FenceEntity fence : player.serverLevel().getEntitiesOfClass(FenceEntity.class, box, FenceEntity::isAlive)) {
            double dist = fence.position().distanceToSqr(fencePos);
            if (dist < bestDist) {
                bestDist = dist;
                nearest = fence;
            }
        }
        if (nearest != null) {
            if (dealCompleted) {
                nearest.onPlayerDealCompleted(player);
            } else {
                nearest.onPlayerCloseTrade(player);
            }
        }
    }
}
