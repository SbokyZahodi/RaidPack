package com.example.examplemod.hideout;

import com.example.examplemod.hideout.compat.ZcraftHideoutCompat;
import com.example.examplemod.ExampleMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.BiConsumer;

/** Shared by placement checks and the client overlay. No passage or work-area padding. */
public final class HideoutReservations {
    public record Area(String id, String title, Set<BlockPos> cells) {
        public Area { cells = Collections.unmodifiableSet(new LinkedHashSet<>(cells)); }
    }
    private static List<Area> cached;
    private HideoutReservations() { }
    public static synchronized List<Area> all() {
        if (cached == null) cached = fromModelsSafely(p -> ZcraftHideoutCompat.occupiedCells(
                ZcraftHideoutCompat.state(p.block(), p.facing()), p.pos()), (p, error) ->
                ExampleMod.LOGGER.warn("Shelter reservation model unavailable: {} at {}. Other reservations remain active.",
                        ZcraftHideoutCompat.equipmentId(p.block()), p.pos(), error));
        return cached;
    }
    /** Optional content must not terminate rendering or a server placement event. Cache the remaining areas. */
    public static List<Area> fromModelsSafely(Function<HideoutLayout.Equipment, Collection<BlockPos>> models,
                                             BiConsumer<HideoutLayout.Equipment, Throwable> failed) {
        return fromModels(p -> {
            try { return models.apply(p); }
            catch (RuntimeException | LinkageError error) {
                failed.accept(p, error);
                return List.of();
            }
        });
    }
    /** Also usable by offline tests against installed JSON assets without starting a world. */
    public static List<Area> fromModels(Function<HideoutLayout.Equipment, Collection<BlockPos>> models) {
        return HideoutLayout.SITES.stream().map(site -> {
            Set<BlockPos> cells = new LinkedHashSet<>();
            HideoutLayout.equipment(site.id()).forEach(p -> cells.addAll(models.apply(p)));
            cells.addAll(HideoutFootprint.cells(HideoutLayout.occupants(site.id())));
            return new Area(site.id(), site.title(), cells);
        }).toList();
    }
    public static Area conflict(Collection<Area> areas, Collection<BlockPos> cells) {
        for (Area area : areas) for (BlockPos cell : cells) if (area.cells.contains(cell)) return area;
        return null;
    }
    public static Area conflict(Collection<BlockPos> cells) { return conflict(all(), cells); }
    public static Set<BlockPos> cells(String kind) {
        return all().stream().filter(a -> a.id.equals(kind)).findFirst().orElseThrow().cells;
    }
    public static boolean near(BlockPos pos, int distance) {
        AABB vicinity = new AABB(pos).inflate(distance);
        return all().stream().anyMatch(a -> a.cells.stream().anyMatch(p -> vicinity.intersects(new AABB(p))));
    }
}
