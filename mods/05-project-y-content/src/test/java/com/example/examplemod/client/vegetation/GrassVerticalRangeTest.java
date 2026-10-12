package com.example.examplemod.client.vegetation;

import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Jump/height-window regression without a world, game client or GPU. */
final class GrassVerticalRangeTest {
    private record Root(Vector4f position, int lightSlot) { }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void run() {
        // Previously every crossing of these section boundaries destroyed all tiles.
        for (int boundary : new int[] {-64, -16, 0, 16, 80, 96, 256}) {
            GrassVerticalRange range = GrassVerticalRange.select(boundary - 0.3, null);
            for (int jump = 0; jump < 20; jump++) {
                for (double offset : new double[] {-0.3, 0.2, 0.9, 1.1, 0.7, 0.1, -0.3}) {
                    require(GrassVerticalRange.select(boundary + offset, range).equals(range),
                            "Jump across a section boundary changed the grass window");
                }
            }
            // Starting above the same boundary must also tolerate walking downhill.
            GrassVerticalRange upper = GrassVerticalRange.select(boundary + 0.3, null);
            require(GrassVerticalRange.select(boundary - 1.1, upper).equals(upper),
                    "Small downhill movement changed the grass window");
        }

        GrassVerticalRange range = GrassVerticalRange.select(79.7, null);
        require(range.equals(new GrassVerticalRange(16, 128)), "Unexpected initial scan window");
        require(GrassVerticalRange.select(95.99, range).equals(range), "Height window shifted too early");
        GrassVerticalRange raised = GrassVerticalRange.select(96, range);
        require(raised.equals(new GrassVerticalRange(48, 160)), "Ascent did not advance the window");
        require(GrassVerticalRange.select(94.8, raised).equals(raised), "Landing reversed the height transition");
        require(GrassVerticalRange.select(48, range).equals(range), "Lower hysteresis edge is unstable");
        require(!GrassVerticalRange.select(47.99, range).equals(range), "Descent did not advance the window");
        for (double camera : new double[] {-65.3, 0, 320, 1000, -200}) {
            GrassVerticalRange selected = GrassVerticalRange.select(camera, raised);
            require(camera - selected.minY() >= 32 && selected.maxY() - camera >= 32,
                    "Teleport left the camera outside the safe scan margin");
        }
        GrassVerticalRange transition = range.union(raised);
        require(transition.covers(16) && transition.covers(161) && !transition.covers(15) && !transition.covers(162),
                "Crossfade must cover both mesh windows including tall plant tips");
        require(range.covers(17) && !raised.covers(17), "Coverage must use each mesh's own window");

        // One sloped root set rebuilt with a different local Y origin must retain
        // its world position, lighting indices and camera projection while fading.
        var surface = new GrassSurface(List.of(new GrassSurface.Triangle(new GrassSurface.Point(0, 0, 0),
                new GrassSurface.Point(1, 1, 0), new GrassSurface.Point(1, 1, 1), true)));
        var sites = List.of(new GrassMeshCursor.Site(-5282, 79, 2825, 1, 0x567843, 0x00f000f0, surface, false));
        List<Root> oldRoots = roots(sites, range.minY());
        List<Root> newRoots = roots(sites, raised.minY());
        require(!oldRoots.isEmpty() && oldRoots.size() == newRoots.size(), "Fixture emitted no slope roots");
        var view = new GrassRenderView(new Matrix4f().rotateX(0.2f), new Matrix4f());
        Matrix4f oldMatrix = view.tileMatrix(-5288, range.minY(), 2824, -5282.3, 96.2, 2825.3);
        Matrix4f newMatrix = view.tileMatrix(-5288, raised.minY(), 2824, -5282.3, 96.2, 2825.3);
        Matrix4f outgoingMatrix = new Matrix4f(newMatrix).translate(0, range.minY() - raised.minY(), 0);
        for (int i = 0; i < oldRoots.size(); i++) {
            require(oldRoots.get(i).lightSlot == newRoots.get(i).lightSlot, "Height transition reordered lighting slots");
            Vector4f oldRoot = oldRoots.get(i).position, newRoot = newRoots.get(i).position;
            require(oldRoot.x == newRoot.x && oldRoot.z == newRoot.z
                            && Math.abs(oldRoot.y + range.minY() - newRoot.y - raised.minY()) < 0.00002f,
                    "Height transition moved a slope root");
            Vector4f oldProjected = oldMatrix.transform(new Vector4f(oldRoot));
            require(oldProjected.distance(newMatrix.transform(new Vector4f(newRoot))) < 0.00002f,
                    "Replacement root projection changed");
            require(oldProjected.distance(outgoingMatrix.transform(new Vector4f(oldRoot))) < 0.00002f,
                    "Outgoing mesh used the replacement's height origin");
        }
        System.out.println("Grass vertical range passed: repeated boundary jumps, ascent/descent/teleports, coverage and slope mesh origins; no game or GPU.");
    }

    private static List<Root> roots(List<GrassMeshCursor.Site> sites, int originY) {
        List<Root> result = new ArrayList<>();
        var cursor = new GrassMeshCursor(sites, 0, 1, -5288, originY, 2824);
        require(cursor.advance(new GrassWorkBudget(Long.MAX_VALUE, 4096),
                (site, seed, x, y, z, slot, segments, normal) -> {
                    result.add(new Root(new Vector4f(x, y, z, 1), slot));
                }), "Fixture did not finish its mesh");
        return result;
    }
}
