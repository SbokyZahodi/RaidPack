package com.example.examplemod.anomalies;

import com.example.examplemod.infection.InfectionLevels;
import com.example.examplemod.infection.InfectionType;
import com.example.examplemod.region.ZoneRegion;
import net.minecraft.core.BlockPos;

import java.util.List;

/** Framework-free regression check for the anomaly contamination balance. */
public final class AnomalyInfectionTest {
    private AnomalyInfectionTest() {
    }

    public static void main(String[] args) {
        for (AnomalyType type : AnomalyType.values()) {
            if (type.infectionType() == null) {
                throw new AssertionError(type.id() + " has no infection channel");
            }
            if (type.infectionPerTick() < 1 || type.infectionPerTick() > 2) {
                throw new AssertionError(type.id() + " has an out-of-range rate: "
                        + type.infectionPerTick());
            }
        }
        // Thematic pins: acid contaminates bio, heat contaminates thermal.
        if (AnomalyType.KISSEL.infectionType() != InfectionType.BIO) {
            throw new AssertionError("kissel must contaminate bio");
        }
        if (AnomalyType.STEAM.infectionType() != InfectionType.THERMAL
                || AnomalyType.LIGHTER.infectionType() != InfectionType.THERMAL) {
            throw new AssertionError("steam and lighter must contaminate thermal");
        }
        if (InfectionLevels.MAX_VALUE != 1000
                || InfectionLevels.damageFor(249) != 0.0F
                || InfectionLevels.damageFor(250) != 0.5F
                || InfectionLevels.damageFor(500) != 1.0F
                || InfectionLevels.damageFor(750) != 2.0F
                || InfectionLevels.damageFor(900) != 4.0F) {
            throw new AssertionError("infection scale broke");
        }
        InfectionLevels decay = new InfectionLevels(1000, 1000, 1000, 1000)
                .passiveDecay(true, 4);
        if (!decay.equals(new InfectionLevels(996, 1000, 996, 996))) {
            throw new AssertionError("passive decay broke: " + decay);
        }
        if (new InfectionLevels(1000, 1000, 0, 0).damagePerPulse() != 6.0F) {
            throw new AssertionError("infection damage cap broke");
        }
        if (AnomalyType.resolve("anomaly_kissel", "anything") != AnomalyType.KISSEL
                || AnomalyType.resolve("anomaly_steam", "anything") != AnomalyType.STEAM) {
            throw new AssertionError("anomaly type resolution broke");
        }
        ZoneRegion zone = ZoneRegion.polygon("anomaly_zone_test", "anomaly_zone_kissel",
                "minecraft:overworld", List.of(
                        new BlockPos(0, 64, 0),
                        new BlockPos(8, 64, 0),
                        new BlockPos(8, 64, 8),
                        new BlockPos(0, 64, 8)));
        if (!zone.containsHorizontal("minecraft:overworld", new BlockPos(4, 70, 4))) {
            throw new AssertionError("anomaly-zone footprint must ignore player height");
        }
        ZoneRegion boundedZone = ZoneRegion.polygon("anomaly_zone_bounded", "anomaly_zone_kissel",
                "minecraft:overworld", new BlockPos(0, 64, 0), new BlockPos(8, 89, 8),
                List.of(new BlockPos(0, 64, 0), new BlockPos(8, 64, 0),
                        new BlockPos(8, 64, 8), new BlockPos(0, 64, 8)));
        if (!boundedZone.contains("minecraft:overworld", new BlockPos(4, 70, 4))
                || boundedZone.contains("minecraft:overworld", new BlockPos(4, 90, 4))) {
            throw new AssertionError("polygon vertical range was not preserved");
        }
        System.out.println("Anomaly infection table: "
                + AnomalyType.values().length + " types carry contamination.");
    }
}
