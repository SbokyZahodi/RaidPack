package com.example.examplemod.simulation.model;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.example.examplemod.simulation.api.Faction;
import static com.example.examplemod.simulation.api.SimulationTypes.*;

/** Fully resolved, immutable profile, frozen for one raid. Spawns and points of interest are frozen too. */
public record SimulationProfile(int version, int maxActive, int maxGroupsPerTick,
                                double activationRadius, double releaseRadius, double spawnMinDistance,
                                List<GroupSpec> groups) {
    public SimulationProfile {
        groups = List.copyOf(groups);
        if (version != 2 || maxActive < 1 || maxActive > 128 || maxGroupsPerTick < 1 || maxGroupsPerTick > 16
                || !Double.isFinite(activationRadius) || !Double.isFinite(releaseRadius)
                || activationRadius < 64 || releaseRadius <= activationRadius || releaseRadius > 1024
                || !Double.isFinite(spawnMinDistance) || spawnMinDistance < 0 || spawnMinDistance > 1024
                || groups.size() > 128) throw new IllegalArgumentException("Invalid simulation profile limits/version");
        Set<String> names = new HashSet<>();
        int population = 0;
        for (GroupSpec spec : groups) {
            if (!names.add(spec.name())) throw new IllegalArgumentException("Duplicate group: " + spec.name());
            population += spec.slots().size();
        }
        // Initial TACZ adapter retains activated NPCs; reserve enough room for the entire finite population.
        if (population > maxActive) throw new IllegalArgumentException("Population exceeds retained NPC budget");
    }
    public record GroupSpec(String name, String template, String behavior, double blocksPerTick,
                            long holdTicks, Position spawn, List<Position> slots, List<Position> pois,
                            List<String> memberTemplates, Faction faction) {
        public GroupSpec(String name, String template, String behavior, double blocksPerTick,
                         long holdTicks, Position spawn, List<Position> slots, List<Position> pois,
                         List<String> memberTemplates) {
            this(name, template, behavior, blocksPerTick, holdTicks, spawn, slots, pois,
                    memberTemplates, Faction.legacy(template));
        }
        private static final Position ORIGIN = new Position(0, 0, 0);
        public GroupSpec(String name, String template, String behavior, double blocksPerTick,
                         long holdTicks, Position spawn, List<Position> slots, List<Position> pois) {
            this(name, template, behavior, blocksPerTick, holdTicks, spawn, slots, pois,
                    java.util.Collections.nCopies(slots.size(), template));
        }
        public GroupSpec {
            if (template == null || faction == null || template.startsWith("mutant_") != (faction == Faction.NONE))
                throw new IllegalArgumentException("Invalid faction for group: " + name);
            slots = List.copyOf(slots); pois = List.copyOf(pois); memberTemplates = List.copyOf(memberTemplates);
            if (name == null || !name.matches("[a-z0-9_-]{1,48}") || template == null || template.isBlank()
                    || behavior == null || slots.isEmpty() || slots.size() > 10
                    || pois.isEmpty() || pois.size() > 64 || spawn == null
                    || !Double.isFinite(blocksPerTick) || blocksPerTick <= 0 || blocksPerTick > 0.3
                    || holdTicks < 0 || holdTicks > 24000) {
                throw new IllegalArgumentException("Invalid group definition: " + name);
            }
            if (memberTemplates.size() != slots.size() || memberTemplates.stream().anyMatch(String::isBlank)
                    || memberTemplates.stream().anyMatch(t -> t.startsWith("mutant_") != template.startsWith("mutant_"))
                    || template.startsWith("mutant_") && memberTemplates.stream().anyMatch(t -> !t.equals(template))) {
                throw new IllegalArgumentException("Invalid member templates: " + name);
            }
            if (new HashSet<>(slots).size() != slots.size()) throw new IllegalArgumentException("Duplicate slots: " + name);
            if (slots.get(0).distance(ORIGIN) != 0) throw new IllegalArgumentException("Leader slot must be the group origin: " + name);
            for (Position slot : slots) if (slot.distance(ORIGIN) > 16) {
                throw new IllegalArgumentException("Slots must be within 16 blocks of the group anchor: " + name);
            }
            Set<Position> unique = new HashSet<>(pois);
            if (unique.size() != pois.size()) throw new IllegalArgumentException("Duplicate points of interest");
            for (Position poi : pois) if (poi.distance(spawn) > 1024) {
                throw new IllegalArgumentException("Point of interest too far from spawn: " + name);
            }
        }
    }
}
