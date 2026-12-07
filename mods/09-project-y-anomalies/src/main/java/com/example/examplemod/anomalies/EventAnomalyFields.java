package com.example.examplemod.anomalies;

import com.example.examplemod.ExampleMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Temporary event-owned anomalies: never written into the map or placement store. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class EventAnomalyFields {
    private static final Map<String, List<AnomalyInstance>> FIELDS = new LinkedHashMap<>();
    private EventAnomalyFields() { }
    public static void put(ServerLevel level, String owner, List<AnomalyInstance> fields) {
        FIELDS.put(owner, List.copyOf(fields));
        AnomalyZoneSpawner.broadcast(level.getServer());
    }
    public static void remove(ServerLevel level, String owner) {
        List<AnomalyInstance> removed = FIELDS.remove(owner);
        if (removed != null) {
            BlackHoleCapture.cancel(level, removed);
            AnomalyZoneSpawner.broadcast(level.getServer());
        }
    }
    public static List<AnomalyInstance> all() { return FIELDS.values().stream().flatMap(List::stream).toList(); }
    public static List<AnomalyInstance> inDimension(String dimension) {
        return all().stream().filter(field -> field.dimensionId().equals(dimension)).toList();
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { FIELDS.clear(); }
}
