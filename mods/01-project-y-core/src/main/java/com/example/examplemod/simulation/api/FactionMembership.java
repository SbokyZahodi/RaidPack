package com.example.examplemod.simulation.api;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/** Server-owned membership; clients receive only tracked NPC labels. */
public final class FactionMembership {
    public static final String KEY = "project_y_faction";
    private FactionMembership() {}
    public static Faction of(Entity entity) {
        if (entity instanceof Player) return Faction.STALKER;
        String id = entity.getPersistentData().getString(KEY);
        return id.isEmpty() ? Faction.NONE : Faction.parse(id);
    }
    public static void assign(Entity entity, Faction faction) {
        entity.getPersistentData().putString(KEY, faction.id());
    }
}
