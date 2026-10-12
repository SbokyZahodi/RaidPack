package com.example.examplemod.client.vegetation;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Offline allocation regression: live histories may never move or overlap. No GL context. */
final class GrassAtlasLayoutTest {
    private record Live(GrassAtlasLayout.Slot slot, int requested) { }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void run() {
        GrassAtlasLayout page = new GrassAtlasLayout(1024);
        List<GrassAtlasLayout.Slot> dense = new ArrayList<>();
        for (int tile = 0; tile < 64; tile++) {
            var slot = page.allocate(111); // 64 blocks * 192 roots at 300% density, rounded to 128.
            require(slot != null && slot.size() == 128, "Dense tile did not fit in a 128-square slot");
            for (var previous : dense) require(!overlap(slot, previous), "Dense histories overlap");
            dense.add(slot);
        }
        require(page.allocate(1) == null, "A full page allocated outside its extent");
        for (var slot : dense) page.release(slot);
        var whole = page.allocate(1024);
        require(whole != null && whole.x() == 0 && whole.y() == 0, "Released buddies did not merge into a whole page");
        page.release(whole);
        require(page.allocate(1025) == null, "Oversized roots silently overflowed a page");

        page = new GrassAtlasLayout(256);
        List<Live> live = new ArrayList<>();
        Random random = new Random(9126401);
        for (int step = 0; step < 5000; step++) {
            if (!live.isEmpty() && random.nextInt(3) == 0) page.release(live.remove(random.nextInt(live.size())).slot);
            else {
                int requested = 1 + random.nextInt(70);
                var slot = page.allocate(requested);
                if (slot == null) continue;
                require(slot.size() >= requested && slot.x() >= 0 && slot.y() >= 0
                        && slot.x() + slot.size() <= 256 && slot.y() + slot.size() <= 256,
                        "Light indices escaped the allocated page");
                for (Live previous : live) require(!overlap(slot, previous.slot), "Allocation overwrote a live history");
                live.add(new Live(slot, requested));
            }
            // Both shaders address the same cell despite different logical sizes.
            for (Live entry : live) {
                int last = entry.requested * entry.requested - 1;
                int x = entry.slot.x() + last % entry.requested;
                int y = entry.slot.y() + last / entry.requested;
                require(x < entry.slot.x() + entry.slot.size() && y < entry.slot.y() + entry.slot.size(),
                        "The final stable root index escaped its slot");
            }
        }
        for (Live entry : live) page.release(entry.slot);
        require(page.allocate(256) != null, "Repeated unload/LOD churn leaked atlas space");
        System.out.println("Grass atlas passed: 64 dense tiles/page, 5000 allocation/unload steps, stable non-overlapping light cells; no game or GL context.");
    }

    private static boolean overlap(GrassAtlasLayout.Slot a, GrassAtlasLayout.Slot b) {
        return a.x() < b.x() + b.size() && b.x() < a.x() + a.size()
                && a.y() < b.y() + b.size() && b.y() < a.y() + a.size();
    }
}
