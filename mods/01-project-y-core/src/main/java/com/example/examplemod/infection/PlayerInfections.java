package com.example.examplemod.infection;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.armor.ArmorStats;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.SyncInfectionPacket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;

/** Server-authoritative persistent contamination state for one player. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PlayerInfections {
    private static final String ROOT_KEY = "project_y_infections";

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
        InfectionLevels current = get(player);
        if (player == null || player.level().isClientSide || type == null || amount <= 0) {
            return current;
        }
        // Worn suit filters contamination before it accumulates: sealed
        // science suits barely notice weak fields, vests notice everything.
        // At least 5% always leaks (ArmorStats.MAX_PROTECTION), and a fully
        // resisted tick persists nothing.
        float multiplier = ArmorStats.infectionMultiplier(player, type);
        int filtered = multiplier >= 1.0F ? amount : Math.max(0, Math.round(amount * multiplier));
        if (filtered <= 0) {
            return current;
        }
        InfectionLevels updated = current.add(type, filtered);
        if (!updated.equals(current)) {
            persist(player, updated);
        }
        return updated;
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
     * Advances passive clearance and the contamination damage pulse. The
     * anomaly manager calls this once per scan with the elapsed scan period.
     */
    public static InfectionLevels passiveTick(ServerPlayer player,
                                               Map<InfectionType, Integer> exposureRates,
                                               int elapsedTicks) {
        InfectionLevels current = get(player);
        if (player == null || player.level().isClientSide || elapsedTicks <= 0) {
            return current;
        }
        boolean thermalField = exposureRates != null
                && exposureRates.containsKey(InfectionType.THERMAL);
        InfectionLevels updated = current.passiveDecay(thermalField, elapsedTicks);
        if (exposureRates != null) {
            for (Map.Entry<InfectionType, Integer> entry : exposureRates.entrySet()) {
                int amount = Math.max(0, entry.getValue()) * elapsedTicks;
                float multiplier = ArmorStats.infectionMultiplier(player, entry.getKey());
                int filtered = multiplier >= 1.0F
                        ? amount : Math.max(0, Math.round(amount * multiplier));
                updated = updated.add(entry.getKey(), filtered);
            }
        }
        if (!updated.equals(current)) {
            persist(player, updated);
        }
        if (player.isAlive() && player.level().getGameTime() % 20L == 0L) {
            float damage = updated.damagePerPulse();
            if (damage > 0.0F) {
                player.hurt(player.damageSources().magic(), damage);
            }
        }
        return updated;
    }

    /** Sends the authoritative four-channel snapshot to the client HUD. */
    public static void sync(ServerPlayer player) {
        if (player == null || player.level().isClientSide) {
            return;
        }
        InfectionLevels levels = get(player);
        ModNetworking.sendToPlayer(player, new SyncInfectionPacket(
                levels.bio(), levels.thermal(), levels.radiation(), levels.psi()));
    }

    private static void persist(ServerPlayer player, InfectionLevels updated) {
        CompoundTag data = new CompoundTag();
        data.putInt(InfectionType.BIO.id(), updated.bio());
        data.putInt(InfectionType.THERMAL.id(), updated.thermal());
        data.putInt(InfectionType.RADIATION.id(), updated.radiation());
        data.putInt(InfectionType.PSI.id(), updated.psi());
        player.getPersistentData().put(ROOT_KEY, data);
        sync(player);
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag source = event.getOriginal().getPersistentData();
        if (source.contains(ROOT_KEY, Tag.TAG_COMPOUND)) {
            event.getEntity().getPersistentData().put(ROOT_KEY,
                    source.getCompound(ROOT_KEY).copy());
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }
}
