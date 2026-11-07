package com.example.examplemod.hub;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Event;

/** Extraction owns the rules for leaving the character's base. */
public final class HubTravelCheckEvent extends Event {
    public final ServerPlayer player;
    public String error = "";
    public HubTravelCheckEvent(ServerPlayer player) { this.player = player; }
}
