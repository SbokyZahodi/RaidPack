package com.example.examplemod.inventory;

/** Ordered explicit item sound tags, followed by semantic client fallbacks. */
public enum LootItemMaterial {
    PAPER, GLASS, CAN, AMMO, ELECTRONIC, METAL, CLOTH, PACKAGING, GENERIC;

    public String key() { return name().toLowerCase(java.util.Locale.ROOT); }
}
