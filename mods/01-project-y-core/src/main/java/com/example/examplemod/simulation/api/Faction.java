package com.example.examplemod.simulation.api;

/** Shared human allegiance. The player belongs to the stalkers. */
public enum Faction {
    STALKER("stalker", "Сталкеры"), BANDIT("bandit", "Бандиты"),
    MILITARY("military", "Военные"), NONE("none", "");

    private final String id, title;
    Faction(String id, String title) { this.id = id; this.title = title; }
    public String id() { return id; }
    public String title() { return title; }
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
