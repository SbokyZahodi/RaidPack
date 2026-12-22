package com.raidpack.client;

import com.raidpack.anomalies.AnomalyInstance;
import com.raidpack.anomalies.AnomalyType;
import com.raidpack.infection.InfectionType;
import com.raidpack.network.AnomalyFieldSyncPacket;
import com.raidpack.network.DynamicExposureSyncPacket;
import com.raidpack.region.ZoneRegion;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side receiver of the placed and zone-spawned anomaly snapshot. Rebuilds the
 * lightweight synthetic field instances consumed by the renderers; the server
 * sends a fresh snapshot whenever the active set changes.
 */
public final class AnomalyFieldSyncClient {

    private AnomalyFieldSyncClient() {
    }

    public static void onSync(List<AnomalyFieldSyncPacket.FieldData> fields) {
        List<AnomalyInstance> instances = new ArrayList<>(fields.size());
        int index = 0;
        for (AnomalyFieldSyncPacket.FieldData field : fields) {
            AnomalyType type = AnomalyType.fromId(field.typeId());
            if (type == null) {
                continue;
            }
            ZoneRegion region = new ZoneRegion("az_client_" + (index++), "anomaly_" + type.id(),
                    field.dimensionId(),
                    new BlockPos(field.minX(), field.minY(), field.minZ()),
                    new BlockPos(field.maxX(), field.maxY(), field.maxZ()));
            instances.add(new AnomalyInstance(region, type));
        }
        AnomalyClientStore.setSpawnedInstances(instances);
    }

    public static void onDynamicExposureSync(List<DynamicExposureSyncPacket.Entry> entries) {
        List<AnomalyClientStore.DynamicExposure> exposures = new ArrayList<>(entries.size());
        for (DynamicExposureSyncPacket.Entry entry : entries) {
            InfectionType channel = parseInfection(entry.infectionId());
            if (channel == null || entry.dimensionId().isBlank()) {
                continue;
            }
            AnomalyType anomalyType = entry.anomalyId().isBlank()
                    ? null : AnomalyType.fromId(entry.anomalyId());
            exposures.add(new AnomalyClientStore.DynamicExposure(
                    entry.dimensionId(), entry.centerX(), entry.centerZ(),
                    entry.radius(), entry.minY(), entry.maxY(),
                    channel, anomalyType, entry.tierOrdinal()));
        }
        AnomalyClientStore.setDynamicExposures(exposures);
    }

    private static InfectionType parseInfection(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        for (InfectionType type : InfectionType.values()) {
            if (type.id().equalsIgnoreCase(id.trim())) {
                return type;
            }
        }
        return null;
    }
}
