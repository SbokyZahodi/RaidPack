package com.example.examplemod.world;

import net.minecraft.world.phys.AABB;
import java.util.ArrayList;
import java.util.List;

/** Offline collision fixtures; does not create a level or launch a game. */
public final class StandingSurfaceTest {
    private static final class Fixture implements StandingSurface.Terrain {
        final List<AABB> blocks = new ArrayList<>(), fluids = new ArrayList<>();
        boolean loaded = true;
        int reads;
        Fixture(AABB... boxes) { blocks.addAll(List.of(boxes)); }
        @Override public boolean loaded(AABB footprint) { return loaded; }
        @Override public List<AABB> support(int x, int y, int z) {
            reads++;
            AABB cell = new AABB(x, y, z, x + 1, y + 1, z + 1);
            return blocks.stream().filter(box -> box.intersects(cell)).toList();
        }
        @Override public boolean clear(AABB body) { return blocks.stream().noneMatch(body::intersects); }
        @Override public boolean dry(AABB body) { return fluids.stream().noneMatch(body::intersects); }
    }
    private static int checks;
    private static StandingSurface.Result find(Fixture fixture, double x, double y, double z, double width, double height) {
        return StandingSurface.find(fixture, x, y, z, width, height);
    }
    private static void near(StandingSurface.Result result, double y, String name) {
        check(result.failure() == StandingSurface.Failure.NONE && result.position() != null, name + " has support");
        check(Math.abs(result.position().y() - y) < 1E-4, name + " resolves exact collision height");
    }
    private static void check(boolean value, String name) {
        checks++;
        if (!value) throw new AssertionError(name);
    }
    public static void main(String[] args) {
        near(find(new Fixture(new AABB(0, 69, 0, 1, 70, 1)), .5, 70, .5, .6, 2), 70, "flat floor");
        near(find(new Fixture(new AABB(0, 69, 0, 1, 69.5, 1)), .5, 70, .5, .6, 2), 69.5, "bottom slab");
        Fixture roof = new Fixture(new AABB(0, 69, 0, 1, 70, 1), new AABB(0, 74, 0, 1, 75, 1));
        near(find(roof, .5, 70, .5, .6, 2), 70, "nearest local floor wins over roof");
        Fixture steps = new Fixture(new AABB(0, 69, 0, 1, 69.5, 1), new AABB(.5, 69.5, 0, 1, 70, 1));
        near(find(steps, .5, 70, .5, .6, 2), 70, "stair supports the whole footprint above its high step");
        for (int direction = 0; direction < 4; direction++) {
            Fixture slope = new Fixture();
            for (int strip = 0; strip < 16; strip++) {
                double min = strip / 16.0, max = (strip + 1) / 16.0;
                double height = (direction % 2 == 0 ? strip + 1 : 16 - strip) / 16.0;
                slope.blocks.add(direction < 2 ? new AABB(min, 70, 0, max, 70 + height, 1)
                        : new AABB(0, 70, min, 1, 70 + height, max));
            }
            near(find(slope, .5, 71, .5, .6, 2), 70 + 13 / 16.0, "slope direction " + direction);
        }
        Fixture uneven = new Fixture(new AABB(0, 75, 0, 1, 76, 1), new AABB(2, 70, 0, 3, 71, 1));
        near(find(uneven, .5, 76, .5, .6, 2), 76, "leader upper floor");
        near(find(uneven, 2.5, 76, .5, .6, 2), 71, "member lower floor independent of anchor");
        check(find(uneven, 2.5, 78, .5, .6, 2).position() == null, "distant floor cannot cause an unlimited drop");
        Fixture corridor = new Fixture(new AABB(0, 69, 0, 1, 70, 1), new AABB(-1, 69, 0, 0, 90, 1));
        near(find(corridor, .5, 70, .5, .6, 2), 70, "body centered on actual spawn position");
        check(find(corridor, .5, 70, .5, 1.65, 2).failure() == StandingSurface.Failure.OBSTRUCTED,
                "large mutant cannot use operator clearance");
        Fixture cave = new Fixture(new AABB(0, 69, 0, 1, 70, 1), new AABB(0, 71, 0, 1, 90, 1));
        check(find(cave, .5, 70, .5, .6, 2).failure() == StandingSurface.Failure.OBSTRUCTED,
                "low ceiling refuses operator");
        near(find(cave, .5, 70, .5, .6, .5), 70, "small mutant fits under ceiling");
        Fixture pool = new Fixture(new AABB(0, 69, 0, 1, 70, 1));
        pool.fluids.add(new AABB(0, 70, 0, 1, 80, 1));
        check(find(pool, .5, 70, .5, .6, 2).failure() == StandingSurface.Failure.FLUID, "underwater spawn refused");
        Fixture unknown = new Fixture(); unknown.loaded = false;
        check(find(unknown, .5, 70, .5, .6, 2).failure() == StandingSurface.Failure.UNLOADED && unknown.reads == 0,
                "unloaded terrain is never read or force-loaded");
        check(find(new Fixture(), .5, 70, .5, .6, 2).failure() == StandingSurface.Failure.NO_SUPPORT,
                "air cannot support a spawn");
        System.out.println("StandingSurfaceTest: " + checks + " offline checks passed");
    }
}
