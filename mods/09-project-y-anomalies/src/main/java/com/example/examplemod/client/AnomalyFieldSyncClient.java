package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyInstance;
import com.example.examplemod.anomalies.AnomalyType;
import com.example.examplemod.network.AnomalyFieldSyncPacket;
import com.example.examplemod.region.ZoneRegion;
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
}
