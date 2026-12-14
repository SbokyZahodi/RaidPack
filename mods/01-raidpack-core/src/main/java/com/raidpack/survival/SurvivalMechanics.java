package com.raidpack.survival;

import com.raidpack.Config;
import com.raidpack.ExampleMod;
import com.raidpack.inventory.ArtefactEquipment;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.WeakHashMap;

/** Survival pacing overrides: no vanilla food regen, slower hunger drain, quiet advancements. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SurvivalMechanics {
    private static final Map<ServerPlayer, Float> LAST_EXHAUSTION = new WeakHashMap<>();

    private SurvivalMechanics() {
    }

    /** {@code naturalRegeneration} only covers vanilla hunger-based healing,
     * so medkit and stimulant healing in the medical module is unaffected.
     * Advancement progress is still tracked and stays visible on the {@code L} screen;
     * only the chat broadcast and toast fanfare are muted. */
    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        server.getGameRules().getRule(GameRules.RULE_ANNOUNCE_ADVANCEMENTS).set(false, server);
        if (Config.naturalRegenerationEnabled) {
            return;
        }
        server.getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION).set(false, server);
    }

    /** Vanilla hunger drain is exhaustion-driven, so re-scaling exhaustion
     * gains between ticks stretches the same activity costs over more time. */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END
                || !(event.player instanceof ServerPlayer player)
                || !player.isAlive()) {
            return;
        }
        FoodData food = player.getFoodData();
        float current = food.getExhaustionLevel();
        Float previous = LAST_EXHAUSTION.put(player, current);
        double scale = factor() * ArtefactEquipment.hungerDrainMultiplier(player)
                * com.raidpack.armor.ArmorProgression.exhaustionMultiplier(player);
        if (Math.abs(scale - 1.0D) < 1.0E-4D || previous == null || current <= previous) {
            return;
        }
        float added = current - previous;
        food.setExhaustion((float) (previous + added * scale));
    }

    private static double factor() {
        return Config.hungerExhaustionFactor;
    }
}
