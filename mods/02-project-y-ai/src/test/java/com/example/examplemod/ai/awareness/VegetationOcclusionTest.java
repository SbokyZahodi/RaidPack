package com.example.examplemod.ai.awareness;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.List;

/** Geometric sight fixtures only: no client, server, level or game is started. */
public final class VegetationOcclusionTest {
    private static int checks;

    public static void main(String[] args) {
        AABB turf = new AABB(1, 0, -1, 7, .85, 1);
        AABB tall = new AABB(1, 0, -1, 7, 1.8, 1);
        check(clear(new Vec3(0, 1.62, 0), new Vec3(8, 1.62, 0), turf),
                "standing heads remain visible above low grass");
        check(clear(new Vec3(0, 1.62, 0), new Vec3(8, 1.27, 0), turf),
                "crouching above low grass is not invisibility");
        check(!clear(new Vec3(0, .4, 0), new Vec3(8, .4, 0), turf),
                "low sight lines are concealed by generated turf grass");
        check(!clear(new Vec3(0, 1.62, 0), new Vec3(8, 1.62, 0), tall),
                "tall grass conceals a standing target");
        check(!clear(new Vec3(0, 1.62, 0), new Vec3(8, .4, 0), turf),
                "standing observer cannot track a prone target through turf");
        check(clear(new Vec3(0, 1.62, 0), new Vec3(8, 1.62, 0)), "open ground");
        check(clear(new Vec3(0, 1.62, 0), new Vec3(8, 1.62, 0),
                new AABB(2, 0, -1, 2.2, 1.8, 1)), "a clipped clump does not become a wall");
        check(!clear(new Vec3(0, 1.62, 0), new Vec3(8, 1.62, 0),
                new AABB(1, 0, -1, 1.6, 1.8, 1), new AABB(4, 0, -1, 4.6, 1.8, 1)),
                "separate patches accumulate concealment");
        check(!clear(new Vec3(0, 1.62, 0), new Vec3(8, 1.62, 0),
                new AABB(7, 0, -1, 9, 1.8, 1)), "cover containing target counts");
        check(!clear(new Vec3(0, 1.62, 0), new Vec3(8, 1.62, 0),
                new AABB(-1, 0, -1, 1, 1.8, 1)), "cover containing observer counts");
        check(clear(new Vec3(0, 1.62, 0), new Vec3(.5, 1.62, 0), tall),
                "point blank contact needs sufficient cover depth");
        check(clear(new Vec3(0, 1.62, 0), new Vec3(8, 1.62, 0),
                new AABB(9, 0, -1, 11, 1.8, 1)), "cover behind target cannot conceal");
        Vec3 diagonal = new Vec3(8, 1.62, 8), origin = new Vec3(0, 1.62, 0);
        AABB patch = new AABB(3, 0, 3, 5, 1.8, 5);
        check(!clear(origin, diagonal, patch) && !clear(diagonal, origin, patch),
                "diagonal sight and reverse sight agree");
        System.out.println("Vegetation sight: " + checks + " regression checks passed (no game started).");
    }

    private static boolean clear(Vec3 from, Vec3 to, AABB... cover) {
        List<AABB> patches = List.of(cover);
        return VegetationOcclusion.clear(from, to, point -> patches.stream().anyMatch(box -> box.contains(point)));
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
