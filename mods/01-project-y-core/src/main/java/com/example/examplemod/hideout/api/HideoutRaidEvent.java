package com.example.examplemod.hideout.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Event;

/** Extraction lifecycle boundary for optional shelter services. */
public final class HideoutRaidEvent extends Event {
    public final ServerPlayer player;
    public final boolean starting;
    public final BlockPos entry;
    public HideoutRaidEvent(ServerPlayer player, boolean starting, BlockPos entry) {
        this.player = player;
        this.starting = starting;
        this.entry = entry;
    }
}
