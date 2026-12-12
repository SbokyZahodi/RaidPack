package com.raidpack.simulation.api;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import java.util.Objects;

/** Composition boundary used by Extraction; implementations live outside Core. */
public final class RaidSimulationLifecycle {
    public interface Service {
        Component prepare(ServerPlayer player, String raidType, BlockPos entry);
        void finish(ServerPlayer player);
    }
    private static Service service;
    private RaidSimulationLifecycle() {}
    public static void install(Service implementation) { service = Objects.requireNonNull(implementation); }
    public static Component prepare(ServerPlayer player, String raidType, BlockPos entry) {
        return service == null ? Component.translatable("raid.raidpack.simulation_not_initialized") : service.prepare(player, raidType, entry);
    }
    public static void finish(ServerPlayer player) { if (service != null) service.finish(player); }
    public static void clear() { service = null; }
}
