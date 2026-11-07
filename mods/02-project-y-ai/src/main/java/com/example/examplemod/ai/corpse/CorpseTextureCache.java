package com.example.examplemod.ai.corpse;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/** Render-thread cache: never evict a texture still used by the current scene. */
public final class CorpseTextureCache<K, V> {
    private static final class Cached<V> {
        final V value;
        final long bytes;
        long lastFrame;

        Cached(V value, long bytes, long frame) {
            this.value = value;
            this.bytes = bytes;
            lastFrame = frame;
        }
    }

    private final long budget;
    private final long reservation;
    private final ToLongFunction<V> size;
    private final Consumer<V> release;
    private final Map<K, Cached<V>> entries = new LinkedHashMap<>(16, .75F, true);
    private long bytes;
    private long frame;

    public CorpseTextureCache(long budget, long reservation, ToLongFunction<V> size, Consumer<V> release) {
        if (reservation <= 0 || budget < reservation) throw new IllegalArgumentException("Invalid texture budget");
        this.budget = budget;
        this.reservation = reservation;
        this.size = size;
        this.release = release;
    }

    /** Null means use the source texture. Crucially, the expensive factory is not called. */
    public V getOrCreate(K key, Supplier<V> factory) {
        Cached<V> cached = entries.get(key);
        if (cached != null) {
            cached.lastFrame = frame;
            return cached.value;
        }
        if (bytes > budget - reservation) return null;
        V value = factory.get();
        long weight = size.applyAsLong(value);
        if (weight < 0 || weight > reservation) {
            release.accept(value);
            throw new IllegalArgumentException("Texture exceeds its reservation");
        }
        entries.put(key, new Cached<>(value, weight, frame));
        bytes += weight;
        return value;
    }

    /** Only after all buffered draws finish; keep this and the preceding frame pinned. */
    public void endFrame() {
        var iterator = entries.values().iterator();
        while (bytes > budget - reservation && iterator.hasNext()) {
            Cached<V> cached = iterator.next();
            if (frame - cached.lastFrame < 2) continue;
            iterator.remove();
            bytes -= cached.bytes;
            release.accept(cached.value);
        }
        frame++;
    }

    public void clear() {
        entries.values().forEach(cached -> release.accept(cached.value));
        entries.clear();
        bytes = 0;
        frame = 0;
    }
}
