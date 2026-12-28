package com.raidpack.infection;

import com.raidpack.ExampleMod;
import com.raidpack.armor.ArmorProtectionEvents;
import com.raidpack.armor.ArmorStats;
import com.raidpack.content.artefact.ArtefactProperties.Stat;
import com.raidpack.content.artefact.ArtefactProperties.UniqueEffect;
import com.raidpack.inventory.ArtefactEquipment;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.SyncInfectionPacket;
import com.raidpack.network.SyncInfectionHealthPacket;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;

/** Server-authoritative persistent contamination state for one player. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PlayerInfections {
    private static final String ROOT_KEY = "project_y_infections";
    private static final String LAST_EXTERNAL_RADIATION = "radiation_external_tick";
    private static final String CONTACT_WEAR_TICK_KEY = "project_y_contamination_wear_tick";
    /** Durability points lost per second of direct contact with one contamination channel. */
    private static final float CONTACT_WEAR_PER_SECOND = 0.25F;
    private static final ResourceKey<DamageType> INFECTION_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, new ResourceLocation(ExampleMod.MODID, "infection"));

    private PlayerInfections() {
    }

    public static InfectionLevels get(Player player) {
        if (player == null) {
            return InfectionLevels.zero();
        }
        CompoundTag data = player.getPersistentData().getCompound(ROOT_KEY);
        return new InfectionLevels(
                data.getInt(InfectionType.BIO.id()),
                data.getInt(InfectionType.THERMAL.id()),
                data.getInt(InfectionType.RADIATION.id()),
                data.getInt(InfectionType.PSI.id()));
    }

    public static InfectionLevels add(ServerPlayer player, InfectionType type, int amount) {
        return add(player, type, amount, InfectionTier.DEFAULT);
    }

    /** Adds a dose of the given tier; a suit level at or above it blocks the dose. */
    public static InfectionLevels add(ServerPlayer player, InfectionType type, int amount,
                                      InfectionTier tier) {
        return addExposure(player, type, amount, tier, 1.0F, false);
    }

    /** Called once per tick by a continuous source; preserves doses below one unit/tick. */
    public static InfectionLevels addPerSecond(ServerPlayer player, InfectionType type, int rate, InfectionTier tier) {
        return addExposure(player, type, rate, tier, 1.0F / 20.0F, true);
    }

    /**
     * Called once per tick by a weak continuous source expressed as whole units
     * per interval. A trace field keeps its fractional remainder instead of
     * rounding to zero, and keeps suppressing passive clearance while active.
     */
    public static InfectionLevels addContinuous(ServerPlayer player, InfectionType type, int units,
                                                int intervalTicks, InfectionTier tier) {
        if (player == null) {
            return InfectionLevels.zero();
        }
        if (player.level().isClientSide || type == null || units <= 0 || intervalTicks <= 0) {
            return get(player);
        }
        return addExposure(player, type, units, tier, 1.0F / intervalTicks, true);
    }

    private static InfectionLevels addExposure(ServerPlayer player, InfectionType type, int amount,
                                               InfectionTier tier, float timeScale, boolean continuous) {
        InfectionLevels current = get(player);
        if (player == null || player.level().isClientSide || type == null || amount <= 0) {
            return current;
        }
        if (continuous) {
            applyContinuousContactWear(player, timeScale);
        } else {
            applyContactWear(player, timeScale, 1);
        }
        ArmorStats stats = com.raidpack.armor.ArmorModifications.effectiveStats(player);
        if (stats != null && stats.neutralizes(type, tier)) {
            // The suit level reaches the field tier: nothing enters, and this
            // channel keeps recovering as if the player stood outside.
            return current;
        }
        CompoundTag data = player.getPersistentData().getCompound(ROOT_KEY);
        long now = player.level().getGameTime();
        if (continuous) {
            data.putLong(type.id() + "_external_tick", now);
            if (type == InfectionType.RADIATION) {
                data.putLong(LAST_EXTERNAL_RADIATION, now);
            }
        }
        float effectiveScale = ArmorStats.infectionMultiplier(player, type, tier) * timeScale;
        InfectionChannel previous = channel(data, current, type);
        InfectionChannel channel;
        if (continuous) {
            String extClearTickKey = type.id() + "_ext_clear_tick";
            String extClearCountKey = type.id() + "_ext_clear_count";
            boolean applyTickClearance = !data.contains(extClearTickKey, Tag.TAG_LONG)
                    || data.getLong(extClearTickKey) != now;
            if (applyTickClearance) {
                int activeClearQuarters = Math.max(0, totalClearanceQuarters(player));
                data.putLong(extClearTickKey, now);
                data.putInt(extClearCountKey, data.getInt(extClearCountKey) + 1);
                channel = previous.exposeWithClearance(amount, effectiveScale, activeClearQuarters, 1);
            } else {
                channel = previous.expose(amount, effectiveScale);
            }
        } else {
            channel = previous.expose(amount, effectiveScale);
        }
        storeChannel(data, type, channel);
        InfectionLevels updated = current.with(type, channel.level());
        persist(player, data, updated, !updated.equals(current));
        return updated;
    }

    private static int totalClearanceQuarters(Player player) {
        return ArtefactEquipment.effects(player).quarters(Stat.INFECTION_CLEARANCE)
                + com.raidpack.armor.ArmorProgression.infectionClearanceQuarters(player);
    }

    /** Lowers one contamination channel, floored at zero (medical treatment). */
    public static InfectionLevels reduce(ServerPlayer player, InfectionType type, int amount) {
        InfectionLevels current = get(player);
        if (player == null || player.level().isClientSide || type == null || amount <= 0) {
            return current;
        }
        InfectionLevels updated = current.reduce(type, amount);
        if (!updated.equals(current)) {
            persist(player, updated);
        }
        return updated;
    }

    /**
     * Lowers every channel at once, floored at zero (passive ion scrub).
     *
     * <p>Batched on purpose: the ion module calls this twice per second, so one
     * persist and one sync cover all four channels instead of four packets.
     * Idle players (every channel already zero) exit before building anything.</p>
     */
    public static InfectionLevels drainAll(ServerPlayer player, int amount) {
        if (player == null) {
            return InfectionLevels.zero();
        }
        InfectionLevels current = get(player);
        if (player.level().isClientSide || amount <= 0) {
            return current;
        }
        InfectionLevels updated = current;
        for (InfectionType type : InfectionType.values()) {
            updated = updated.reduce(type, amount);
        }
        if (updated.equals(current)) {
            return updated;
        }
        CompoundTag data = player.getPersistentData().getCompound(ROOT_KEY);
        for (InfectionType type : InfectionType.values()) {
            if (updated.get(type) == 0) {
                // A cleared channel keeps no fractional dose, same as passive recovery.
                data.putInt(type.id() + "_dose_remainder", 0);
                data.remove(type.id() + "_clear_rem");
            }
        }
        persist(player, data, updated, true);
        return updated;
    }

    /**
     * Advances passive clearance. The
     * anomaly manager calls this once per scan with the elapsed scan period.
     */
    public static InfectionLevels passiveTick(ServerPlayer player,
                                               Map<InfectionType, InfectionDose> exposureRates,
                                               int elapsedTicks) {
        InfectionLevels current = get(player);
        if (player == null || player.level().isClientSide || elapsedTicks <= 0) {
            return current;
        }
        CompoundTag data = player.getPersistentData().getCompound(ROOT_KEY);
        InfectionLevels updated = current;
        long now = player.level().getGameTime();
        ArmorStats stats = com.raidpack.armor.ArmorModifications.effectiveStats(player);
        int clearanceQuarters = totalClearanceQuarters(player);
        boolean changed = false;
        int contactChannels = 0;
        for (InfectionType type : InfectionType.values()) {
            InfectionDose dose = exposureRates == null ? null : exposureRates.get(type);
            int exposure = dose == null ? 0 : dose.perTick();
            if (exposure > 0) {
                contactChannels++;
            }
            InfectionTier tier = dose == null ? InfectionTier.DEFAULT : dose.tier();
            float multiplier = stats == null ? 1.0F : stats.infectionLeakMultiplier(type, tier);
            if (exposure > 0 && stats != null && stats.neutralizes(type, tier)) {
                // Tier reached while standing in the field: the dose cannot
                // enter, so this channel recovers as if the player left it.
                exposure = 0;
            }
            String extClearCountKey = type.id() + "_ext_clear_count";
            int alreadyCleared = Math.max(0, Math.min(elapsedTicks, data.getInt(extClearCountKey)));
            if (data.contains(extClearCountKey)) {
                data.remove(extClearCountKey);
                changed = true;
            }
            InfectionChannel previous = channel(data, current, type);
            long lastExternal = lastExternalTick(data, type);
            if (exposure <= 0 && alreadyCleared > 0 && lastExternal >= now - elapsedTicks && lastExternal <= now) {
                // External per-tick sources already applied exposure + active equipment
                // clearance on their ticks (including PlayerTick/ServerTick sources that
                // run after AnomalyManager on the current tick); only recover genuinely
                // unexposed ticks so fractional buildup below 1 unit/scan is never wiped.
                int unexposedTicks = InfectionChannel.unexposedTicksAfterExternal(
                        elapsedTicks, alreadyCleared, lastExternal, now);
                if (unexposedTicks <= 0) {
                    continue;
                }
                InfectionChannel channel = previous.advanceWithClearance(type, 0, multiplier,
                        clearanceQuarters, unexposedTicks, unexposedTicks, now);
                if (!channel.equals(previous)) {
                    storeChannel(data, type, channel);
                    changed = true;
                }
                updated = updated.with(type, channel.level());
                continue;
            }
            int remainingClearTicks = Math.max(0, elapsedTicks - alreadyCleared);
            InfectionChannel channel = previous.advanceWithClearance(type, exposure, multiplier,
                    clearanceQuarters, elapsedTicks, remainingClearTicks, now);
            if (!channel.equals(previous)) {
                storeChannel(data, type, channel);
                changed = true;
            }
            updated = updated.with(type, channel.level());
        }
        if (changed) {
            persist(player, data, updated, !updated.equals(current));
        }
        applyContactWear(player, elapsedTicks / 20.0F, contactChannels);
        return updated;
    }

    private static void applyContactWear(ServerPlayer player, float seconds, int channels) {
        if (player == null || player.level().isClientSide || seconds <= 0.0F || channels <= 0) {
            return;
        }
        ArmorProtectionEvents.applyPlayerArmorWear(player, CONTACT_WEAR_PER_SECOND * seconds * channels);
    }

    private static void applyContinuousContactWear(ServerPlayer player, float seconds) {
        if (player == null || player.level().isClientSide || seconds <= 0.0F) {
            return;
        }
        CompoundTag persistent = player.getPersistentData();
        long now = player.level().getGameTime();
        if (persistent.getLong(CONTACT_WEAR_TICK_KEY) == now) {
            return;
        }
        persistent.putLong(CONTACT_WEAR_TICK_KEY, now);
        applyContactWear(player, seconds, 1);
    }

    /** Like gradual healing, drain fractional HP without a vanilla hit every second. */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || !player.isAlive() || player.isCreative() || player.isSpectator()) {
            return;
        }
        float damage = get(player).damagePerTick(player.getMaxHealth());
        if (damage <= 0.0F) {
            return;
        }
        if (ArtefactEquipment.effects(player).has(UniqueEffect.YANTAR_CAPSULE)) {
            damage *= 0.70F;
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
            // Keep Forge death hooks, totems and the infection death message.
            // Do not mutate hurtTime/invulnerableTime: real combat keeps its feedback.
            player.hurt(source, damage);
        } else {
            player.setAbsorptionAmount(player.getAbsorptionAmount() - absorbed);
            if (healthDamage > 0.0F) {
                float before = player.getHealth();
                player.getCombatTracker().recordDamage(source, healthDamage);
                player.setHealth(before - healthDamage);
                // setHealth on the server alone is not silent: vanilla's health packet
                // calls LocalPlayer.hurtTo and restarts the camera hit on every decrease.
                ModNetworking.sendToPlayer(player, new SyncInfectionHealthPacket(
                        player.getId(), before, player.getHealth()));
            }
        }
    }

    static void setLevels(ServerPlayer player, InfectionLevels updated) {
        if (player == null || player.level().isClientSide || updated == null) {
            return;
        }
        persist(player, updated);
    }

    /** Sends the authoritative four-channel snapshot and toxicity to the client HUD. */
    public static void sync(ServerPlayer player) {
        if (player == null || player.level().isClientSide) {
            return;
        }
        InfectionLevels levels = get(player);
        ModNetworking.sendToPlayer(player, new SyncInfectionPacket(
                levels.bio(), levels.thermal(), levels.radiation(), levels.psi(),
                PlayerToxicity.get(player)));
    }

    private static void persist(ServerPlayer player, InfectionLevels updated) {
        persist(player, player.getPersistentData().getCompound(ROOT_KEY), updated, true);
    }

    private static long lastExternalTick(CompoundTag data, InfectionType type) {
        String key = type.id() + "_external_tick";
        if (data.contains(key, Tag.TAG_LONG)) {
            return data.getLong(key);
        }
        if (type == InfectionType.RADIATION && data.contains(LAST_EXTERNAL_RADIATION, Tag.TAG_LONG)) {
            return data.getLong(LAST_EXTERNAL_RADIATION);
        }
        return Long.MIN_VALUE;
    }

    private static InfectionChannel channel(CompoundTag data, InfectionLevels levels, InfectionType type) {
        // Legacy recovery delays are ignored so existing saves recover immediately too.
        return new InfectionChannel(levels.get(type),
                data.getInt(type.id() + "_dose_remainder"),
                data.getInt(type.id() + "_clear_rem"));
    }

    private static void storeChannel(CompoundTag data, InfectionType type, InfectionChannel channel) {
        data.putInt(type.id() + "_dose_remainder", channel.doseRemainder());
        data.putInt(type.id() + "_clear_rem", channel.clearanceRemainder());
        data.remove(type.id() + "_recovery_delay");
    }

    private static void persist(ServerPlayer player, CompoundTag data, InfectionLevels updated, boolean sync) {
        data.putInt(InfectionType.BIO.id(), updated.bio());
        data.putInt(InfectionType.THERMAL.id(), updated.thermal());
        data.putInt(InfectionType.RADIATION.id(), updated.radiation());
        data.putInt(InfectionType.PSI.id(), updated.psi());
        player.getPersistentData().put(ROOT_KEY, data);
        if (sync) {
            sync(player);
        }
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (event.isWasDeath()) {
            // Respawn must not start another lethal contamination loop at base.
            event.getEntity().getPersistentData().remove(ROOT_KEY);
            return;
        }
        CompoundTag source = event.getOriginal().getPersistentData();
        if (source.contains(ROOT_KEY, Tag.TAG_COMPOUND)) {
            event.getEntity().getPersistentData().put(ROOT_KEY,
                    source.getCompound(ROOT_KEY).copy());
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }
}
