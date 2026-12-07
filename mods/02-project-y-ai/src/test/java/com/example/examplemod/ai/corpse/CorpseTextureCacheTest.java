package com.example.examplemod.ai.corpse;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Regression for a visible working set larger than the cache (including repeated shadow passes). */
public final class CorpseTextureCacheTest {
    private record Texture(int id, long bytes) { }

    public static void main(String[] args) {
        AtomicInteger bakes = new AtomicInteger();
        AtomicLong time = new AtomicLong();
        List<Texture> released = new ArrayList<>();
        CorpseTextureCache<Integer, Texture> cache = new CorpseTextureCache<>(128, 4, 30, time::get,
                Texture::bytes, released::add);
        for (int frame = 0; frame < 200; frame++) {
            for (int pass = 0; pass < 3; pass++) {
                for (int key = 0; key < 80; key++) {
                    int id = key;
                    Texture texture = cache.getOrCreate(key, () -> {
                        bakes.incrementAndGet();
                        return new Texture(id, 4);
                    });
                    require((key < 32) == (texture != null), "Stable admission under overload");
                }
            }
            cache.endFrame();
        }
        require(bakes.get() == 32, "Visible textures bake once, even when the scene exceeds the budget");
        require(released.isEmpty(), "Never evict a texture used by the current scene");

        // Leave the scene. An idle texture can be freed only after buffered draws finish.
        cache.endFrame();
        require(released.isEmpty(), "Keep the preceding frame alive too");
        cache.endFrame();
        require(released.size() == 1, "Free enough idle space for another maximum-size texture");
        require(cache.getOrCreate(100, () -> new Texture(100, 4)) != null,
                "New scene can reuse freed capacity");
        cache.clear();
        require(released.size() == 33, "Reload releases every owned texture exactly once");
        require(released.stream().distinct().count() == 33, "No double release");
        cache.clear();
        require(released.size() == 33, "Repeated reload is safe");

        // Account actual size, rather than charging a tiny skin for a full 1024-square atlas.
        for (int key = 0; key < 100; key++) {
            int id = key;
            require(cache.getOrCreate(key, () -> new Texture(id, 1)) != null,
                    "Small textures share the byte budget");
        }
        cache.clear();
        idleTexturesExpireWithoutAnotherBake();
        System.out.println("CorpseTextureCacheTest passed");
    }

    private static void idleTexturesExpireWithoutAnotherBake() {
        AtomicLong time = new AtomicLong();
        List<Texture> released = new ArrayList<>();
        CorpseTextureCache<Integer, Texture> cache = new CorpseTextureCache<>(128, 4, 30, time::get,
                Texture::bytes, released::add);
        Texture idle = cache.getOrCreate(1, () -> new Texture(1, 4));
        Texture visible = cache.getOrCreate(2, () -> new Texture(2, 4));
        cache.endFrame();

        time.set(35);
        require(cache.getOrCreate(2, () -> { throw new AssertionError("Still visible"); }) == visible,
                "Refresh the lifetime of a texture used again");
        cache.endFrame();
        require(released.isEmpty(), "An expired texture is still pinned in the preceding frame");
        cache.endFrame();
        require(released.equals(List.of(idle)), "Leaving a scene frees the idle texture below budget");

        time.set(65);
        cache.endFrame();
        require(released.equals(List.of(idle, visible)), "No new cache request is needed to free the last texture");
        Texture reused = cache.getOrCreate(1, () -> new Texture(3, 4));
        require(reused.id == 3, "Revisiting a corpse can bake its texture again");
        cache.clear();
        require(released.equals(List.of(idle, visible, reused)), "Clear releases only resources still owned");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
