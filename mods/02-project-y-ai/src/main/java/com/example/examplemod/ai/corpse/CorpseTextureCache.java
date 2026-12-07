package com.example.examplemod.ai.corpse;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/** Render-thread cache: never evict a texture still used by the current scene. */
public final class CorpseTextureCache<K, V> {
    private static final class Cached<V> {
        final V value;
        final long bytes;
        long lastFrame;
        long lastUseNanos;

        Cached(V value, long bytes, long frame, long lastUseNanos) {
            this.value = value;
            this.bytes = bytes;
            lastFrame = frame;
            this.lastUseNanos = lastUseNanos;
        }
    }

    private final long budget;
    private final long reservation;
    private final long idleNanos;
    private final LongSupplier nanoTime;
    private final ToLongFunction<V> size;
    private final Consumer<V> release;
    private final Map<K, Cached<V>> entries = new LinkedHashMap<>(16, .75F, true);
    private long bytes;
    private long frame;

    public CorpseTextureCache(long budget, long reservation, long idleNanos, LongSupplier nanoTime,
                             ToLongFunction<V> size, Consumer<V> release) {
        if (reservation <= 0 || budget < reservation) throw new IllegalArgumentException("Invalid texture budget");
        if (idleNanos <= 0) throw new IllegalArgumentException("Invalid idle time");
        this.budget = budget;
        this.reservation = reservation;
        this.idleNanos = idleNanos;
        this.nanoTime = nanoTime;
        this.size = size;
        this.release = release;
    }

    /** Null means use the source texture. Crucially, the expensive factory is not called. */
    public V getOrCreate(K key, Supplier<V> factory) {
        Cached<V> cached = entries.get(key);
        if (cached != null) {
            cached.lastFrame = frame;
            cached.lastUseNanos = nanoTime.getAsLong();
            return cached.value;
        }
        if (bytes > budget - reservation) return null;
        V value = factory.get();
        long weight = size.applyAsLong(value);
        if (weight < 0 || weight > reservation) {
            release.accept(value);
            throw new IllegalArgumentException("Texture exceeds its reservation");
        }
        entries.put(key, new Cached<>(value, weight, frame, nanoTime.getAsLong()));
        bytes += weight;
        return value;
    }

    /** Only after all buffered draws finish; keep this and the preceding frame pinned. */
    public void endFrame() {
        if (entries.isEmpty()) return;
        long now = nanoTime.getAsLong();
        var iterator = entries.values().iterator();
        while (iterator.hasNext()) {
            Cached<V> cached = iterator.next();
            // Access order puts the least recently used entries first.
            if (frame - cached.lastFrame < 2
                    || (bytes <= budget - reservation && now - cached.lastUseNanos < idleNanos)) break;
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
