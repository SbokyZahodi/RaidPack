package com.raidpack.ai.boss;

import com.raidpack.ai.SquadRank;
import com.raidpack.ai.tactics.NpcCombatStyle;
import com.raidpack.simulation.api.Faction;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One data-driven raid boss. Everything that distinguishes a future boss from
 * the Colonel — location, chance, exact squad gear, valuables and map marker —
 * lives in {@code data/raidpack/bosses.json}; no new Java branch is needed.
 */
public record BossDefinition(String id, String name, String location, double spawnChance,
                             Faction faction, String template, SquadRank rank,
                             Gear boss, Guards guards, Loot loot,
                             String announcement, String markerLabel, List<Zone> zones) {
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9_]*");

    public record Gear(String armor, String weapon, double health,
                       Map<String, String> attachments, NpcCombatStyle combatStyle) {
        public Gear {
            if (armor == null || armor.isBlank() || weapon == null || weapon.isBlank()) {
                throw new IllegalArgumentException("Boss gear must name armor and weapon");
            }
            if (!(health > 0) || !Double.isFinite(health)) {
                throw new IllegalArgumentException("Boss health must be positive");
            }
            Map<String, String> clean = new LinkedHashMap<>();
            if (attachments != null) {
                for (var entry : attachments.entrySet()) {
                    String slot = entry.getKey() == null ? "" : entry.getKey().trim().toUpperCase(Locale.ROOT);
                    String part = entry.getValue() == null ? "" : entry.getValue().trim();
                    if (slot.isBlank() || part.isBlank()) {
                        throw new IllegalArgumentException("Boss gear attachment slot and id must not be blank");
                    }
                    clean.put(slot, part);
                }
            }
            attachments = Collections.unmodifiableMap(clean);
            combatStyle = combatStyle == null ? NpcCombatStyle.STANDARD : combatStyle;
        }

        public Gear(String armor, String weapon, double health) {
            this(armor, weapon, health, Map.of(), NpcCombatStyle.STANDARD);
        }
    }

    public record Guards(String name, int count, SquadRank rank, Gear gear) {
        public Guards {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Guard name must not be blank");
            }
            if (count < 0 || count > 8) {
                throw new IllegalArgumentException("Guard count must be 0..8");
            }
        }
    }

    public record Entry(String id, int count) {
        public Entry {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("Loot entry id must not be blank");
            }
            if (count < 1) {
                throw new IllegalArgumentException("Loot entry count must be positive");
            }
        }
    }

    public record Loot(int value, List<Entry> items, String uniqueWeapon,
                       String ammoId, int ammoCount, int medkits) {
        public Loot {
            if (value < 0) {
                throw new IllegalArgumentException("Loot value must not be negative");
            }
            items = List.copyOf(items == null ? List.of() : items);
            uniqueWeapon = uniqueWeapon == null ? "" : uniqueWeapon.trim();
            ammoId = ammoId == null ? "" : ammoId.trim();
            if (ammoCount < 0) {
                throw new IllegalArgumentException("Ammo count must not be negative");
            }
            if (medkits < 0 || medkits > 16) {
                throw new IllegalArgumentException("Medkit count must be 0..16");
            }
        }
    }

    public record Zone(String id, String label, int x, int z, int radius) {
        public Zone {
            if (id == null || !ID.matcher(id).matches()) {
                throw new IllegalArgumentException("Invalid boss zone id: " + id);
            }
            if (label == null || label.isBlank()) {
                throw new IllegalArgumentException("Boss zone label must not be blank");
            }
            if (radius < 4 || radius > 64) {
                throw new IllegalArgumentException("Boss zone radius must be 4..64");
            }
        }
    }

    public BossDefinition {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid boss id: " + id);
        }
        if (name == null || name.isBlank() || location == null || location.isBlank()) {
            throw new IllegalArgumentException("Boss name and location must not be blank");
        }
        if (!Double.isFinite(spawnChance) || spawnChance < 0 || spawnChance > 1) {
            throw new IllegalArgumentException("Spawn chance must be 0..1: " + id);
        }
        if (faction == null || faction == Faction.NONE) {
            throw new IllegalArgumentException("Boss faction must be a real faction: " + id);
        }
        if (template == null || template.isBlank()) {
            throw new IllegalArgumentException("Boss template must not be blank");
        }
        if (rank == null) {
            throw new IllegalArgumentException("Boss rank must not be null");
        }
        if (boss == null || guards == null || loot == null) {
            throw new IllegalArgumentException("Boss gear, guards and loot are required: " + id);
        }
        if (announcement == null || announcement.isBlank() || markerLabel == null || markerLabel.isBlank()) {
            throw new IllegalArgumentException("Boss announcement and marker label must not be blank");
        }
        zones = List.copyOf(zones == null ? List.of() : zones);
        if (zones.isEmpty()) {
            throw new IllegalArgumentException("Boss needs at least one spawn zone: " + id);
        }
        Set<String> zoneIds = new HashSet<>();
        for (Zone zone : zones) {
            if (!zoneIds.add(zone.id())) {
                throw new IllegalArgumentException("Duplicate boss zone id: " + id);
            }
        }
    }
}
