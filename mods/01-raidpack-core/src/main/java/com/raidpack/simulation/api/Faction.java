package com.raidpack.simulation.api;

import net.minecraft.network.chat.Component;

/** Shared human allegiance. The player belongs to the stalkers. */
public enum Faction {
    STALKER("stalker", "g5.faction.stalkers", "g5.faction.stalker"),
    BANDIT("bandit", "g5.faction.bandits", "g5.faction.bandit"),
    MILITARY("military", "g5.faction.military", "g5.faction.military_member"),
    MERCENARY("mercenary", "g5.faction.mercenaries", "g5.faction.mercenary"),
    ZOMBIFIED("zombified", "g5.faction.zombified", "g5.faction.zombified_member"),
    NONE("none", "", "");

    private final String id, titleKey, memberKey;
    Faction(String id, String titleKey, String memberKey) { this.id = id; this.titleKey = titleKey; this.memberKey = memberKey; }
    public String id() { return id; }
    public String titleKey() { return titleKey; }
    public String title() { return titleKey.isEmpty() ? "" : Component.translatable(titleKey).getString(); }
    public Component titleComponent() { return titleKey.isEmpty() ? Component.empty() : Component.translatable(titleKey); }
    /** Singular name of one faction member: "Bandit (Raid veteran)". */
    public String memberKey() { return memberKey; }
    public String memberTitle() { return memberKey.isEmpty() ? "" : Component.translatable(memberKey).getString(); }
    public Component memberComponent() { return memberKey.isEmpty() ? Component.empty() : Component.translatable(memberKey); }
    public boolean hostileTo(Faction other) {
        return this != NONE && other != NONE && this != other;
    }
    public static Faction parse(String id) {
        for (Faction faction : values()) if (faction.id.equals(id)) return faction;
        throw new IllegalArgumentException("Unknown faction: " + id);
    }
    /** Legacy profiles were hostile to the player; preserve that unless explicitly authored. */
    public static Faction legacy(String template) {
        if (template == null) throw new IllegalArgumentException("Missing group template");
        return template.startsWith("mutant_") ? NONE : BANDIT;
    }
}
