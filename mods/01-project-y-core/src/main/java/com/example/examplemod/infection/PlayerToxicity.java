package com.example.examplemod.infection;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.SyncInfectionHealthPacket;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Server-authoritative toxicity accumulated from specialized detox pills.
 * Clears naturally over time and drains health smoothly at high levels.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PlayerToxicity {
    private static final String KEY = "project_y_toxicity";
    private static final String LAST_CLEAR_TICK = "project_y_toxicity_last_tick";
    private static final ResourceKey<DamageType> INFECTION_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, new ResourceLocation(ExampleMod.MODID, "infection"));

    private PlayerToxicity() {
    }

    public static int get(Player player) {
        if (player == null) {
            return 0;
        }
        return ToxicityRules.clamp(player.getPersistentData().getInt(KEY));
    }

    public static int add(ServerPlayer player, int amount) {
        if (player == null || player.level().isClientSide || amount <= 0) {
            return get(player);
        }
        int current = get(player);
        int updated = ToxicityRules.add(current, amount);
        if (updated != current) {
            CompoundTag data = player.getPersistentData();
            data.putInt(KEY, updated);
            if (!data.contains(LAST_CLEAR_TICK, Tag.TAG_LONG)) {
                data.putLong(LAST_CLEAR_TICK, player.level().getGameTime());
            }
            PlayerInfections.sync(player);
        }
        return updated;
    }

    public static void clear(Player player) {
        if (player == null) {
            return;
        }
        player.getPersistentData().remove(KEY);
        player.getPersistentData().remove(LAST_CLEAR_TICK);
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || !player.isAlive() || player.isCreative() || player.isSpectator()) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        int value = get(player);
        if (value <= 0) {
            data.remove(LAST_CLEAR_TICK);
            return;
        }
        long now = player.level().getGameTime();
        long last = data.contains(LAST_CLEAR_TICK, Tag.TAG_LONG) ? data.getLong(LAST_CLEAR_TICK) : now;
        if (now > last) {
            int cleared = ToxicityRules.clearanceFor((int) Math.min(Integer.MAX_VALUE, now - last), now);
            data.putLong(LAST_CLEAR_TICK, now);
            if (cleared > 0) {
                value = Math.max(0, value - cleared);
                data.putInt(KEY, value);
                PlayerInfections.sync(player);
            }
        }
        float damage = ToxicityRules.damagePerTick(value, player.getMaxHealth());
        if (damage <= 0.0F) {
            return;
        }
        var damageType = player.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(INFECTION_DAMAGE);
        DamageSource source = new DamageSource(damageType);
        if (player.isInvulnerableTo(source)) {
            return;
        }
        float absorbed = Math.min(player.getAbsorptionAmount(), damage);
        float healthDamage = damage - absorbed;
        if (healthDamage >= player.getHealth()) {
            player.hurt(source, damage);
        } else {
            player.setAbsorptionAmount(player.getAbsorptionAmount() - absorbed);
            if (healthDamage > 0.0F) {
                float before = player.getHealth();
                player.getCombatTracker().recordDamage(source, healthDamage);
                player.setHealth(before - healthDamage);
                ModNetworking.sendToPlayer(player, new SyncInfectionHealthPacket(
                        player.getId(), before, player.getHealth()));
            }
        }
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (event.isWasDeath()) {
            clear(event.getEntity());
            return;
        }
        CompoundTag source = event.getOriginal().getPersistentData();
        if (source.contains(KEY)) {
            event.getEntity().getPersistentData().putInt(KEY, source.getInt(KEY));
        }
        if (source.contains(LAST_CLEAR_TICK, Tag.TAG_LONG)) {
            event.getEntity().getPersistentData().putLong(LAST_CLEAR_TICK, source.getLong(LAST_CLEAR_TICK));
        }
    }
}
