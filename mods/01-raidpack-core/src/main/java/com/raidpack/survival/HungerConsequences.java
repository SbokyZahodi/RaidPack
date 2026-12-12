package com.raidpack.survival;

import com.raidpack.ExampleMod;
import com.raidpack.content.artefact.ArtefactProperties.UniqueEffect;
import com.raidpack.inventory.ArtefactEquipment;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.food.FoodData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Server-authoritative consequences of a hungry player:
 * a movement penalty below 40% of the food bar and slow starvation damage
 * below 15%. The server owns the state, so no client input is involved.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HungerConsequences {
    private static final UUID SPEED_PENALTY_ID =
            UUID.fromString("b2f3c2d4-5a6e-4f70-8c91-0d2e3f4a5b6c");
    private static final AttributeModifier SPEED_PENALTY = new AttributeModifier(
            SPEED_PENALTY_ID, "projecty_low_hunger", -LowHungerRules.SPEED_PENALTY,
            AttributeModifier.Operation.MULTIPLY_TOTAL);
    private static final Map<ServerPlayer, Integer> STARVATION_TICKS = new WeakHashMap<>();
    private static final String HUNGER_DEBT_TENTHS = "project_y_hunger_debt_tenths";

    private HungerConsequences() {
    }

    /**
     * Spends a percentage of the food bar for a medicine dose. Whole points are
     * removed immediately; the remaining tenths are stored on the player and
     * paid by the next dose, so repeated 7% uses stay exact on an integer bar.
     */
    public static void spendFood(ServerPlayer player, int percent) {
        if (percent <= 0 || player.getAbilities().instabuild) {
            return;
        }
        int adjustedPercent = Math.max(1, (int) Math.round(percent * ArtefactEquipment.hungerDrainMultiplier(player)));
        FoodData food = player.getFoodData();
        CompoundTag data = player.getPersistentData();
        LowHungerRules.FoodCost cost = LowHungerRules.spendFood(
                food.getFoodLevel(), adjustedPercent, data.getInt(HUNGER_DEBT_TENTHS));
        food.setFoodLevel(cost.foodLevel());
        // Saturation is a hidden buffer. Clamp it so the visible cost is not
        // silently absorbed by a reserve built up before the dose.
        if (food.getSaturationLevel() > cost.foodLevel()) {
            food.setSaturation(cost.foodLevel());
        }
        if (cost.carriedTenths() == 0) {
            data.remove(HUNGER_DEBT_TENTHS);
        } else {
            data.putInt(HUNGER_DEBT_TENTHS, cost.carriedTenths());
        }
    }

    /** A respawn starts from a full food bar, so no fractional debt carries over. */
    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (event.isWasDeath()) {
            event.getEntity().getPersistentData().remove(HUNGER_DEBT_TENTHS);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) {
            return;
        }
        if (!player.isAlive() || player.isCreative() || player.isSpectator()) {
            STARVATION_TICKS.remove(player);
            setSpeedPenalty(player, false);
            return;
        }
        int foodLevel = player.getFoodData().getFoodLevel();
        boolean slowed = LowHungerRules.slowsMovement(foodLevel)
                && !ArtefactEquipment.effects(player).has(UniqueEffect.GELIY_LIGHTNESS);
        setSpeedPenalty(player, slowed);
        tickStarvation(player, foodLevel);
    }

    private static void setSpeedPenalty(ServerPlayer player, boolean slowed) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) {
            return;
        }
        boolean alreadySlowed = speed.getModifier(SPEED_PENALTY_ID) != null;
        if (slowed && !alreadySlowed) {
            // Transient: the tick handler restores it after every relog, and a
            // saved modifier cannot outlive the condition that created it.
            speed.addTransientModifier(SPEED_PENALTY);
        } else if (!slowed && alreadySlowed) {
            speed.removeModifier(SPEED_PENALTY_ID);
        }
    }

    private static void tickStarvation(ServerPlayer player, int foodLevel) {
        if (!LowHungerRules.starves(foodLevel)) {
            STARVATION_TICKS.remove(player);
            return;
        }
        int elapsed = STARVATION_TICKS.getOrDefault(player, 0) + 1;
        if (elapsed < LowHungerRules.STARVATION_PERIOD_TICKS) {
            STARVATION_TICKS.put(player, elapsed);
            return;
        }
        STARVATION_TICKS.put(player, 0);
        // Vanilla starve damage gives the usual death message and bypasses
        // armour, while still going through the normal hurt/death pipeline.
        player.hurt(player.damageSources().starve(), LowHungerRules.STARVATION_DAMAGE);
    }
}
