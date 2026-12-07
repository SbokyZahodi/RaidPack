package com.example.examplemod.simulation.model;

import com.example.examplemod.simulation.api.Faction;
import com.example.examplemod.simulation.model.PopulationSettings.LoadoutPools;
import com.example.examplemod.simulation.model.SimulationProfile.GroupSpec;
import java.util.*;
import static com.example.examplemod.simulation.api.SimulationTypes.Position;

/**
 * Finite per-raid reserve of patrols. The initial profile is still created once;
 * these groups are only materialized as fresh roster members when the location
 * becomes too empty. Placement stays data-driven and deterministic per plan.
 */
public record ReinforcementPlan(int maxPerRaid, int maxBodies, long cooldownTicks, long retryTicks,
                                long minTicks, double triggerLivingShare, int minLiving,
                                double densityRadius, double spawnBandMin, double spawnBandMax,
                                double minGroupDistance, List<Reserve> reserves) {
    public static final ReinforcementPlan NONE = new ReinforcementPlan(
            0, 0, 0, 0, 0, 1, 1, 0, 0, 0, 0, List.of());

    public ReinforcementPlan {
        reserves = List.copyOf(reserves);
        if (maxPerRaid == 0) {
            if (!reserves.isEmpty()) throw new IllegalArgumentException("Disabled reinforcement cannot keep reserves");
        } else {
            if (maxPerRaid < 1 || maxPerRaid > 16 || maxBodies < 1 || maxBodies > 128
                    || cooldownTicks < 200 || cooldownTicks > 72000
                    || retryTicks < 20 || retryTicks > 12000 || minTicks < 0 || minTicks > 72000
                    || !Double.isFinite(triggerLivingShare) || triggerLivingShare < .05 || triggerLivingShare > 1
                    || minLiving < 1 || minLiving > 128
                    || !Double.isFinite(densityRadius) || densityRadius < 16 || densityRadius > 512
                    || !Double.isFinite(spawnBandMin) || spawnBandMin < 0 || spawnBandMin > 1024
                    || !Double.isFinite(spawnBandMax) || spawnBandMax <= spawnBandMin || spawnBandMax > 2048
                    || !Double.isFinite(minGroupDistance) || minGroupDistance < 0 || minGroupDistance > 512
                    || reserves.isEmpty() || reserves.size() > 32) {
                throw new IllegalArgumentException("Invalid reinforcement plan");
            }
            Set<String> ids = new HashSet<>();
            for (Reserve reserve : reserves) if (!ids.add(reserve.id())) {
                throw new IllegalArgumentException("Duplicate reserve id: " + reserve.id());
            }
        }
    }

    public boolean enabled() {
        return maxPerRaid > 0 && maxBodies > 0 && !reserves.isEmpty();
    }

    /**
     * One reserve archetype. Anchors are pre-checked ground points on the
     * location; the runtime picks the emptiest one at activation time.
     */
    public record Reserve(String id, String template, Faction faction, String behavior,
                          double blocksPerTick, long holdTicks, List<Position> pois,
                          List<Position> anchors, int sizeMin, int sizeMax,
                          String loadoutPool, int weight) {
        public Reserve {
            if (id == null || !id.matches("[a-z0-9_-]{1,48}") || template == null || template.isBlank()
                    || faction == null || template.startsWith("mutant_") != (faction == Faction.NONE)
                    || behavior == null || behavior.isBlank()
                    || !Double.isFinite(blocksPerTick) || blocksPerTick <= 0 || blocksPerTick > .3
                    || holdTicks < 0 || holdTicks > 24000
                    || pois == null || pois.isEmpty() || pois.size() > 64
                    || anchors == null || anchors.isEmpty() || anchors.size() > 8
                    || sizeMin < 1 || sizeMax > 10 || sizeMin > sizeMax
                    || loadoutPool == null || weight < 1 || weight > 100) {
                throw new IllegalArgumentException("Invalid reinforcement reserve: " + id);
            }
            if (!loadoutPool.isEmpty() && (template.startsWith("mutant_") || !loadoutPool.matches("[a-z0-9_-]{1,64}"))) {
                throw new IllegalArgumentException("Invalid reserve loadout pool: " + id);
            }
            pois = List.copyOf(pois);
            anchors = List.copyOf(anchors);
        }

        public boolean mutant() {
            return template.startsWith("mutant_");
        }

        public int rollSize(Random random) {
            return sizeMin == sizeMax ? sizeMin : sizeMin + random.nextInt(sizeMax - sizeMin + 1);
        }

        public GroupSpec instantiate(String name, Position anchor, int size, LoadoutPools loadouts, Random random) {
            List<Position> slots = PopulationSettings.formation(size);
            List<String> members = loadoutPool.isEmpty()
                    ? Collections.nCopies(size, template)
                    : loadouts.draw(loadoutPool, size, random);
            return new GroupSpec(name, template, behavior, blocksPerTick, holdTicks, anchor,
                    slots, pois, members, faction);
        }
    }
}
